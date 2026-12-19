package com.leon.music

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Color
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null
    private val artworkScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val fallbackArtwork by lazy { createFallbackArtwork() }

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build()
        exoPlayer = player
        player.shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
            .getBoolean("shuffle_enabled", true)

        // Every lock-screen update receives explicit artwork bytes. Tracks without
        // a readable cover receive LEON's neutral tile, never the previous track's image.
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                refreshCurrentArtwork(mediaItem)
            }
        })
        mediaSession = MediaSession.Builder(this, player).build()
    }

    private fun refreshCurrentArtwork(item: MediaItem?) {
        val player = exoPlayer ?: return
        if (item == null) return

        val mediaId = item.mediaId
        val candidateUri = item.mediaMetadata.artworkUri
        val title = item.mediaMetadata.title
        val artist = item.mediaMetadata.artist
        val album = item.mediaMetadata.albumTitle

        // Publish a fresh, non-empty image immediately. This explicitly replaces
        // stale artwork cached by Android/Realme lock-screen media controls.
        val fallbackMetadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkData(fallbackArtwork, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
            .setArtworkUri(null)
            .build()
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            item.buildUpon().setMediaMetadata(fallbackMetadata).build()
        )

        if (candidateUri == null) return
        artworkScope.launch {
            val artworkBytes = withContext(Dispatchers.IO) { loadArtworkBytes(candidateUri) }
            val activePlayer = exoPlayer ?: return@launch
            val current = activePlayer.currentMediaItem ?: return@launch
            if (current.mediaId != mediaId || artworkBytes == null) return@launch

            val verifiedMetadata = MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artist)
                .setAlbumTitle(album)
                .setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                .setArtworkUri(null)
                .build()
            activePlayer.replaceMediaItem(
                activePlayer.currentMediaItemIndex,
                current.buildUpon().setMediaMetadata(verifiedMetadata).build()
            )
        }
    }

    private fun loadArtworkBytes(uri: Uri): ByteArray? {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
            } ?: return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val largest = maxOf(bounds.outWidth, bounds.outHeight)
            val sample = (largest / 512).coerceAtLeast(1)
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            val bitmap = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, options)
            } ?: return null

            ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
                bitmap.recycle()
                output.toByteArray()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun createFallbackArtwork(): ByteArray {
        val bitmap = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(8, 11, 19))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(67, 232, 245) }
        val bars = listOf(
            RectF(145f, 205f, 185f, 315f),
            RectF(205f, 155f, 245f, 355f),
            RectF(265f, 225f, 305f, 295f),
            RectF(325f, 185f, 365f, 335f)
        )
        bars.forEachIndexed { index, rect ->
            paint.color = if (index % 2 == 0) Color.rgb(67, 232, 245) else Color.rgb(180, 154, 255)
            canvas.drawRoundRect(rect, 18f, 18f, paint)
        }
        return ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (mediaSession?.player?.isPlaying != true) stopSelf()
    }

    override fun onDestroy() {
        artworkScope.cancel()
        mediaSession?.let { session ->
            session.player.release()
            session.release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }
}
