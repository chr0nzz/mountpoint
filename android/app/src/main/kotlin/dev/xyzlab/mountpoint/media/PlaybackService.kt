package dev.xyzlab.mountpoint.media

import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.cast.CastPlayer
import androidx.media3.cast.RemoteCastPlayer
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.playon.CastConverter
import dev.xyzlab.mountpoint.playon.Renderer
import dev.xyzlab.mountpoint.playon.UpnpPlayer
import dev.xyzlab.mountpoint.widget.WidgetSync
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var cast: CastPlayer? = null
    private var tagged: TaggedPlayer? = null
    private var upnp: TaggedPlayer? = null
    private val scope = MainScope()
    private val app get() = application as MountpointApp
    private val widgets by lazy { WidgetSync(app, scope) }
    private var saveJob: kotlinx.coroutines.Job? = null
    private val widgetListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            session?.player?.let { widgets.onPlayer(it) }
            if (events.containsAny(
                    Player.EVENT_TIMELINE_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_REPEAT_MODE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                )
            ) remember()
        }
    }

    private var bookMode: Boolean? = null

    private fun bookButtons(p: Player) {
        val book = Books.isBook(p.currentMediaItem)
        if (book == bookMode) return
        bookMode = book
        session?.setMediaButtonPreferences(
            if (book) listOf(
                androidx.media3.session.CommandButton.Builder(androidx.media3.session.CommandButton.ICON_SKIP_BACK_15).setPlayerCommand(Player.COMMAND_SEEK_BACK).setDisplayName("Back 15 seconds").setSlots(androidx.media3.session.CommandButton.SLOT_BACK).build(),
                androidx.media3.session.CommandButton.Builder(androidx.media3.session.CommandButton.ICON_SKIP_FORWARD_30).setPlayerCommand(Player.COMMAND_SEEK_FORWARD).setDisplayName("Forward 30 seconds").setSlots(androidx.media3.session.CommandButton.SLOT_FORWARD).build(),
            ) else emptyList(),
        )
    }

    private fun saveBook(p: Player) {
        val item = p.currentMediaItem ?: return
        if (!Books.isBook(item)) return
        val l = item.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return
        val md = p.mediaMetadata
        val position = p.currentPosition.coerceAtLeast(0)
        val duration = p.duration.takeIf { it > 0 } ?: 0
        val speed = p.playbackParameters.speed
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val dao = app.db.books()
            val old = dao.find(l.serverId, l.share, l.path)
            dao.save(
                dev.xyzlab.mountpoint.data.BookProgress(
                    l.serverId, l.share, l.path,
                    title = md.label().ifEmpty { old?.title ?: Queue.title(l.name) },
                    author = md.artist?.toString() ?: old?.author ?: "",
                    art = item.mediaMetadata.artworkUri?.toString() ?: old?.art ?: "",
                    positionMs = position,
                    durationMs = duration.takeIf { it > 0 } ?: (old?.durationMs ?: 0),
                    speed = speed,
                ),
            )
        }
    }

    private fun remember() {
        val p = session?.player ?: return
        bookButtons(p)
        saveBook(p)
        val queue = QueueStore.snapshot(p)
        saveJob?.cancel()
        if (queue == null) {
            QueueStore.save(app, null)
            return
        }
        saveJob = scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            kotlinx.coroutines.delay(300)
            QueueStore.save(app, queue)
        }
    }

    private val resume = object : MediaSession.Callback {
        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): com.google.common.util.concurrent.ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = QueueStore.load(app) ?: return com.google.common.util.concurrent.Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
            mediaSession.player.repeatMode = saved.repeat
            mediaSession.player.shuffleModeEnabled = saved.shuffle
            return com.google.common.util.concurrent.Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(QueueStore.items(saved), saved.index, saved.positionMs),
            )
        }
    }

    override fun onCreate() {
        super.onCreate()
        val factory = DefaultDataSource.Factory(this, SmbDataSource.Factory(app))
        val local = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(Books.BACK_MS)
            .setSeekForwardIncrementMs(Books.FORWARD_MS)
            .build()
        val player = CastPlayer.Builder(this)
            .setLocalPlayer(local)
            .setRemotePlayer(RemoteCastPlayer.Builder(this).setMediaItemConverter(CastConverter(app.playOn)).build())
            .build()
        cast = player
        val wrapped = TaggedPlayer(player, app.playOn.tags, scope)
        tagged = wrapped
        wrapped.addListener(widgetListener)
        player.addListener(object : Player.Listener {
            override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) {
                if (deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) handoff(player) else if (upnp == null) app.playOn.lan.stop()
            }
        })
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            android.app.PendingIntent.getActivity(this, 1, it.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), android.app.PendingIntent.FLAG_IMMUTABLE)
        }
        session = MediaSession.Builder(this, wrapped)
            .setBitmapLoader(DataSourceBitmapLoader.Builder(this).setDataSourceFactory(factory).build())
            .apply { if (open != null) setSessionActivity(open) }
            .setCallback(resume)
            .build()
        scope.launch {
            var timer: kotlinx.coroutines.Job? = null
            app.sleep.state.collect { s ->
                timer?.cancel()
                val deadline = s?.deadline ?: return@collect
                timer = launch {
                    kotlinx.coroutines.delay((deadline - System.currentTimeMillis()).coerceAtLeast(0))
                    session?.player?.pause()
                    app.sleep.cancel()
                }
            }
        }
        wrapped.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && app.sleep.state.value?.endOfSong == true) {
                    session?.player?.let { it.pause(); it.seekTo(0) }
                    app.sleep.cancel()
                }
            }
        })
        scope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000)
                if (session?.player?.isPlaying == true) remember()
            }
        }
        scope.launch { app.playOn.upnp.collect { route(it) } }
        scope.launch { app.playOn.active.collect { session?.player?.let { widgets.onPlayer(it) } } }
        scope.launch { app.settings.settings.collect { session?.player?.let { widgets.onPlayer(it) } } }
        scope.launch { app.db.favoriteSongs().all().collect { session?.player?.let { widgets.onPlayer(it) } } }
        if (player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE) handoff(player)
    }

    private fun route(renderer: Renderer?) {
        val s = session ?: return
        val castPlayer = cast ?: return
        val castTagged = tagged ?: return
        val current = upnp
        if (renderer?.id == (current?.inner as? UpnpPlayer)?.renderer?.id) return
        val from = s.player
        val to: Player = if (renderer == null) castTagged else TaggedPlayer(UpnpPlayer(mainLooper, renderer) { app.playOn.prepare(it) }, app.playOn.tags, scope)
        move(from, to)
        if (to !== castTagged) to.addListener(widgetListener)
        s.player = to
        upnp = if (to === castTagged) null else to as TaggedPlayer
        if (current != null) current.release() else from.stop()
        if (renderer == null) {
            if (castPlayer.deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE) app.playOn.lan.stop()
        } else {
            handoff(to)
        }
    }

    private fun move(from: Player, to: Player) {
        val items = (0 until from.mediaItemCount).map { from.getMediaItemAt(it) }
        if (items.isEmpty()) return
        to.repeatMode = from.repeatMode
        to.setMediaItems(items, from.currentMediaItemIndex.coerceAtLeast(0), from.currentPosition.coerceAtLeast(0))
        to.playWhenReady = from.playWhenReady
        to.prepare()
    }

    private fun handoff(player: Player) {
        val h = app.playOn.pending ?: return
        app.playOn.pending = null
        player.setMediaItems(h.items, h.index, h.positionMs)
        player.prepare()
        player.play()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo) = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.player?.let { p -> QueueStore.snapshot(p)?.let { QueueStore.save(app, it) } }
        widgets.paused()
        scope.cancel()
        upnp?.release()
        upnp = null
        session?.run {
            tagged?.release()
            release()
        }
        cast = null
        tagged = null
        session = null
        app.playOn.lan.stop()
        super.onDestroy()
    }
}
