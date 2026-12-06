package dev.xyzlab.mountpoint.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.core.graphics.set
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.currentState
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider as UnitColor
import dev.xyzlab.mountpoint.R
import dev.xyzlab.mountpoint.ui.theme.Accent

class Look(state: WidgetState) {
    private val accent = Accent.entries.firstOrNull { it.name == state.accent } ?: Accent.Default
    val surface = ColorProvider(Color(0xFFF6F7F9), Color(0xFF17191C))
    val surface2 = ColorProvider(Color(0xFFE6E8EC), Color(0xFF2A2D31))
    val text = ColorProvider(Color(0xFF111317), Color(0xFFF2F3F5))
    val muted = ColorProvider(Color(0xFF5F6670), Color(0xFF9AA1AB))
    val accentColor = ColorProvider(accent.light, accent.dark)
    val onAccent = ColorProvider(Color.White, accent.onDark)
    val accentSoft = ColorProvider(accent.light.copy(alpha = 0.14f), accent.dark.copy(alpha = 0.18f))
    val white = UnitColor(Color.White)
    val whiteSoft = UnitColor(Color.White.copy(alpha = 0.72f))
    val glass = UnitColor(Color.Black.copy(alpha = 0.38f))
}

class Arts(context: Context, val state: WidgetState, private val preview: Boolean = false) {
    private val cache = HashMap<String, Bitmap?>()
    private val placeholder by lazy { WidgetArt.placeholder(WidgetSync.accentArgb(state.accent)) }
    private val ctx = context

    fun get(name: String): ImageProvider {
        val bmp = cache.getOrPut(name) {
            if (preview) generated(name) else WidgetStore.art(ctx, name) ?: generated(name)
        }
        return ImageProvider(bmp ?: placeholder)
    }

    private fun generated(name: String): Bitmap? = when (name) {
        "art" -> placeholder
        "cookie" -> WidgetArt.cookie(placeholder)
        "circle" -> WidgetArt.circle(placeholder)
        "turntable_on" -> WidgetArt.turntable(placeholder, true)
        "turntable_off" -> WidgetArt.turntable(placeholder, false)
        "sleeve_on" -> WidgetArt.sleeve(placeholder, true)
        "sleeve_off" -> WidgetArt.sleeve(placeholder, false)
        "cassette" -> WidgetArt.cassette(state.title, state.artist, state.format, WidgetSync.accentArgb(state.accent), state.playing)
        "wave" -> WidgetArt.wave(state.fraction, WidgetSync.accentArgb(state.accent), 0x40FFFFFF)
        "lyrics_bg" -> WidgetArt.lyricsBackground()
        "fade" -> fade
        else -> null
    }

    companion object {
        val fade: Bitmap by lazy {
            val b = androidx.core.graphics.createBitmap(4, 100)
            for (y in 0 until 100) {
                val a = if (y < 38) 0 else ((y - 38) / 62f * 0.72f * 255).toInt()
                for (x in 0 until 4) b[x, y] = android.graphics.Color.argb(a, 0, 0, 0)
            }
            b
        }
    }
}

fun command(name: String): Action = actionRunCallback<MediaCommand>(actionParametersOf(MediaCommand.KEY to name))
fun output(id: String): Action = actionRunCallback<OutputCommand>(actionParametersOf(OutputCommand.KEY to id))

@Composable
fun openApp(what: String): Action = actionStartActivity(WidgetOpen.intent(LocalContext.current, what))

@Composable
fun Icon(res: Int, tint: UnitColor, size: Dp, modifier: GlanceModifier = GlanceModifier) {
    Image(ImageProvider(res), null, modifier.size(size), colorFilter = ColorFilter.tint(tint))
}

fun playIcon(state: WidgetState) = if (state.playing) R.drawable.widget_pause else R.drawable.widget_play

fun outputIcon(kind: String) = when (kind) {
    "tv" -> R.drawable.widget_tv
    "speaker" -> R.drawable.widget_speaker
    "headphones" -> R.drawable.widget_headphones
    "phone" -> R.drawable.widget_phone
    else -> R.drawable.widget_cast
}

@Composable
fun Label(text: String, color: UnitColor, size: TextUnit, bold: Boolean = false, lines: Int = 1, modifier: GlanceModifier = GlanceModifier) {
    Text(text, modifier, TextStyle(color = color, fontSize = size, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal), maxLines = lines)
}

@Composable
fun CircleButton(res: Int, action: Action, bg: UnitColor, tint: UnitColor, size: Dp, icon: Dp = size / 2) {
    Box(GlanceModifier.size(size).cornerRadius(size / 2).background(bg).clickable(action), contentAlignment = Alignment.Center) {
        Icon(res, tint, icon)
    }
}

@Composable
fun PlayPill(state: WidgetState, look: Look, width: Dp, height: Dp, radius: Dp) {
    Box(GlanceModifier.width(width).height(height).cornerRadius(radius).background(look.accentColor).clickable(command(MediaCommand.TOGGLE)), contentAlignment = Alignment.Center) {
        Icon(playIcon(state), look.onAccent, height * 0.42f)
    }
}

@Composable
fun OutputChip(state: WidgetState, look: Look) {
    Row(
        GlanceModifier.height(26.dp).cornerRadius(13.dp).background(look.accentSoft).padding(horizontal = 9.dp).clickable(openApp(WidgetOpen.PLAY_ON)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(outputIcon(state.outputKind), look.accentColor, 13.dp)
        Spacer(GlanceModifier.width(5.dp))
        Label(state.output, look.accentColor, 12.sp, bold = true)
    }
}

@Composable
fun Empty(look: Look, wide: Boolean) {
    Column(
        GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(look.surface).padding(14.dp).clickable(openApp(WidgetOpen.MUSIC)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        Box(GlanceModifier.size(40.dp).cornerRadius(14.dp).background(look.accentSoft), contentAlignment = Alignment.Center) {
            Icon(R.drawable.widget_music, look.accentColor, 22.dp)
        }
        Spacer(GlanceModifier.height(10.dp))
        Label("Nothing playing", look.text, 15.sp, bold = true)
        Label("Open a song in Mountpoint", look.muted, 12.sp, lines = 2)
    }
}

abstract class MountpointWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    open val needsMedia = true

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val version = currentState(Widgets.VERSION) ?: 0L
            val state = remember(version) { WidgetStore.read(context) }
            val arts = remember(version) { Arts(context, state) }
            Body(state, arts)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val state = WidgetState.sample
        val arts = Arts(context, state, preview = true)
        provideContent { Body(state, arts) }
    }

    @Composable
    private fun Body(state: WidgetState, arts: Arts) {
        val look = Look(state)
        if (needsMedia && !state.hasMedia) Empty(look, LocalSize.current.width > LocalSize.current.height * 1.4f) else Content(state, look, arts)
    }

    @Composable
    abstract fun Content(state: WidgetState, look: Look, arts: Arts)
}

class CoverWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val art = minOf(size.width, size.height) * 0.74f
        Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(look.surface).clickable(openApp(WidgetOpen.MUSIC)), contentAlignment = Alignment.Center) {
            Image(arts.get("cookie"), state.title, GlanceModifier.size(art), contentScale = ContentScale.Fit)
            Box(GlanceModifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.BottomStart) {
                CircleButton(R.drawable.widget_cast, openApp(WidgetOpen.PLAY_ON), look.surface2, look.text, 38.dp, 17.dp)
            }
            Box(GlanceModifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.BottomEnd) {
                PlayPill(state, look, 50.dp, 50.dp, 18.dp)
            }
        }
    }
}

class CoverWideWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val art = size.height - 28.dp
        Row(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(look.surface).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(arts.get("cookie"), state.title, GlanceModifier.size(art).clickable(openApp(WidgetOpen.MUSIC)), contentScale = ContentScale.Fit)
            Spacer(GlanceModifier.width(14.dp))
            Column(GlanceModifier.fillMaxHeight().defaultWeight()) {
                OutputChip(state, look)
                Spacer(GlanceModifier.height(8.dp))
                Label(state.title, look.text, 17.sp, bold = true)
                Label(state.artist, look.muted, 13.sp)
                Spacer(GlanceModifier.defaultWeight())
                Image(arts.get("wave"), null, GlanceModifier.fillMaxWidth().height(16.dp), contentScale = ContentScale.FillBounds)
                Spacer(GlanceModifier.height(10.dp))
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    CircleButton(R.drawable.widget_previous, command(MediaCommand.PREVIOUS), look.surface2, look.text, 40.dp, 17.dp)
                    Spacer(GlanceModifier.defaultWeight())
                    PlayPill(state, look, 60.dp, 44.dp, 16.dp)
                    Spacer(GlanceModifier.defaultWeight())
                    CircleButton(R.drawable.widget_next, command(MediaCommand.NEXT), look.surface2, look.text, 40.dp, 17.dp)
                }
            }
        }
    }
}

class TurntableWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val disc = minOf(size.width, size.height) * 0.82f
        Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(look.surface).clickable(openApp(WidgetOpen.MUSIC))) {
            Box(GlanceModifier.fillMaxSize().padding(start = 6.dp, top = 6.dp), contentAlignment = Alignment.TopStart) {
                Image(arts.get(if (state.playing) "turntable_on" else "turntable_off"), state.title, GlanceModifier.size(disc), contentScale = ContentScale.Fit)
            }
            Box(GlanceModifier.fillMaxSize().padding(10.dp), contentAlignment = Alignment.TopEnd) {
                Icon(outputIcon(state.outputKind), look.muted, 16.dp, GlanceModifier.clickable(openApp(WidgetOpen.PLAY_ON)))
            }
            Row(GlanceModifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.Bottom) {
                Column(GlanceModifier.defaultWeight()) {
                    Label(state.title, look.text, 13.sp, bold = true)
                    Label(state.artist, look.muted, 11.sp)
                }
                CircleButton(playIcon(state), command(MediaCommand.TOGGLE), look.accentColor, look.onAccent, 34.dp, 15.dp)
            }
        }
    }
}

class SleeveWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val h = size.height - 28.dp
        Row(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(look.surface).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(arts.get(if (state.playing) "sleeve_on" else "sleeve_off"), state.title, GlanceModifier.width(h * 1.55f).height(h).clickable(openApp(WidgetOpen.MUSIC)), contentScale = ContentScale.Fit)
            Spacer(GlanceModifier.width(12.dp))
            Column(GlanceModifier.fillMaxHeight().defaultWeight()) {
                OutputChip(state, look)
                Spacer(GlanceModifier.height(8.dp))
                Label(state.title, look.text, 15.sp, bold = true)
                Label(state.artist, look.muted, 12.sp)
                Spacer(GlanceModifier.defaultWeight())
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(R.drawable.widget_previous, look.text, 20.dp, GlanceModifier.clickable(command(MediaCommand.PREVIOUS)))
                    Spacer(GlanceModifier.defaultWeight())
                    CircleButton(playIcon(state), command(MediaCommand.TOGGLE), look.accentColor, look.onAccent, 36.dp, 16.dp)
                    Spacer(GlanceModifier.defaultWeight())
                    Icon(R.drawable.widget_next, look.text, 20.dp, GlanceModifier.clickable(command(MediaCommand.NEXT)))
                }
            }
        }
    }
}

class CassetteWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val body = ColorProvider(Color(0xFFE9E4DA), Color(0xFF26272B))
        val key = ColorProvider(Color(0xFFFFFFFF), Color(0xFF34353A))
        val keyText = ColorProvider(Color(0xFF333333), Color(0xFFE4E4E7))
        Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(body).padding(10.dp)) {
            Image(arts.get("cassette"), state.title, GlanceModifier.fillMaxWidth().defaultWeight().cornerRadius(10.dp).clickable(openApp(WidgetOpen.MUSIC)), contentScale = ContentScale.Fit)
            Spacer(GlanceModifier.height(8.dp))
            Row(GlanceModifier.fillMaxWidth().height(36.dp)) {
                Key(R.drawable.widget_previous, null, command(MediaCommand.PREVIOUS), key, keyText, GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                Key(playIcon(state), null, command(MediaCommand.TOGGLE), look.accentColor, look.onAccent, GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                Key(R.drawable.widget_next, null, command(MediaCommand.NEXT), key, keyText, GlanceModifier.defaultWeight())
                Spacer(GlanceModifier.width(6.dp))
                Key(outputIcon(state.outputKind), state.output, openApp(WidgetOpen.PLAY_ON), key, keyText, GlanceModifier.defaultWeight())
            }
        }
    }

    @Composable
    private fun Key(icon: Int, label: String?, action: Action, bg: UnitColor, fg: UnitColor, modifier: GlanceModifier) {
        Row(modifier.fillMaxHeight().cornerRadius(8.dp).background(bg).clickable(action), verticalAlignment = Alignment.CenterVertically, horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, fg, 15.dp)
            if (label != null) {
                Spacer(GlanceModifier.width(4.dp))
                Label(label, fg, 11.sp, bold = true)
            }
        }
    }
}

class WheelWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val body = ColorProvider(Color(0xFFE9E9ED), Color(0xFF222226))
        val wheel = ColorProvider(Color(0xFFFFFFFF), Color(0xFF3A3A3E))
        val hub = ColorProvider(Color(0xFFE4E4E8), Color(0xFF26262A))
        val d = minOf(size.width - 24.dp, size.height - 70.dp).coerceAtLeast(60.dp)
        Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).background(body).padding(horizontal = 12.dp, vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(GlanceModifier.fillMaxWidth().height(46.dp).cornerRadius(7.dp).background(look.surface).padding(horizontal = 7.dp).clickable(openApp(WidgetOpen.MUSIC)), verticalAlignment = Alignment.CenterVertically) {
                Image(arts.get("art"), null, GlanceModifier.size(30.dp).cornerRadius(5.dp), contentScale = ContentScale.Crop)
                Spacer(GlanceModifier.width(7.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Label(state.title, look.text, 11.sp, bold = true)
                    Label(state.artist, look.muted, 10.sp)
                    LinearProgressIndicator(state.fraction, GlanceModifier.fillMaxWidth().height(3.dp), look.accentColor, look.surface2)
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Box(GlanceModifier.size(d).cornerRadius(d / 2).background(wheel)) {
                Box(GlanceModifier.fillMaxSize().padding(top = 5.dp), contentAlignment = Alignment.TopCenter) { Icon(outputIcon(state.outputKind), look.accentColor, 13.dp, GlanceModifier.clickable(openApp(WidgetOpen.PLAY_ON))) }
                Box(GlanceModifier.fillMaxSize().padding(start = 7.dp), contentAlignment = Alignment.CenterStart) { Icon(R.drawable.widget_previous, look.muted, 13.dp, GlanceModifier.clickable(command(MediaCommand.PREVIOUS))) }
                Box(GlanceModifier.fillMaxSize().padding(end = 7.dp), contentAlignment = Alignment.CenterEnd) { Icon(R.drawable.widget_next, look.muted, 13.dp, GlanceModifier.clickable(command(MediaCommand.NEXT))) }
                Box(GlanceModifier.fillMaxSize().padding(bottom = 5.dp), contentAlignment = Alignment.BottomCenter) { Icon(playIcon(state), look.muted, 13.dp, GlanceModifier.clickable(command(MediaCommand.TOGGLE))) }
                Box(GlanceModifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(GlanceModifier.size(d * 0.4f).cornerRadius(d * 0.2f).background(hub).clickable(command(MediaCommand.TOGGLE))) {}
                }
            }
            Spacer(GlanceModifier.defaultWeight())
        }
    }
}

class BigTypeWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val bars = if (state.playing) listOf(12, 20, 28, 16, 30, 22, 13, 24, 17, 10) else listOf(6, 8, 10, 7, 11, 9, 6, 10, 8, 5)
        Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(look.surface).padding(14.dp).clickable(openApp(WidgetOpen.MUSIC))) {
            Row(GlanceModifier.height(30.dp), verticalAlignment = Alignment.Bottom) {
                bars.forEach { h ->
                    Box(GlanceModifier.width(5.dp).height(h.dp).cornerRadius(3.dp).background(look.accentColor)) {}
                    Spacer(GlanceModifier.width(3.dp))
                }
            }
            Spacer(GlanceModifier.defaultWeight())
            Label(state.title, look.text, 20.sp, bold = true, lines = 2)
            Label(state.artist, look.muted, 13.sp)
            Spacer(GlanceModifier.height(8.dp))
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(R.drawable.widget_cast, openApp(WidgetOpen.PLAY_ON), look.surface2, look.text, 36.dp, 16.dp)
                Spacer(GlanceModifier.width(6.dp))
                Box(GlanceModifier.defaultWeight().height(36.dp).cornerRadius(14.dp).background(look.accentColor).clickable(command(MediaCommand.TOGGLE)), contentAlignment = Alignment.Center) {
                    Icon(playIcon(state), look.onAccent, 16.dp)
                }
            }
        }
    }
}

class LyricsWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        Box(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(24.dp).clickable(openApp(WidgetOpen.MUSIC))) {
            Image(arts.get("lyrics_bg"), null, GlanceModifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
            Column(GlanceModifier.fillMaxSize().padding(14.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Image(arts.get("art"), null, GlanceModifier.size(26.dp).cornerRadius(6.dp), contentScale = ContentScale.Crop)
                    Spacer(GlanceModifier.width(8.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Label(state.title, look.white, 12.sp, bold = true)
                        Label(state.artist, look.whiteSoft, 11.sp)
                    }
                    CircleButton(outputIcon(state.outputKind), openApp(WidgetOpen.PLAY_ON), look.glass, look.white, 28.dp, 13.dp)
                }
                Spacer(GlanceModifier.height(10.dp))
                if (state.lyric.isBlank() && state.lyricAfter.isBlank()) {
                    Label("No lyrics for this song", look.white, 17.sp, bold = true)
                    Label("Put an .lrc file with the same name next to it", look.whiteSoft, 12.sp, lines = 2)
                } else {
                    if (state.lyricBefore.isNotBlank()) Label(state.lyricBefore, look.whiteSoft, 13.sp)
                    Label(state.lyric.ifBlank { "♪" }, look.white, 19.sp, bold = true, lines = 2)
                    if (state.lyricAfter.isNotBlank()) Label(state.lyricAfter, look.whiteSoft, 13.sp)
                }
            }
        }
    }
}

class PlayOnWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(look.surface).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 8.dp)) {
            Row(GlanceModifier.fillMaxWidth().clickable(openApp(WidgetOpen.PLAY_ON)), verticalAlignment = Alignment.CenterVertically) {
                Label("Play on", look.text, 15.sp, bold = true)
                Spacer(GlanceModifier.width(8.dp))
                Label(listOf(state.title, state.artist).filter { it.isNotBlank() }.joinToString(" · "), look.muted, 12.sp, modifier = GlanceModifier.defaultWeight())
            }
            Spacer(GlanceModifier.height(4.dp))
            state.outputs.take(3).forEach { o ->
                Row(
                    GlanceModifier.fillMaxWidth().height(38.dp).cornerRadius(14.dp).background(if (o.active) look.accentSoft else UnitColor(Color.Transparent))
                        .padding(horizontal = 10.dp).clickable(output(o.id)),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(outputIcon(o.kind), if (o.active) look.accentColor else look.text, 18.dp)
                    Spacer(GlanceModifier.width(12.dp))
                    Label(o.name, if (o.active) look.accentColor else look.text, 14.sp, bold = o.active)
                    if (o.detail.isNotBlank()) Label(" · " + o.detail, look.muted, 12.sp)
                    Spacer(GlanceModifier.defaultWeight())
                    Box(GlanceModifier.size(20.dp).cornerRadius(10.dp).background(if (o.active) look.accentColor else look.muted), contentAlignment = Alignment.Center) {
                        Box(GlanceModifier.size(16.dp).cornerRadius(8.dp).background(look.surface), contentAlignment = Alignment.Center) {
                            if (o.active) Box(GlanceModifier.size(10.dp).cornerRadius(5.dp).background(look.accentColor)) {}
                        }
                    }
                }
                Spacer(GlanceModifier.height(2.dp))
            }
            if (state.outputs.size < 3) {
                Row(GlanceModifier.fillMaxWidth().height(38.dp).padding(horizontal = 10.dp).clickable(openApp(WidgetOpen.PLAY_ON)), verticalAlignment = Alignment.CenterVertically) {
                    Icon(R.drawable.widget_cast, look.accentColor, 18.dp)
                    Spacer(GlanceModifier.width(12.dp))
                    Label("Find speakers and TVs", look.accentColor, 14.sp)
                }
            }
        }
    }
}

class LargeWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val art = minOf(size.height * 0.36f, 150.dp)
        Column(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(28.dp).background(look.surface).padding(14.dp)) {
            Row(GlanceModifier.fillMaxWidth().height(art), verticalAlignment = Alignment.CenterVertically) {
                Image(arts.get("cookie"), state.title, GlanceModifier.size(art).clickable(openApp(WidgetOpen.MUSIC)), contentScale = ContentScale.Fit)
                Spacer(GlanceModifier.width(14.dp))
                Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                    OutputChip(state, look)
                    Spacer(GlanceModifier.height(8.dp))
                    Label(state.title, look.text, 17.sp, bold = true)
                    Label(listOf(state.artist, state.album).filter { it.isNotBlank() }.joinToString(" · "), look.muted, 13.sp)
                    Spacer(GlanceModifier.defaultWeight())
                    Image(arts.get("wave"), null, GlanceModifier.fillMaxWidth().height(16.dp), contentScale = ContentScale.FillBounds)
                }
            }
            Spacer(GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(R.drawable.widget_shuffle, look.muted, 18.dp, GlanceModifier.clickable(command(MediaCommand.SHUFFLE)))
                Spacer(GlanceModifier.defaultWeight())
                CircleButton(R.drawable.widget_previous, command(MediaCommand.PREVIOUS), look.surface2, look.text, 42.dp, 18.dp)
                Spacer(GlanceModifier.width(14.dp))
                PlayPill(state, look, 64.dp, 48.dp, 18.dp)
                Spacer(GlanceModifier.width(14.dp))
                CircleButton(R.drawable.widget_next, command(MediaCommand.NEXT), look.surface2, look.text, 42.dp, 18.dp)
                Spacer(GlanceModifier.defaultWeight())
                Icon(R.drawable.widget_repeat, look.muted, 18.dp, GlanceModifier.clickable(command(MediaCommand.REPEAT)))
            }
            Spacer(GlanceModifier.height(10.dp))
            Row(GlanceModifier.fillMaxWidth()) {
                state.outputs.take(3).forEachIndexed { i, o ->
                    if (i > 0) Spacer(GlanceModifier.width(6.dp))
                    Row(
                        GlanceModifier.defaultWeight().height(36.dp).cornerRadius(if (o.active) 18.dp else 12.dp).background(if (o.active) look.accentColor else look.surface2).clickable(output(o.id)),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Icon(outputIcon(o.kind), if (o.active) look.onAccent else look.text, 14.dp)
                        Spacer(GlanceModifier.width(5.dp))
                        Label(o.name, if (o.active) look.onAccent else look.text, 12.sp)
                    }
                }
            }
            if (state.upNext.isNotEmpty()) {
                Spacer(GlanceModifier.height(10.dp))
                Label("Up next", look.accentColor, 12.sp, bold = true)
                state.upNext.take(3).forEach { s ->
                    Row(GlanceModifier.fillMaxWidth().padding(vertical = 4.dp).clickable(command(MediaCommand.NEXT)), verticalAlignment = Alignment.CenterVertically) {
                        Box(GlanceModifier.size(28.dp).cornerRadius(10.dp).background(look.surface2), contentAlignment = Alignment.Center) { Icon(R.drawable.widget_music, look.muted, 14.dp) }
                        Spacer(GlanceModifier.width(10.dp))
                        Label(s.title, look.text, 13.sp, modifier = GlanceModifier.defaultWeight())
                        if (s.length.isNotBlank()) Label(s.length, look.muted, 11.sp)
                    }
                }
            }
        }
    }
}

class PillWidget : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, look: Look, arts: Arts) {
        val size = LocalSize.current
        val h = (size.height - 16.dp).coerceIn(40.dp, 56.dp)
        Row(GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(size.height / 2).background(look.surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(arts.get("circle"), state.title, GlanceModifier.size(h).clickable(openApp(WidgetOpen.MUSIC)), contentScale = ContentScale.Fit)
            Spacer(GlanceModifier.width(10.dp))
            Column(GlanceModifier.defaultWeight().clickable(openApp(WidgetOpen.MUSIC))) {
                Label(state.title, look.text, 15.sp, bold = true)
                Label(state.artist, look.muted, 12.sp)
            }
            CircleButton(R.drawable.widget_cast, openApp(WidgetOpen.PLAY_ON), look.accentSoft, look.accentColor, 40.dp, 18.dp)
            Spacer(GlanceModifier.width(8.dp))
            PlayPill(state, look, h, h, h / 2)
        }
    }
}

object Widgets {
    val VERSION = longPreferencesKey("version")

    val all: List<MountpointWidget> by lazy {
        listOf(CoverWidget(), CoverWideWidget(), TurntableWidget(), SleeveWidget(), CassetteWidget(), WheelWidget(), BigTypeWidget(), LyricsWidget(), PlayOnWidget(), LargeWidget(), PillWidget())
    }

    suspend fun refresh(context: Context, only: List<MountpointWidget> = all) {
        val manager = GlanceAppWidgetManager(context)
        val stamp = System.currentTimeMillis()
        for (widget in only) {
            val ids = runCatching { manager.getGlanceIds(widget.javaClass) }.getOrDefault(emptyList())
            for (id in ids) {
                runCatching {
                    updateAppWidgetState(context, id) { it[VERSION] = stamp }
                    widget.update(context, id)
                }
            }
        }
    }
}

class CoverReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CoverWidget() }
class CoverWideReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CoverWideWidget() }
class TurntableReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TurntableWidget() }
class SleeveReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = SleeveWidget() }
class CassetteReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = CassetteWidget() }
class WheelReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = WheelWidget() }
class BigTypeReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = BigTypeWidget() }
class LyricsReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LyricsWidget() }
class PlayOnReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = PlayOnWidget() }
class LargeReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = LargeWidget() }
class PillReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = PillWidget() }
