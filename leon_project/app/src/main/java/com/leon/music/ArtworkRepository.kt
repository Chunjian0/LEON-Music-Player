package com.leon.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.random.Random
import org.json.JSONObject

/**
 * Creates a distinct pixel-art cover for every track.
 * Singer photos are looked up from Wikimedia/Wikipedia and cached per artist.
 * If no real photo is available, a distinct pixel avatar is generated per artist.
 * Every track gets its own scene, selected from its title and artist.
 */
internal object ArtworkRepository {
    private const val OUTPUT_SIZE = 256
    private const val GRID = 64
    private const val MAX_CACHE_BYTES = 12L * 1024L * 1024L

    fun load(context: Context, title: String, artist: String): Bitmap {
        val dir = File(context.cacheDir, "leon_artwork").apply { mkdirs() }
        val safeArtist = artist.ifBlank { "Unknown artist" }
        val key = digest(safeArtist + "|" + title)
        val target = File(dir, key + ".jpg")
        if (target.exists()) {
            target.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(target.absolutePath)?.let { return it }
        }

        val artistFile = File(dir, "artist_" + digest(safeArtist) + ".jpg")
        val singer = if (artistFile.exists()) {
            BitmapFactory.decodeFile(artistFile.absolutePath)
        } else {
            val found = if (!safeArtist.equals("Unknown artist", true)) lookupSingerImage(safeArtist) else null
            val portrait = found ?: makeSingerAvatar(safeArtist.hashCode())
            runCatching {
                artistFile.outputStream().use { portrait.compress(Bitmap.CompressFormat.JPEG, 86, it) }
            }
            portrait
        }

        val cover = makeTrackCover(title, safeArtist, singer)
        runCatching {
            target.outputStream().use { cover.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            trimCache(dir)
        }
        return cover
    }

    private fun lookupSingerImage(artist: String): Bitmap? {
        // Search Commons for actual artist portraits first; Wikipedia summary is the fallback.
        val terms = artist.split(Regex("\\s+")).filter { it.length > 1 }
        var connection: HttpURLConnection? = null
        try {
            val query = URLEncoder.encode(artist + " singer portrait", "UTF-8")
            val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=" +
                query + "&gsrnamespace=6&gsrlimit=10&prop=imageinfo&iiprop=url&iiurlwidth=512&format=json"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.3 (Android artwork)")
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
                val pages = json.optJSONObject("query")?.optJSONObject("pages")
                if (pages != null) {
                    val candidates = mutableListOf<Pair<Int, String>>()
                    val iterator = pages.keys()
                    while (iterator.hasNext()) {
                        val page = pages.getJSONObject(iterator.next())
                        val name = page.optString("title").lowercase()
                        val info = page.optJSONArray("imageinfo")?.optJSONObject(0)
                        val imageUrl = info?.optString("thumburl").orEmpty()
                        if (imageUrl.startsWith("https://")) {
                            var score = terms.count { name.contains(it.lowercase()) } * 4
                            if (name.contains("portrait") || name.contains("press")) score += 3
                            if (name.contains("singer") || name.contains("musician")) score += 2
                            if (name.contains("logo") || name.contains("album") || name.contains("cover")) score -= 5
                            candidates.add(score to imageUrl)
                        }
                    }
                    val best = candidates.maxByOrNull { it.first }
                    if (best != null && best.first >= maxOf(3, terms.size * 2)) {
                        downloadBitmap(best.second)?.let { return cropSquare(it) }
                    }
                }
            }
        } catch (_: Exception) {
        } finally {
            connection?.disconnect()
        }

        var wiki: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            wiki = (URL("https://en.wikipedia.org/api/rest_v1/page/summary/" + encoded).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.3")
            }
            if (wiki.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(wiki.inputStream.bufferedReader().use { it.readText() })
            val pageTitle = json.optString("title").lowercase()
            val matches = terms.count { pageTitle.contains(it.lowercase()) }
            val imageUrl = json.optJSONObject("thumbnail")?.optString("source").orEmpty()
            if (matches < maxOf(1, terms.size / 2) || !imageUrl.startsWith("https://")) null
            else downloadBitmap(imageUrl)?.let { cropSquare(it) }
        } catch (_: Exception) {
            null
        } finally {
            wiki?.disconnect()
        }
    }

    private fun downloadBitmap(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 3500
                readTimeout = 3500
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.3")
            }
            if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                connection.inputStream.use { BitmapFactory.decodeStream(it) }
            } else null
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun cropSquare(source: Bitmap): Bitmap {
        val side = minOf(source.width, source.height)
        val left = (source.width - side) / 2
        val top = (source.height - side) / 2
        val cropped = Bitmap.createBitmap(source, left, top, side, side)
        return Bitmap.createScaledBitmap(cropped, GRID, GRID, false)
    }

    // A deterministic but genuinely different 8-bit face for every artist when no photo exists.
    private fun makeSingerAvatar(seed: Int): Bitmap {
        val r = Random(seed)
        val px = IntArray(GRID * GRID) { 0xFF17263B.toInt() }
        val skin = intArrayOf(0xFFF0C6A4.toInt(), 0xFFD99B76.toInt(), 0xFFB97858.toInt(), 0xFF8C5947.toInt())[r.nextInt(4)]
        val hair = intArrayOf(0xFF171522.toInt(), 0xFF4A2B28.toInt(), 0xFFB56B35.toInt(), 0xFFDED0B4.toInt(), 0xFF384C73.toInt(), 0xFF8D426C.toInt())[r.nextInt(6)]
        val shirt = intArrayOf(0xFF43BFD0.toInt(), 0xFFB17BE0.toInt(), 0xFFE39A55.toInt(), 0xFF4F9B72.toInt(), 0xFFDB5E82.toInt())[r.nextInt(5)]
        val glow = intArrayOf(0xFF43E8F5.toInt(), 0xFFB49AFF.toInt(), 0xFFFFA66D.toInt())[r.nextInt(3)]
        fun rect(x1: Int, y1: Int, x2: Int, y2: Int, c: Int) {
            for (y in y1.coerceIn(0, GRID)..y2.coerceIn(0, GRID)) for (x in x1.coerceIn(0, GRID)..x2.coerceIn(0, GRID)) {
                if (x in 0 until GRID && y in 0 until GRID) px[y * GRID + x] = c
            }
        }
        // Background neon blocks and shoulders.
        rect(4, 5, 59, 58, 0xFF20334D.toInt())
        repeat(8) { rect(r.nextInt(4, 58), r.nextInt(5, 40), r.nextInt(5, 59), r.nextInt(6, 42), glow) }
        rect(10, 45, 53, 63, 0xFF111827.toInt())
        rect(15, 43, 48, 63, shirt)
        rect(22, 36, 41, 49, skin)
        // Face silhouette with varied width and hair style.
        val faceLeft = 20 + r.nextInt(4)
        val faceRight = 42 + r.nextInt(4)
        rect(faceLeft, 17, faceRight, 43, skin)
        val hairStyle = r.nextInt(5)
        when (hairStyle) {
            0 -> rect(faceLeft - 2, 12, faceRight + 2, 23, hair)
            1 -> { rect(faceLeft - 3, 13, faceRight + 2, 21, hair); rect(faceLeft - 3, 19, faceLeft + 2, 31, hair) }
            2 -> { rect(faceLeft - 2, 10, faceRight + 3, 17, hair); rect(faceRight - 3, 15, faceRight + 4, 33, hair) }
            3 -> { rect(faceLeft - 3, 13, faceRight + 3, 19, hair); rect(faceLeft - 4, 19, faceLeft + 1, 37, hair); rect(faceRight - 1, 20, faceRight + 4, 36, hair) }
            else -> { rect(faceLeft - 1, 9, faceRight + 1, 18, hair); rect(faceLeft + 4, 11, faceRight - 3, 15, glow) }
        }
        val eye = 0xFF20202B.toInt()
        rect(faceLeft + 4, 28, faceLeft + 6, 30, eye)
        rect(faceRight - 6, 28, faceRight - 4, 30, eye)
        rect(faceLeft + 9, 36, faceRight - 8, 37, 0xFF9A4F54.toInt())
        if (r.nextBoolean()) rect(faceRight - 2, 32, faceRight + 1, 35, glow)
        // Pixel accessories make the silhouettes less repetitive.
        if (r.nextBoolean()) rect(12, 25, 17, 35, glow)
        if (r.nextBoolean()) rect(45, 7, 52, 11, 0xFFFFD77A.toInt())
        return scalePixels(px)
    }

    private fun makeTrackCover(title: String, artist: String, singer: Bitmap): Bitmap {
        val seed = (artist + "|" + title).hashCode()
        val r = Random(seed)
        val t = title.lowercase()
        val scene = when {
            listOf("sea", "ocean", "wave", "water", "blue", "rain").any { t.contains(it) } -> 1
            listOf("love", "heart", "kiss", "dream", "angel").any { t.contains(it) } -> 2
            listOf("night", "city", "neon", "street", "light").any { t.contains(it) } -> 3
            listOf("forest", "tree", "flower", "green", "garden").any { t.contains(it) } -> 4
            listOf("space", "star", "moon", "galaxy", "universe").any { t.contains(it) } -> 5
            else -> r.nextInt(6)
        }
        val palettes = arrayOf(
            intArrayOf(0xFF151D3B.toInt(), 0xFF485A91.toInt(), 0xFFB07AA8.toInt(), 0xFFFFC17A.toInt(), 0xFF273C5A.toInt()),
            intArrayOf(0xFF092D43.toInt(), 0xFF176B82.toInt(), 0xFF62B9B2.toInt(), 0xFFD9E7D0.toInt(), 0xFF123D56.toInt()),
            intArrayOf(0xFF342044.toInt(), 0xFF8C456E.toInt(), 0xFFE98C9A.toInt(), 0xFFFFD28A.toInt(), 0xFF482B50.toInt()),
            intArrayOf(0xFF111B37.toInt(), 0xFF344C78.toInt(), 0xFF8B91B9.toInt(), 0xFFFFB96D.toInt(), 0xFF245A58.toInt()),
            intArrayOf(0xFF102B28.toInt(), 0xFF286B58.toInt(), 0xFF83B77A.toInt(), 0xFFFFD58A.toInt(), 0xFF153C35.toInt()),
            intArrayOf(0xFF090D2C.toInt(), 0xFF292B70.toInt(), 0xFF7455A8.toInt(), 0xFFFFD78A.toInt(), 0xFF263F78.toInt())
        )
        val p = palettes[scene]
        val px = IntArray(GRID * GRID)
        for (y in 0 until GRID) for (x in 0 until GRID) {
            px[y * GRID + x] = when {
                y < 25 -> p[0]
                y < 39 -> p[1]
                y < 48 -> p[2]
                else -> p[4]
            }
        }
        fun rect(x1: Int, y1: Int, x2: Int, y2: Int, c: Int) {
            for (y in y1.coerceIn(0, GRID)..y2.coerceIn(0, GRID)) for (x in x1.coerceIn(0, GRID)..x2.coerceIn(0, GRID)) {
                if (x in 0 until GRID && y in 0 until GRID) px[y * GRID + x] = c
            }
        }
        // Stars, moon/sun and scene-specific silhouettes.
        repeat(28) { rect(r.nextInt(1, 63), r.nextInt(1, 29), r.nextInt(2, 64), r.nextInt(2, 30), if (r.nextBoolean()) 0xFFEAF4FF.toInt() else p[3]) }
        val orbX = 8 + r.nextInt(43)
        val orbY = 5 + r.nextInt(13)
        rect(orbX, orbY, orbX + 7, orbY + 7, p[3])
        when (scene) {
            0, 3 -> { // layered mountain ranges / neon city
                repeat(7) { i ->
                    val x = i * 9 - 2
                    val w = 5 + r.nextInt(5)
                    val h = 8 + r.nextInt(20)
                    rect(x, 43 - h, x + w, 63, if (scene == 3) p[0] else p[1])
                    if (scene == 3) repeat(3) { j -> rect(x + 1, 46 - h + j * 5, x + 2, 47 - h + j * 5, p[3]) }
                }
                repeat(4) { i -> rect(i * 17, 34 + r.nextInt(9), i * 17 + 13, 36 + r.nextInt(9), p[2]) }
            }
            1 -> { // ocean, horizon and layered waves
                rect(0, 37, 63, 63, p[1])
                repeat(8) { rect(r.nextInt(0, 50), 40 + it * 3, r.nextInt(14, 64), 40 + it * 3, if (it % 2 == 0) p[2] else p[3]) }
                rect(0, 57, 63, 63, p[4])
            }
            2 -> { // dreamy garden and heart-like pixel bloom
                repeat(9) { rect(it * 7, 42 + r.nextInt(10), it * 7 + 3, 63, p[4]) }
                rect(27, 28, 30, 34, p[3]); rect(23, 31, 34, 37, p[3])
                rect(25, 29, 32, 35, 0xFFFF8EAF.toInt())
            }
            4 -> { // forest trees
                repeat(9) {
                    val x = r.nextInt(0, 63)
                    rect(x, 30 + r.nextInt(8), x + 2, 63, 0xFF583F3A.toInt())
                    rect(x - 4, 25 + r.nextInt(8), x + 6, 42, p[4])
                    rect(x - 2, 21 + r.nextInt(7), x + 4, 32, p[2])
                }
            }
            else -> { // space / orbit
                repeat(4) {
                    val x = r.nextInt(5, 58); val y = r.nextInt(8, 42)
                    rect(x, y, x + 5, y + 5, p[2])
                    rect(x + 1, y + 1, x + 4, y + 4, p[3])
                }
                rect(0, 53, 63, 63, p[4])
            }
        }
        // Each cover includes its singer identity as a small pixel portrait cameo.
        val tiny = Bitmap.createScaledBitmap(singer, 24, 24, false)
        val sceneBitmap = scalePixels(px)
        val canvas = Canvas(sceneBitmap)
        val paint = Paint().apply { isFilterBitmap = false }
        canvas.drawRect(37f, 37f, 64f, 64f, Paint().apply { color = 0xFF080B13.toInt() })
        canvas.drawBitmap(tiny, null, Rect(39, 39, 62, 62), paint)
        // Song-specific graphic stamp, different geometry on every track.
        val stamp = Paint().apply { color = p[3] }
        when (r.nextInt(4)) {
            0 -> canvas.drawRect(5f, 53f, 15f, 56f, stamp)
            1 -> canvas.drawRect(8f, 48f, 11f, 60f, stamp)
            2 -> { canvas.drawRect(6f, 52f, 18f, 55f, stamp); canvas.drawRect(10f, 48f, 14f, 59f, stamp) }
            else -> canvas.drawRect(5f, 50f, 18f, 58f, stamp)
        }
        return Bitmap.createScaledBitmap(sceneBitmap, OUTPUT_SIZE, OUTPUT_SIZE, false)
    }

    private fun scalePixels(pixels: IntArray): Bitmap {
        val tiny = Bitmap.createBitmap(pixels, GRID, GRID, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(tiny, GRID, GRID, false)
    }

    private fun trimCache(dir: File) {
        val files = dir.listFiles()?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        for (file in files) {
            if (total <= MAX_CACHE_BYTES) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    private fun digest(value: String): String =
        MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }
}