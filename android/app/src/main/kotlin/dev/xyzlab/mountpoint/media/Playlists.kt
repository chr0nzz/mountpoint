package dev.xyzlab.mountpoint.media

import androidx.media3.common.MediaItem
import dev.xyzlab.mountpoint.MountpointApp
import dev.xyzlab.mountpoint.data.FileKind
import dev.xyzlab.mountpoint.data.Location
import dev.xyzlab.mountpoint.data.PlaylistRef
import dev.xyzlab.mountpoint.data.RemoteFile
import dev.xyzlab.mountpoint.data.Server
import dev.xyzlab.mountpoint.playon.Tags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

data class PlaylistSong(val entry: M3uEntry, val location: Location?, val file: RemoteFile?) {
    val found get() = file != null
    val title: String get() = entry.title ?: Queue.title((location?.name ?: entry.path.substringAfterLast('/')))
}

data class PlaylistDoc(
    val server: Server,
    val location: Location,
    val songs: List<PlaylistSong>,
    val folders: Map<String, List<RemoteFile>> = emptyMap(),
) {
    val name get() = location.name.substringBeforeLast('.')
}

class Playlists(private val app: MountpointApp) {
    suspend fun open(server: Server, location: Location): PlaylistDoc = withContext(Dispatchers.IO) {
        val bytes = try {
            app.pool.read(server, location).use { it.readBytes() }
        } catch (e: Exception) {
            if (runCatching { app.pool.stat(server, location) == null }.getOrDefault(false)) {
                app.db.playlists().remove(location.serverId, location.share, location.path)
                throw Exception("This playlist was moved or deleted")
            }
            throw e
        }
        val entries = M3u.parse(M3u.decode(bytes))
        val resolved = entries.map { it to M3u.resolve(location.path, it.path) }
        val folders = list(server, location, resolved.mapNotNull { it.second?.substringBeforeLast('/', "") }.distinct())
        val songs = resolved.map { (entry, path) ->
            val file = path?.let { p -> folders[p.substringBeforeLast('/', "").lowercase()]?.firstOrNull { it.path.equals(p, ignoreCase = true) && !it.isDirectory } }
            PlaylistSong(entry, path?.let { location.copy(path = file?.path ?: it) }, file)
        }
        remember(server, location, songs.size)
        PlaylistDoc(server, location, songs, folders)
    }

    fun items(doc: PlaylistDoc): List<Pair<Int, MediaItem>> = doc.songs.mapIndexedNotNull { i, s ->
        val file = s.file ?: return@mapIndexedNotNull null
        val folder = doc.location.copy(path = file.path.substringBeforeLast('/', ""))
        val siblings = doc.folders[folder.path.lowercase()].orEmpty().filter { it.kind == FileKind.Image } + file
        Queue.audio(folder, siblings, folder.name).firstOrNull()?.let { i to it.withTitle(s.entry.title) }
    }

    suspend fun save(doc: PlaylistDoc, songs: List<PlaylistSong>): PlaylistDoc = withContext(Dispatchers.IO) {
        val entries = songs.map { s -> s.location?.let { s.entry.copy(path = M3u.relative(doc.location.path, it.path)) } ?: s.entry }
        app.pool.write(doc.server, doc.location, M3u.write(entries).toByteArray(Charsets.UTF_8))
        remember(doc.server, doc.location, songs.size)
        doc.copy(songs = songs)
    }

    suspend fun create(server: Server, location: Location, items: List<MediaItem>): Int = withContext(Dispatchers.IO) {
        val entries = entries(location, items)
        app.pool.write(server, location, M3u.write(entries).toByteArray(Charsets.UTF_8))
        remember(server, location, entries.size)
        entries.size
    }

    suspend fun append(server: Server, location: Location, items: List<MediaItem>): Int = withContext(Dispatchers.IO) {
        val existing = runCatching { app.pool.read(server, location).use { M3u.parse(M3u.decode(it.readBytes())) } }.getOrDefault(emptyList())
        val added = entries(location, items)
        app.pool.write(server, location, M3u.write(existing + added).toByteArray(Charsets.UTF_8))
        remember(server, location, existing.size + added.size)
        added.size
    }

    fun accepts(location: Location, item: MediaItem): Boolean {
        val l = item.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return false
        return l.serverId == location.serverId && l.share.equals(location.share, ignoreCase = true)
    }

    private suspend fun entries(location: Location, items: List<MediaItem>): List<M3uEntry> = coroutineScope {
        val gate = Semaphore(4)
        items.map { item -> async { gate.withPermit { entry(location, item) } } }.awaitAll().filterNotNull()
    }

    private suspend fun entry(location: Location, item: MediaItem): M3uEntry? {
        val l = item.localConfiguration?.uri?.let { MediaUri.parse(it) } ?: return null
        if (!accepts(location, item)) return null
        val tags = app.playOn.tags.cached(l) ?: runCatching { app.playOn.tags.read(l) }.getOrNull()
        val md = Tags.merge(item.mediaMetadata, tags)
        val title = (md.title ?: md.displayTitle)?.toString()
        val artist = md.artist?.toString()
        return M3uEntry(M3u.relative(location.path, l.path), if (artist.isNullOrBlank()) title else "$artist - $title")
    }

    private suspend fun remember(server: Server, location: Location, count: Int) {
        app.db.playlists().save(PlaylistRef(server.id, location.share, location.path, location.name.substringBeforeLast('.'), count))
    }

    private suspend fun list(server: Server, root: Location, paths: List<String>): Map<String, List<RemoteFile>> = coroutineScope {
        val gate = Semaphore(4)
        paths.map { p ->
            async { gate.withPermit { p.lowercase() to runCatching { app.pool.list(server, root.copy(path = p)) }.getOrDefault(emptyList()) } }
        }.awaitAll().toMap()
    }

    private fun MediaItem.withTitle(title: String?): MediaItem {
        if (title.isNullOrBlank()) return this
        val dash = title.indexOf(" - ")
        val md = mediaMetadata.buildUpon().setDisplayTitle(if (dash > 0) title.substring(dash + 3) else title)
        if (dash > 0) md.setArtist(title.substring(0, dash))
        return buildUpon().setMediaMetadata(md.build()).build()
    }
}
