package dev.xyzlab.mountpoint.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

data class Hinge(val top: Float, val bottom: Float)

@Composable
fun tabletopHinge(): Hinge? {
    val posture = currentWindowAdaptiveInfo().windowPosture
    if (!posture.isTabletop) return null
    val h = posture.hingeList.firstOrNull { !it.isVertical } ?: return null
    return Hinge(h.bounds.top, h.bounds.bottom)
}

@Composable
fun TabletopLayout(
    hinge: Hinge,
    modifier: Modifier = Modifier,
    top: @Composable BoxScope.() -> Unit,
    bottom: @Composable ColumnScope.() -> Unit,
) {
    var origin by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val above: Dp = with(density) { (hinge.top - origin).coerceAtLeast(0f).toDp() }
    val gap: Dp = with(density) { (hinge.bottom - hinge.top).coerceAtLeast(0f).toDp() }
    Column(modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow().y }) {
        Box(Modifier.fillMaxWidth().height(above.coerceAtLeast(120.dp)), content = top)
        Spacer(Modifier.height(gap))
        Column(Modifier.fillMaxWidth().weight(1f), content = bottom)
    }
}
