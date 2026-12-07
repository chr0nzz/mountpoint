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
import dev.xyzlab.mountpoint.media.label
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
import androidx.media3.common.MediaItem
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.PlaylistRef
import dev.xyzlab.mountpoint.media.PlaylistDoc
import dev.xyzlab.mountpoint.media.PlaylistSong
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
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
    val sleep = mp.sleep.state
    fun sleepFor(minutes: Int) { mp.sleep.minutes(minutes); notify("Music stops in $minutes minutes") }
    fun sleepAtEnd() { mp.sleep.endOfSong(); notify("Music stops at the end of this song") }
    fun sleepOff() { mp.sleep.cancel() }

    val books: StateFlow<List<dev.xyzlab.mountpoint.data.BookProgress>> = mp.db.books().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _chapters = MutableStateFlow<List<dev.xyzlab.mountpoint.media.Chapter>>(emptyList())
    val chapters: StateFlow<List<dev.xyzlab.mountpoint.media.Chapter>> = _chapters.asStateFlow()
    private var chaptersFor: String? = null

    fun loadChapters(item: MediaItem?) {
        val id = item?.mediaId
        if (id == chaptersFor) return
        chaptersFor = id
        _chapters.value = emptyList()
        if (!dev.xyzlab.mountpoint.media.Books.isBook(item)) return
        val l = item?.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return
        viewModelScope.launch {
            val found = mp.chapters.chapters(l)
            if (chaptersFor == id) _chapters.value = found
        }
    }

    fun playBook(server: Server, location: Location, file: RemoteFile) {
        viewModelScope.launch {
            val saved = mp.db.books().find(location.serverId, location.share, location.path)
            val folder = location.parent() ?: location.copy(path = "")
            val cover = runCatching { Queue.cover(mp.pool.list(server, folder)) }.getOrNull()?.let { MediaUri.of(folder.copy(path = it.path)) }
            val item = dev.xyzlab.mountpoint.media.Books.item(location, saved?.title ?: Queue.title(file.name), saved?.author ?: "", saved?.art?.ifEmpty { null }?.toUri() ?: cover)
            val start = saved?.takeUnless { it.finished }?.positionMs ?: 0
            music.playBook(item, start, saved?.speed ?: 1f)
        }
    }

    fun resumeBook(book: dev.xyzlab.mountpoint.data.BookProgress) {
        if (server(book.serverId) == null) return notify("That server was removed")
        music.playBook(dev.xyzlab.mountpoint.media.Books.item(book), if (book.finished) 0 else book.positionMs, book.speed)
    }

    fun removeBook(book: dev.xyzlab.mountpoint.data.BookProgress) {
        viewModelScope.launch { mp.db.books().remove(book.serverId, book.share, book.path) }
    }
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

    private val _notice = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val notice: SharedFlow<String> = _notice.asSharedFlow()
    fun notify(text: String) { _notice.tryEmit(text) }

    val playlists: StateFlow<List<PlaylistRef>> = mp.db.playlists().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val _pendingPlaylist = MutableStateFlow<List<MediaItem>>(emptyList())
    val pendingPlaylist: StateFlow<List<MediaItem>> = _pendingPlaylist.asStateFlow()

    fun preparePlaylist(items: List<MediaItem>) { _pendingPlaylist.value = items }

    suspend fun songs(picks: List<Pick>): List<MediaItem> = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val listings = HashMap<Location, List<RemoteFile>>()
        val out = mutableListOf<MediaItem>()
        for (p in picks) {
            when {
                p.file.isDirectory -> {
                    val all = mp.pool.walk(p.server, p.location).map { it.second }
                    all.groupBy { it.path.substringBeforeLast('/', "") }.toSortedMap(String.CASE_INSENSITIVE_ORDER).forEach { (dir, files) ->
                        val folder = p.location.copy(path = dir)
                        out += Queue.audio(folder, files, folder.name)
                    }
                }
                p.file.kind == FileKind.Audio -> {
                    val folder = p.location.parent() ?: p.location.copy(path = "")
                    val siblings = listings.getOrPut(folder) { runCatching { mp.pool.list(p.server, folder) }.getOrDefault(emptyList()) }
                    out += Queue.audio(folder, siblings.filter { it.kind == FileKind.Image } + p.file, folder.name)
                }
                p.file.kind == FileKind.Playlist -> {
                    val doc = mp.playlists.open(p.server, p.location)
                    out += mp.playlists.items(doc).map { it.second }
                }
            }
        }
        out
    }

    fun enqueue(picks: List<Pick>, next: Boolean) {
        viewModelScope.launch {
            val items = runCatching { songs(picks) }.getOrElse { notify(it.message ?: "Couldn't read those songs"); return@launch }
            if (items.isEmpty()) { notify("No songs in that"); return@launch }
            music.enqueue(items, next)
            val what = if (items.size == 1) items[0].mediaMetadata.label() else "${items.size} songs"
            notify(if (next) "Playing next: $what" else "Added to queue: $what")
        }
    }

    suspend fun openPlaylist(server: Server, location: Location): Load<PlaylistDoc> =
        runCatching { mp.playlists.open(server, location) }.fold({ Load.Ready(it) }, { Load.Failed(it.message ?: "Could not open the playlist") })

    fun playPlaylist(doc: PlaylistDoc, song: Int = 0, shuffle: Boolean = false) {
        val items = mp.playlists.items(doc)
        if (items.isEmpty()) { notify("None of these songs were found"); return }
        val start = items.indexOfFirst { it.first >= song }.coerceAtLeast(0)
        music.play(items.map { it.second }, if (shuffle) items.indices.random() else start)
        music.connect { it.shuffleModeEnabled = shuffle }
    }

    fun enqueuePlaylist(doc: PlaylistDoc, next: Boolean) {
        val items = mp.playlists.items(doc).map { it.second }
        if (items.isEmpty()) { notify("None of these songs were found"); return }
        music.enqueue(items, next)
        notify(if (next) "Playing next: ${doc.name}" else "Added to queue: ${doc.name}")
    }

    suspend fun savePlaylist(doc: PlaylistDoc, songs: List<PlaylistSong>): Result<PlaylistDoc> =
        runCatching { mp.playlists.save(doc, songs) }.recoverCatching { throw Exception(it.message ?: "Could not save the playlist") }

    suspend fun createPlaylist(server: Server, folder: Location, name: String): Result<Location> = runCatching {
        val clean = name.trim().removeSuffix(".m3u8").removeSuffix(".m3u")
        dev.xyzlab.mountpoint.data.FileNames.problem(clean)?.let { throw Exception(it) }
        val target = folder.child("$clean.m3u8")
        if (mp.pool.stat(server, target) != null) throw Exception("A file with that name is already there")
        val items = _pendingPlaylist.value
        val count = mp.playlists.create(server, target, items)
        _pendingPlaylist.value = emptyList()
        mp.transfers.touched(folder)
        notify(if (count < items.size) "Saved $clean. ${items.size - count} songs from other shares were left out" else "Saved $clean")
        target
    }.recoverCatching { throw Exception(it.message ?: "Could not save the playlist") }

    fun addToPlaylist(ref: PlaylistRef, items: List<MediaItem>) {
        val server = server(ref.serverId) ?: return notify("That server was removed")
        viewModelScope.launch {
            runCatching { mp.playlists.append(server, ref.location, items) }
                .onSuccess { n -> notify(if (n == 0) "Those songs are on another share" else if (n < items.size) "Added $n to ${ref.name}. Songs from other shares were left out" else "Added to ${ref.name}") }
                .onFailure { notify(it.message ?: "Could not update ${ref.name}") }
        }
    }

    suspend fun renamePlaylist(doc: PlaylistDoc, name: String): Result<Location> = runCatching {
        val clean = name.trim().removeSuffix(".m3u8").removeSuffix(".m3u")
        dev.xyzlab.mountpoint.data.FileNames.problem(clean)?.let { throw Exception(it) }
        val ext = doc.location.name.substringAfterLast('.', "m3u8")
        val moved = mp.pool.rename(doc.server, doc.location, "$clean.$ext")
        mp.db.playlists().remove(doc.location.serverId, doc.location.share, doc.location.path)
        doc.location.parent()?.let { mp.transfers.touched(it) } ?: mp.transfers.touched(doc.location.copy(path = ""))
        moved
    }.recoverCatching { throw Exception(it.message ?: "Could not rename") }

    val favoriteSongs: StateFlow<List<dev.xyzlab.mountpoint.data.FavoriteSong>> = mp.db.favoriteSongs().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    fun isFavoriteSong(item: MediaItem?): Boolean {
        val l = item?.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return false
        return favoriteSongs.value.any { it.location == l }
    }

    fun toggleFavoriteSong(item: MediaItem?, metadata: androidx.media3.common.MediaMetadata? = null) {
        val l = item?.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return notify("Only songs on a server can be favourites")
        viewModelScope.launch {
            val dao = mp.db.favoriteSongs()
            if (favoriteSongs.value.any { it.location == l }) {
                dao.remove(l.serverId, l.share, l.path)
            } else {
                val md = metadata ?: item.mediaMetadata
                dao.save(
                    dev.xyzlab.mountpoint.data.FavoriteSong(
                        l.serverId, l.share, l.path,
                        title = md.label().ifEmpty { Queue.title(l.name) },
                        artist = md.artist?.toString() ?: "",
                        album = item.mediaMetadata.albumTitle?.toString() ?: l.parent()?.name ?: "",
                        art = item.mediaMetadata.artworkUri?.toString() ?: "",
                    ),
                )
            }
        }
    }

    fun favoritePicks(picks: List<Pick>) {
        viewModelScope.launch {
            val items = runCatching { songs(picks.filter { it.file.kind == FileKind.Audio }) }.getOrDefault(emptyList())
            items.forEach { item ->
                val l = item.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return@forEach
                mp.db.favoriteSongs().save(
                    dev.xyzlab.mountpoint.data.FavoriteSong(l.serverId, l.share, l.path, item.mediaMetadata.label(), album = item.mediaMetadata.albumTitle?.toString() ?: "", art = item.mediaMetadata.artworkUri?.toString() ?: ""),
                )
            }
            if (items.isNotEmpty()) notify(if (items.size == 1) "Added to favourite songs" else "Added ${items.size} favourite songs")
        }
    }

    fun favoriteItems(list: List<dev.xyzlab.mountpoint.data.FavoriteSong>): List<MediaItem> = list.map { f ->
        val uri = MediaUri.of(f.location)
        MediaItem.Builder()
            .setMediaId(uri.toString())
            .setUri(uri)
            .setMediaMetadata(
                androidx.media3.common.MediaMetadata.Builder()
                    .setDisplayTitle(f.title)
                    .setArtist(f.artist.ifEmpty { null })
                    .setAlbumTitle(f.album)
                    .setArtworkUri(f.art.ifEmpty { null }?.toUri())
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(androidx.media3.common.MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build(),
            )
            .build()
    }

    fun removeFavoriteSong(f: dev.xyzlab.mountpoint.data.FavoriteSong) {
        viewModelScope.launch { mp.db.favoriteSongs().remove(f.serverId, f.share, f.path) }
    }

    val localPlaylists: StateFlow<List<dev.xyzlab.mountpoint.data.LocalPlaylist>> = mp.db.localPlaylists().all().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    private fun toItems(items: List<MediaItem>): List<dev.xyzlab.mountpoint.media.PlaylistItem> = items.mapNotNull { m ->
        val l = m.localConfiguration?.uri?.let { MediaUri.parse(it) }
        dev.xyzlab.mountpoint.media.LocalPlaylists.item(m, l?.let { mp.playOn.tags.cached(it) })
    }

    fun createLocalPlaylist(name: String, items: List<MediaItem>) {
        val clean = name.trim().ifEmpty { "Playlist" }
        val list = toItems(items)
        viewModelScope.launch {
            mp.db.localPlaylists().save(dev.xyzlab.mountpoint.data.LocalPlaylist(UUID.randomUUID().toString(), clean, dev.xyzlab.mountpoint.media.LocalPlaylists.encode(list), list.size))
            notify(if (list.size < items.size) "Saved $clean. ${items.size - list.size} songs kept on this phone were left out" else "Saved $clean")
        }
    }

    fun addToLocalPlaylist(p: dev.xyzlab.mountpoint.data.LocalPlaylist, items: List<MediaItem>) {
        val added = toItems(items)
        if (added.isEmpty()) return notify("Only songs on a server can go in a playlist")
        viewModelScope.launch {
            val all = dev.xyzlab.mountpoint.media.LocalPlaylists.decode(p.items) + added
            mp.db.localPlaylists().save(p.copy(items = dev.xyzlab.mountpoint.media.LocalPlaylists.encode(all), count = all.size, updatedAt = System.currentTimeMillis()))
            notify(if (added.size == 1) "Added to ${p.name}" else "Added ${added.size} songs to ${p.name}")
        }
    }

    fun saveLocalPlaylist(p: dev.xyzlab.mountpoint.data.LocalPlaylist, items: List<dev.xyzlab.mountpoint.media.PlaylistItem>, name: String = p.name) {
        viewModelScope.launch {
            mp.db.localPlaylists().save(p.copy(name = name.trim().ifEmpty { p.name }, items = dev.xyzlab.mountpoint.media.LocalPlaylists.encode(items), count = items.size, updatedAt = System.currentTimeMillis()))
        }
    }

    fun deleteLocalPlaylist(p: dev.xyzlab.mountpoint.data.LocalPlaylist) {
        viewModelScope.launch { mp.db.localPlaylists().delete(p.id) }
    }

    fun localMedia(items: List<dev.xyzlab.mountpoint.media.PlaylistItem>): List<MediaItem> =
        items.filter { i -> servers.value.any { it.id == i.serverId } }.map { dev.xyzlab.mountpoint.media.LocalPlaylists.media(it) }

    fun forgetPlaylist(ref: PlaylistRef) {
        viewModelScope.launch { mp.db.playlists().remove(ref.serverId, ref.share, ref.path) }
    }

    fun playOffline(file: OfflineFile) {
        val items = Queue.local(OfflineTree.siblings(offline.value, file))
        val target = android.net.Uri.fromFile(java.io.File(file.localPath)).toString()
        music.play(items, items.indexOfFirst { it.mediaId == target }.coerceAtLeast(0))
    }

    private var lookedUp: String? = null

    fun loadLyrics(mediaId: String?, metadata: androidx.media3.common.MediaMetadata, durationMs: Long) {
        if (mediaId != lyricsFor) {
            lyricsFor = mediaId
            lookedUp = null
            _lyrics.value = emptyList()
            viewModelScope.launch {
                val text = sidecar(mediaId)
                if (lyricsFor == mediaId && text != null) _lyrics.value = Lyrics.parse(text)
                lookup(mediaId, metadata, durationMs)
            }
            return
        }
        viewModelScope.launch { lookup(mediaId, metadata, durationMs) }
    }

    private suspend fun lookup(mediaId: String?, metadata: androidx.media3.common.MediaMetadata, durationMs: Long) {
        if (mediaId == null || _lyrics.value.isNotEmpty() || lookedUp == mediaId) return
        val title = metadata.title?.toString()?.takeIf { it.isNotBlank() } ?: return
        val artist = metadata.artist?.toString()?.takeIf { it.isNotBlank() } ?: return
        if (durationMs <= 0) return
        if (settings.value?.lyricsOnline == false) return
        lookedUp = mediaId
        val text = dev.xyzlab.mountpoint.media.LrcLib.find(
            getApplication<Application>().cacheDir,
            "$artist|$title|${durationMs / 1000}",
            dev.xyzlab.mountpoint.media.LrcLib.Query(title, artist, metadata.albumTitle?.toString(), (durationMs / 1000).toInt()),
        ) ?: return
        if (lyricsFor == mediaId && _lyrics.value.isEmpty()) _lyrics.value = Lyrics.parse(text)
    }

    private suspend fun sidecar(mediaId: String?): String? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (mediaId == null) return@withContext null
        if (mediaId.startsWith("file:")) {
            return@withContext runCatching {
                val song = java.io.File(mediaId.toUri().path ?: return@runCatching null)
                val lrc = java.io.File(song.parentFile, Lyrics.sidecarName(song.name))
                if (!lrc.canonicalPath.startsWith(mp.transfers.offlineRoot.canonicalPath + java.io.File.separator) || !lrc.exists() || lrc.length() > 512 * 1024) null else lrc.readText()
            }.getOrNull()
        }
        val location = MediaUri.parse(mediaId.toUri()) ?: return@withContext null
        val server = server(location.serverId) ?: return@withContext null
        val lrc = location.copy(path = (location.parent()?.path ?: "").let { p -> if (p.isEmpty()) Lyrics.sidecarName(location.name) else "$p/${Lyrics.sidecarName(location.name)}" })
        runCatching {
            val info = mp.pool.stat(server, lrc) ?: return@runCatching null
            if (info.size > 512 * 1024) return@runCatching null
            mp.pool.read(server, lrc).use { String(it.readBytes()) }
        }.getOrNull()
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
            mp.db.playlists().removeServer(id)
            mp.db.favoriteSongs().removeServer(id)
            mp.db.books().removeServer(id)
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
