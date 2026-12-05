package dev.xyzlab.mountpoint.playon

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

data class Prepared(
    val url: String,
    val mime: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val art: String?,
    val video: Boolean,
)

@OptIn(UnstableApi::class)
class UpnpPlayer(
    looper: Looper,
    val renderer: Renderer,
    private val prepare: (MediaItem) -> Prepared?,
) : SimpleBasePlayer(looper) {
    private val control = UpnpControl(renderer)
    private val handler = Handler(looper)
    private val worker: ExecutorService = Executors.newSingleThreadExecutor()

    private var items: List<MediaItem> = emptyList()
    private var index = 0
    private var playWhenReady = false
    private var playbackState = Player.STATE_IDLE
    private var positionMs = 0L
    private var positionAt = SystemClock.elapsedRealtime()
    private var playing = false
    private var durations = mutableMapOf<Int, Long>()
    private var volume = 30
    private var repeat = Player.REPEAT_MODE_OFF
    private var error: PlaybackException? = null
    private var generation = 0
    private var loading = false
    private var sawPlaying = false
    private var polls = 0
    private var released = false

    private val commands = Player.Commands.Builder().addAll(
        Player.COMMAND_PLAY_PAUSE, Player.COMMAND_PREPARE, Player.COMMAND_STOP, Player.COMMAND_RELEASE,
        Player.COMMAND_SEEK_TO_DEFAULT_POSITION, Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM, Player.COMMAND_SEEK_TO_PREVIOUS,
        Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM, Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_MEDIA_ITEM,
        Player.COMMAND_SET_REPEAT_MODE, Player.COMMAND_GET_CURRENT_MEDIA_ITEM, Player.COMMAND_GET_TIMELINE,
        Player.COMMAND_GET_METADATA, Player.COMMAND_SET_MEDIA_ITEM, Player.COMMAND_CHANGE_MEDIA_ITEMS,
        Player.COMMAND_GET_DEVICE_VOLUME, Player.COMMAND_SET_DEVICE_VOLUME_WITH_FLAGS, Player.COMMAND_ADJUST_DEVICE_VOLUME_WITH_FLAGS,
    ).build()

    private val poller = object : Runnable {
        override fun run() {
            if (released) return
            if (playbackState != Player.STATE_IDLE && !loading) poll()
            handler.postDelayed(this, 1000)
        }
    }

    init {
        handler.postDelayed(poller, 1000)
        worker.execute { runCatching { control.volume() }.getOrNull()?.let { v -> handler.post { volume = v; invalidateState() } } }
    }

    private fun currentPosition(): Long = if (playing) positionMs + (SystemClock.elapsedRealtime() - positionAt) else positionMs

    override fun getState(): State {
        val playlist = items.mapIndexed { i, item ->
            MediaItemData.Builder("$i:${item.mediaId}")
                .setMediaItem(item)
                .setDurationUs(durations[i]?.takeIf { it > 0 }?.let { it * 1000 } ?: C.TIME_UNSET)
                .setIsSeekable(true)
                .build()
        }
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(playlist)
            .setCurrentMediaItemIndex(if (items.isEmpty()) C.INDEX_UNSET else index.coerceIn(0, items.size - 1))
            .setContentPositionMs(PositionSupplier { currentPosition() })
            .setPlayWhenReady(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackState(if (items.isEmpty() && playbackState != Player.STATE_IDLE) Player.STATE_ENDED else playbackState)
            .setIsLoading(loading)
            .setRepeatMode(repeat)
            .setPlayerError(error)
            .setDeviceInfo(DeviceInfo.Builder(DeviceInfo.PLAYBACK_TYPE_REMOTE).setMinVolume(0).setMaxVolume(100).build())
            .setDeviceVolume(volume)
            .build()
    }

    private fun mark(position: Long, isPlaying: Boolean) {
        positionMs = position
        positionAt = SystemClock.elapsedRealtime()
        playing = isPlaying
    }

    private fun load(i: Int, startMs: Long) {
        val item = items.getOrNull(i) ?: return
        val gen = ++generation
        index = i
        loading = true
        sawPlaying = false
        error = null
        playbackState = Player.STATE_BUFFERING
        mark(startMs, false)
        invalidateState()
        val autoplay = playWhenReady
        worker.execute {
            val result = runCatching {
                val p = prepare(item) ?: throw UpnpError("This file can't be shared on the network")
                runCatching { control.stop() }
                control.load(p.url, Didl.item(p.url, p.mime, p.title, p.artist, p.album, p.art, p.video))
                if (autoplay) control.play()
                if (startMs > 1000) {
                    repeat(20) {
                        val s = runCatching { control.state() }.getOrNull()
                        if (s == "PLAYING" || s == "PAUSED_PLAYBACK") return@runCatching control.seek(startMs)
                        Thread.sleep(250)
                    }
                    runCatching { control.seek(startMs) }
                }
            }
            handler.post {
                if (gen != generation || released) return@post
                loading = false
                result.exceptionOrNull()?.let { fail(it) } ?: run {
                    playbackState = Player.STATE_READY
                    mark(startMs, autoplay)
                }
                invalidateState()
            }
        }
    }

    private fun fail(e: Throwable) {
        error = PlaybackException(e.message ?: "Can't reach ${renderer.name}", e, PlaybackException.ERROR_CODE_REMOTE_ERROR)
        playbackState = Player.STATE_IDLE
        playing = false
    }

    private fun poll() {
        val gen = generation
        val withVolume = polls++ % 5 == 0
        worker.execute {
            val r = runCatching { Triple(control.state(), control.position(), if (withVolume) control.volume() else null) }
            handler.post {
                if (gen != generation || released || loading) return@post
                r.onSuccess { (state, pos, vol) ->
                    if (vol != null) volume = vol
                    if (pos.durationMs > 0) durations[index] = pos.durationMs
                    when (state) {
                        "PLAYING" -> { sawPlaying = true; playbackState = Player.STATE_READY; mark(pos.positionMs, true) }
                        "PAUSED_PLAYBACK" -> { playbackState = Player.STATE_READY; mark(pos.positionMs, false) }
                        "TRANSITIONING" -> { playbackState = Player.STATE_BUFFERING; mark(pos.positionMs, false) }
                        else -> {
                            val ended = sawPlaying && playWhenReady
                            mark(if (ended) durations[index] ?: positionMs else pos.positionMs, false)
                            if (ended) advance()
                        }
                    }
                }
                invalidateState()
            }
        }
    }

    private fun advance() {
        sawPlaying = false
        when {
            repeat == Player.REPEAT_MODE_ONE -> load(index, 0)
            index + 1 < items.size -> load(index + 1, 0)
            repeat == Player.REPEAT_MODE_ALL && items.isNotEmpty() -> load(0, 0)
            else -> playbackState = Player.STATE_ENDED
        }
    }

    override fun handleSetMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long): ListenableFuture<*> {
        items = mediaItems.toList()
        durations = mutableMapOf()
        val i = if (startIndex == C.INDEX_UNSET) 0 else startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
        val pos = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs
        index = i
        if (playbackState != Player.STATE_IDLE && items.isNotEmpty()) load(i, pos) else mark(pos, false)
        return Futures.immediateVoidFuture()
    }

    override fun handleAddMediaItems(index: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val at = index.coerceIn(0, items.size)
        items = items.toMutableList().apply { addAll(at, mediaItems) }
        if (at <= this.index && items.size > mediaItems.size) this.index += mediaItems.size
        durations = mutableMapOf()
        return Futures.immediateVoidFuture()
    }

    override fun handleRemoveMediaItems(fromIndex: Int, toIndex: Int): ListenableFuture<*> {
        val removingCurrent = index in fromIndex until toIndex
        items = items.toMutableList().apply { subList(fromIndex, toIndex.coerceAtMost(size)).clear() }
        durations = mutableMapOf()
        when {
            items.isEmpty() -> { index = 0; runCatching { worker.execute { runCatching { control.stop() } } }; playbackState = Player.STATE_ENDED; mark(0, false) }
            removingCurrent -> load(fromIndex.coerceAtMost(items.size - 1), 0)
            index >= toIndex -> index -= (toIndex - fromIndex)
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleMoveMediaItems(fromIndex: Int, toIndex: Int, newIndex: Int): ListenableFuture<*> {
        val current = items.getOrNull(index)
        val list = items.toMutableList()
        val moved = list.subList(fromIndex, toIndex).toList()
        list.subList(fromIndex, toIndex).clear()
        list.addAll(newIndex.coerceIn(0, list.size), moved)
        items = list
        durations = mutableMapOf()
        index = current?.let { c -> list.indexOfFirst { it === c } }?.takeIf { it >= 0 } ?: 0
        return Futures.immediateVoidFuture()
    }

    override fun handleReplaceMediaItems(fromIndex: Int, toIndex: Int, mediaItems: MutableList<MediaItem>): ListenableFuture<*> {
        val list = items.toMutableList()
        list.subList(fromIndex, toIndex.coerceAtMost(list.size)).clear()
        list.addAll(fromIndex, mediaItems)
        items = list
        durations = mutableMapOf()
        if (index in fromIndex until toIndex) load(index.coerceAtMost(items.size - 1), 0)
        return Futures.immediateVoidFuture()
    }

    override fun handlePrepare(): ListenableFuture<*> {
        if (items.isNotEmpty()) load(index, positionMs) else playbackState = Player.STATE_ENDED
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        this.playWhenReady = playWhenReady
        if (playbackState == Player.STATE_ENDED && playWhenReady && items.isNotEmpty()) {
            load(0, 0)
            return Futures.immediateVoidFuture()
        }
        if (playbackState == Player.STATE_IDLE || loading) return Futures.immediateVoidFuture()
        val pos = currentPosition()
        mark(pos, playWhenReady)
        worker.execute {
            runCatching { if (playWhenReady) control.play() else control.pause() }.onFailure { e -> handler.post { fail(e); invalidateState() } }
        }
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        val pos = if (positionMs == C.TIME_UNSET) 0 else positionMs
        if (mediaItemIndex != C.INDEX_UNSET && mediaItemIndex != index) {
            if (playbackState == Player.STATE_IDLE) { index = mediaItemIndex; mark(pos, false) } else load(mediaItemIndex, pos)
            return Futures.immediateVoidFuture()
        }
        if (playbackState == Player.STATE_IDLE || loading) { mark(pos, false); return Futures.immediateVoidFuture() }
        if (playbackState == Player.STATE_ENDED) { load(index, pos); return Futures.immediateVoidFuture() }
        mark(pos, playing)
        worker.execute { runCatching { control.seek(pos) } }
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        generation++
        loading = false
        playbackState = Player.STATE_IDLE
        mark(currentPosition(), false)
        worker.execute { runCatching { control.stop() } }
        return Futures.immediateVoidFuture()
    }

    override fun handleRelease(): ListenableFuture<*> {
        released = true
        generation++
        handler.removeCallbacksAndMessages(null)
        worker.execute { runCatching { control.stop() } }
        worker.shutdown()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetRepeatMode(repeatMode: Int): ListenableFuture<*> {
        repeat = repeatMode
        return Futures.immediateVoidFuture()
    }

    override fun handleSetDeviceVolume(deviceVolume: Int, flags: Int): ListenableFuture<*> {
        volume = deviceVolume.coerceIn(0, 100)
        val v = volume
        worker.execute { runCatching { control.setVolume(v) } }
        return Futures.immediateVoidFuture()
    }

    override fun handleIncreaseDeviceVolume(flags: Int) = handleSetDeviceVolume(volume + 5, flags)
    override fun handleDecreaseDeviceVolume(flags: Int) = handleSetDeviceVolume(volume - 5, flags)
}
