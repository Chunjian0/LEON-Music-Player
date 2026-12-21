package com.leon.music

import android.Manifest
import android.content.ContentUris
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.graphics.ImageDecoder
import android.graphics.BitmapFactory
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.widget.ImageView
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.RepeatMode as AnimationRepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

private data class Track(val id: Long, val title: String, val artist: String, val album: String, val albumId: Long, val duration: Long, val uri: android.net.Uri) {
    val artwork: android.net.Uri get() = android.content.ContentUris.withAppendedId(android.net.Uri.parse("content://media/external/audio/albumart"), albumId)
}
private data class LeonPlaylist(val name: String, val ids: MutableList<Long> = mutableListOf())

private val LeonBg = Color(0xFF080B13)
private val LeonPanel = Color(0xFF111927)
private val LeonPanel2 = Color(0xFF172337)
private val LeonCyan = Color(0xFF43E8F5)
private val LeonViolet = Color(0xFFB49AFF)
private val LeonText = Color(0xFFEAF4FF)
private val LeonMuted = Color(0xFF91A2B8)

// Keep decoded album artwork small and reuse it between recompositions/tracks.
private object LockScreenFallbackArtwork {
    val bytes: ByteArray by lazy {
        val bitmap = android.graphics.Bitmap.createBitmap(512, 512, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(8, 11, 19))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        val bars = listOf(
            android.graphics.RectF(145f, 205f, 185f, 315f),
            android.graphics.RectF(205f, 155f, 245f, 355f),
            android.graphics.RectF(265f, 225f, 305f, 295f),
            android.graphics.RectF(325f, 185f, 365f, 335f)
        )
        bars.forEachIndexed { index, rect ->
            paint.color = if (index % 2 == 0) android.graphics.Color.rgb(67, 232, 245) else android.graphics.Color.rgb(180, 154, 255)
            canvas.drawRoundRect(rect, 18f, 18f, paint)
        }
        java.io.ByteArrayOutputStream().use { output ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }
}

private object ArtworkBitmapCache {
    private val cache = object : LruCache<String, android.graphics.Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: android.graphics.Bitmap): Int = value.byteCount
    }
    fun get(key: String): android.graphics.Bitmap? = cache.get(key)
    fun put(key: String, bitmap: android.graphics.Bitmap) { cache.put(key, bitmap) }
}

// V1.3 stability build includes the matching persistent PlaybackService task-removal behavior.
class MainActivity : ComponentActivity() {
    private var controller by mutableStateOf<MediaController?>(null)
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val tracks = mutableStateListOf<Track>()
    private var status by mutableStateOf("Preparing your music library…")
    private val prefs by lazy { getSharedPreferences("leon_player", MODE_PRIVATE) }
    private val scanHandler = Handler(Looper.getMainLooper())
    private var playRequestId = 0L
    private var queueBuildJob: Job? = null
    private var scanJob: Job? = null
    private var cachedQueue: List<MediaItem>? = null
    private var libraryGeneration = 0L
    private var loadedQueueGeneration = -1L
    private var pendingPlayIndex: Int? = null
    // Cache lock-screen cover validation per album; this does not affect in-app artwork loading.
    private val lockScreenArtworkAvailability = java.util.concurrent.ConcurrentHashMap<Long, Boolean>()
    private val scanRunnable = Runnable { scanMusic() }
    private val audioObserver = object : ContentObserver(scanHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            scanHandler.removeCallbacks(scanRunnable)
            scanHandler.postDelayed(scanRunnable, 700L)
        }
    }

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) { scanMusic(); requestNotificationPermission() }
        else status = "Allow audio access to browse music stored on your phone."
    }
    private val notificationLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Automatically refresh the library when Android MediaStore detects newly added audio.
        contentResolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, audioObserver)
        // Keep app content clear of Android's status and navigation bars (including 3-button navigation).
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.rgb(8, 11, 19)
        window.navigationBarColor = android.graphics.Color.rgb(8, 11, 19)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        val audioPermission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE
        if (ContextCompat.checkSelfPermission(this, audioPermission) == PackageManager.PERMISSION_GRANTED) {
            scanMusic()
            requestNotificationPermission()
        } else permissionLauncher.launch(audioPermission)

        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = LeonCyan, secondary = LeonViolet, background = LeonBg, surface = LeonPanel)) {
                LeonPlayerScreen(
                    tracks = tracks, status = status, player = controller,
                    favorites = loadFavorites(), playlists = loadPlaylists(),
                    onPlay = ::playTrack, onRefresh = ::scanMusic,
                    onToggleFavorite = ::toggleFavorite, onCreatePlaylist = ::createPlaylist,
                    onAddToPlaylist = ::addToPlaylist, onRemoveFromPlaylist = ::removeFromPlaylist,
                    onDeletePlaylist = ::deletePlaylist,
                    onShuffleChanged = { enabled -> prefs.edit().putBoolean("shuffle_enabled", enabled).apply() },
                    backgroundUri = prefs.getString("background_uri", null),
                    onBackgroundChanged = { uri -> prefs.edit().putString("background_uri", uri).apply() }
                )
            }
        }
        connectPlayer()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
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
        // MediaStore queries can be slow on large libraries; never run them on the UI thread.
        scanJob?.cancel()
        scanJob = lifecycleScope.launch {
            val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val scannedTracks = withContext(Dispatchers.IO) {
                val result = mutableListOf<Track>()
                val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID, MediaStore.Audio.Media.DURATION)
                contentResolver.query(collection, columns, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null, "${MediaStore.Audio.Media.TITLE} COLLATE NOCASE ASC")?.use { c ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    while (c.moveToNext()) {
                        val trackId = c.getLong(id)
                        result.add(Track(trackId, c.getString(title) ?: "Unknown title", c.getString(artist)?.takeUnless { it == "<unknown>" } ?: "Unknown artist", c.getString(album) ?: "Unknown album", c.getLong(albumId), c.getLong(duration), ContentUris.withAppendedId(collection, trackId)))
                    }
                }
                result
            }
            tracks.clear()
            tracks.addAll(scannedTracks)
            // A refreshed library invalidates the cached playback queue.
            libraryGeneration++
            cachedQueue = null
            queueBuildJob?.cancel()
            queueBuildJob = null
            pendingPlayIndex = null
            status = if (tracks.isEmpty()) "No local music found. Add audio files, then tap refresh." else "${tracks.size} tracks found on this device."
        }
    }

    private fun playTrack(index: Int) {
        val p = controller
        if (p == null) { status = "Player is connecting. Tap the track again in a moment."; return }
        val snapshot = tracks.toList()
        if (index !in snapshot.indices) return

        // If the library queue is already loaded, seek inside it instead of
        // replacing the whole playlist and preparing ExoPlayer again.
        cachedQueue?.let { queue ->
            if (queue.isNotEmpty() && loadedQueueGeneration == libraryGeneration) {
                p.shuffleModeEnabled = prefs.getBoolean("shuffle_enabled", true)
                p.seekTo(index, 0L)
                p.play()
                return
            }
        }

        // Only one queue build may run. Rapid taps update the requested index
        // rather than starting more full-library artwork scans.
        pendingPlayIndex = index
        playRequestId++
        if (queueBuildJob?.isActive == true) return

        val generation = libraryGeneration
        queueBuildJob = lifecycleScope.launch {
            val items = withContext(Dispatchers.IO) {
                val buildContext = currentCoroutineContext()
                buildList {
                    for (t in snapshot) {
                        buildContext.ensureActive()
                        val metadata = MediaMetadata.Builder()
                            .setTitle(t.title)
                            .setArtist(t.artist)
                            .setAlbumTitle(t.album)
                        if (hasReadableLockScreenArtwork(t)) {
                            metadata.setArtworkUri(t.artwork)
                        } else {
                            // Explicit LEON fallback prevents Android from reusing
                            // the previous track's lock-screen artwork.
                            metadata.setArtworkData(LockScreenFallbackArtwork.bytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                        }
                        add(MediaItem.Builder()
                            .setUri(t.uri)
                            .setMediaId(t.id.toString())
                            .setMediaMetadata(metadata.build())
                            .build())
                    }
                }
            }
            if (generation != libraryGeneration || controller !== p) return@launch
            cachedQueue = items
            val targetIndex = pendingPlayIndex?.takeIf { it in items.indices } ?: index
            pendingPlayIndex = null
            p.shuffleModeEnabled = prefs.getBoolean("shuffle_enabled", true)
            p.setMediaItems(items, targetIndex, 0L)
            p.prepare()
            p.play()
            loadedQueueGeneration = generation
            queueBuildJob = null
        }
    }

    // This check is only used to choose the Android MediaSession/lock-screen image.
    // The app UI continues to load artwork directly from Track.artwork as before.
    private fun hasReadableLockScreenArtwork(track: Track): Boolean {
        if (track.albumId <= 0L) return false
        return lockScreenArtworkAvailability.computeIfAbsent(track.albumId) {
            try {
                contentResolver.openInputStream(track.artwork)?.use { input ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeStream(input, null, bounds)
                    bounds.outWidth > 0 && bounds.outHeight > 0
                } ?: false
            } catch (_: Exception) {
                false
            }
        }
    }

    private fun loadFavorites(): Set<Long> = prefs.getStringSet("favorites", emptySet())?.mapNotNull { it.toLongOrNull() }?.toSet() ?: emptySet()
    private fun toggleFavorite(id: Long) {
        val updated = loadFavorites().toMutableSet()
        if (!updated.add(id)) updated.remove(id)
        prefs.edit().putStringSet("favorites", updated.map { it.toString() }.toSet()).apply()
    }
    private fun loadPlaylists(): List<LeonPlaylist> {
        val raw = prefs.getString("playlists", "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val obj = arr.getJSONObject(i)
                val ids = obj.getJSONArray("ids")
                LeonPlaylist(obj.getString("name"), (0 until ids.length()).map { ids.getLong(it) }.toMutableList())
            }
        } catch (_: Exception) { emptyList() }
    }
    private fun savePlaylists(list: List<LeonPlaylist>) {
        val arr = JSONArray()
        list.forEach { p ->
            val ids = JSONArray()
            p.ids.forEach { ids.put(it) }
            arr.put(JSONObject().put("name", p.name).put("ids", ids))
        }
        prefs.edit().putString("playlists", arr.toString()).apply()
    }
    private fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        val list = loadPlaylists().toMutableList()
        if (list.none { it.name.equals(clean, true) }) { list.add(LeonPlaylist(clean)); savePlaylists(list) }
    }
    private fun addToPlaylist(name: String, id: Long) {
        val list = loadPlaylists().toMutableList()
        list.find { it.name == name }?.let { if (id !in it.ids) it.ids.add(id) }
        savePlaylists(list)
    }
    private fun removeFromPlaylist(name: String, id: Long) {
        val list = loadPlaylists().toMutableList()
        list.find { it.name == name }?.ids?.remove(id)
        savePlaylists(list)
    }
    private fun deletePlaylist(name: String) { savePlaylists(loadPlaylists().filterNot { it.name == name }) }

    override fun onDestroy() {
        contentResolver.unregisterContentObserver(audioObserver)
        scanHandler.removeCallbacks(scanRunnable)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onDestroy()
    }
}

@Composable
private fun LeonPlayerScreen(
    tracks: List<Track>, status: String, player: MediaController?, favorites: Set<Long>, playlists: List<LeonPlaylist>,
    onPlay: (Int) -> Unit, onRefresh: () -> Unit, onToggleFavorite: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit, onAddToPlaylist: (String, Long) -> Unit,
    onRemoveFromPlaylist: (String, Long) -> Unit, onDeletePlaylist: (String) -> Unit,
    onShuffleChanged: (Boolean) -> Unit,
    backgroundUri: String?, onBackgroundChanged: (String?) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var tab by remember { mutableStateOf("ALL") }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }
    var createDialog by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var addDialogTrack by remember { mutableStateOf<Track?>(null) }
    var playing by remember { mutableStateOf(false) }
    var currentTitle by remember { mutableStateOf("Nothing playing") }
    var currentArtist by remember { mutableStateOf("Choose a track from your library") }
    var currentArtwork by remember { mutableStateOf<android.net.Uri?>(null) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var repeatMode by remember { mutableIntStateOf(Player.REPEAT_MODE_OFF) }
    var shuffle by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableIntStateOf(0) }
    var favoriteIds by remember { mutableStateOf(favorites) }
    var playlistItems by remember { mutableStateOf(playlists) }
    var settingsOpen by remember { mutableStateOf(false) }
    var nowPlayingOpen by remember { mutableStateOf(false) }
    var playerExpanded by remember { mutableStateOf(true) }
    var activeBackgroundUri by remember { mutableStateOf(backgroundUri) }
    val context = LocalContext.current
    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            activeBackgroundUri = uri.toString()
            onBackgroundChanged(uri.toString())
        }
    }
    val backgroundBitmap by produceState<android.graphics.Bitmap?>(initialValue = null, activeBackgroundUri) {
        value = null
        value = withContext(Dispatchers.IO) {
            try {
                activeBackgroundUri?.let { raw ->
                    val uri = android.net.Uri.parse(raw)
                    val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, bounds) }
                    val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                    val sample = Integer.highestOneBit((largest / 1440).coerceAtLeast(1))
                    val options = android.graphics.BitmapFactory.Options().apply { inSampleSize = sample }
                    context.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it, null, options) }
                }
            } catch (_: Exception) { null }
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val id = mediaItem?.mediaId?.toLongOrNull()
                currentArtwork = tracks.firstOrNull { it.id == id }?.takeIf { it.albumId > 0L }?.artwork
                updateCurrent()
            }
            override fun onPlaybackStateChanged(playbackState: Int) { updateCurrent() }
            override fun onRepeatModeChanged(mode: Int) { repeatMode = mode }
            override fun onShuffleModeEnabledChanged(enabled: Boolean) { shuffle = enabled }
        }
        fun attach() { player?.addListener(listener) }
        attach()
        onDispose { player?.removeListener(listener) }
    }
    LaunchedEffect(player) {
        while (true) {
            if (player != null) {
                if (!dragging) position = player.currentPosition.coerceAtLeast(0L)
                duration = (player.duration.takeIf { it > 0 } ?: player.currentMediaItem?.mediaMetadata?.let { 0L } ?: 0L).coerceAtLeast(0L)
                playing = player.isPlaying
                repeatMode = player.repeatMode
                shuffle = player.shuffleModeEnabled
                val currentId = player.currentMediaItem?.mediaId?.toLongOrNull()
                currentArtwork = tracks.firstOrNull { it.id == currentId }?.takeIf { it.albumId > 0L }?.artwork
                updateCurrent()
            }
            delay(if (player?.isPlaying == true) 1000L else 1500L)
        }
    }

    fun filteredTracks(): List<Track> {
        val base = when (tab) {
            "FAVOURITES" -> tracks.filter { it.id in favoriteIds }
            "PLAYLISTS" -> selectedPlaylist?.let { name -> tracks.filter { t -> playlistItems.find { it.name == name }?.ids?.contains(t.id) == true } } ?: emptyList()
            else -> tracks
        }
        return base.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.contains(query, true) }
    }
    val visibleTracks = filteredTracks()
    val startOrResumePlayback: () -> Unit = {
        if (player?.isPlaying == true) {
            player.pause()
        } else if (player?.currentMediaItem == null) {
            if (tracks.isNotEmpty()) {
                val startIndex = if (player?.shuffleModeEnabled == true || shuffle) kotlin.random.Random.nextInt(tracks.size) else 0
                onPlay(startIndex)
            }
        } else {
            player?.play()
        }
    }

    Surface(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing), color = LeonBg) {
        Box(Modifier.fillMaxSize()) {
        if (backgroundBitmap != null) Image(backgroundBitmap!!.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.30f)
        // Extra breathing room below the player controls, above the system navigation area.
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("LEON", color = LeonCyan, fontSize = 29.sp, fontWeight = FontWeight.Black, letterSpacing = 4.sp)
                    Text("A PERSONAL MUSIC INTERFACE", color = LeonMuted, fontSize = 9.sp, letterSpacing = 1.5.sp)
                }
                IconButton(onClick = onRefresh) { Icon(Icons.Default.Refresh, "Refresh library", tint = LeonCyan) }
                IconButton(onClick = { settingsOpen = true }) { Icon(Icons.Default.Settings, "Settings", tint = LeonCyan) }
            }
            OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 10.dp), placeholder = { Text("Search tracks, artists, albums") }, leadingIcon = { Icon(Icons.Default.Search, null) }, singleLine = true, shape = RoundedCornerShape(14.dp), colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = LeonCyan, unfocusedBorderColor = LeonPanel2))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                listOf("ALL", "FAVOURITES", "PLAYLISTS").forEach { item ->
                    FilterChip(selected = tab == item, onClick = { tab = item; selectedPlaylist = null }, label = { Text(item, fontSize = 10.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Color(0xFF173B49), selectedLabelColor = LeonCyan))
                }
                Spacer(Modifier.weight(1f))
                if (tab == "PLAYLISTS") IconButton(onClick = { playlistName = ""; createDialog = true }) { Icon(Icons.Default.Add, "Create playlist", tint = LeonCyan) }
            }
            if (tab == "PLAYLISTS") {
                if (playlistItems.isNotEmpty()) {
                    LazyRow(
                        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(9.dp),
                        contentPadding = PaddingValues(end = 4.dp)
                    ) {
                        items(playlistItems, key = { it.name }) { pl ->
                            val selected = selectedPlaylist == pl.name
                            Column(
                                Modifier.width(154.dp).clip(RoundedCornerShape(16.dp))
                                    .background(if (selected) Color(0xAA173746) else Color(0x88101829))
                                    .border(1.dp, if (selected) LeonCyan.copy(alpha = .9f) else Color(0x6643E8F5), RoundedCornerShape(16.dp))
                                    .clickable { selectedPlaylist = pl.name }
                                    .padding(horizontal = 13.dp, vertical = 12.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.QueueMusic, null, tint = if (selected) LeonCyan else LeonViolet, modifier = Modifier.size(19.dp))
                                    Spacer(Modifier.weight(1f))
                                    Text(if (selected) "SELECTED" else "PLAYLIST", color = if (selected) LeonCyan else LeonMuted, fontSize = 8.sp, letterSpacing = 1.sp)
                                }
                                Text(pl.name, color = LeonText, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 9.dp))
                                Text("${pl.ids.size} SONGS", color = LeonMuted, fontSize = 9.sp, letterSpacing = .8.sp,
                                    modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                    selectedPlaylist?.let { name ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text("PLAYLIST  /  $name", color = LeonViolet, fontSize = 10.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = {
                                onDeletePlaylist(name)
                                playlistItems = playlistItems.filterNot { it.name == name }
                                selectedPlaylist = playlistItems.firstOrNull()?.name
                            }) { Text("DELETE", color = Color(0xFFFF8298), fontSize = 10.sp) }
                        }
                    }
                } else {
                    Text("NO PLAYLISTS YET  ·  TAP + TO CREATE ONE", color = LeonMuted, fontSize = 10.sp,
                        modifier = Modifier.padding(vertical = 12.dp))
                }
            }
            if (tab == "PLAYLISTS" && selectedPlaylist != null && visibleTracks.isEmpty()) {
                Text("THIS PLAYLIST IS EMPTY  ·  ADD SONGS FROM THE ALL TAB USING ⋮  →  ADD TO PLAYLIST",
                    color = LeonMuted, fontSize = 10.sp, modifier = Modifier.padding(vertical = 8.dp))
            } else if (tab == "PLAYLISTS" && selectedPlaylist == null && playlistItems.isNotEmpty()) {
                Text("SELECT A PLAYLIST ABOVE TO VIEW ITS SONGS", color = LeonMuted, fontSize = 10.sp,
                    modifier = Modifier.padding(vertical = 8.dp))
            }
            Text(status, color = LeonMuted, fontSize = 11.sp, modifier = Modifier.padding(vertical = 5.dp))
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 10.dp)) {
                items(visibleTracks, key = { it.id }) { track ->
                    val index = tracks.indexOfFirst { it.id == track.id }
                    Row(Modifier.fillMaxWidth().background(Color(0x880A111D), RoundedCornerShape(13.dp)).border(1.dp, Color(0x5543E8F5), RoundedCornerShape(13.dp)).padding(horizontal = 10.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                        AlbumArt(track.artwork, Modifier.size(48.dp).clickable { if (index >= 0) onPlay(index) }, track.title, track.artist)
                        Column(Modifier.weight(1f).clickable { if (index >= 0) onPlay(index) }.padding(horizontal = 10.dp)) {
                            Text(track.title, color = LeonText, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp)
                            Text(track.artist, color = LeonMuted, fontSize = 11.sp, maxLines = 1)
                            Text(track.album, color = LeonViolet.copy(alpha = .8f), fontSize = 9.sp, maxLines = 1)
                        }
                        if (tab == "PLAYLISTS" && selectedPlaylist != null) {
                            IconButton(onClick = { onRemoveFromPlaylist(selectedPlaylist!!, track.id); playlistItems = playlistItems.map { if (it.name == selectedPlaylist) it.copy(ids = it.ids.filterNot { id -> id == track.id }.toMutableList()) else it }; refreshKey++ }, modifier = Modifier.size(34.dp)) { Icon(Icons.Default.RemoveCircleOutline, "Remove from playlist", tint = LeonMuted) }
                        } else {
                            IconButton(onClick = { onToggleFavorite(track.id); favoriteIds = if (track.id in favoriteIds) favoriteIds - track.id else favoriteIds + track.id; refreshKey++ }, modifier = Modifier.size(34.dp)) { Icon(if (track.id in favoriteIds) Icons.Default.Favorite else Icons.Default.FavoriteBorder, "Toggle favourite", tint = if (track.id in favoriteIds) Color(0xFFFF6F9B) else LeonMuted) }
                        }
                        var menu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) { Icon(Icons.Default.MoreVert, "More actions", tint = LeonMuted) }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = { addDialogTrack = track; menu = false })
                                DropdownMenuItem(text = { Text("Play now") }, onClick = { if (index >= 0) onPlay(index); menu = false })
                            }
                        }
                    }
                }
            }
            PlayerPanel(player, playing, currentTitle, currentArtist, currentArtwork, position, duration, dragging,
                expanded = playerExpanded, onToggleExpanded = { playerExpanded = !playerExpanded },
                onDragging = { dragging = it }, onSeek = { player?.seekTo(it); position = it },
                repeatMode = repeatMode, shuffle = shuffle,
                onTogglePlay = startOrResumePlayback,
                onPrevious = { player?.seekToPreviousMediaItem() }, onNext = { player?.seekToNextMediaItem() },
                onRepeat = { val next = when (player?.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE; Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL; else -> Player.REPEAT_MODE_OFF }; player?.repeatMode = next },
                onShuffle = {
                    val enabled = !(player?.shuffleModeEnabled ?: false)
                    player?.shuffleModeEnabled = enabled
                    // When shuffle is enabled, loop the shuffled queue so Next
                    // continues with a fresh randomized cycle after its last item.
                    if (enabled && player?.repeatMode == Player.REPEAT_MODE_OFF) {
                        player.repeatMode = Player.REPEAT_MODE_ALL
                    }
                    onShuffleChanged(enabled)
                },
                onOpen = { nowPlayingOpen = true }
            )
        }
        }
    }

    if (settingsOpen) {
        AlertDialog(onDismissRequest = { settingsOpen = false },
            title = { Text("LEON settings") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("APP BACKGROUND", color = LeonCyan, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("Choose a photo from your phone. LEON will keep using it until you change or remove it.", color = LeonMuted, fontSize = 12.sp)
                OutlinedButton(onClick = { backgroundPicker.launch(arrayOf("image/*")); settingsOpen = false }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Image, null); Spacer(Modifier.width(8.dp)); Text("Choose my own picture") }
                OutlinedButton(onClick = { activeBackgroundUri = null; onBackgroundChanged(null); settingsOpen = false }, modifier = Modifier.fillMaxWidth()) { Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(8.dp)); Text("Restore default background") }
            } },
            confirmButton = { TextButton(onClick = { settingsOpen = false }) { Text("DONE", color = LeonCyan) } },
            containerColor = LeonPanel, titleContentColor = LeonText, textContentColor = LeonMuted)
    }
    if (nowPlayingOpen) {
        FullNowPlayingDialog(player, playing, shownTitle = player?.mediaMetadata?.title?.toString() ?: currentTitle,
            shownArtist = player?.mediaMetadata?.artist?.toString() ?: currentArtist,
            artworkUri = currentArtwork,
            position = position, duration = duration, repeatMode = repeatMode, shuffle = shuffle,
            onDismiss = { nowPlayingOpen = false },
            onTogglePlay = startOrResumePlayback,
            onPrevious = { player?.seekToPreviousMediaItem() }, onNext = { player?.seekToNextMediaItem() },
            onSeek = { player?.seekTo(it); position = it },
            onRepeat = { val next = when (player?.repeatMode) { Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ONE; Player.REPEAT_MODE_ONE -> Player.REPEAT_MODE_ALL; else -> Player.REPEAT_MODE_OFF }; player?.repeatMode = next },
            onShuffle = { val enabled = !(player?.shuffleModeEnabled ?: false); player?.shuffleModeEnabled = enabled; onShuffleChanged(enabled) })
    }

    if (createDialog) {
        AlertDialog(onDismissRequest = { createDialog = false }, title = { Text("New playlist") },
            text = { OutlinedTextField(playlistName, { playlistName = it }, label = { Text("Playlist name") }, singleLine = true) },
            confirmButton = { TextButton(onClick = {
                val cleanName = playlistName.trim()
                if (cleanName.isNotBlank() && playlistItems.none { it.name.equals(cleanName, true) }) {
                    onCreatePlaylist(cleanName)
                    playlistItems = playlistItems + LeonPlaylist(cleanName)
                    selectedPlaylist = cleanName
                }
                createDialog = false
                tab = "PLAYLISTS"
            }) { Text("CREATE", color = LeonCyan) } },
            dismissButton = { TextButton(onClick = { createDialog = false }) { Text("CANCEL") } },
            containerColor = LeonPanel, titleContentColor = LeonText, textContentColor = LeonMuted)
    }
    addDialogTrack?.let { track ->
        AlertDialog(onDismissRequest = { addDialogTrack = null }, title = { Text("Add to playlist") },
            text = {
                if (playlistItems.isEmpty()) Text("Create a playlist first.", color = LeonMuted)
                else Column {
                    playlistItems.forEach { pl ->
                        val alreadyAdded = track.id in pl.ids
                        TextButton(onClick = {
                            if (!alreadyAdded) {
                                onAddToPlaylist(pl.name, track.id)
                                playlistItems = playlistItems.map { item ->
                                    if (item.name == pl.name) item.copy(ids = (item.ids + track.id).distinct().toMutableList()) else item
                                }
                            }
                            addDialogTrack = null
                        }) {
                            Icon(if (alreadyAdded) Icons.Default.CheckCircle else Icons.Default.AddCircleOutline, null,
                                tint = if (alreadyAdded) LeonCyan else LeonMuted, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(pl.name + if (alreadyAdded) "  ·  ADDED" else "", color = if (alreadyAdded) LeonCyan else LeonText)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { addDialogTrack = null }) { Text("CLOSE") } },
            containerColor = LeonPanel, titleContentColor = LeonText, textContentColor = LeonMuted)
    }
}

private fun updateCurrent() { /* current metadata is polled from the player in PlayerPanel */ }

@Composable
private fun PlayerPanel(
    player: MediaController?, playing: Boolean, title: String, artist: String, artwork: android.net.Uri?,
    position: Long, duration: Long, dragging: Boolean, onDragging: (Boolean) -> Unit, onSeek: (Long) -> Unit,
    repeatMode: Int, shuffle: Boolean, expanded: Boolean, onToggleExpanded: () -> Unit,
    onTogglePlay: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onRepeat: () -> Unit, onShuffle: () -> Unit, onOpen: () -> Unit
) {
    val metadata = player?.mediaMetadata
    val shownTitle = metadata?.title?.toString()?.takeIf { it.isNotBlank() } ?: title
    val shownArtist = metadata?.artist?.toString()?.takeIf { it.isNotBlank() } ?: artist
    val shownArt = artwork
    val actualDuration = (player?.duration?.takeIf { it > 0 } ?: duration).coerceAtLeast(0L)
    val actualPosition = position.coerceIn(0L, actualDuration.coerceAtLeast(0L))
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp).background(Color(0x990A111D), RoundedCornerShape(20.dp)).border(1.dp, Color(0x7743E8F5), RoundedCornerShape(20.dp)).padding(13.dp)) {
        Row(Modifier.fillMaxWidth().clickable(onClick = onOpen), verticalAlignment = Alignment.CenterVertically) {
            AlbumArt(shownArt, Modifier.size(62.dp), shownTitle, shownArtist)
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text("NOW PLAYING  /  LEON AUDIO", color = LeonCyan, fontSize = 8.sp, letterSpacing = 1.4.sp)
                Text(shownTitle, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Clip, modifier = Modifier.fillMaxWidth().padding(top = 4.dp).basicMarquee(iterations = Int.MAX_VALUE, repeatDelayMillis = 2000, initialDelayMillis = 1500, velocity = 18.dp))
                Text(shownArtist, color = Color(0xFFD2DEEC), fontSize = 11.sp, maxLines = 1)
            }
            Box(Modifier.size(8.dp).background(if (playing) LeonCyan else LeonMuted, RoundedCornerShape(50)))
            IconButton(onClick = onToggleExpanded, modifier = Modifier.size(30.dp)) {
                Icon(if (expanded) Icons.Default.KeyboardArrowDown else Icons.Default.KeyboardArrowUp,
                    if (expanded) "Collapse player" else "Expand player", tint = LeonCyan)
            }
        }
        if (expanded) {
        Slider(
            value = if (actualDuration > 0) actualPosition.toFloat() else 0f,
            onValueChange = { onDragging(true); onSeek(it.toLong()) },
            onValueChangeFinished = { onDragging(false) },
            valueRange = 0f..actualDuration.coerceAtLeast(1L).toFloat(),
            modifier = Modifier.fillMaxWidth().height(30.dp),
            colors = SliderDefaults.colors(thumbColor = LeonCyan, activeTrackColor = LeonCyan, inactiveTrackColor = LeonPanel2)
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(formatTime(actualPosition), color = LeonMuted, fontSize = 9.sp)
            Text(formatTime(actualDuration), color = LeonMuted, fontSize = 9.sp)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "Shuffle", tint = if (shuffle) LeonCyan else LeonMuted) }
            IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = LeonText, modifier = Modifier.size(28.dp)) }
            FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(48.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = LeonCyan, contentColor = LeonBg)) {
                Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", modifier = Modifier.size(28.dp))
            }
            IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = LeonText, modifier = Modifier.size(28.dp)) }
            IconButton(onClick = onRepeat) {
                Box {
                    Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat mode", tint = if (repeatMode != Player.REPEAT_MODE_OFF) LeonCyan else LeonMuted)
                    if (repeatMode == Player.REPEAT_MODE_ALL) Box(Modifier.align(Alignment.TopEnd).size(5.dp).background(LeonViolet, RoundedCornerShape(50)))
                }
            }
        }
        }
    }
}


@Composable
private fun FullNowPlayingDialog(
    player: MediaController?, playing: Boolean, shownTitle: String, shownArtist: String,
    artworkUri: android.net.Uri?, position: Long, duration: Long, repeatMode: Int, shuffle: Boolean,
    onDismiss: () -> Unit, onTogglePlay: () -> Unit, onPrevious: () -> Unit, onNext: () -> Unit,
    onSeek: (Long) -> Unit, onRepeat: () -> Unit, onShuffle: () -> Unit
) {
    val context = LocalContext.current
    val powerManager = context.getSystemService(PowerManager::class.java)
    val lowPowerMode = powerManager?.isPowerSaveMode == true
    val artworkScale = remember { androidx.compose.animation.core.Animatable(1f) }
    LaunchedEffect(playing, lowPowerMode) {
        if (playing && !lowPowerMode) {
            while (true) {
                artworkScale.animateTo(1.015f, animationSpec = tween(1300))
                artworkScale.animateTo(0.985f, animationSpec = tween(1300))
            }
        } else {
            artworkScale.animateTo(1f, animationSpec = tween(180))
        }
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(LeonBg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onDismiss) { Icon(Icons.Default.KeyboardArrowDown, "Close player", tint = LeonText) }
                Text("LEON AUDIO", color = LeonCyan, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, modifier = Modifier.weight(1f))
                AnimatedEqualizer(playing)
            }
            Spacer(Modifier.height(18.dp))
            AlbumArt(artworkUri, Modifier.fillMaxWidth().aspectRatio(1f).graphicsLayer {
                scaleX = artworkScale.value
                scaleY = artworkScale.value
            }, shownTitle, shownArtist)
            Spacer(Modifier.height(24.dp))
            // Keep the title area fixed at two lines. Each line can scroll horizontally
            // when its text exceeds the available width; pausing playback cancels the
            // animation without resetting either scroll position.
            val titleMeasurer = rememberTextMeasurer()
            val titleStyle = TextStyle(color = LeonText, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            val density = androidx.compose.ui.platform.LocalDensity.current
            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp).height(58.dp),
                contentAlignment = Alignment.Center
            ) {
                val maxWidthPx = with(density) { maxWidth.roundToPx() }
                val firstLineLayout = remember(shownTitle, maxWidthPx) {
                    titleMeasurer.measure(
                        text = shownTitle,
                        style = titleStyle,
                        constraints = Constraints(maxWidth = maxWidthPx),
                        maxLines = 1,
                        softWrap = true,
                        overflow = TextOverflow.Clip
                    )
                }
                val firstLineEnd = firstLineLayout.getLineEnd(0, visibleEnd = true).coerceIn(0, shownTitle.length)
                val firstLine = shownTitle.substring(0, firstLineEnd).trim()
                val secondLine = shownTitle.substring(firstLineEnd).trim()
                val firstLineScroll = rememberScrollState()
                val secondLineScroll = rememberScrollState()

                LaunchedEffect(shownTitle) {
                    firstLineScroll.scrollTo(0)
                    secondLineScroll.scrollTo(0)
                }
                LaunchedEffect(shownTitle, playing, firstLine) {
                    if (playing) {
                        while (true) {
                            delay(2500)
                            val overflow = firstLineScroll.maxValue
                            if (overflow > 0) {
                                firstLineScroll.animateScrollTo(overflow, animationSpec = tween(durationMillis = 9000))
                                delay(1500)
                                firstLineScroll.animateScrollTo(0, animationSpec = tween(durationMillis = 5500))
                            } else {
                                delay(1000)
                            }
                        }
                    }
                }
                LaunchedEffect(shownTitle, playing, secondLine) {
                    if (playing) {
                        while (true) {
                            delay(2500)
                            val overflow = secondLineScroll.maxValue
                            if (overflow > 0) {
                                secondLineScroll.animateScrollTo(overflow, animationSpec = tween(durationMillis = 9000))
                                delay(1500)
                                secondLineScroll.animateScrollTo(0, animationSpec = tween(durationMillis = 5500))
                            } else {
                                delay(1000)
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).horizontalScroll(firstLineScroll),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(firstLine, color = LeonText, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false, style = titleStyle)
                    }
                    if (secondLine.isNotBlank()) {
                        Box(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)).horizontalScroll(secondLineScroll),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(secondLine, color = LeonText, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, softWrap = false, style = titleStyle)
                        }
                    }
                }
            }
            Text(
                shownArtist,
                color = LeonMuted,
                fontSize = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
            )
            Spacer(Modifier.height(18.dp))
            Slider(value = position.coerceIn(0L, duration.coerceAtLeast(1L)).toFloat(),
                onValueChange = { onSeek(it.toLong()) }, valueRange = 0f..duration.coerceAtLeast(1L).toFloat(),
                colors = SliderDefaults.colors(thumbColor = LeonCyan, activeTrackColor = LeonCyan, inactiveTrackColor = LeonPanel2))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(position), color = LeonMuted, fontSize = 11.sp)
                Text(formatTime(duration), color = LeonMuted, fontSize = 11.sp)
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onShuffle) { Icon(Icons.Default.Shuffle, "Shuffle", tint = if (shuffle) LeonCyan else LeonMuted) }
                IconButton(onClick = onPrevious) { Icon(Icons.Default.SkipPrevious, "Previous", tint = LeonText, modifier = Modifier.size(36.dp)) }
                FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(68.dp), colors = IconButtonDefaults.filledIconButtonColors(containerColor = LeonCyan, contentColor = LeonBg)) {
                    Icon(if (playing) Icons.Default.Pause else Icons.Default.PlayArrow, "Play or pause", modifier = Modifier.size(38.dp))
                }
                IconButton(onClick = onNext) { Icon(Icons.Default.SkipNext, "Next", tint = LeonText, modifier = Modifier.size(36.dp)) }
                IconButton(onClick = onRepeat) { Icon(if (repeatMode == Player.REPEAT_MODE_ONE) Icons.Default.RepeatOne else Icons.Default.Repeat, "Repeat", tint = if (repeatMode != Player.REPEAT_MODE_OFF) LeonCyan else LeonMuted) }
            }
        }
    }
}

@Composable
private fun AnimatedEqualizer(animate: Boolean) {
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        for (index in 0..4) {
            val height by animateFloatAsState(
                targetValue = if (animate) 1f else 0.25f,
                animationSpec = if (animate) infiniteRepeatable(
                    animation = tween(durationMillis = 650 + index * 110, delayMillis = index * 90),
                    repeatMode = AnimationRepeatMode.Reverse
                ) else tween(180),
                label = "equalizer-bar-$index"
            )
            Box(
                Modifier.width(3.dp).height((8f + 20f * height).dp)
                    .background(if (index % 2 == 0) LeonCyan else LeonViolet, RoundedCornerShape(3.dp))
            )
        }
    }
}

@Composable
private fun AlbumArt(uri: android.net.Uri?, modifier: Modifier = Modifier, title: String = "", artist: String = "") {
    val context = LocalContext.current
    val artworkKey = uri?.toString().orEmpty()
    val artworkDrawable by produceState<Drawable?>(initialValue = null, artworkKey) {
        // Clear the previous track immediately, then decode off the UI thread.
        value = null
        value = withContext(Dispatchers.IO) {
            if (uri == null) null else runCatching {
                if (Build.VERSION.SDK_INT >= 28) {
                    // Keep animated covers, but cap their decoded dimensions to avoid
                    // allocating huge full-resolution images during rapid track changes.
                    val source = ImageDecoder.createSource(context.contentResolver, uri)
                    ImageDecoder.decodeDrawable(source) { decoder, info, _ ->
                        val width = info.size.width
                        val height = info.size.height
                        val largest = maxOf(width, height)
                        if (largest > 512) {
                            val scale = 512f / largest.toFloat()
                            decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
                        }
                    }
                } else {
                    val cached = ArtworkBitmapCache.get(artworkKey)
                    val bitmap = cached ?: run {
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
                        val largest = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                        val sample = Integer.highestOneBit((largest / 512).coerceAtLeast(1))
                        val options = BitmapFactory.Options().apply { inSampleSize = sample }
                        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    }?.also { ArtworkBitmapCache.put(artworkKey, it) }
                    bitmap?.let { BitmapDrawable(context.resources, it) }
                }
            }.getOrNull()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(artworkDrawable, lifecycleOwner) {
        val animated = artworkDrawable as? AnimatedImageDrawable
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> animated?.start()
                Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> animated?.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            animated?.start()
        } else {
            animated?.stop()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            animated?.stop()
        }
    }

    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF193344)), contentAlignment = Alignment.Center) {
        if (artworkDrawable != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { viewContext ->
                    ImageView(viewContext).apply {
                        scaleType = ImageView.ScaleType.CENTER_CROP
                        setImageDrawable(artworkDrawable)
                        (artworkDrawable as? AnimatedImageDrawable)?.start()
                    }
                },
                update = { imageView ->
                    if (imageView.drawable !== artworkDrawable) {
                        (imageView.drawable as? AnimatedImageDrawable)?.stop()
                        imageView.setImageDrawable(artworkDrawable)
                        (artworkDrawable as? AnimatedImageDrawable)?.start()
                    }
                }
            )
        } else {
            Icon(Icons.Default.GraphicEq, null, tint = LeonCyan, modifier = Modifier.size(26.dp))
        }
    }
}

private fun formatTime(ms: Long): String {
    val seconds = ms.coerceAtLeast(0L) / 1000
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
