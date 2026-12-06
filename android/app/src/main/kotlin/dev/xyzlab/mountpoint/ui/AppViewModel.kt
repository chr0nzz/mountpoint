package dev.xyzlab.mountpoint.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.data.Favorite
import dev.xyzlab.mountpoint.data.OfflineFile
import dev.xyzlab.mountpoint.data.OfflineTree
import dev.xyzlab.mountpoint.media.LyricLine
import dev.xyzlab.mountpoint.media.Lyrics
import dev.xyzlab.mountpoint.media.MediaUri
import dev.xyzlab.mountpoint.media.Music
import dev.xyzlab.mountpoint.media.Queue
import androidx.core.net.toUri
import dev.xyzlab.mountpoint.provider.MountpointProvider
import dev.xyzlab.mountpoint.transfer.Pick
import dev.xyzlab.mountpoint.transfer.Target
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.Recent
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.data.Settings
import dev.xyzlab.mountpoint.smb.ShareEntry
import dev.xyzlab.mountpoint.smb.SmbPool
import dev.xyzlab.mountpoint.smb.Space
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import dev.xyzlab.mountpoint.ui.theme.AppIcon
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import java.util.UUID

data class Selection(val server: Server, val location: Location, val file: RemoteFile, val siblings: List<RemoteFile> = emptyList())

sealed interface Status {
    data object Checking : Status
    data class Online(val address: String, val space: Space?) : Status
    data class Offline(val reason: String) : Status
}

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ready<T>(val value: T) : Load<T>
    data class Failed(val reason: String) : Load<Nothing>
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val mp = app as MountpointApp
    val pool: SmbPool get() = mp.pool

    val settings: StateFlow<Settings?> = mp.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val servers: StateFlow<List<Server>> = mp.db.servers().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val favorites: StateFlow<List<Favorite>> = mp.db.favorites().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val recents: StateFlow<List<Recent>> = mp.db.recents().latest().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val nearby = mp.discovery.found

    private val _status = MutableStateFlow<Map<String, Status>>(emptyMap())
    val status: StateFlow<Map<String, Status>> = _status.asStateFlow()

    val music = Music(app, viewModelScope)
    val playOn get() = mp.playOn
    val opening = MutableStateFlow<String?>(null)
    val playOnRequest = MutableStateFlow(false)
    private val _lyrics = MutableStateFlow<List<LyricLine>>(emptyList())
    val lyrics: StateFlow<List<LyricLine>> = _lyrics.asStateFlow()
    private var lyricsFor: String? = null

    fun playFolder(server: Server, folder: Location, files: List<RemoteFile>, file: RemoteFile) {
        val items = Queue.audio(folder, files, folder.name)
        val start = items.indexOfFirst { MediaUri.parse(it.localConfiguration!!.uri)?.path == file.path }.coerceAtLeast(0)
        music.play(items, start)
    }

    fun playOffline(file: OfflineFile) {
        val items = Queue.local(OfflineTree.siblings(offline.value, file))
        val target = android.net.Uri.fromFile(java.io.File(file.localPath)).toString()
        music.play(items, items.indexOfFirst { it.mediaId == target }.coerceAtLeast(0))
    }

    fun loadLyrics(mediaId: String?) {
        if (mediaId == lyricsFor) return
        lyricsFor = mediaId
        _lyrics.value = emptyList()
        if (mediaId?.startsWith("file:") == true) {
            viewModelScope.launch {
                val text = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching {
                        val song = java.io.File(mediaId.toUri().path ?: return@runCatching null)
                        val lrc = java.io.File(song.parentFile, Lyrics.sidecarName(song.name))
                        if (!lrc.canonicalPath.startsWith(mp.transfers.offlineRoot.canonicalPath + java.io.File.separator) || !lrc.exists() || lrc.length() > 512 * 1024) null else lrc.readText()
                    }.getOrNull()
                } ?: return@launch
                if (lyricsFor == mediaId) _lyrics.value = Lyrics.parse(text)
            }
            return
        }
        val location = mediaId?.let { MediaUri.parse(it.toUri()) } ?: return
        val server = server(location.serverId) ?: return
        viewModelScope.launch {
            val lrc = location.copy(path = (location.parent()?.path ?: "").let { p -> if (p.isEmpty()) Lyrics.sidecarName(location.name) else "$p/${Lyrics.sidecarName(location.name)}" })
            val text = runCatching {
                val info = mp.pool.stat(server, lrc) ?: return@runCatching null
                if (info.size > 512 * 1024) return@runCatching null
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { mp.pool.read(server, lrc).use { String(it.readBytes()) } }
            }.getOrNull() ?: return@launch
            if (lyricsFor == mediaId) _lyrics.value = Lyrics.parse(text)
        }
    }

    val jobs = mp.transfers.jobs
    val history = mp.transfers.history.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val offline = mp.db.offline().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val shares = mp.transfers.shares

    private val _pendingCopy = MutableStateFlow<List<Pick>>(emptyList())
    val pendingCopy: StateFlow<List<Pick>> = _pendingCopy.asStateFlow()

    fun transfer(target: Target, picks: List<Pick>) {
        if (picks.isNotEmpty()) mp.transfers.enqueue(target, picks)
    }

    val changed = mp.transfers.changed
    private val _pendingUpload = MutableStateFlow<List<android.net.Uri>>(emptyList())
    val pendingUpload: StateFlow<List<android.net.Uri>> = _pendingUpload.asStateFlow()

    fun prepareUpload(uris: List<android.net.Uri>) {
        _pendingUpload.value = uris
    }

    fun upload(server: Server, folder: Location, uris: List<android.net.Uri>) {
        mp.transfers.upload(server, folder, uris)
    }

    fun uploadPending(server: Server, folder: Location) {
        upload(server, folder, _pendingUpload.value)
        _pendingUpload.value = emptyList()
    }

    suspend fun createFolder(server: Server, parent: Location, name: String): Result<Location> =
        runCatching { mp.pool.createFolder(server, parent, name) }.recoverCatching { throw Exception(it.message ?: "Could not create the folder") }

    suspend fun rename(server: Server, location: Location, name: String): Result<Location> =
        runCatching { mp.pool.rename(server, location, name) }.recoverCatching { throw Exception(it.message ?: "Could not rename") }

    suspend fun delete(picks: List<Pick>): Result<Int> = runCatching {
        var done = 0
        for (p in picks) {
            mp.pool.delete(p.server, p.location)
            done++
        }
        done
    }.recoverCatching { throw Exception(it.message ?: "Could not delete") }

    fun prepareCopy(picks: List<Pick>) {
        _pendingCopy.value = picks
    }

    fun copyTo(server: Server, folder: Location) {
        transfer(Target.Copy(server, folder), _pendingCopy.value)
        _pendingCopy.value = emptyList()
    }

    fun cancelTransfer(id: String) = mp.transfers.cancel(id)

    fun clearTransfers() = mp.transfers.clearFinished()

    fun removeOffline(file: OfflineFile) {
        viewModelScope.launch { mp.transfers.removeOffline(file) }
    }

    fun removeOffline(files: Collection<OfflineFile>) {
        viewModelScope.launch { files.forEach { mp.transfers.removeOffline(it) } }
    }

    fun offlineUri(file: OfflineFile): android.net.Uri? {
        val f = java.io.File(file.localPath)
        if (!f.exists() || !f.canonicalPath.startsWith(mp.transfers.offlineRoot.canonicalPath)) return null
        return androidx.core.content.FileProvider.getUriForFile(getApplication(), getApplication<Application>().packageName + ".files", f)
    }

    private val _selection = MutableStateFlow<Selection?>(null)
    val selection: StateFlow<Selection?> = _selection.asStateFlow()

    fun select(selection: Selection?) {
        _selection.value = selection
    }

    fun updateSettings(change: (Settings) -> Settings) {
        viewModelScope.launch {
            mp.settings.update(change)
            AppIcon.sync(getApplication(), mp.settings.settings.first().appearance)
        }
    }

    fun server(id: String): Server? = servers.value.firstOrNull { it.id == id }

    fun hasPassword(id: String) = mp.secrets.get(id) != null

    fun refreshStatus() {
        viewModelScope.launch {
            supervisorScope {
                servers.value.forEach { server ->
                    launch { check(server) }
                }
            }
        }
    }

    private suspend fun check(server: Server) {
        _status.update { it + (server.id to Status.Checking) }
        val result = runCatching {
            if (server.share.isNotBlank()) mp.pool.space(server, server.share)
            else mp.pool.shares(server).firstOrNull()?.let { runCatching { mp.pool.space(server, it.name) }.getOrNull() }
        }
        _status.update {
            it + (server.id to result.fold(
                { space -> Status.Online(mp.pool.addressInUse(server.id) ?: server.host, space) },
                { e -> Status.Offline(e.message ?: "Not reachable") },
            ))
        }
    }

    suspend fun test(server: Server, password: String?): Result<String> = runCatching { mp.pool.test(server, password ?: server.id.takeIf { it.isNotEmpty() }?.let { mp.secrets.get(it) }) }

    fun save(server: Server, password: String?, done: (String) -> Unit) {
        viewModelScope.launch {
            val id = server.id.ifEmpty { UUID.randomUUID().toString() }
            val saved = server.copy(id = id)
            if (saved.guest) mp.secrets.remove(id) else if (password != null) mp.secrets.put(id, password)
            mp.db.servers().save(saved)
            mp.pool.forget(id)
            MountpointProvider.notifyRoots(getApplication())
            check(saved)
            done(id)
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            mp.pool.forget(id)
            mp.transfers.removeServer(id)
            mp.secrets.remove(id)
            mp.db.favorites().removeServer(id)
            mp.db.recents().removeServer(id)
            mp.db.servers().delete(id)
            MountpointProvider.notifyRoots(getApplication())
            _status.update { it - id }
        }
    }

    suspend fun sharesFor(server: Server, password: String?): Result<List<ShareEntry>> =
        runCatching { mp.pool.sharesWith(server, password ?: server.id.takeIf { it.isNotEmpty() }?.let { mp.secrets.get(it) }) }

    suspend fun shares(server: Server): Load<List<ShareEntry>> =
        runCatching { mp.pool.shares(server) }.fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Could not list shares") })

    suspend fun list(server: Server, location: Location): Load<List<RemoteFile>> =
        runCatching { mp.pool.list(server, location) }.fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Could not open folder") })

    fun isFavorite(location: Location) = favorites.value.any { it.location == location }

    fun toggleFavorite(location: Location) {
        viewModelScope.launch {
            val dao = mp.db.favorites()
            if (isFavorite(location)) dao.remove(location.serverId, location.share, location.path)
            else dao.add(Favorite(serverId = location.serverId, share = location.share, path = location.path, name = location.name))
        }
    }

    fun touch(location: Location, isDirectory: Boolean) {
        viewModelScope.launch {
            val dao = mp.db.recents()
            val existing = dao.find(location.serverId, location.share, location.path)
            dao.touch(Recent(id = existing?.id ?: 0, serverId = location.serverId, share = location.share, path = location.path, name = location.name, isDirectory = isDirectory))
        }
    }

    fun clearRecents() {
        viewModelScope.launch { mp.db.recents().clear() }
    }

    private var searchJob: Job? = null
    private val _search = MutableStateFlow(SearchState())
    val search: StateFlow<SearchState> = _search.asStateFlow()

    fun startSearch(server: Server, root: Location, query: String) {
        searchJob?.cancel()
        val q = query.trim()
        if (q.isEmpty()) { _search.value = SearchState(); return }
        _search.value = SearchState(query = q, running = true)
        searchJob = viewModelScope.launch {
            val queue = ArrayDeque(listOf(root))
            var scanned = 0
            while (queue.isNotEmpty() && isActive && scanned < MAX_FOLDERS) {
                val folder = queue.removeFirst()
                scanned++
                val items = runCatching { mp.pool.list(server, folder) }.getOrDefault(emptyList())
                val hits = items.filter { it.name.contains(q, ignoreCase = true) }.map { folder.copy(path = it.path) to it }
                items.filter { it.isDirectory && !it.hidden }.forEach { queue.addLast(folder.copy(path = it.path)) }
                _search.update { it.copy(results = it.results + hits, folders = scanned) }
            }
            _search.update { it.copy(running = false) }
        }
    }

    fun stopSearch() {
        searchJob?.cancel()
        _search.update { it.copy(running = false) }
    }

    fun clearSearch() {
        searchJob?.cancel()
        _search.value = SearchState()
    }

    fun syncIcon() {
        viewModelScope.launch { AppIcon.sync(getApplication(), mp.settings.settings.first().appearance) }
    }

    fun startDiscovery() = mp.discovery.start()
    fun stopDiscovery() = mp.discovery.stop()

    override fun onCleared() {
        mp.discovery.stop()
        music.release()
    }

    companion object {
        const val MAX_FOLDERS = 2000
    }
}

data class SearchState(
    val query: String = "",
    val running: Boolean = false,
    val folders: Int = 0,
    val results: List<Pair<Location, RemoteFile>> = emptyList(),
)
