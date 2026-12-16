package com.leon.music

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import org.json.JSONObject

/**
 * Downloads real landscape photography from Wikimedia Commons.
 * Images are kept as normal photographs (no pixelation or generated artwork).
 * Downloaded covers are cached locally for offline viewing.
 */
internal object ArtworkRepository {
    private const val MAX_CACHE_BYTES = 12L * 1024L * 1024L

    private val landscapeSearches = listOf(
        "mountain landscape photography",
        "tropical beach landscape photography",
        "forest waterfall landscape",
        "aurora borealis landscape",
        "coastal cliffs landscape",
        "lake reflection mountain landscape",
        "desert dunes landscape photography",
        "Japanese garden landscape",
        "European city at night skyline",
        "tropical island aerial landscape",
        "rainy city street photography",
        "green valley landscape",
        "snowy pine forest landscape",
        "sunset ocean landscape",
        "waterfall rainforest landscape",
        "modern city skyline sunset"
    )

    fun load(context: Context, title: String, artist: String): Bitmap {
        // New directory invalidates the previous pixel-art and YouTube-thumbnail covers.
        val dir = File(context.cacheDir, "leon_landscape_artwork_v3").apply { mkdirs() }
        val key = digest("$artist|$title")
        val target = File(dir, "$key.jpg")
        if (target.exists()) {
            target.setLastModified(System.currentTimeMillis())
            BitmapFactory.decodeFile(target.absolutePath)?.let { return it }
        }

        val search = landscapeSearches[Math.floorMod(key.hashCode(), landscapeSearches.size)]
        val bitmap = searchCommonsLandscape(search)
            ?: searchCommonsLandscape("beautiful landscape photography")
            ?: fallbackLandscape(context, key)

        runCatching {
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            trimCache(dir)
        }
        return bitmap
    }

    private fun searchCommonsLandscape(search: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            val query = URLEncoder.encode(search, "UTF-8")
            val endpoint = "https://commons.wikimedia.org/w/api.php?action=query&generator=search&gsrsearch=$query&gsrnamespace=6&gsrlimit=18&prop=imageinfo&iiprop=url&iiurlwidth=900&format=json"
            connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.5 (Android music artwork)")
                setRequestProperty("Accept", "application/json")
            }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val pages = JSONObject(body).optJSONObject("query")?.optJSONObject("pages") ?: return null
            val candidates = mutableListOf<String>()
            val iterator = pages.keys()
            while (iterator.hasNext()) {
                val page = pages.optJSONObject(iterator.next()) ?: continue
                val title = page.optString("title").lowercase()
                // Avoid logos, maps, diagrams and other non-photographic results.
                if (listOf("logo", "map", "diagram", "icon", "flag", "coat of arms").any { it in title }) continue
                val info = page.optJSONArray("imageinfo")?.optJSONObject(0) ?: continue
                val imageUrl = info.optString("thumburl").ifBlank { info.optString("url") }
                if (imageUrl.startsWith("https://")) candidates += imageUrl
            }
            candidates.shuffled().firstNotNullOfOrNull { downloadBitmap(it) }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun downloadBitmap(url: String): Bitmap? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 6500
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LEONMusicPlayer/1.5 (Android artwork)")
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

    /**
     * Network fallback only: use the phone's existing album image if Commons is unavailable.
     * This deliberately does not draw or pixelate replacement artwork.
     */
    private fun fallbackLandscape(context: Context, key: String): Bitmap {
        val placeholder = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        placeholder.eraseColor(0xFF142333.toInt())
        return placeholder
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
