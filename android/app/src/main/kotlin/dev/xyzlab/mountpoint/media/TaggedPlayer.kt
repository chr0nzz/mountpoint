package dev.xyzlab.mountpoint.media

import androidx.annotation.OptIn
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.playon.Tags
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

@OptIn(UnstableApi::class)
class TaggedPlayer(
    player: Player,
    private val tags: Tags,
    private val scope: CoroutineScope,
) : ForwardingSimpleBasePlayer(player) {
    private val loading = ConcurrentHashMap.newKeySet<Location>()

    init {
        player.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                if (remote()) return
                val location = location(player.currentMediaItem) ?: return
                tags.remember(location, mediaMetadata)
            }
        })
    }

    val inner: Player get() = player

    override fun getState(): State {
        val state = super.getState()
        val location = location(player.currentMediaItem) ?: return state
        if (!remote()) return state
        fetch(location)
        val next = player.nextMediaItemIndex
        if (next >= 0 && next < player.mediaItemCount) location(player.getMediaItemAt(next))?.let { fetch(it) }
        val cached = tags.cached(location) ?: return state
        return state.buildUpon()
            .setPlaylist(state.timeline, state.currentTracks, Tags.merge(state.currentMetadata, cached))
            .build()
    }

    private fun remote() = player.deviceInfo.playbackType == DeviceInfo.PLAYBACK_TYPE_REMOTE

    private fun fetch(location: Location) {
        if (tags.known(location) || !loading.add(location)) return
        scope.launch {
            try {
                if (tags.read(location) != null) invalidateState()
            } finally {
                loading.remove(location)
            }
        }
    }

    private fun location(item: MediaItem?): Location? = item?.localConfiguration?.uri?.let { MediaUri.parse(it) }
}
