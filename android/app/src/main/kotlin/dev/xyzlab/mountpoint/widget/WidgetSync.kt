package dev.xyzlab.mountpoint.widget

import dev.xyzlab.mountpoint.media.album
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import dev.xyzlab.mountpoint.media.label
import dev.xyzlab.mountpoint.playon.OutputKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WidgetSync(private val app: MountpointApp, private val scope: CoroutineScope) {
    private var pending: Job? = null
    private var artKey: String? = null
    private var last: WidgetState? = null

    fun onPlayer(player: Player) {
        pending?.cancel()
        pending = scope.launch {
            delay(250)
            push(player)
        }
    }

    private suspend fun installed(): List<MountpointWidget> {
        val manager = GlanceAppWidgetManager(app)
        return Widgets.all.filter { runCatching { manager.getGlanceIds(it.javaClass).isNotEmpty() }.getOrDefault(false) }
    }

    private suspend fun push(player: Player) {
        val widgets = installed()
        val item = player.currentMediaItem
        if (item == null && withContext(Dispatchers.IO) { dev.xyzlab.mountpoint.media.QueueStore.load(app) } != null) {
            withContext(Dispatchers.IO) { paused() }
            return
        }
        val md = player.mediaMetadata
        val playOn = app.playOn
        val activeId = playOn.active.value
        val active = playOn.outputs.value.firstOrNull { it.id == activeId }
        val next = ((player.currentMediaItemIndex + 1) until player.mediaItemCount).take(UP_NEXT).map { i ->
            val m = player.getMediaItemAt(i)
            WidgetUpNext(m.mediaMetadata.label(), id = m.mediaId)
        }
        val state = WidgetState(
            hasMedia = item != null,
            title = md.label(),
            artist = md.artist?.toString() ?: "",
            album = md.album() ?: "",
            playing = player.isPlaying || (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING),
            positionMs = player.currentPosition.coerceAtLeast(0),
            durationMs = player.duration.takeIf { it > 0 } ?: 0,
            updatedAt = System.currentTimeMillis(),
            output = if (active == null || active.kind == OutputKind.Phone) "Phone" else active.name,
            outputKind = when {
                active == null || active.kind == OutputKind.Phone -> "phone"
                active.tv -> "tv"
                else -> "speaker"
            },
            upNext = if (dev.xyzlab.mountpoint.media.Books.isBook(item)) emptyList() else next,
            book = dev.xyzlab.mountpoint.media.Books.isBook(item),
            artVersion = last?.artVersion ?: 0,
            song = item?.localConfiguration?.uri?.takeIf { dev.xyzlab.mountpoint.media.MediaUri.parse(it) != null }?.toString() ?: "",
            favorite = item?.localConfiguration?.uri?.let { dev.xyzlab.mountpoint.media.MediaUri.parse(it) }?.let { l -> withContext(Dispatchers.IO) { app.db.favoriteSongs().count(l.serverId, l.share, l.path) > 0 } } ?: false,
        )
        val previous = last
        if (previous != null && same(previous, state)) return
        withContext(Dispatchers.IO) {
            val key = "${item?.mediaId}|${md.artworkUri}|${md.artworkData != null}"
            var version = state.artVersion
            val sameItem = artKey?.substringBefore('|') == item?.mediaId.toString()
            if (key != artKey) {
                val art = loadArt(item, md.artworkData, md.artworkUri?.toString())?.let { WidgetArt.square(it) }
                if (art != null || !sameItem) {
                    WidgetStore.saveArt(app, art)
                    version = System.currentTimeMillis()
                }
                artKey = key
            }
            val final = state.copy(artVersion = version)
            WidgetStore.write(app, final)
            last = final
        }
        if (widgets.isEmpty()) return
        Widgets.refresh(app, widgets)
    }

    private suspend fun loadArt(item: MediaItem?, data: ByteArray?, uri: String?): Bitmap? = when {
        item == null -> null
        data != null -> BitmapFactory.decodeByteArray(data, 0, data.size)
        uri != null -> runCatching {
            val result = SingletonImageLoader.get(app).execute(ImageRequest.Builder(app).data(uri.toUri()).size(WidgetArt.SIZE).allowHardware(false).build())
            (result as? SuccessResult)?.image?.toBitmap()
        }.getOrNull()
        else -> null
    }

    private fun same(a: WidgetState, b: WidgetState): Boolean {
        if (a.copy(positionMs = 0, updatedAt = 0, artVersion = 0) != b.copy(positionMs = 0, updatedAt = 0, artVersion = 0)) return false
        if (!b.playing) return a.positionMs == b.positionMs
        val expected = a.positionMs + (b.updatedAt - a.updatedAt)
        return kotlin.math.abs(expected - b.positionMs) < 4000
    }

    companion object {
        const val UP_NEXT = 50
    }

    fun paused() {
        val state = last ?: WidgetStore.read(app)
        if (!state.hasMedia) return
        val final = state.copy(playing = false, updatedAt = System.currentTimeMillis())
        WidgetStore.write(app, final)
        last = final
        app.appScope.launch(Dispatchers.IO) { Widgets.refresh(app) }
    }

    fun clear() {
        app.appScope.launch(Dispatchers.IO) {
            WidgetStore.write(app, WidgetState())
            WidgetStore.saveArt(app, null)
            artKey = null
            last = null
            Widgets.refresh(app)
        }
    }
}
