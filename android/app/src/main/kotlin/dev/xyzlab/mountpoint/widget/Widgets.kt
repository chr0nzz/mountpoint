package dev.xyzlab.mountpoint.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.components.CircleIconButton
import androidx.glance.appwidget.components.Scaffold
import androidx.glance.appwidget.components.SquareIconButton
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.lazy.items
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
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
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import dev.xyzlab.mountpoint.R

object Widgets {
    val VERSION = longPreferencesKey("version")

    val all: List<MountpointWidget> by lazy { listOf(NowPlayingSmall(), NowPlayingWide(), NowPlayingLarge()) }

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

fun command(name: String): Action = actionRunCallback<MediaCommand>(actionParametersOf(MediaCommand.KEY to name))

@Composable
fun openApp(what: String): Action = actionStartActivity(WidgetOpen.intent(LocalContext.current, what))

fun playIcon(state: WidgetState) = if (state.playing) R.drawable.widget_pause else R.drawable.widget_play

fun outputIcon(kind: String) = when (kind) {
    "tv" -> R.drawable.widget_tv
    "speaker" -> R.drawable.widget_speaker
    else -> R.drawable.widget_cast
}

fun clock(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

@Composable
fun Label(text: String, color: ColorProvider, size: TextUnit, medium: Boolean = false, lines: Int = 1, modifier: GlanceModifier = GlanceModifier) {
    Text(text, modifier, TextStyle(color = color, fontSize = size, fontWeight = if (medium) FontWeight.Medium else FontWeight.Normal), maxLines = lines)
}

@Composable
fun Art(art: ImageProvider?, size: Dp, radius: Dp, modifier: GlanceModifier = GlanceModifier) {
    val base = modifier.size(size).cornerRadius(radius)
    if (art != null) {
        Image(art, null, base, contentScale = ContentScale.Crop)
    } else {
        Box(base.background(GlanceTheme.colors.secondaryContainer), contentAlignment = Alignment.Center) {
            Image(
                ImageProvider(R.drawable.widget_music),
                null,
                GlanceModifier.size(size * 0.42f),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSecondaryContainer),
            )
        }
    }
}

@Composable
fun PlayButton(state: WidgetState, size: Dp, square: Boolean) {
    val label = if (state.playing) "Pause" else "Play"
    val icon = ImageProvider(playIcon(state))
    val modifier = GlanceModifier.size(size)
    if (square) {
        SquareIconButton(icon, label, command(MediaCommand.TOGGLE), modifier, backgroundColor = GlanceTheme.colors.primary, contentColor = GlanceTheme.colors.onPrimary)
    } else {
        CircleIconButton(icon, label, command(MediaCommand.TOGGLE), modifier, backgroundColor = GlanceTheme.colors.primary, contentColor = GlanceTheme.colors.onPrimary)
    }
}

@Composable
fun PlainButton(res: Int, label: String, action: Action, size: Dp = 44.dp) {
    CircleIconButton(ImageProvider(res), label, action, GlanceModifier.size(size), backgroundColor = null, contentColor = GlanceTheme.colors.onSurfaceVariant)
}

@Composable
fun Heart(state: WidgetState, size: Dp = 44.dp) {
    if (state.song.isEmpty() || state.book) return
    CircleIconButton(
        ImageProvider(if (state.favorite) R.drawable.widget_heart_filled else R.drawable.widget_heart),
        if (state.favorite) "Remove from favourite songs" else "Add to favourite songs",
        actionRunCallback<FavoriteCommand>(),
        GlanceModifier.size(size),
        backgroundColor = null,
        contentColor = if (state.favorite) GlanceTheme.colors.primary else GlanceTheme.colors.onSurfaceVariant,
    )
}

@Composable
fun Progress(state: WidgetState, modifier: GlanceModifier = GlanceModifier) {
    LinearProgressIndicator(
        progress = state.fraction,
        modifier = modifier.fillMaxWidth().height(4.dp).cornerRadius(2.dp),
        color = GlanceTheme.colors.primary,
        backgroundColor = GlanceTheme.colors.surfaceVariant,
    )
}

@Composable
fun Where(state: WidgetState) {
    if (state.outputKind == "phone") return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(ImageProvider(outputIcon(state.outputKind)), null, GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
        Spacer(GlanceModifier.width(4.dp))
        Label(state.output, GlanceTheme.colors.primary, 12.sp, medium = true)
    }
}

@Composable
fun Empty(compact: Boolean) {
    Column(
        GlanceModifier.fillMaxSize().clickable(openApp(WidgetOpen.MUSIC)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Art(null, if (compact) 48.dp else 56.dp, 16.dp)
        Spacer(GlanceModifier.height(10.dp))
        Label("Nothing playing", GlanceTheme.colors.onSurface, 14.sp, medium = true)
        if (!compact) Label("Open Mountpoint to play music", GlanceTheme.colors.onSurfaceVariant, 12.sp)
    }
}

abstract class MountpointWidget : GlanceAppWidget() {
    override val sizeMode: SizeMode = SizeMode.Exact
    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val version = currentState(Widgets.VERSION) ?: 0L
            val state = remember(version) { WidgetStore.read(context) }
            val art = remember(version) { WidgetStore.art(context)?.let { ImageProvider(it) } }
            Body(state, art)
        }
    }

    override suspend fun providePreview(context: Context, widgetCategory: Int) {
        val art = WidgetArt.sample(context)?.let { ImageProvider(it) }
        provideContent { Body(WidgetState.sample, art) }
    }

    @Composable
    private fun Body(state: WidgetState, art: ImageProvider?) {
        GlanceTheme {
            Scaffold(horizontalPadding = 0.dp) {
                Box(GlanceModifier.fillMaxSize().padding(padding)) {
                    if (state.hasMedia) Content(state, art) else Empty(LocalSize.current.height < 160.dp)
                }
            }
        }
    }

    open val padding: Dp = 14.dp

    @Composable
    abstract fun Content(state: WidgetState, art: ImageProvider?)
}

class NowPlayingSmall : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, art: ImageProvider?) {
        Column(GlanceModifier.fillMaxSize().clickable(openApp(WidgetOpen.MUSIC))) {
            Row(GlanceModifier.fillMaxWidth()) {
                Art(art, 64.dp, 14.dp)
                Spacer(GlanceModifier.defaultWeight())
                PlayButton(state, 48.dp, square = false)
            }
            Spacer(GlanceModifier.defaultWeight())
            Where(state)
            Label(state.title, GlanceTheme.colors.onSurface, 15.sp, medium = true)
            Label(state.artist.ifEmpty { state.album }, GlanceTheme.colors.onSurfaceVariant, 13.sp)
        }
    }
}

class NowPlayingWide : MountpointWidget() {
    @Composable
    override fun Content(state: WidgetState, art: ImageProvider?) {
        val side = (LocalSize.current.height - padding * 2).coerceIn(64.dp, 132.dp)
        Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Art(art, side, 16.dp, GlanceModifier.clickable(openApp(WidgetOpen.MUSIC)))
            Spacer(GlanceModifier.width(14.dp))
            Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
                Column(GlanceModifier.fillMaxWidth().clickable(openApp(WidgetOpen.MUSIC))) {
                    Label(state.title, GlanceTheme.colors.onSurface, 16.sp, medium = true)
                    Label(state.artist.ifEmpty { state.album }, GlanceTheme.colors.onSurfaceVariant, 13.sp)
                    Where(state)
                }
                Spacer(GlanceModifier.defaultWeight())
                Progress(state)
                Spacer(GlanceModifier.height(6.dp))
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    PlainButton(if (state.book) R.drawable.widget_skip_back else R.drawable.widget_previous, if (state.book) "Back 15 seconds" else "Previous", command(MediaCommand.PREVIOUS), 32.dp)
                    PlayButton(state, 44.dp, square = true)
                    PlainButton(if (state.book) R.drawable.widget_skip_fwd else R.drawable.widget_next, if (state.book) "Forward 30 seconds" else "Next", command(MediaCommand.NEXT), 32.dp)
                    Spacer(GlanceModifier.defaultWeight())
                    Heart(state, 32.dp)
                    PlainButton(outputIcon(state.outputKind), "Play on", openApp(WidgetOpen.PLAY_ON), 32.dp)
                }
            }
        }
    }
}

class NowPlayingLarge : MountpointWidget() {
    override val padding: Dp = 16.dp

    @Composable
    override fun Content(state: WidgetState, art: ImageProvider?) {
        Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth().clickable(openApp(WidgetOpen.MUSIC)), verticalAlignment = Alignment.CenterVertically) {
                Art(art, 96.dp, 18.dp)
                Spacer(GlanceModifier.width(14.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Label(state.title, GlanceTheme.colors.onSurface, 18.sp, medium = true, lines = 2)
                    Label(state.artist, GlanceTheme.colors.onSurfaceVariant, 14.sp)
                    if (state.album.isNotEmpty()) Label(state.album, GlanceTheme.colors.onSurfaceVariant, 13.sp)
                }
            }
            Column(GlanceModifier.fillMaxWidth().padding(top = 14.dp)) {
                Progress(state)
                Row(GlanceModifier.fillMaxWidth().padding(top = 4.dp)) {
                    Label(clock(state.positionMs), GlanceTheme.colors.onSurfaceVariant, 11.sp)
                    Spacer(GlanceModifier.defaultWeight())
                    Label(clock(state.durationMs), GlanceTheme.colors.onSurfaceVariant, 11.sp)
                }
            }
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Heart(state, 48.dp)
                Spacer(GlanceModifier.defaultWeight())
                PlainButton(if (state.book) R.drawable.widget_skip_back else R.drawable.widget_previous, if (state.book) "Back 15 seconds" else "Previous", command(MediaCommand.PREVIOUS), 52.dp)
                Spacer(GlanceModifier.width(8.dp))
                PlayButton(state, 60.dp, square = true)
                Spacer(GlanceModifier.width(8.dp))
                PlainButton(if (state.book) R.drawable.widget_skip_fwd else R.drawable.widget_next, if (state.book) "Forward 30 seconds" else "Next", command(MediaCommand.NEXT), 52.dp)
                Spacer(GlanceModifier.defaultWeight())
                PlainButton(outputIcon(state.outputKind), "Play on", openApp(WidgetOpen.PLAY_ON), 48.dp)
            }
            if (state.upNext.isNotEmpty()) {
                Label("Up next", GlanceTheme.colors.primary, 12.sp, medium = true, modifier = GlanceModifier.padding(top = 8.dp, bottom = 2.dp))
                LazyColumn(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    items(state.upNext.withIndex().toList(), itemId = { it.index.toLong() }) { (_, n) ->
                        Row(
                            GlanceModifier.fillMaxWidth().cornerRadius(12.dp)
                                .clickable(actionRunCallback<MediaCommand>(actionParametersOf(MediaCommand.KEY to MediaCommand.JUMP, MediaCommand.ITEM to n.id)))
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Label(n.title, GlanceTheme.colors.onSurface, 14.sp, modifier = GlanceModifier.defaultWeight())
                            if (n.length.isNotEmpty()) Label(n.length, GlanceTheme.colors.onSurfaceVariant, 12.sp)
                        }
                    }
                }
                Spacer(GlanceModifier.height(8.dp))
            } else {
                Spacer(GlanceModifier.defaultWeight())
            }
        }
    }
}

class CoverReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = NowPlayingSmall() }
class CoverWideReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = NowPlayingWide() }
class LargeReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = NowPlayingLarge() }
