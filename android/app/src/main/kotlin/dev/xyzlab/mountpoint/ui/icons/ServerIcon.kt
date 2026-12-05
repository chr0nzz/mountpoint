package dev.xyzlab.mountpoint.ui.icons

import androidx.compose.ui.graphics.vector.ImageVector

enum class ServerIcon(val label: String, val vector: ImageVector) {
    Nas("NAS", MpIcons.Nas),
    Rack("Server", MpIcons.Rack),
    Desktop("PC", MpIcons.Desktop),
    Laptop("Laptop", MpIcons.Laptop),
    Mac("Mac", MpIcons.MacMini),
    Drive("Drive", MpIcons.Server),
    Router("Router", MpIcons.Router),
    Board("Pi", MpIcons.Board),
    Cloud("Cloud", MpIcons.Cloud),
    Tv("TV box", MpIcons.Tv),
    Home("Home", MpIcons.Home);

    companion object {
        val Default = Nas
        fun of(key: String?) = entries.firstOrNull { it.name.equals(key, ignoreCase = true) } ?: Default
    }
}
