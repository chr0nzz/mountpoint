package dev.xyzlab.mountpoint.data

import kotlinx.serialization.Serializable

enum class FileKind { Folder, Image, Video, Audio, Playlist, Document, Archive, Other;

    companion object {
        private val image = setOf("jpg", "jpeg", "png", "gif", "heic", "heif", "webp", "avif", "bmp", "tif", "tiff", "dng", "raw", "cr2", "cr3", "nef", "arw")
        private val video = setOf("mp4", "m4v", "mov", "mkv", "avi", "webm", "wmv", "ts", "m2ts", "mpg", "mpeg", "3gp", "flv")
        private val audio = setOf("mp3", "m4a", "m4b", "aac", "flac", "alac", "wav", "aiff", "aif", "ogg", "oga", "opus", "wma", "dsf", "ape")
        private val document = setOf("pdf", "txt", "md", "rtf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp", "csv", "json", "xml", "html", "epub", "srt", "vtt", "ass", "lrc", "pages", "numbers", "key")
        private val playlist = setOf("m3u", "m3u8")
        private val archive = setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso", "dmg")

        fun of(name: String, isDirectory: Boolean): FileKind {
            if (isDirectory) return Folder
            val ext = name.substringAfterLast('.', "").lowercase()
            return when (ext) {
                in image -> Image
                in video -> Video
                in audio -> Audio
                in playlist -> Playlist
                in document -> Document
                in archive -> Archive
                else -> Other
            }
        }
    }
}

data class RemoteFile(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: Long,
    val hidden: Boolean,
) {
    val kind: FileKind = FileKind.of(name, isDirectory)
}

@Serializable
data class Location(val serverId: String, val share: String, val path: String = "") {
    val name: String get() = path.substringAfterLast('/').ifEmpty { share }
    fun child(name: String) = copy(path = RemotePath.join(path, name))
    fun parent(): Location? = if (path.isEmpty()) null else copy(path = path.substringBeforeLast('/', ""))
    val crumbs: List<String> get() = listOf(share) + path.split('/').filter { it.isNotEmpty() }
}

object FileNames {
    private val forbidden = setOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    fun problem(name: String): String? {
        val n = name.trim()
        return when {
            n.isEmpty() -> "Enter a name"
            n == "." || n == ".." -> "That name isn't allowed"
            n.any { it in forbidden || it.code < 32 } -> "Names can't contain \\ / : * ? \" < > |"
            n.endsWith('.') -> "Names can't end with a dot"
            n.length > 255 -> "That name is too long"
            else -> null
        }
    }

    fun clean(name: String): String {
        val n = name.map { if (it in forbidden || it.code < 32) '_' else it }.joinToString("").trim().trimEnd('.')
        return n.ifEmpty { "file" }.take(255)
    }
}

object RemotePath {
    fun join(parent: String, name: String): String {
        require(name.isNotEmpty() && name != "." && name != ".." && !name.contains('/') && !name.contains('\\')) { "Bad name" }
        return if (parent.isEmpty()) name else "$parent/$name"
    }

    fun toSmb(path: String) = path.replace('/', '\\')
}

enum class SortOrder(val label: String) { Name("Name"), Date("Date"), Size("Size"), Kind("Kind") }

enum class ViewMode { List, Grid }

enum class KindFilter(val label: String, val kinds: Set<FileKind>?) {
    All("All", null),
    Images("Images", setOf(FileKind.Image)),
    Video("Video", setOf(FileKind.Video)),
    Audio("Audio", setOf(FileKind.Audio)),
    Docs("Docs", setOf(FileKind.Document, FileKind.Archive, FileKind.Other)),
}

object Listing {
    fun arrange(files: List<RemoteFile>, sort: SortOrder, descending: Boolean, showHidden: Boolean, filter: KindFilter): List<RemoteFile> {
        val visible = files.filter { (showHidden || !it.hidden) && (filter.kinds == null || it.isDirectory || it.kind in filter.kinds) }
        val cmp: Comparator<RemoteFile> = when (sort) {
            SortOrder.Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortOrder.Date -> compareBy<RemoteFile> { it.modified }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortOrder.Size -> compareBy<RemoteFile> { it.size }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
            SortOrder.Kind -> compareBy<RemoteFile> { it.kind.ordinal }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        }
        val ordered = if (descending) cmp.reversed() else cmp
        return visible.sortedWith(compareBy<RemoteFile> { !it.isDirectory }.then(ordered))
    }

    fun size(bytes: Long): String {
        if (bytes < 1000) return "$bytes B"
        val units = listOf("KB", "MB", "GB", "TB", "PB")
        var v = bytes.toDouble()
        var i = -1
        while (v >= 1000 && i < units.size - 1) { v /= 1000; i++ }
        return if (v >= 100) "${v.toLong()} ${units[i]}" else String.format(java.util.Locale.ROOT, "%.1f %s", v, units[i])
    }
}

enum class FolderType(val kind: FileKind?, vararg val names: String) {
    Music(FileKind.Audio, "music", "audio", "songs", "podcasts", "podcast", "albums", "mp3", "flac"),
    Movies(FileKind.Video, "movies", "movie", "films", "film", "videos", "video"),
    Tv(FileKind.Video, "tv", "tv shows", "shows", "series", "anime", "television"),
    Photos(FileKind.Image, "photos", "photo", "pictures", "pics", "images", "camera", "dcim", "screenshots", "wallpapers"),
    Downloads(null, "downloads", "download"),
    Documents(FileKind.Document, "documents", "document", "docs", "papers"),
    Books(FileKind.Document, "books", "ebooks", "comics", "audiobooks"),
    Backups(FileKind.Archive, "backups", "backup", "time machine"),
    Games(null, "games", "roms", "emulation");

    companion object {
        private val separators = Regex("[_.\\-]+")

        fun of(name: String?): FolderType? {
            val n = name?.lowercase()?.replace(separators, " ")?.trim()?.replace(Regex("\\s+"), " ") ?: return null
            if (n.isEmpty()) return null
            entries.firstOrNull { t -> n in t.names }?.let { return it }
            val words = n.split(' ')
            return entries.firstOrNull { t -> words.first() in t.names } ?: entries.firstOrNull { t -> words.last() in t.names }
        }
    }
}
