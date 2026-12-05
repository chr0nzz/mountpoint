package dev.xyzlab.mountpoint.media

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.ui.compose.ContentFrame
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.PlaybackPosition
import dev.xyzlab.mountpoint.smb.Lane
import dev.xyzlab.mountpoint.playon.Handoff
import dev.xyzlab.mountpoint.playon.OutputKind
import dev.xyzlab.mountpoint.ui.player.PlayOnSheet
import dev.xyzlab.mountpoint.ui.icons.MpIcons
import dev.xyzlab.mountpoint.ui.theme.Appearance
import dev.xyzlab.mountpoint.ui.theme.MountpointTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json

object Resume {
    fun start(saved: Long, duration: Long): Long =
        if (saved < 10_000 || (duration > 0 && saved > duration - 15_000)) 0 else saved
}

data class TrackChoice(val label: String, val group: Tracks.Group?, val index: Int)

@OptIn(UnstableApi::class)
class VideoActivity : ComponentActivity() {
    private lateinit var player: ExoPlayer
    private var session: MediaSession? = null
    private lateinit var location: Location
    private val pip = mutableStateOf(false)
    private val casting = mutableStateOf(false)
    private var bounds: android.graphics.Rect? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        location = Json.decodeFromString(Location.serializer(), intent.getStringExtra(EXTRA) ?: return finish())
        val app = application as MountpointApp
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(this, SmbDataSource.Factory(app))))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        session = MediaSession.Builder(this, player).setId("video").build()
        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) { updatePip() }
        })
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        WindowCompat.setDecorFitsSystemWindows(window, false)
        lifecycleScope.launch { load(app) }
        setContent {
            val settings by app.settings.settings.collectAsState(null)
            MountpointTheme(settings?.appearance ?: Appearance(), forceDark = true) {
                VideoScreen(player, location.name, pip.value, onBack = ::finish, onPip = ::enterPip, onCast = { casting.value = true }, onBounds = { bounds = it; updatePip() })
                if (casting.value) {
                    PlayOnSheet(
                        playOn = app.playOn,
                        subtitle = location.name,
                        volume = null,
                        onVolume = {},
                        onPick = { o -> casting.value = false; if (o.kind != OutputKind.Phone) sendTo(app, o.id) },
                        onDismiss = { casting.value = false },
                    )
                }
            }
        }
    }

    private suspend fun load(app: MountpointApp) {
        val localId = intent.getLongExtra(LOCAL, -1)
        if (localId >= 0) {
            val all = app.db.offline().list()
            val f = all.firstOrNull { it.id == localId }?.takeIf { java.io.File(it.localPath).exists() } ?: return finish()
            val siblings = dev.xyzlab.mountpoint.data.OfflineTree.siblings(all, f).filter { FileKind.of(it.name, false) != FileKind.Video }
            val item = MediaItem.Builder()
                .setUri(android.net.Uri.fromFile(java.io.File(f.localPath)))
                .setMediaMetadata(MediaMetadata.Builder().setTitle(f.name).setMediaType(MediaMetadata.MEDIA_TYPE_MOVIE).build())
                .setSubtitleConfigurations(Queue.localSubtitles(f, siblings))
                .build()
            val saved = app.db.positions().get(Queue.key(location))
            player.setMediaItem(item, Resume.start(saved?.positionMs ?: 0, saved?.durationMs ?: 0))
            player.prepare()
            player.play()
            return
        }
        val server = app.db.servers().all().first().firstOrNull { it.id == location.serverId } ?: return finish()
        val folder = location.parent() ?: location.copy(path = "")
        val siblings = runCatching { app.pool.list(server, folder, Lane.Media) }.getOrDefault(emptyList())
        val file = siblings.firstOrNull { it.path == location.path }
        val item = MediaItem.Builder()
            .setUri(MediaUri.of(location))
            .setMediaMetadata(MediaMetadata.Builder().setTitle(location.name).setMediaType(MediaMetadata.MEDIA_TYPE_MOVIE).build())
            .setSubtitleConfigurations(if (file != null) Queue.subtitles(file, siblings.filter { it.kind != FileKind.Video }, folder) else emptyList())
            .build()
        val saved = app.db.positions().get(Queue.key(location))
        player.setMediaItem(item, Resume.start(saved?.positionMs ?: 0, saved?.durationMs ?: 0))
        player.prepare()
        player.play()
    }

    private fun sendTo(app: MountpointApp, output: String) {
        val item = player.currentMediaItem ?: return
        val position = player.currentPosition.coerceAtLeast(0)
        player.pause()
        savePosition()
        val music = Music(applicationContext, app.appScope)
        if (app.playOn.active.value == output) {
            music.handoff(listOf(item), 0, position)
        } else {
            app.playOn.pending = Handoff(listOf(item), 0, position)
            music.connect { app.playOn.select(output) }
        }
        finish()
    }

    private fun savePosition() {
        if (!::player.isInitialized) return
        val app = application as MountpointApp
        val position = player.currentPosition
        val duration = player.duration.takeIf { it > 0 } ?: 0
        lifecycleScope.launch {
            if (Resume.start(position, duration) == 0L) app.db.positions().delete(Queue.key(location))
            else app.db.positions().save(PlaybackPosition(Queue.key(location), position, duration))
        }
    }

    private fun params(): PictureInPictureParams {
        val size = player.videoSize
        val ratio = if (size.width > 0 && size.height > 0) Rational(size.width, size.height).let {
            val r = it.toFloat()
            if (r > 2.39f) Rational(239, 100) else if (r < 1 / 2.39f) Rational(100, 239) else it
        } else Rational(16, 9)
        return PictureInPictureParams.Builder().setAspectRatio(ratio).setAutoEnterEnabled(true).setSeamlessResizeEnabled(true)
            .apply { bounds?.takeIf { !it.isEmpty }?.let { setSourceRectHint(it) } }
            .build()
    }

    private fun updatePip() = runCatching { setPictureInPictureParams(params()) }

    private fun enterPip() {
        runCatching { enterPictureInPictureMode(params()) }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pip.value = isInPictureInPictureMode
    }

    override fun onPause() {
        super.onPause()
        savePosition()
    }

    override fun onStop() {
        super.onStop()
        if (!isInPictureInPictureMode) player.pause()
    }

    override fun onDestroy() {
        savePosition()
        session?.release()
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA = "location"
        private const val LOCAL = "local"

        fun local(context: Context, file: dev.xyzlab.mountpoint.data.OfflineFile): Intent = intent(context, file.location).putExtra(LOCAL, file.id)

        fun intent(context: Context, location: Location): Intent =
            Intent(context, VideoActivity::class.java).putExtra(EXTRA, Json.encodeToString(Location.serializer(), location))
    }
}

fun clock(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@OptIn(UnstableApi::class)
fun tracksOf(player: Player, type: Int): List<TrackChoice> {
    val out = mutableListOf<TrackChoice>()
    player.currentTracks.groups.filter { it.type == type }.forEach { g ->
        for (i in 0 until g.length) {
            if (!g.isTrackSupported(i)) continue
            val f = g.getTrackFormat(i)
            val label = listOfNotNull(f.label, f.language?.uppercase(), f.channelCount.takeIf { it > 0 && type == C.TRACK_TYPE_AUDIO }?.let { "$it ch" })
                .distinct().joinToString(" · ").ifEmpty { "Track ${out.size + 1}" }
            out += TrackChoice(label, g, i)
        }
    }
    return out
}

@OptIn(UnstableApi::class)
fun choose(player: Player, type: Int, choice: TrackChoice?) {
    val builder = player.trackSelectionParameters.buildUpon()
    if (choice?.group == null) {
        builder.setTrackTypeDisabled(type, true)
    } else {
        builder.setTrackTypeDisabled(type, false).setOverrideForType(TrackSelectionOverride(choice.group.mediaTrackGroup, choice.index))
    }
    player.trackSelectionParameters = builder.build()
}

@OptIn(UnstableApi::class)
@Composable
fun Subtitles(player: Player, modifier: Modifier) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { context ->
            androidx.media3.ui.SubtitleView(context).apply {
                setUserDefaultStyle()
                setUserDefaultTextSize()
                val view = this
                player.addListener(object : Player.Listener {
                    override fun onCues(cueGroup: androidx.media3.common.text.CueGroup) { view.setCues(cueGroup.cues) }
                })
            }
        },
        modifier = modifier,
    )
}

@OptIn(UnstableApi::class)
@Composable
fun VideoScreen(player: Player, title: String, pip: Boolean, onBack: () -> Unit, onPip: () -> Unit, onCast: () -> Unit = {}, onBounds: (android.graphics.Rect) -> Unit = {}) {
    var chrome by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var playing by remember { mutableStateOf(false) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    var menu by remember { mutableStateOf<Int?>(null) }
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val tabletop = currentWindowAdaptiveInfo().windowPosture.isTabletop

    LaunchedEffect(player) {
        while (true) {
            position = player.currentPosition
            duration = player.duration.takeIf { it > 0 } ?: 0
            playing = player.isPlaying
            if (chrome && playing && System.currentTimeMillis() - lastTouch > 4000 && menu == null && !tabletop) chrome = false
            delay(250)
        }
    }

    val controls: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Slider(
                value = dragging ?: if (duration > 0) position.toFloat() / duration else 0f,
                onValueChange = { dragging = it; lastTouch = System.currentTimeMillis() },
                onValueChangeFinished = { dragging?.let { player.seekTo((it * duration).toLong()) }; dragging = null },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(clock(dragging?.let { (it * duration).toLong() } ?: position), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
                Text(clock(duration), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelMedium)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = { player.seekBack(); lastTouch = System.currentTimeMillis() }, modifier = Modifier.size(56.dp)) { Icon(MpIcons.Rewind, "Back 10 seconds", tint = Color.White) }
                Spacer(Modifier.size(24.dp))
                FilledIconButton(
                    onClick = { if (player.isPlaying) player.pause() else player.play(); lastTouch = System.currentTimeMillis() },
                    modifier = Modifier.size(width = 96.dp, height = 64.dp),
                    shape = RoundedCornerShape(22.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.primary),
                ) { Icon(if (playing) MpIcons.Pause else MpIcons.Play, if (playing) "Pause" else "Play", Modifier.size(30.dp)) }
                Spacer(Modifier.size(24.dp))
                IconButton(onClick = { player.seekForward(); lastTouch = System.currentTimeMillis() }, modifier = Modifier.size(56.dp)) { Icon(MpIcons.FastForward, "Forward 10 seconds", tint = Color.White) }
            }
        }
    }

    val topBar: @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(MpIcons.Back, "Back", tint = Color.White) }
            Text(title, Modifier.weight(1f), color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
            Box {
                IconButton(onClick = { menu = C.TRACK_TYPE_TEXT }) { Icon(MpIcons.Subtitles, "Subtitles", tint = Color.White) }
                DropdownMenu(menu == C.TRACK_TYPE_TEXT, { menu = null }) {
                    DropdownMenuItem(text = { Text("Off") }, onClick = { choose(player, C.TRACK_TYPE_TEXT, null); menu = null })
                    tracksOf(player, C.TRACK_TYPE_TEXT).forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { choose(player, C.TRACK_TYPE_TEXT, t); menu = null }) }
                }
            }
            Box {
                IconButton(onClick = { menu = C.TRACK_TYPE_AUDIO }) { Icon(MpIcons.Volume, "Audio track", tint = Color.White) }
                DropdownMenu(menu == C.TRACK_TYPE_AUDIO, { menu = null }) {
                    tracksOf(player, C.TRACK_TYPE_AUDIO).forEach { t -> DropdownMenuItem(text = { Text(t.label) }, onClick = { choose(player, C.TRACK_TYPE_AUDIO, t); menu = null }) }
                }
            }
            IconButton(onClick = onCast) { Icon(MpIcons.Cast, "Play on", tint = Color.White) }
            IconButton(onClick = onPip) { Icon(MpIcons.Pip, "Picture in picture", tint = Color.White) }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (tabletop && !pip) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    ContentFrame(player, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    Subtitles(player, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surface).safeDrawingPadding().padding(horizontal = 24.dp, vertical = 12.dp)) {
                    topBar()
                    Spacer(Modifier.height(12.dp))
                    controls(Modifier.fillMaxWidth())
                }
            }
        } else {
            ContentFrame(
                player,
                Modifier.fillMaxSize().onGloballyPositioned { c ->
                    val b = c.boundsInWindow()
                    onBounds(android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt()))
                }.clickable(remember { MutableInteractionSource() }, null) { chrome = !chrome; lastTouch = System.currentTimeMillis() },
                contentScale = ContentScale.Fit,
            )
            Subtitles(player, Modifier.fillMaxSize().safeDrawingPadding().padding(bottom = if (chrome && !pip) 140.dp else 0.dp))
            AnimatedVisibility(chrome && !pip, enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)).safeDrawingPadding()) {
                    Box(Modifier.align(Alignment.TopCenter)) { topBar() }
                    controls(Modifier.align(Alignment.BottomCenter).padding(horizontal = 24.dp, vertical = 12.dp))
                }
            }
        }
    }
}
