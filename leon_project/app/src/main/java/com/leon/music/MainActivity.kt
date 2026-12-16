package com.leon.music

import android.Manifest
import android.content.ContentUris
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

private data class Track(val id: Long, val title: String, val artist: String, val duration: Long, val uri: android.net.Uri)

class MainActivity : ComponentActivity() {
    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val tracks = mutableStateListOf<Track>()
    private var status by mutableStateOf("Preparing your music library…")

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) scanMusic() else status = "Allow audio access to browse music stored on your phone."
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) scanMusic()
        else permissionLauncher.launch(permission)

        setContent {
            val scheme = darkColorScheme(primary = Color(0xFF35DDF2), secondary = Color(0xFFB28CFF), background = Color(0xFF080B14), surface = Color(0xFF111827))
            MaterialTheme(colorScheme = scheme) {
                LeonPlayerScreen(tracks, status, controller, ::playTrack, ::scanMusic)
            }
        }
        connectPlayer()
    }

    private fun connectPlayer() {
        val token = SessionToken(this, android.content.ComponentName(this, PlaybackService::class.java))
        controllerFuture = MediaController.Builder(this, token).buildAsync()
        controllerFuture?.addListener({
            try { controller = controllerFuture?.get() }
            catch (_: Exception) { status = "Playback service unavailable. Please reopen LEON." }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun scanMusic() {
        tracks.clear()
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.DURATION)
        contentResolver.query(collection, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
            val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            while (c.moveToNext()) {
                val trackId = c.getLong(id)
                tracks.add(Track(trackId, c.getString(title) ?: "Unknown title", c.getString(artist)?.takeUnless { it == "<unknown>" } ?: "Unknown artist", c.getLong(duration), ContentUris.withAppendedId(collection, trackId)))
            }
        }
        status = if (tracks.isEmpty()) "No local music found. Add audio files, then tap refresh." else "${tracks.size} tracks found on this device."
    }

    private fun playTrack(index: Int) {
        val p = controller
        if (p == null) { status = "Player is connecting. Tap the track again in a moment."; return }
        p.setMediaItems(tracks.map { MediaItem.fromUri(it.uri) }, index, 0L)
        p.prepare()
        p.play()
    }

    override fun onDestroy() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun LeonPlayerScreen(tracks: List<Track>, status: String, player: MediaController?, onPlay: (Int) -> Unit, onRefresh: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var playing by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf("Nothing playing") }
    var currentArtist by remember { mutableStateOf("Choose a track from your library") }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val t = tracks.getOrNull(player?.currentMediaItemIndex ?: -1)
                currentTitle = t?.title ?: "Nothing playing"
                currentArtist = t?.artist ?: ""
            }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val visibleTracks = tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
    Surface(Modifier.fillMaxSize(), color = Color(0xFF080B14)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LEON", color = Color(0xFF35DDF2), fontSize = 28.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                    Text("MUSIC SYSTEM  /  LOCAL PLAYER", color = Color(0xFF8795AA), fontSize = 10.sp, letterSpacing = 1.4.sp)
                }
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh library", tint = Color(0xFF35DDF2)) }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), placeholder = { Text("Search tracks or artists") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp))
            Text(status, color = Color(0xFF8D9BAF), fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                items(visibleTracks, key = { it.id }) { track ->
                    val index = tracks.indexOf(track)
                    Row(Modifier.fillMaxWidth().background(Color(0xFF111827), RoundedCornerShape(12.dp)).clickable { if (index >= 0) onPlay(index) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(42.dp).background(Color(0xFF153542), RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            Icon(Icons.Default.MusicNote, null, tint = Color(0xFF35DDF2))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(track.title, color = Color(0xFFEAF5FF), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(track.artist, color = Color(0xFF8795AA), fontSize = 12.sp, maxLines = 1)
                        }
                        Text(formatTime(track.duration), color = Color(0xFF8795AA), fontSize = 11.sp)
                    }
                }
            }
            Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 18.dp).background(Color(0xFF111827), RoundedCornerShape(18.dp)).padding(14.dp)) {
                Text("NOW PLAYING", color = Color(0xFF35DDF2), fontSize = 9.sp, letterSpacing = 2.sp)
                Text(currentTitle, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
                Text(currentArtist, color = Color(0xFF8795AA), fontSize = 12.sp)
                Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { player?.seekToPreviousMediaItem() }) { Icon(Icons.Default.SkipPrevious, "Previous", tint = Color.White) }
                    FilledIconButton(onClick = { if (player?.isPlaying == true) player.pause() else player?.play() }, modifier = Modifier.size(52.dp)) {
                        Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause")
                    }
                    IconButton(onClick = { player?.seekToNextMediaItem() }) { Icon(Icons.Default.SkipNext, "Next", tint = Color.White) }
                    IconButton(onClick = { player?.shuffleModeEnabled = !(player?.shuffleModeEnabled ?: false) }) { Icon(Icons.Default.Shuffle, "Shuffle", tint = Color(0xFF35DDF2)) }
                }
            }
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}