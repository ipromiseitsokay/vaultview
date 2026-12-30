package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.dp
import com.vaultview.app.Controls
import kotlinx.coroutines.delay

/** True on wide screens (landscape handhelds like the Retroid Pocket, tablets). */
val LocalWide = compositionLocalOf { false }

/**
 * Where the controller is: one solid yellow outline, on instantly. It's a plain draw node (no
 * animation, no recomposition), so moving across a big grid costs almost nothing.
 * Put it before `clip`/`clickable` so it sees that element's focus and draws outside the clip.
 */
fun Modifier.focusRing(shape: Shape = Corner, rail: Boolean = false): Modifier = this then RingElement(shape, rail)

private data class RingElement(val shape: Shape, val rail: Boolean) : ModifierNodeElement<RingNode>() {
    override fun create() = RingNode(shape, rail)
    override fun update(node: RingNode) { node.shape = shape; node.rail = rail }
}

internal class RingNode(var shape: Shape, var rail: Boolean) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, FocusRequesterModifierNode {
    /** Puts the highlight on this item, if it's still on screen. */
    fun take(): Boolean = isAttached && runCatching { requestFocus() }.getOrDefault(false)

    override fun onDetach() { Nav.gone(this) }

    private var on = false
    override fun onFocusEvent(focusState: FocusState) {
        if (focusState.isFocused != on) { on = focusState.isFocused; if (on) Nav.highlighted(this); invalidateDraw() }
    }
    override fun ContentDrawScope.draw() {
        drawContent()
        if (on) {
            val o = shape.createOutline(size, layoutDirection, this)
            drawOutline(o, Bg, style = Stroke(7.dp.toPx()))
            drawOutline(o, Accent, style = Stroke(3.dp.toPx()))
        }
    }
}

/** When someone is using buttons, put the highlight here as the screen opens. */
fun Modifier.initialFocus(delayMs: Long = 120, whileTyping: Boolean = false): Modifier = composed {
    val fr = remember { FocusRequester() }
    androidx.compose.runtime.DisposableEffect(Unit) { Nav.starts += fr; onDispose { Nav.starts -= fr } }
    val inPanel = LocalInPanel.current
    LaunchedEffect(Unit) {
        if (!Controls.usingController) return@LaunchedEffect
        delay(delayMs)
        if (inPanel || (Nav.landing && Nav.panels.isEmpty() && (whileTyping || !Typing.open))) Nav.exactly { fr.requestFocus() }
    }
    this.focusRequester(fr)
}

/** The end of a row is the end: pressing right there stays put instead of jumping to something far away. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.stopAtEnd(): Modifier = this.focusProperties {
    exit = { if (it == androidx.compose.ui.focus.FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default }
}.focusGroup()

/** A screen's main list: left from its edge goes to the side rail, right stops. */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.mainList(): Modifier = this.focusProperties {
    exit = {
        when {
            it == androidx.compose.ui.focus.FocusDirection.Right -> FocusRequester.Cancel
            it == androidx.compose.ui.focus.FocusDirection.Left && Nav.railShown -> Nav.rail
            else -> FocusRequester.Default
        }
    }
}.focusGroup()

/** Lets a row reach [amount] past its parent's side padding, so the highlight isn't clipped at the ends. */
fun Modifier.bleed(amount: androidx.compose.ui.unit.Dp): Modifier = this.layout { measurable, constraints ->
    val px = amount.roundToPx()
    val placeable = measurable.measure(if (constraints.hasBoundedWidth) constraints.copy(minWidth = constraints.minWidth + 2 * px, maxWidth = constraints.maxWidth + 2 * px) else constraints)
    layout(placeable.width - 2 * px, placeable.height) { placeable.place(-px, 0) }
}

/** Plain plate shown while something loads. */
fun Modifier.placeholder(): Modifier = this.background(PanelHi)

/** A game cartridge: rounded shell, a label window, and contacts at the bottom. */
val LibraryIcon: ImageVector by lazy {
    ImageVector.Builder("Library", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(
                "M6.5,2h11a2.5,2.5 0 0,1 2.5,2.5v13a2.5,2.5 0 0,1 -2.5,2.5h-1.5v2h-8v-2h-1.5a2.5,2.5 0 0,1 -2.5,-2.5v-13a2.5,2.5 0 0,1 2.5,-2.5z" +
                    "M7.5,5v7.5h9V5z" + "M9,16.5h1.5v2H9z M11.25,16.5h1.5v2h-1.5z M13.5,16.5H15v2h-1.5z"
            ).toNodes(),
            fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        )
        .build()
}

/** Browse: a 2x2 of rounded tiles, one of them a disc. */
val BrowseIcon: ImageVector by lazy {
    ImageVector.Builder("Browse", 24.dp, 24.dp, 24f, 24f)
        .addPath(
            PathParser().parsePathString(
                "M5,3h4a2,2 0 0,1 2,2v4a2,2 0 0,1 -2,2h-4a2,2 0 0,1 -2,-2v-4a2,2 0 0,1 2,-2z" +
                    "M15,3h4a2,2 0 0,1 2,2v4a2,2 0 0,1 -2,2h-4a2,2 0 0,1 -2,-2v-4a2,2 0 0,1 2,-2z" +
                    "M5,13h4a2,2 0 0,1 2,2v4a2,2 0 0,1 -2,2h-4a2,2 0 0,1 -2,-2v-4a2,2 0 0,1 2,-2z" +
                    "M17,13a4,4 0 1,1 0,8a4,4 0 1,1 0,-8z M17,15.75a1.25,1.25 0 1,0 0,2.5a1.25,1.25 0 1,0 0,-2.5z"
            ).toNodes(),
            fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
        )
        .build()
}

/** Material "download" glyph (arrow into a tray); the core icon set doesn't include it. */
val DownloadIcon: ImageVector by lazy {
    ImageVector.Builder("Download", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString("M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z").toNodes(), fill = SolidColor(Color.Black))
        .build()
}

/**
 * Header that tucks away while scrolling down and returns when scrolling back up (or at the top).
 * Follows the grid's position, so it works for touch, D-pad and stick alike.
 */
@androidx.compose.runtime.Composable
fun rememberHeaderVisible(state: androidx.compose.foundation.lazy.grid.LazyGridState): Boolean {
    var visible by remember { mutableStateOf(true) }
    LaunchedEffect(state) {
        var anchor = 0L
        androidx.compose.runtime.snapshotFlow { state.firstVisibleItemIndex.toLong() * 100_000 + state.firstVisibleItemScrollOffset }
            .collect { pos ->
                // While shown, remember the highest point reached and hide after moving 80px down from it;
                // while hidden, remember the lowest point and show again after moving 80px back up.
                when {
                    state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset < 60 -> { visible = true; anchor = pos }
                    visible -> if (pos > anchor + 80) { visible = false; anchor = pos } else anchor = minOf(anchor, pos)
                    else -> if (pos < anchor - 80) { visible = true; anchor = pos } else anchor = maxOf(anchor, pos)
                }
            }
    }
    return visible
}
