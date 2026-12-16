package com.leon.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.random.Random
import org.json.JSONObject

/**
 * Small, on-device artwork pipeline:
 * 1) Look up a likely singer portrait through Wikipedia's public summary API.
 * 2) Pixelate it and add song-specific accents so every track gets its own cover.
 * 3) If lookup fails/offline, draw a deterministic 8-bit landscape locally.
 * Artwork is cached as small JPEGs and capped at 20 MB.
 */
internal object ArtworkRepository {
    private const val MAX_CACHE_BYTES = 20L * 1024L * 1024L
    private const val OUTPUT_SIZE = 256
    private const val GRID_SIZE = 64

    fun load(context: Context, title: String, artist: String): Bitmap {
        val dir = File(context.cacheDir, "leon_artwork").apply { mkdirs() }
        val key = digest("$artist|$title")
        val target = File(dir, "$key.jpg")
        if (target.exists()) {
            target.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(target.absolutePath)?.let { return it }
        }

        val seed = "$artist|$title".hashCode()
        val portraitFile = File(dir, "artist_${digest(artist)}.jpg")
        val portrait = if (artist.isNotBlank() && !artist.equals("Unknown artist", true)) {
            if (portraitFile.exists()) BitmapFactory.decodeFile(portraitFile.absolutePath)
            else lookupSingerImage(artist)?.also { image ->
                runCatching { portraitFile.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 82, it) } }
            }
        } else null
        val generated = if (portrait != null) pixelatePortrait(portrait, seed) else makeLandscape(seed)

        runCatching {
            target.outputStream().use { generated.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            trimCache(dir)
        }
        return generated
    }

    private fun lookupSingerImage(artist: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(artist, "UTF-8").replace("+", "%20")
            val endpoint = "https://en.wikipedia.org/api/rest_v1/page/summary/$encoded"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                requestMethod = "GET"
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.2 (Android music artwork)")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val pageTitle = json.optString("title")
            if (!isLikelyArtistMatch(artist, pageTitle)) return null
            val imageUrl = json.optJSONObject("thumbnail")?.optString("source").orEmpty()
            if (!imageUrl.startsWith("https://")) return null
            val imageConnection = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 2500
                readTimeout = 2500
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.2")
            }
            try {
                if (imageConnection.responseCode != HttpURLConnection.HTTP_OK) null
                else imageConnection.inputStream.use { BitmapFactory.decodeStream(it) }
            } finally {
                imageConnection.disconnect()
            }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun isLikelyArtistMatch(artist: String, pageTitle: String): Boolean {
        fun tokens(value: String) = value.lowercase()
            .replace(Regex("\\([^)]*\\)"), "")
            .replace(Regex("[^a-z0-9 ]"), " ")
            .split(Regex("\\s+")).filter { it.length > 1 }.toSet()
        val wanted = tokens(artist)
        val found = tokens(pageTitle)
        if (wanted.isEmpty() || found.isEmpty()) return false
        val overlap = wanted.intersect(found).size.toFloat() / wanted.size
        return overlap >= 0.75f
    }

    private fun pixelatePortrait(source: Bitmap, seed: Int): Bitmap {
        val square = Bitmap.createBitmap(source, 0, 0, source.width, source.height)
        val tiny = Bitmap.createScaledBitmap(square, GRID_SIZE, GRID_SIZE, false)
        val output = Bitmap.createBitmap(OUTPUT_SIZE, OUTPUT_SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint().apply { isFilterBitmap = false }
        canvas.drawBitmap(tiny, null, Rect(0, 0, OUTPUT_SIZE, OUTPUT_SIZE), paint)

        // Track-specific pixel equalizer strip: same singer, different song cover.
        val random = Random(seed)
        val accent = intArrayOf(0xFF43E8F5.toInt(), 0xFFB49AFF.toInt(), 0xFFFFA66D.toInt(), 0xFF75E6A2.toInt())
        val stripPaint = Paint().apply { color = 0xD9080B13.toInt() }
        canvas.drawRect(0f, 218f, OUTPUT_SIZE.toFloat(), OUTPUT_SIZE.toFloat(), stripPaint)
        val barPaint = Paint()
        repeat(18) { i ->
            val height = (8 + random.nextInt(28)).toFloat()
            barPaint.color = accent[random.nextInt(accent.size)]
            val left = 10f + i * 13f
            canvas.drawRect(left, 250f - height, left + 8f, 250f, barPaint)
        }
        return output
    }

    private fun makeLandscape(seed: Int): Bitmap {
        val random = Random(seed)
        val pixels = IntArray(GRID_SIZE * GRID_SIZE)
        val palettes = arrayOf(
            intArrayOf(0xFF182A4A.toInt(), 0xFF465D91.toInt(), 0xFF8E82B8.toInt(), 0xFFFFC078.toInt(), 0xFF254D55.toInt()),
            intArrayOf(0xFF102D3A.toInt(), 0xFF287C83.toInt(), 0xFF74B7A2.toInt(), 0xFFFFD18A.toInt(), 0xFF24513D.toInt()),
            intArrayOf(0xFF20264D.toInt(), 0xFF515B91.toInt(), 0xFFB078A7.toInt(), 0xFFFFA77B.toInt(), 0xFF35456C.toInt()),
            intArrayOf(0xFF18334B.toInt(), 0xFF477C9B.toInt(), 0xFFA4C6C9.toInt(), 0xFFFFE0A0.toInt(), 0xFF32624D.toInt())
        )
        val p = palettes[abs(seed % palettes.size)]
        val horizon = 30 + random.nextInt(9)
        for (y in 0 until GRID_SIZE) for (x in 0 until GRID_SIZE) {
            pixels[y * GRID_SIZE + x] = when {
                y < horizon - 8 -> p[0]
                y < horizon -> p[1]
                y < horizon + 8 -> p[2]
                else -> p[4]
            }
        }
        // Sun / moon and scattered stars.
        val sunX = 12 + random.nextInt(40)
        val sunY = 8 + random.nextInt(15)
        for (y in sunY until sunY + 9) for (x in sunX until sunX + 9) {
            if (x in 0 until GRID_SIZE && y in 0 until GRID_SIZE) pixels[y * GRID_SIZE + x] = p[3]
        }
        repeat(35) {
            val x = random.nextInt(GRID_SIZE)
            val y = random.nextInt(maxOf(1, horizon - 2))
            pixels[y * GRID_SIZE + x] = if (random.nextBoolean()) 0xFFEAF4FF.toInt() else p[3]
        }
        // Layered angular mountains and distant city silhouettes.
        val ridgeA = IntArray(GRID_SIZE) { x -> 24 + ((x * 7 + seed) % 13).let { abs(it) } }
        val ridgeB = IntArray(GRID_SIZE) { x -> 32 + abs((x * 11 + seed / 3) % 12) }
        for (x in 0 until GRID_SIZE) for (y in ridgeA[x] until GRID_SIZE) {
            if (y < GRID_SIZE) pixels[y * GRID_SIZE + x] = if (y < ridgeB[x]) p[1] else p[4]
        }
        repeat(10) {
            val x = random.nextInt(GRID_SIZE)
            val width = 2 + random.nextInt(5)
            val height = 3 + random.nextInt(12)
            for (bx in x until minOf(GRID_SIZE, x + width)) {
                for (by in maxOf(0, horizon - height) until horizon + 4) {
                    if (by in 0 until GRID_SIZE) pixels[by * GRID_SIZE + bx] = p[0]
                }
            }
        }
        val tiny = Bitmap.createBitmap(pixels, GRID_SIZE, GRID_SIZE, Bitmap.Config.ARGB_8888)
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
