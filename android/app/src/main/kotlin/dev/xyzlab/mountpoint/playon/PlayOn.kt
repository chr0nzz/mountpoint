package dev.xyzlab.mountpoint.playon

import dev.xyzlab.mountpoint.media.album
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaRouter2
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.annotation.OptIn
import androidx.media3.cast.Cast
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.framework.CastContext
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.media.MediaUri
import dev.xyzlab.mountpoint.smb.Lane
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.ConcurrentHashMap

enum class OutputKind { Phone, Cast, Upnp }

data class Output(
    val id: String,
    val name: String,
    val detail: String,
    val kind: OutputKind,
    val tv: Boolean = false,
    val connecting: Boolean = false,
)

data class Handoff(val items: List<MediaItem>, val index: Int, val positionMs: Long)

class SmbMediaFiles(private val app: MountpointApp) : MediaFiles {
    override suspend fun open(location: Location): MediaFiles.Opened {
        val server = app.db.servers().all().first().firstOrNull { it.id == location.serverId } ?: error("Server removed")
        val (file, size) = app.pool.openFile(server, location, Lane.Media)
        return object : MediaFiles.Opened {
            override val size = size
            override fun read(position: Long, buffer: ByteArray, offset: Int, length: Int) = file.read(buffer, position, offset, length)
            override fun close() { runCatching { file.close() } }
        }
    }
}

@OptIn(UnstableApi::class)
class PlayOn(private val app: MountpointApp) {
    private val files = SmbMediaFiles(app)
    val tags = Tags(files)
    val lan = LanServer(files, art = { tags.read(it)?.artworkData }) { lanAddress(app) }

    private val scope: CoroutineScope = MainScope()
    private val router: MediaRouter by lazy { MediaRouter.getInstance(app) }
    private val renderers = ConcurrentHashMap<String, Renderer>()
    private val described = ConcurrentHashMap<String, Renderer>()
    private var discovery: Job? = null
    private var watchers = 0

    private val _outputs = MutableStateFlow(listOf(phone()))
    val outputs: StateFlow<List<Output>> = _outputs.asStateFlow()
    private val _active = MutableStateFlow(PHONE)
    val active: StateFlow<String> = _active.asStateFlow()
    private val _upnp = MutableStateFlow<Renderer?>(null)
    val upnp: StateFlow<Renderer?> = _upnp.asStateFlow()
    private val _searching = MutableStateFlow(false)
    val searching: StateFlow<Boolean> = _searching.asStateFlow()

    var pending: Handoff? = null

    private val selector: MediaRouteSelector by lazy {
        runCatching { CastContext.getSharedInstance()?.mergedSelector }.getOrNull()
            ?: MediaRouteSelector.Builder().addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK).build()
    }

    private val callback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = publish()
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = publish()
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = publish()
    }

    fun initialize() {
        runCatching { Cast.getSingletonInstance(app).initialize() }
        scope.launch {
            delay(1500)
            runCatching { router.addCallback(selector, callback, 0) }
            publish()
        }
    }

    fun watch() {
        watchers++
        if (watchers > 1) return
        runCatching {
            router.removeCallback(callback)
            router.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY or MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        }
        discovery = scope.launch {
            while (isActive) {
                search()
                delay(12_000)
            }
        }
        publish()
    }

    fun unwatch() {
        watchers = (watchers - 1).coerceAtLeast(0)
        if (watchers > 0) return
        discovery?.cancel()
        discovery = null
        runCatching {
            router.removeCallback(callback)
            router.addCallback(selector, callback, 0)
        }
    }

    private suspend fun search() {
        _searching.value = true
        val found = withContext(Dispatchers.IO) {
            val local = lanAddress(app)
            val locations = runCatching { Ssdp.search(2500, local) }.getOrDefault(emptySet()) + debugRenderers()
            locations.map { loc ->
                async {
                    described[loc] ?: runCatching {
                        MiniHttp.request(loc, timeoutMs = 3000).takeIf { it.status == 200 }?.let { Description.parse(it.body, loc) }
                    }.getOrNull()?.also { described[loc] = it }
                }
            }.awaitAll().filterNotNull()
        }
        val keep = _upnp.value
        renderers.clear()
        found.forEach { renderers[it.id] = it }
        if (keep != null) renderers[keep.id] = keep
        _searching.value = false
        publish()
    }

    private fun debugRenderers(): List<String> {
        if (app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE == 0) return emptyList()
        return runCatching { java.io.File(app.filesDir, "upnp-test").readLines().map { it.trim() }.filter { it.startsWith("http://") } }.getOrDefault(emptyList())
    }

    private fun castRoutes(): List<MediaRouter.RouteInfo> = runCatching {
        router.routes.filter { !it.isDefault && !it.isBluetooth && it.isEnabled && it.matchesSelector(selector) }
    }.getOrDefault(emptyList())

    private fun publish() {
        val routes = castRoutes()
        val selectedCast = routes.firstOrNull { it.isSelected }
        val upnp = _upnp.value
        _active.value = when {
            upnp != null -> "upnp:${upnp.id}"
            selectedCast != null -> "cast:${selectedCast.id}"
            else -> PHONE
        }
        val list = mutableListOf(phone())
        routes.forEach { r ->
            list += Output(
                id = "cast:${r.id}",
                name = r.name,
                detail = r.description?.toString()?.takeIf { it.isNotBlank() && it != r.name } ?: "Chromecast",
                kind = OutputKind.Cast,
                tv = r.deviceType == MediaRouter.RouteInfo.DEVICE_TYPE_TV,
                connecting = r.connectionState == MediaRouter.RouteInfo.CONNECTION_STATE_CONNECTING,
            )
        }
        renderers.values.sortedBy { it.name.lowercase() }.forEach { r ->
            list += Output("upnp:${r.id}", r.name, r.kind, OutputKind.Upnp, tv = r.model.contains("TV", ignoreCase = true))
        }
        _outputs.value = list
    }

    fun select(id: String) {
        val current = _active.value
        if (id == current) return
        if (current.startsWith("cast:") && !id.startsWith("cast:")) endCast()
        when {
            id == PHONE -> _upnp.value = null
            id.startsWith("cast:") -> {
                _upnp.value = null
                castRoutes().firstOrNull { "cast:${it.id}" == id }?.let { runCatching { router.selectRoute(it) } }
            }
            id.startsWith("upnp:") -> renderers[id.removePrefix("upnp:")]?.let { _upnp.value = it }
        }
        publish()
    }

    private fun endCast() {
        runCatching { CastContext.getSharedInstance()?.sessionManager?.endCurrentSession(true) }
        runCatching { router.unselect(MediaRouter.UNSELECT_REASON_STOPPED) }
    }

    fun isRemote(): Boolean = _active.value != PHONE

    fun name(id: String = _active.value): String? = _outputs.value.firstOrNull { it.id == id }?.name

    fun setVolume(level: Int) {
        val upnp = _upnp.value
        if (upnp != null) {
            scope.launch(Dispatchers.IO) { runCatching { UpnpControl(upnp).setVolume(level) } }
            return
        }
        castRoutes().firstOrNull { it.isSelected }?.let { r ->
            runCatching { r.requestSetVolume((level * r.volumeMax / 100f).toInt()) }
        }
    }

    fun volume(): Int? = castRoutes().firstOrNull { it.isSelected }?.let { r -> if (r.volumeMax > 0) r.volume * 100 / r.volumeMax else null }

    fun prepare(item: MediaItem): Prepared? {
        val uri = item.localConfiguration?.uri ?: return null
        val location = MediaUri.parse(uri)
        val url = if (location != null) lan.url(location) else uri.toString().takeIf { it.startsWith("http") }
        url ?: return null
        val name = location?.path?.substringAfterLast('/') ?: uri.lastPathSegment ?: ""
        val mime = Mime.of(name)
        val md = Tags.merge(item.mediaMetadata, location?.let { tags.cached(it) })
        val art = md.artworkUri?.let { a -> MediaUri.parse(a)?.let { lan.url(it) } ?: a.toString().takeIf { it.startsWith("http") } }
            ?: location?.takeIf { mime.startsWith("audio/") }?.let { lan.url(it, LanServer.Kind.Art) }
        return Prepared(
            url = url,
            mime = mime,
            title = (md.title ?: md.displayTitle)?.toString() ?: name.substringBeforeLast('.'),
            artist = md.artist?.toString(),
            album = md.album(),
            art = art,
            video = mime.startsWith("video/"),
        )
    }

    fun systemSwitcher(context: Context) {
        if (Build.VERSION.SDK_INT >= 34) {
            runCatching { MediaRouter2.getInstance(context).showSystemOutputSwitcher() }.onSuccess { if (it) return }
        }
        runCatching {
            context.startActivity(
                Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
                    .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    private fun phone(): Output {
        val am = app.getSystemService(AudioManager::class.java)
        val out = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList() }.getOrDefault(emptyList())
        val bt = out.firstOrNull { it.type in BLUETOOTH }
        val wired = out.firstOrNull { it.type in WIRED }
        val detail = when {
            bt != null -> "${bt.productName} · Bluetooth"
            wired != null -> "Headphones"
            else -> "Speaker"
        }
        return Output(PHONE, "This phone", detail, OutputKind.Phone)
    }

    companion object {
        const val PHONE = "phone"
        private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_BLE_BROADCAST)
        private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET)

        @Suppress("DEPRECATION")
        fun lanAddress(context: Context): InetAddress? {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
            val nets = cm.allNetworks.filter { n ->
                val caps = cm.getNetworkCapabilities(n) ?: return@filter false
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                    !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            return nets.firstNotNullOfOrNull { n ->
                cm.getLinkProperties(n)?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }
            }
        }
    }
}
