package com.vaultview.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.vaultview.app.Controls

/**
 * Where the controller should go. Compose drops its highlight after a touch, so the activity asks this
 * to put it back, and side panels register here so the highlight can't wander behind them.
 */
@OptIn(ExperimentalComposeUiApi::class)
object Nav {
    /** Something on the main screen currently has the highlight. */
    var hasFocus = false
    var content: FocusRequester? = null
    val panels = mutableStateListOf<PanelEntry>()

    /** Puts the highlight on the front-most panel, or back where it was on the screen. */
    fun reclaim(): Boolean {
        val panel = panels.lastOrNull()
        // Best first: the item that had it, then the screen's own starting point, then anything on screen.
        // (Just asking the screen would pick its first control, which is usually the Back arrow.)
        entering = true // asking for one exact item, so don't redirect
        val back = try { (if (panel != null) lastInPanel else lastOnScreen)?.take() == true } finally { entering = false }
        if (back) return true
        if (panel != null) return runCatching { panel.focus.requestFocus(); true }.getOrDefault(false)
        // A tab was the last thing chosen (by touch, say): start there, not on the first game.
        if (tabbed && exactly { rail.requestFocus() } && hasFocus) return true
        starts.asReversed().forEach { s -> if (exactly { s.requestFocus() } && hasFocus) return true }
        return runCatching { content?.requestFocus(); content != null }.getOrDefault(false)
    }

    /** The highlighted item on the main screen, and on the front-most panel. */
    internal var lastOnScreen: RingNode? = null
    internal var lastInPanel: RingNode? = null
    /**
     * Whether a screen may pull the highlight to its starting point. True after opening a page, or when
     * the highlighted item itself goes away. False once someone moves or picks a tab: from then on the
     * highlight stays where they left it, however late the games arrive.
     */
    var landing = true
    /** The last choice was a tab on the rail. */
    var tabbed = false
    /** The highlight is on the side rail. */
    val onRail get() = lastOnScreen?.rail == true
    /** A page was opened on purpose, so the highlight should go into it. */
    fun land() { landing = true; tabbed = false; if (onRail) lastOnScreen = null }
    fun stay() { landing = false; tabbed = true }
    internal fun gone(n: RingNode) { if (lastOnScreen === n && !n.rail) landing = true }

    internal var returnTo: RingNode? = null
    /** While Android hands the highlight to whatever comes first, which isn't anyone's choice. */
    var settling = false
    internal fun highlighted(n: RingNode) { if (settling) return; if (panels.isNotEmpty()) lastInPanel = n else { lastOnScreen = n; if (!n.rail) { lastInContent = n; tabbed = false } } }

    /** The last highlighted item that isn't on the side rail, for coming back from the rail. */
    private var lastInContent: RingNode? = null
    private var entering = false
    /** Runs a request for one particular item, without [enter] redirecting it. */
    fun exactly(request: () -> Unit): Boolean {
        entering = true
        return try { runCatching(request).isSuccess } finally { entering = false }
    }
    /** Entering the screen area: go to the exact item last used there. (Compose's focusRestorer only knows the outer list.) */
    fun enter(): FocusRequester {
        if (entering) return FocusRequester.Default
        entering = true
        return try {
            // Ask for the item here rather than handing it to Compose, which crashes the app if it's not on screen yet.
            if (lastInContent?.take() == true || starts.asReversed().any { s -> runCatching { s.requestFocus() }.isSuccess }) FocusRequester.Cancel
            else FocusRequester.Default
        } finally { entering = false }
    }

    /** The current tab on the side rail, where pressing left from a list goes. */
    val rail = FocusRequester()
    var railShown = false

    /** Where each open screen likes to start, newest last. Filled by [initialFocus]. */
    val starts = mutableListOf<FocusRequester>()
}

@OptIn(ExperimentalComposeUiApi::class)
class PanelEntry internal constructor(val focus: FocusRequester, internal val cameFrom: RingNode?, val dismiss: () -> Unit, val content: @Composable () -> Unit)

/**
 * A panel that slides in from the right, inside the app's own window. Android's pop-up sheets are
 * separate windows: they brought the navigation bar back, handled the controller differently and
 * couldn't be followed by a second screen.
 */
@Composable
fun SidePanel(onDismiss: () -> Unit, title: String, width: Dp = 560.dp, content: @Composable ColumnScope.() -> Unit) {
    val dismiss by rememberUpdatedState(onDismiss)
    val body by rememberUpdatedState(content)
    val heading by rememberUpdatedState(title)
    DisposableEffect(Unit) {
        val fr = FocusRequester()
        val from = if (Nav.panels.isEmpty()) Nav.lastOnScreen else Nav.lastInPanel
        val entry = PanelEntry(fr, from, { dismiss() }) { PanelFrame(fr, heading, width, { dismiss() }) { body() } }
        Nav.lastInPanel = null
        Nav.panels += entry
        onDispose {
            Nav.panels -= entry
            Nav.returnTo = entry.cameFrom
        }
    }
}

/** Inside a side panel, as opposed to the screen behind it. */
val LocalInPanel = compositionLocalOf { false }

/** Draws whatever panels are open. Lives once, above the app's screens. */
@Composable
fun PanelHost() {
    Nav.panels.forEach { key(it) { it.content() } }
    val count = Nav.panels.size
    var before by remember { mutableIntStateOf(0) }
    LaunchedEffect(count) {
        // A panel closed: give the highlight back to whatever it was on.
        if (count < before && Controls.usingController) {
            withFrameNanos { }
            // Compose has already moved the highlight to the first thing it found; go back to the real one.
            if (Nav.panels.isEmpty()) { Nav.lastInPanel = null; Nav.lastOnScreen = Nav.returnTo } else Nav.lastInPanel = Nav.returnTo
            Nav.returnTo = null
            Nav.reclaim()
        }
        before = count
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun PanelFrame(focus: FocusRequester, title: String, width: Dp, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val slide = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        if (Controls.usingController) runCatching { focus.requestFocus() }
        slide.animateTo(0f, tween(160))
    }
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.fillMaxSize().graphicsLayer { alpha = 1f - slide.value }.background(Color.Black.copy(alpha = 0.6f))
                .focusProperties { canFocus = false }
                .clickable(remember { MutableInteractionSource() }, null, onClick = onDismiss)
        )
        val wide = LocalWide.current
        Column(
            Modifier.align(if (wide) Alignment.CenterEnd else Alignment.BottomCenter)
                .then(if (wide) Modifier.width(width).fillMaxHeight() else Modifier.fillMaxWidth().fillMaxHeight(0.86f))
                .graphicsLayer { if (wide) translationX = slide.value * size.width * 0.25f else translationY = slide.value * size.height * 0.25f; alpha = 1f - slide.value }
                .background(Panel)
                // Swallow touches so they don't reach the screen behind.
                .clickable(remember { MutableInteractionSource() }, null, enabled = false) {}
                .focusProperties { exit = { FocusRequester.Cancel } }
                .focusRequester(focus).focusGroup(),
        ) { CompositionLocalProvider(LocalInPanel provides true) {
            Row(Modifier.padding(start = 20.dp, end = 10.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                // Touch only: the controller uses B.
                IconPlate(Icons.Filled.Close, "Close", onDismiss, Modifier.focusProperties { canFocus = false })
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 6.dp, bottom = 20.dp), content = content)
        } }
    }
}
