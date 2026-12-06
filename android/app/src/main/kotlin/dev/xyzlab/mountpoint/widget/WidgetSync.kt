package dev.xyzlab.mountpoint.widget

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.media.LyricLine
import dev.xyzlab.mountpoint.media.Lyrics
import dev.xyzlab.mountpoint.media.MediaUri
import dev.xyzlab.mountpoint.media.label
import dev.xyzlab.mountpoint.playon.OutputKind
import dev.xyzlab.mountpoint.ui.theme.Accent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class WidgetSync(private val app: MountpointApp, private val scope: CoroutineScope) {
    private var pending: Job? = null
    private var ticker: Job? = null
    private var artKey: String? = null
    private var lyricsFor: String? = null
    private var lines: List<LyricLine> = emptyList()
    private var lyricIndex: Int? = -2
    private var last: WidgetState? = null

    fun onPlayer(player: Player) {
        pending?.cancel()
        pending = scope.launch {
            delay(250)
            push(player)
        }
        ticker?.cancel()
        if (player.isPlaying) {
            ticker = scope.launch {
                while (isActive) {
                    delay(1000)
                    val index = Lyrics.current(lines, player.currentPosition).takeIf { it >= 0 }
                    if (index != lyricIndex && lines.isNotEmpty()) push(player, lyricsOnly = true)
                }
            }
        }
    }

    private suspend fun installed(): List<MountpointWidget> {
        val manager = GlanceAppWidgetManager(app)
        return Widgets.all.filter { runCatching { manager.getGlanceIds(it.javaClass).isNotEmpty() }.getOrDefault(false) }
    }

    private suspend fun push(player: Player, lyricsOnly: Boolean = false) {
        val widgets = installed()
        val item = player.currentMediaItem
        val accentName = runCatching { app.settings.settings.first().appearance.accent.name }.getOrDefault(Accent.Default.name)
        val accent = Accent.entries.firstOrNull { it.name == accentName } ?: Accent.Default
        val accentArgb = accent.dark.toArgb()
        loadLyrics(item)
        val index = Lyrics.current(lines, player.currentPosition).takeIf { it >= 0 }
        lyricIndex = index
        val md = player.mediaMetadata
        val playOn = app.playOn
        val activeId = playOn.active.value
        val outputs = playOn.outputs.value.take(4).map { o ->
            WidgetOutput(o.id, o.name, o.detail, when { o.kind == OutputKind.Phone -> "phone"; o.tv -> "tv"; else -> "speaker" }, o.id == activeId)
        }
        val active = outputs.firstOrNull { it.active }
        val next = (1..3).mapNotNull { d ->
            val i = player.currentMediaItemIndex + d
            if (i < player.mediaItemCount) WidgetUpNext(player.getMediaItemAt(i).mediaMetadata.label()) else null
        }
        val format = item?.localConfiguration?.uri?.let { uri -> (MediaUri.parse(uri)?.path ?: uri.path ?: "").substringAfterLast('.', "").uppercase().take(5) } ?: ""
        val state = WidgetState(
            hasMedia = item != null,
            title = md.label(),
            artist = md.artist?.toString() ?: "",
            album = md.albumTitle?.toString() ?: "",
            format = format,
            playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it > 0 } ?: 0,
            updatedAt = System.currentTimeMillis(),
            output = if (active == null || active.kind == "phone") "Phone" else active.name,
            outputKind = active?.kind ?: "phone",
            outputs = outputs.ifEmpty { listOf(WidgetOutput("phone", "This phone", "", "phone", true)) },
            upNext = next,
            lyricBefore = index?.let { lines.getOrNull(it - 1)?.text } ?: "",
            lyric = index?.let { lines.getOrNull(it)?.text } ?: lines.firstOrNull()?.text ?: "",
            lyricAfter = index?.let { lines.getOrNull(it + 1)?.text } ?: lines.getOrNull(1)?.text ?: "",
            accent = accent.name,
            artVersion = last?.artVersion ?: 0,
        )
        withContext(Dispatchers.IO) {
            val key = "${item?.mediaId}|${md.artworkUri}|${md.artworkData?.size}|${accent.name}"
            var version = state.artVersion
            if (!lyricsOnly && key != artKey) {
                renderArt(item, md.artworkData, md.artworkUri?.toString(), accentArgb)
                artKey = key
                version = System.currentTimeMillis()
            }
            if (!lyricsOnly || last?.playing != state.playing) renderDynamic(state, accentArgb)
            val final = state.copy(artVersion = version)
            WidgetStore.write(app, final)
            last = final
        }
        if (widgets.isEmpty()) return
        Widgets.refresh(app, if (lyricsOnly) widgets.filterIsInstance<LyricsWidget>() else widgets)
    }

    private suspend fun loadLyrics(item: MediaItem?) {
        val id = item?.mediaId
        if (id == lyricsFor) return
        lyricsFor = id
        lines = emptyList()
        val uri = item?.localConfiguration?.uri ?: return
        val text = withContext(Dispatchers.IO) {
            runCatching {
                if (uri.scheme == "file") {
                    val song = File(uri.path ?: return@runCatching null)
                    val lrc = File(song.parentFile, Lyrics.sidecarName(song.name))
                    if (lrc.exists() && lrc.length() < 512 * 1024) lrc.readText() else null
                } else {
                    val location = MediaUri.parse(uri) ?: return@runCatching null
                    val server = app.db.servers().all().first().firstOrNull { it.id == location.serverId } ?: return@runCatching null
                    val parent = location.parent()?.path ?: ""
                    val lrc = location.copy(path = if (parent.isEmpty()) Lyrics.sidecarName(location.name) else "$parent/${Lyrics.sidecarName(location.name)}")
                    val info = app.pool.stat(server, lrc) ?: return@runCatching null
                    if (info.size > 512 * 1024) null else app.pool.read(server, lrc).use { String(it.readBytes()) }
                }
            }.getOrNull()
        }
        if (lyricsFor == id && text != null) lines = Lyrics.parse(text)
    }

    private suspend fun renderArt(item: MediaItem?, data: ByteArray?, uri: String?, accent: Int) {
        val source: Bitmap = when {
            item == null -> null
            data != null -> BitmapFactory.decodeByteArray(data, 0, data.size)
            uri != null -> runCatching {
                val result = SingletonImageLoader.get(app).execute(ImageRequest.Builder(app).data(uri.toUri()).size(WidgetArt.SIZE).allowHardware(false).build())
                (result as? SuccessResult)?.image?.toBitmap()
            }.getOrNull()
            else -> null
        } ?: WidgetArt.placeholder(accent)
        val art = WidgetArt.square(source)
        WidgetStore.saveArt(app, "art", art)
        WidgetStore.saveArt(app, "cookie", WidgetArt.cookie(art))
        WidgetStore.saveArt(app, "circle", WidgetArt.circle(art))
        WidgetStore.saveArt(app, "turntable_on", WidgetArt.turntable(art, true))
        WidgetStore.saveArt(app, "turntable_off", WidgetArt.turntable(art, false))
        WidgetStore.saveArt(app, "sleeve_on", WidgetArt.sleeve(art, true))
        WidgetStore.saveArt(app, "sleeve_off", WidgetArt.sleeve(art, false))
        if (!File(WidgetStore.dir(app), "lyrics_bg.png").exists()) WidgetStore.saveArt(app, "lyrics_bg", WidgetArt.lyricsBackground())
    }

    private fun renderDynamic(state: WidgetState, accent: Int) {
        WidgetStore.saveArt(app, "cassette", WidgetArt.cassette(state.title, state.artist, state.format, accent, state.playing))
        WidgetStore.saveArt(app, "wave", WidgetArt.wave(state.fraction, accent, 0x40FFFFFF))
    }

    fun clear() {
        app.appScope.launch(Dispatchers.IO) {
            WidgetStore.write(app, WidgetState())
            artKey = null
            last = null
            Widgets.refresh(app)
        }
    }

    companion object {
        fun accentArgb(name: String): Int = (Accent.entries.firstOrNull { it.name == name } ?: Accent.Default).dark.toArgb()
    }
}
