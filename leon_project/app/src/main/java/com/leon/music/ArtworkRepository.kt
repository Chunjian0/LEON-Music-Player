package com.leon.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.random.Random
import org.json.JSONObject

/**
 * Looks up a matching YouTube video thumbnail and pixelates it.
 * If YouTube lookup is unavailable or no credible match is found, it creates
 * an original, deterministic cyberpunk pixel-art landscape for that track.
 */
internal object ArtworkRepository {
    private const val OUTPUT_SIZE = 256
    private const val GRID = 64
    private const val MAX_CACHE_BYTES = 12L * 1024L * 1024L

    fun load(context: Context, title: String, artist: String): Bitmap {
        // New cache version forces old repetitive v1.2/v1.3 images to regenerate.
        val dir = File(context.cacheDir, "leon_artwork_v2").apply { mkdirs() }
        val safeTitle = title.ifBlank { "Unknown track" }
        val safeArtist = artist.ifBlank { "Unknown artist" }
        val target = File(dir, digest(safeArtist + "|" + safeTitle) + ".jpg")
        if (target.exists()) {
            target.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(target.absolutePath)?.let { return it }
        }

        val youtubeCover = lookupYoutubeThumbnail(safeTitle, safeArtist)
        val artwork = youtubeCover?.let { pixelate(it) }
            ?: makeCyberpunkLandscape(safeTitle, safeArtist)

        runCatching {
            target.outputStream().use { artwork.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            trimCache(dir)
        }
        return artwork
    }

    /**
     * Uses YouTube's public search results page (no user sign-in/API key).
     * This is best-effort because YouTube can change or rate-limit its HTML.
     * A result is accepted only when its displayed title resembles the local track.
     */
    private fun lookupYoutubeThumbnail(title: String, artist: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            val searchTerms = if (artist.equals("Unknown artist", true)) "$title official audio" else "$artist $title official audio"
            val query = URLEncoder.encode(searchTerms, "UTF-8")
            val endpoint = "https://www.youtube.com/results?search_query=$query"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4500
                readTimeout = 5500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
                setRequestProperty("Accept-Language", "en-US,en;q=0.9")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val html = connection.inputStream.bufferedReader().use { it.readText() }
            if (html.length < 1000) return null

            val titleTokens = tokens(title)
            val artistTokens = if (artist.equals("Unknown artist", true)) emptyList() else tokens(artist).filterNot { it in setOf("official", "music", "records", "topic") }
            if (titleTokens.isEmpty()) return null

            val chunks = html.split("\"videoRenderer\":{").drop(1).take(12)
            val candidates = chunks.mapNotNull { chunk ->
                val id = Regex("\"videoId\":\"([A-Za-z0-9_-]{11})\"").find(chunk)?.groupValues?.get(1)
                    ?: return@mapNotNull null
                val encodedTitle = Regex("\"title\":\\{\"runs\":\\[\\{\"text\":\"((?:\\\\.|[^\"])*)\"")
                    .find(chunk)?.groupValues?.get(1)
                    ?: Regex("\"title\":\\{\"simpleText\":\"((?:\\\\.|[^\"])*)\"")
                        .find(chunk)?.groupValues?.get(1)
                    ?: return@mapNotNull null
                val videoTitle = runCatching { JSONObject("{\"v\":\"$encodedTitle\"}").optString("v") }
                    .getOrDefault(encodedTitle).lowercase()
                val videoTokens = tokens(videoTitle)
                val titleHits = titleTokens.count { it in videoTokens }
                val artistHits = artistTokens.count { it in videoTokens }
                val titleRatio = titleHits.toFloat() / titleTokens.size
                val artistRatio = if (artistTokens.isEmpty()) 1f else artistHits.toFloat() / artistTokens.size
                if (titleRatio < 0.5f || (artistTokens.isNotEmpty() && artistHits == 0)) return@mapNotNull null

                var score = titleRatio * 100f + artistRatio * 35f
                if (videoTitle.contains("official")) score += 8f
                if (videoTitle.contains("audio") || videoTitle.contains("music video")) score += 5f
                if (videoTitle.contains("karaoke") || videoTitle.contains("cover") || videoTitle.contains("reaction")) score -= 30f
                score to id
            }.sortedByDescending { it.first }

            val videoId = candidates.firstOrNull()?.second ?: return null
            downloadBitmap("https://i.ytimg.com/vi/$videoId/hqdefault.jpg")?.let { cropSquare(it) }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun tokens(value: String): List<String> =
        value.lowercase().split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length > 1 && it !in setOf("the", "and", "feat", "ft", "audio", "official", "lyrics", "video") }

    private fun downloadBitmap(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 4000
                readTimeout = 4500
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.4 (Android artwork)")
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
        val cropped = Bitmap.createBitmap(source, (source.width - side) / 2, (source.height - side) / 2, side, side)
        return Bitmap.createScaledBitmap(cropped, GRID, GRID, false)
    }

    private fun pixelate(source: Bitmap): Bitmap {
        val square = cropSquare(source)
        val tiny = Bitmap.createScaledBitmap(square, GRID, GRID, false)
        return Bitmap.createScaledBitmap(tiny, OUTPUT_SIZE, OUTPUT_SIZE, false)
    }

    /**
     * Original procedural pixel art. Scene type, palette, skyline and details
     * are seeded by track metadata, so each track gets a coherent but different scene.
     */
    private fun makeCyberpunkLandscape(title: String, artist: String): Bitmap {
        val r = Random((artist + "|" + title).hashCode())
        val scene = r.nextInt(10)
        val palettes = arrayOf(
            intArrayOf(0xFF080F29.toInt(), 0xFF202B63.toInt(), 0xFF6B4B91.toInt(), 0xFF42E8F5.toInt(), 0xFFFF9A72.toInt()),
            intArrayOf(0xFF10172B.toInt(), 0xFF263B59.toInt(), 0xFF477D91.toInt(), 0xFF70F0D0.toInt(), 0xFFFFC477.toInt()),
            intArrayOf(0xFF170F2D.toInt(), 0xFF48245F.toInt(), 0xFF9B477B.toInt(), 0xFFFF65B5.toInt(), 0xFF54DDF0.toInt()),
            intArrayOf(0xFF071D28.toInt(), 0xFF164C51.toInt(), 0xFF287D70.toInt(), 0xFF8BE0A0.toInt(), 0xFFFFD27A.toInt()),
            intArrayOf(0xFF080D25.toInt(), 0xFF25265D.toInt(), 0xFF55418A.toInt(), 0xFF9B83FF.toInt(), 0xFF57E6FF.toInt()),
            intArrayOf(0xFF08243A.toInt(), 0xFF155A73.toInt(), 0xFF328B9B.toInt(), 0xFF8AE5D2.toInt(), 0xFFFFC77D.toInt()),
            intArrayOf(0xFF191522.toInt(), 0xFF393044.toInt(), 0xFF69516B.toInt(), 0xFFFF8B62.toInt(), 0xFF45DCEB.toInt()),
            intArrayOf(0xFF24152B.toInt(), 0xFF63334F.toInt(), 0xFFB35A62.toInt(), 0xFFFFC078.toInt(), 0xFF6BE6DB.toInt())
        )
        val p = palettes[r.nextInt(palettes.size)]
        val px = IntArray(GRID * GRID)
        for (y in 0 until GRID) for (x in 0 until GRID) {
            px[y * GRID + x] = when {
                y < 18 -> p[0]
                y < 32 -> p[1]
                y < 46 -> p[2]
                else -> p[1]
            }
        }
        fun rect(x1: Int, y1: Int, x2: Int, y2: Int, color: Int) {
            val left = minOf(x1, x2).coerceIn(0, GRID - 1)
            val right = maxOf(x1, x2).coerceIn(0, GRID - 1)
            val top = minOf(y1, y2).coerceIn(0, GRID - 1)
            val bottom = maxOf(y1, y2).coerceIn(0, GRID - 1)
            for (y in top..bottom) for (x in left..right) px[y * GRID + x] = color
        }
        // Moon, stars and distant atmospheric lights.
        val orbX = 7 + r.nextInt(45)
        val orbY = 4 + r.nextInt(12)
        val orbSize = 5 + r.nextInt(8)
        rect(orbX, orbY, orbX + orbSize, orbY + orbSize, p[3])
        repeat(34) {
            val x = r.nextInt(GRID)
            val y = r.nextInt(3, 31)
            rect(x, y, x + r.nextInt(0, 2), y, if (r.nextBoolean()) 0xFFEAFBFF.toInt() else p[4])
        }

        when (scene) {
            0, 1, 2, 9 -> {
                // Distinct neon skyline silhouettes, with elevated transit in scene 1.
                var x = -2
                while (x < GRID) {
                    val width = r.nextInt(5, 12)
                    val top = r.nextInt(if (scene == 2) 27 else 20, 43)
                    rect(x, top, x + width - 1, 63, p[0])
                    if (r.nextBoolean()) rect(x + 1, top - 3, x + width - 2, top + 1, p[1])
                    for (wy in (top + 4)..59 step 5) for (wx in (x + 1)..(x + width - 2) step 3) {
                        if (r.nextInt(100) < 62) rect(wx, wy, wx + 1, wy + 1, if (r.nextBoolean()) p[3] else p[4])
                    }
                    x += width
                }
                if (scene == 1 || scene == 9) {
                    rect(0, 35, 63, 37, p[3])
                    rect(8, 32, 10, 40, p[4]); rect(48, 32, 50, 40, p[4])
                    rect(27, 29, 37, 30, p[4])
                }
                if (scene == 2) {
                    // Rainy neon street perspective.
                    repeat(14) { i -> rect(3 + i * 4, 46, 4 + i * 4, 63, if (i % 2 == 0) p[3] else p[4]) }
                    rect(0, 44, 63, 45, p[2])
                }
            }
            3, 8 -> {
                // Vertical forest / bioluminescent eco towers.
                repeat(7) { i ->
                    val x = i * 10 - 3
                    val h = r.nextInt(17, 34)
                    rect(x + 3, 63 - h, x + 6, 63, p[0])
                    repeat(3) { branch ->
                        val y = 63 - h + branch * 8
                        rect(x - 2 - branch, y, x + 11 + branch, y + 4, if (scene == 8) p[3] else p[2])
                        rect(x + 1, y - 3, x + 8, y + 1, p[4])
                    }
                }
                rect(0, 59, 63, 63, p[0])
            }
            4 -> {
                // Orbital city / moon base.
                rect(0, 45, 63, 63, p[0])
                repeat(5) { i ->
                    val x = i * 13
                    rect(x, 35 - r.nextInt(8), x + 8, 52, p[2])
                    rect(x + 2, 31 - r.nextInt(8), x + 6, 37, p[3])
                    rect(x + 3, 43, x + 5, 47, p[4])
                }
                rect(0, 53, 63, 55, p[3])
            }
            5 -> {
                // Coastal megacity with layered water reflections.
                rect(0, 36, 63, 63, p[1])
                repeat(6) { i ->
                    val x = i * 11
                    rect(x, 25 + r.nextInt(10), x + 7, 40, p[0])
                    rect(x + 2, 28, x + 4, 31, p[3])
                }
                repeat(12) { i ->
                    val y = 42 + i
                    val x = r.nextInt(0, 48)
                    rect(x, y, x + r.nextInt(5, 16), y, if (i % 2 == 0) p[3] else p[4])
                }
            }
            6 -> {
                // Industrial refinery and glowing cooling stacks.
                rect(0, 49, 63, 63, p[0])
                repeat(5) { i ->
                    val x = i * 13
                    val h = r.nextInt(15, 27)
                    rect(x, 63 - h, x + 7, 63, p[1])
                    rect(x + 2, 59 - h, x + 5, 61 - h, p[3])
                    rect(x + 3, 56 - h, x + 4, 58 - h, p[4])
                }
                rect(0, 48, 63, 50, p[4])
            }
            7 -> {
                // Desert cyberpunk outpost under a giant neon sun.
                rect(0, 42, 63, 63, p[2])
                rect(0, 52, 63, 63, p[1])
                repeat(5) { i ->
                    val x = i * 14 - 2
                    rect(x, 37 + r.nextInt(8), x + 9, 55, p[0])
                    rect(x + 2, 40, x + 6, 42, p[3])
                }
                repeat(7) { i -> rect(i * 10, 58 + r.nextInt(4), i * 10 + 5, 59 + r.nextInt(4), p[4]) }
            }
        }

        // Foreground framing, plus a small per-track neon signature.
        rect(0, 61, 63, 63, 0xFF070B16.toInt())
        val markerX = 4 + r.nextInt(48)
        rect(markerX, 55, markerX + 5, 56, p[3])
        rect(markerX + 2, 53, markerX + 3, 58, p[4])
        val tiny = Bitmap.createBitmap(px, GRID, GRID, Bitmap.Config.ARGB_8888)
        return Bitmap.createScaledBitmap(tiny, OUTPUT_SIZE, OUTPUT_SIZE, false)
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
