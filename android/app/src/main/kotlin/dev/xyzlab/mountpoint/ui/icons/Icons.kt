package dev.xyzlab.mountpoint.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun circle(cx: Float, cy: Float, r: Float) =
    "M${cx - r},${cy}a$r,$r 0 1,0 ${2 * r},0a$r,$r 0 1,0 ${-2 * r},0"

private fun rect(x: Float, y: Float, w: Float, h: Float, r: Float) =
    "M${x + r},${y}h${w - 2 * r}a$r,$r 0 0 1 $r,$r" +
        "v${h - 2 * r}a$r,$r 0 0 1 ${-r},$r" +
        "h${-(w - 2 * r)}a$r,$r 0 0 1 ${-r},${-r}" +
        "v${-(h - 2 * r)}a$r,$r 0 0 1 $r,${-r}z"

private fun icon(name: String, stroke: String = "", fill: String = "", width: Float = 1.8f): ImageVector {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    if (stroke.isNotEmpty()) {
        b.addPath(
            pathData = addPathNodes(stroke),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    if (fill.isNotEmpty()) {
        b.addPath(pathData = addPathNodes(fill), fill = SolidColor(Color.Black))
    }
    return b.build()
}

object MpIcons {
    val Folder = icon("folder", "M4 20h16a2 2 0 0 0 2-2V8a2 2 0 0 0-2-2h-7.9a2 2 0 0 1-1.7-.9l-.8-1.2A2 2 0 0 0 7.9 3H4a2 2 0 0 0-2 2v13a2 2 0 0 0 2 2Z")
    val Server = icon("server", rect(2f, 13f, 20f, 8f, 2f) + "M5 13 7.5 4h9L19 13M6 17h.01M10 17h.01")
    val Search = icon("search", circle(11f, 11f, 7f) + "M21 21l-4.3-4.3")
    val Plus = icon("plus", "M12 5v14M5 12h14", width = 2.2f)
    val Share = icon("share", "M4 12v7a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-7M16 6l-4-4-4 4M12 2v13")
    val Download = icon("download", "M21 15v4a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-4M7 10l5 5 5-5M12 15V3")
    val Copy = icon("copy", rect(9f, 9f, 13f, 13f, 2f) + "M5 15H4a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v1")
    val Image = icon("image", rect(3f, 3f, 18f, 18f, 2f) + circle(9f, 9f, 2f) + "M21 15l-3-3a2 2 0 0 0-2.8 0L6 21")
    val Film = icon("film", rect(2f, 4f, 20f, 16f, 2f) + "M10 9l5 3-5 3z")
    val Music = icon("music", "M9 18V5l12-2v13" + circle(6f, 18f, 3f) + circle(18f, 16f, 3f))
    val File = icon("file", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zM14 2v6h6")
    val Archive = icon("archive", "M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8zM10 6h1M10 9h1M10 12h1M9 15h3v3H9z")
    val SkipBack = icon("skip-back", "M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5")
    val SkipForward = icon("skip-forward", "M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5")
    val Moon = icon("moon", "M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z")
    val Clock = icon("clock", circle(12f, 12f, 10f) + "M12 6v6l4 2")
    val Transfers = icon("transfers", "M7 16V4M3 8l4-4 4 4M17 8v12M21 16l-4 4-4-4")
    val Settings = icon("settings", circle(12f, 12f, 3f) + "M19.4 15a1.7 1.7 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.7 1.7 0 0 0-1.8-.3 1.7 1.7 0 0 0-1 1.5V21a2 2 0 1 1-4 0v-.1a1.7 1.7 0 0 0-1.1-1.5 1.7 1.7 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.7 1.7 0 0 0 .3-1.8 1.7 1.7 0 0 0-1.5-1H3a2 2 0 1 1 0-4h.1a1.7 1.7 0 0 0 1.5-1.1 1.7 1.7 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.7 1.7 0 0 0 1.8.3H9a1.7 1.7 0 0 0 1-1.5V3a2 2 0 1 1 4 0v.1a1.7 1.7 0 0 0 1 1.5 1.7 1.7 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.7 1.7 0 0 0-.3 1.8V9a1.7 1.7 0 0 0 1.5 1H21a2 2 0 1 1 0 4h-.1a1.7 1.7 0 0 0-1.5 1z")
    val Back = icon("back", "M15 18l-6-6 6-6", width = 2f)
    val Forward = icon("forward", "M9 18l6-6-6-6", width = 2f)
    val Down = icon("down", "M6 9l6 6 6-6", width = 2f)
    val More = icon("more", fill = circle(12f, 5f, 1.6f) + circle(12f, 12f, 1.6f) + circle(12f, 19f, 1.6f))
    val Check = icon("check", "M20 6 9 17l-5-5", width = 2.4f)
    val Close = icon("close", "M18 6 6 18M6 6l12 12", width = 2f)
    val Play = icon("play", fill = "M7 4v16l13-8z")
    val Pause = icon("pause", fill = rect(6f, 4f, 4f, 16f, 1f) + rect(14f, 4f, 4f, 16f, 1f))
    val Previous = icon("previous", "M5 19V5", fill = "M19 20 9 12l10-8z")
    val Next = icon("next", "M19 5v14", fill = "M5 4l10 8-10 8z")
    val Rewind = icon("rewind", "M3 12a9 9 0 1 0 3-6.7L3 8M3 3v5h5")
    val FastForward = icon("fast_forward", "M21 12a9 9 0 1 1-3-6.7L21 8M21 3v5h-5")
    val Shuffle = icon("shuffle", "M2 18h1.4c1.3 0 2.5-.6 3.3-1.7l6.1-8.6c.7-1.1 2-1.7 3.3-1.7H22M18 2l4 4-4 4M2 6h1.9c1.5 0 2.9.9 3.6 2.2M22 18h-5.9c-1.3 0-2.6-.7-3.3-1.8l-.5-.8M18 14l4 4-4 4")
    val Repeat = icon("repeat", "M17 2l4 4-4 4M3 11v-1a4 4 0 0 1 4-4h14M7 22l-4-4 4-4M21 13v1a4 4 0 0 1-4 4H3")
    val Offline = icon("offline", circle(12f, 12f, 10f) + "M8 12l3 3 5-6")
    val Pin = icon("pin", "M12 17v5M9 10.8V5h6v5.8l3 3.2H6z")
    val Trash = icon("trash", "M3 6h18M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6M8 6V4a2 2 0 0 1 2-2h4a2 2 0 0 1 2 2v2")
    val Eye = icon("eye", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z" + circle(12f, 12f, 3f))
    val EyeOff = icon("eye_off", "M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12zM3 3l18 18")
    val Sort = icon("sort", "M3 6h18M6 12h12M10 18h4")
    val Grid = icon("grid", rect(3f, 3f, 7f, 7f, 1f) + rect(14f, 3f, 7f, 7f, 1f) + rect(14f, 14f, 7f, 7f, 1f) + rect(3f, 14f, 7f, 7f, 1f))
    val List = icon("list", "M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01")
    val Info = icon("info", circle(12f, 12f, 10f) + "M12 16v-4M12 8h.01")
    val Cast = icon("cast", "M2 8V6a2 2 0 0 1 2-2h16a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-6M2 12a9 9 0 0 1 8 8M2 16a5 5 0 0 1 4 4M2 20h.01")
    val Speaker = icon("speaker", rect(5f, 2f, 14f, 20f, 2f) + circle(12f, 14f, 4f) + "M12 6h.01")
    val Tv = icon("tv", rect(2f, 5f, 20f, 13f, 2f) + "M8 21h8")
    val Headphones = icon("headphones", "M3 18v-6a9 9 0 0 1 18 0v6M21 19a2 2 0 0 1-2 2h-1v-6h3zM3 19a2 2 0 0 0 2 2h1v-6H3z")
    val Phone = icon("phone", rect(5f, 2f, 14f, 20f, 2f) + "M12 18h.01")
    val Subtitles = icon("subtitles", rect(3f, 5f, 18f, 14f, 2f) + "M7 15h4M15 15h2M7 11h2M13 11h4")
    val Pip = icon("pip", rect(2f, 4f, 20f, 16f, 2f) + rect(12f, 12f, 7f, 5f, 1f))
    val Fullscreen = icon("fullscreen", "M8 3H5a2 2 0 0 0-2 2v3M21 8V5a2 2 0 0 0-2-2h-3M3 16v3a2 2 0 0 0 2 2h3M16 21h3a2 2 0 0 0 2-2v-3")
    val Queue = icon("queue", "M3 6h13M3 12h13M3 18h9M17 18V10l5-2")
    val Playlist = icon("playlist", "M3 6h12M3 12h12M3 16h7M19 16V8l3-1" + circle(16.5f, 16f, 2.5f))
    val Drag = icon("drag", "M5 9h14M5 15h14")
    val PlayNext = icon("play-next", "M4 5l8 5-8 5zM15 7h6M15 12h6M15 17h6")
    val Lyrics = icon("lyrics", "M4 6h16M4 12h10M4 18h7" + circle(18f, 17f, 2f) + "M20 17V11")
    val Volume = icon("volume", "M11 5 6 9H2v6h4l5 4zM15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14")
    val Heart = icon("heart", "M19 14c1.5-1.5 3-3.2 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.8 0-3 .5-4.5 2-1.5-1.5-2.7-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.1 3 5.5l7 7z")
    val HeartFilled = icon("heart-filled", "M19 14c1.5-1.5 3-3.2 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.8 0-3 .5-4.5 2-1.5-1.5-2.7-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.1 3 5.5l7 7z", "M19 14c1.5-1.5 3-3.2 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.8 0-3 .5-4.5 2-1.5-1.5-2.7-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.1 3 5.5l7 7z")
    val Refresh = icon("refresh", "M21 12a9 9 0 0 1-15 6.7L3 16M3 12a9 9 0 0 1 15-6.7L21 8M21 3v5h-5M3 21v-5h5")
    val Lock = icon("lock", rect(3f, 11f, 18f, 11f, 2f) + "M7 11V7a5 5 0 0 1 10 0v4")
    val Sun = icon("sun", circle(12f, 12f, 4f) + "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4")
    val Edit = icon("edit", "M12 20h9M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z")
    val Nas = icon("nas", rect(5f, 2f, 14f, 20f, 2f) + "M9 6h6M9 10h6M9 14h6M12 18h.01")
    val Rack = icon("rack", rect(2f, 3f, 20f, 8f, 2f) + rect(2f, 13f, 20f, 8f, 2f) + "M6 7h.01M6 17h.01M10 7h4M10 17h4")
    val Desktop = icon("desktop", rect(2f, 3f, 20f, 14f, 2f) + "M8 21h8M12 17v4")
    val Laptop = icon("laptop", rect(4f, 4f, 16f, 11f, 2f) + "M2 19h20")
    val MacMini = icon("mac", rect(2f, 8f, 20f, 9f, 3f) + "M6 12.5h.01M10 12.5h8")
    val Router = icon("router", rect(2f, 13f, 20f, 8f, 2f) + "M6 17h.01M10 17h.01M12 13V8M8.5 6.5a5 5 0 0 1 7 0M6 4a8.5 8.5 0 0 1 12 0")
    val Board = icon("board", rect(4f, 4f, 16f, 16f, 2f) + rect(9f, 9f, 6f, 6f, 1f) + "M9 2v2M15 2v2M9 20v2M15 20v2M2 9h2M2 15h2M20 9h2M20 15h2")
    val Cloud = icon("cloud", "M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z")
    val Home = icon("home", "M3 10l9-7 9 7v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2zM9 22V12h6v10")
    val Book = icon("book", "M4 19.5V5a2 2 0 0 1 2-2h14v16H6.5a2.5 2.5 0 0 0 0 5H20v-5")
    val Gamepad = icon("gamepad", rect(2f, 7f, 20f, 11f, 5f) + "M7 11v3M5.5 12.5h3M15 12h.01M18 11h.01")
    val Logo = icon("logo", "M3 20h18M6 20V9l6-5 6 5v11M10 20v-5h4v5", width = 2.2f)
}
