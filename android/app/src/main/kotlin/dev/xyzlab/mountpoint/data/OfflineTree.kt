package dev.xyzlab.mountpoint.data

sealed interface OfflineNode {
    val key: String
    val name: String
    val files: List<OfflineFile>
    val size: Long get() = files.sumOf { it.size }

    data class Folder(val serverId: String, val share: String, val path: String, override val files: List<OfflineFile>) : OfflineNode {
        override val key get() = "d:$serverId/$share/$path"
        override val name get() = path.substringAfterLast('/').ifEmpty { share }
    }

    data class Item(val file: OfflineFile) : OfflineNode {
        override val key get() = "f:${file.id}"
        override val name get() = file.name
        override val files get() = listOf(file)
    }
}

data class OfflineFolder(val serverId: String, val share: String, val path: String)

object OfflineTree {
    private fun rootOf(f: OfflineFile): String = f.root?.takeIf { r -> r.isEmpty() || f.path == r || f.path.startsWith("$r/") } ?: f.path

    private val order = compareBy<OfflineNode>({ it !is OfflineNode.Folder }, { it.name.lowercase() })

    fun top(files: List<OfflineFile>): List<OfflineNode> =
        files.groupBy { Triple(it.serverId, it.share, rootOf(it)) }.flatMap { (k, group) ->
            val (server, share, root) = k
            if (group.size == 1 && group[0].path == root) listOf(OfflineNode.Item(group[0]))
            else listOf(OfflineNode.Folder(server, share, root, group))
        }.sortedWith(order)

    fun children(files: List<OfflineFile>, folder: OfflineFolder): List<OfflineNode> {
        val prefix = if (folder.path.isEmpty()) "" else folder.path + "/"
        val inside = files.filter { it.serverId == folder.serverId && it.share == folder.share && it.path.startsWith(prefix) && it.path != folder.path }
        val direct = inside.filter { !it.path.removePrefix(prefix).contains('/') }.map { OfflineNode.Item(it) }
        val sub = inside.filter { it.path.removePrefix(prefix).contains('/') }
            .groupBy { prefix + it.path.removePrefix(prefix).substringBefore('/') }
            .map { (path, group) -> OfflineNode.Folder(folder.serverId, folder.share, path, group) }
        return (sub + direct).sortedWith(order)
    }

    fun siblings(files: List<OfflineFile>, file: OfflineFile): List<OfflineFile> {
        val parent = file.path.substringBeforeLast('/', "")
        return files.filter { it.serverId == file.serverId && it.share == file.share && it.path.substringBeforeLast('/', "") == parent }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
}
