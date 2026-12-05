package dev.xyzlab.mountpoint.media

import android.net.Uri
import dev.xyzlab.mountpoint.data.Location

object MediaUri {
    const val SCHEME = "mountpoint"
    private const val HOST = "smb"

    fun of(location: Location): Uri = Uri.Builder()
        .scheme(SCHEME)
        .authority(HOST)
        .appendPath(location.serverId)
        .appendPath(location.share)
        .apply { location.path.split('/').filter { it.isNotEmpty() }.forEach { appendPath(it) } }
        .build()

    fun parse(uri: Uri): Location? {
        if (uri.scheme != SCHEME || uri.authority != HOST) return null
        val parts = uri.pathSegments
        if (parts.size < 3 || parts.any { it.isEmpty() || it == "." || it == ".." || it.contains('/') }) return null
        return Location(parts[0], parts[1], parts.drop(2).joinToString("/"))
    }
}
