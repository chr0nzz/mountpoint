package dev.xyzlab.mountpoint.media

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NowPlaying(
    val item: MediaItem? = null,
    val metadata: MediaMetadata = MediaMetadata.EMPTY,
    val playing: Boolean = false,
    val buffering: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val index: Int = 0,
    val count: Int = 0,
    val shuffle: Boolean = false,
    val repeat: Int = Player.REPEAT_MODE_OFF,
    val error: String? = null,
    val remote: Boolean = false,
    val volume: Int = 0,
    val speed: Float = 1f,
    val book: Boolean = false,
) {
    val active: Boolean get() = item != null
    val fraction: Float get() = if (durationMs <= 0) 0f else (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
}

fun MediaMetadata.label(): String = (title ?: displayTitle)?.toString() ?: ""

fun MediaMetadata.album(): String? = (albumTitle ?: subtitle)?.toString()?.ifEmpty { null }

class Music(private val context: Context, private val scope: CoroutineScope) {
    private var future: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private var ticker: Job? = null
    private val _state = MutableStateFlow(NowPlaying())
    val state: StateFlow<NowPlaying> = _state.asStateFlow()
    private val _queue = MutableStateFlow<List<MediaItem>>(emptyList())
    val queue: StateFlow<List<MediaItem>> = _queue.asStateFlow()

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)
    }

    fun connect(then: (MediaController) -> Unit = {}) {
        controller?.let { then(it); return }
        val f = future ?: MediaController.Builder(context, SessionToken(context, ComponentName(context, PlaybackService::class.java))).buildAsync().also { future = it }
        f.addListener({
            val c = runCatching { f.get() }.getOrNull() ?: return@addListener
            if (controller == null) {
                controller = c
                c.addListener(listener)
                publish(c)
                ticker = scope.launch {
                    while (isActive) {
                        controller?.let { if (it.isPlaying || _state.value.remote) publish(it) }
                        delay(500)
                    }
                }
            }
            then(c)
        }, MoreExecutors.directExecutor())
    }

    private fun publish(p: Player) {
        val items = (0 until p.mediaItemCount).map { p.getMediaItemAt(it) }
        if (items != _queue.value) _queue.value = items
        _state.value = NowPlaying(
            item = p.currentMediaItem,
            metadata = p.mediaMetadata,
            playing = p.isPlaying,
            buffering = p.playbackState == Player.STATE_BUFFERING,
            positionMs = p.currentPosition.coerceAtLeast(0),
            durationMs = p.duration.takeIf { it > 0 } ?: 0,
            index = p.currentMediaItemIndex,
            count = p.mediaItemCount,
            shuffle = p.shuffleModeEnabled,
            repeat = p.repeatMode,
            error = p.playerError?.let { e -> if (e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_REMOTE_ERROR) e.message ?: "Can't play on this speaker" else "Can't play this file" },
            remote = p.deviceInfo.playbackType == androidx.media3.common.DeviceInfo.PLAYBACK_TYPE_REMOTE,
            speed = p.playbackParameters.speed,
            book = Books.isBook(p.currentMediaItem),
            volume = p.deviceInfo.maxVolume.takeIf { it > 0 }?.let { max -> p.deviceVolume * 100 / max } ?: 0,
        )
    }

    fun play(items: List<MediaItem>, start: Int) = connect { c ->
        c.setMediaItems(items, start.coerceIn(0, (items.size - 1).coerceAtLeast(0)), 0)
        c.prepare()
        c.play()
    }

    fun enqueue(items: List<MediaItem>, next: Boolean) = connect { c ->
        if (items.isEmpty()) return@connect
        if (c.mediaItemCount == 0) {
            c.setMediaItems(items, 0, 0)
            c.prepare()
            c.play()
        } else {
            c.addMediaItems(if (next) (c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount) else c.mediaItemCount, items)
        }
        publish(c)
    }

    fun move(from: Int, to: Int) = connect { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount && from != to) c.moveMediaItem(from, to)
        publish(c)
    }

    fun remove(index: Int) = connect { c ->
        if (index in 0 until c.mediaItemCount && index != c.currentMediaItemIndex) c.removeMediaItem(index)
        publish(c)
    }

    fun clearUpNext() = connect { c ->
        val from = c.currentMediaItemIndex + 1
        if (from < c.mediaItemCount) c.removeMediaItems(from, c.mediaItemCount)
        publish(c)
    }

    fun speed(value: Float) = connect { it.setPlaybackSpeed(value); publish(it) }

    fun back() = connect { it.seekTo((it.currentPosition - Books.BACK_MS).coerceAtLeast(0)); publish(it) }

    fun forward() = connect { c ->
        val d = c.duration
        c.seekTo(if (d > 0) (c.currentPosition + Books.FORWARD_MS).coerceAtMost(d - 1000) else c.currentPosition + Books.FORWARD_MS)
        publish(c)
    }

    fun playBook(item: MediaItem, positionMs: Long, speed: Float) = connect { c ->
        c.setMediaItems(listOf(item), 0, positionMs)
        c.setPlaybackSpeed(speed)
        c.repeatMode = Player.REPEAT_MODE_OFF
        c.shuffleModeEnabled = false
        c.prepare()
        c.play()
    }

    fun toggle() = connect { if (it.isPlaying) it.pause() else { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.play() } }
    fun next() = connect { it.seekToNext() }
    fun previous() = connect { it.seekToPrevious() }
    fun seek(ms: Long) = connect { it.seekTo(ms); publish(it) }
    fun jump(index: Int) = connect { it.seekTo(index, 0); it.play() }
    fun shuffle() = connect { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    fun repeat() = connect {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    fun setVolume(percent: Int) = connect { c ->
        val max = c.deviceInfo.maxVolume
        if (max > 0) c.setDeviceVolume((percent.coerceIn(0, 100) * max / 100f).toInt(), 0)
        publish(c)
    }

    fun handoff(items: List<MediaItem>, index: Int, positionMs: Long) = connect { c ->
        c.setMediaItems(items, index, positionMs)
        c.prepare()
        c.play()
    }

    fun stop() = connect { it.stop(); it.clearMediaItems() }

    fun release() {
        ticker?.cancel()
        controller?.removeListener(listener)
        future?.let { MediaController.releaseFuture(it) }
        future = null
        controller = null
    }
}
