package dev.xyzlab.mountpoint.widget

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import dev.xyzlab.mountpoint.MainActivity
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.media.PlaybackService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

object WidgetOpen {
    const val EXTRA = "dev.xyzlab.mountpoint.open"
    const val MUSIC = "music"
    const val PLAY_ON = "playon"

    fun intent(context: Context, what: String): Intent =
        Intent(context, MainActivity::class.java)
            .setAction("dev.xyzlab.mountpoint.OPEN_$what")
            .putExtra(EXTRA, what)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
}

private suspend fun <T> ListenableFuture<T>.await(): T = suspendCancellableCoroutine { cont ->
    addListener({
        runCatching { get() }.onSuccess { cont.resume(it) }.onFailure { cont.resumeWithException(it) }
    }, MoreExecutors.directExecutor())
    cont.invokeOnCancellation { cancel(false) }
}

class MediaCommand : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val command = parameters[KEY] ?: return
        val target = parameters[ITEM]
        val app = context.applicationContext
        withContext(Dispatchers.Main) {
            val token = SessionToken(app, ComponentName(app, PlaybackService::class.java))
            val controller = runCatching { MediaController.Builder(app, token).buildAsync().await() }.getOrNull()
            if (controller != null && controller.mediaItemCount == 0 && command == TOGGLE) {
                controller.play()
                repeat(20) { if (controller.mediaItemCount == 0) kotlinx.coroutines.delay(100) }
                if (controller.mediaItemCount > 0) {
                    controller.release()
                    return@withContext
                }
            }
            if (controller == null || controller.mediaItemCount == 0) {
                controller?.release()
                WidgetStore.write(app, WidgetState())
                Widgets.refresh(app)
                runCatching { app.startActivity(WidgetOpen.intent(app, WidgetOpen.MUSIC)) }
                return@withContext
            }
            when (command) {
                TOGGLE -> if (controller.isPlaying) controller.pause() else {
                    if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                    if (controller.playbackState == Player.STATE_ENDED) controller.seekToDefaultPosition(0)
                    controller.play()
                }
                JUMP -> {
                    val i = (0 until controller.mediaItemCount).firstOrNull { controller.getMediaItemAt(it).mediaId == target }
                    if (i != null) {
                        controller.seekTo(i, 0)
                        if (controller.playbackState == Player.STATE_IDLE) controller.prepare()
                        controller.play()
                    }
                }
                NEXT -> if (dev.xyzlab.mountpoint.media.Books.isBook(controller.currentMediaItem)) controller.seekTo(controller.currentPosition + dev.xyzlab.mountpoint.media.Books.FORWARD_MS) else controller.seekToNext()
                PREVIOUS -> if (dev.xyzlab.mountpoint.media.Books.isBook(controller.currentMediaItem)) controller.seekTo((controller.currentPosition - dev.xyzlab.mountpoint.media.Books.BACK_MS).coerceAtLeast(0)) else controller.seekToPrevious()
                SHUFFLE -> controller.shuffleModeEnabled = !controller.shuffleModeEnabled
                REPEAT -> controller.repeatMode = when (controller.repeatMode) {
                    Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                    Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                    else -> Player.REPEAT_MODE_OFF
                }
            }
            controller.release()
        }
    }

    companion object {
        val KEY = ActionParameters.Key<String>("command")
        val ITEM = ActionParameters.Key<String>("item")
        const val TOGGLE = "toggle"
        const val JUMP = "jump"
        const val NEXT = "next"
        const val PREVIOUS = "previous"
        const val SHUFFLE = "shuffle"
        const val REPEAT = "repeat"
    }
}

class FavoriteCommand : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val app = context.applicationContext as MountpointApp
        val state = WidgetStore.read(app)
        val l = state.song.takeIf { it.isNotEmpty() }?.let { dev.xyzlab.mountpoint.media.MediaUri.parse(it.toUri()) } ?: return
        val dao = app.db.favoriteSongs()
        val on = dao.count(l.serverId, l.share, l.path) > 0
        if (on) dao.remove(l.serverId, l.share, l.path)
        else dao.save(dev.xyzlab.mountpoint.data.FavoriteSong(l.serverId, l.share, l.path, state.title, state.artist, state.album))
        WidgetStore.write(app, state.copy(favorite = !on))
        Widgets.refresh(app)
    }
}

class OutputCommand : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val id = parameters[KEY] ?: return
        withContext(Dispatchers.Main) {
            val playOn = (context.applicationContext as MountpointApp).playOn
            if (playOn.outputs.value.any { it.id == id }) {
                playOn.select(id)
            } else {
                runCatching { context.applicationContext.startActivity(WidgetOpen.intent(context.applicationContext, WidgetOpen.PLAY_ON)) }
            }
        }
    }

    companion object {
        val KEY = ActionParameters.Key<String>("output")
    }
}
