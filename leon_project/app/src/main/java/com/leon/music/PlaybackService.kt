package com.leon.music

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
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

    override fun onCreate() {
        super.onCreate()
        val player = ExoPlayer.Builder(this).build()
        exoPlayer = player
        // Shuffle is enabled on first launch, so playback is already random without opening LEON.
        player.shuffleModeEnabled = getSharedPreferences("leon_player", MODE_PRIVATE)
            .getBoolean("shuffle_enabled", true)

        // Lock-screen artwork must belong to the current track only. Clear the old
        // artwork immediately on every transition, then validate the new URI off-main.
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
        val cleanMetadata = MediaMetadata.Builder()
            .setTitle(item.mediaMetadata.title)
            .setArtist(item.mediaMetadata.artist)
            .setAlbumTitle(item.mediaMetadata.albumTitle)
            .setArtworkUri(null)
            .build()

        // Publish a metadata update with no artwork first. This prevents Android's
        // lock screen from continuing to display the previous song's cover.
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            item.buildUpon().setMediaMetadata(cleanMetadata).build()
        )

        if (candidateUri == null) return

        artworkScope.launch {
            val isValid = withContext(Dispatchers.IO) {
                isReadableArtwork(candidateUri)
            }
            val activePlayer = exoPlayer ?: return@launch
            val current = activePlayer.currentMediaItem ?: return@launch
            // A slow artwork check for the previous song must never overwrite the
            // metadata of the song that is now playing.
            if (current.mediaId != mediaId || !isValid) return@launch

            val verifiedMetadata = MediaMetadata.Builder()
                .setTitle(current.mediaMetadata.title)
                .setArtist(current.mediaMetadata.artist)
                .setAlbumTitle(current.mediaMetadata.albumTitle)
                .setArtworkUri(candidateUri)
                .build()
            activePlayer.replaceMediaItem(
                activePlayer.currentMediaItemIndex,
                current.buildUpon().setMediaMetadata(verifiedMetadata).build()
            )
        }
    }

    private fun isReadableArtwork(uri: Uri): Boolean {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, options)
            } ?: return false
            options.outWidth > 0 && options.outHeight > 0
        } catch (_: Exception) {
            false
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    // Keep the foreground media session alive when the user swipes LEON from Recents.
    // Android's media notification remains the playback surface while audio is active.
    override fun onTaskRemoved(rootIntent: android.content.Intent?) {
        if (mediaSession?.player?.isPlaying != true) {
            stopSelf()
        }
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
