package com.vaultview.app.ui

import android.app.Activity
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultview.app.Controls
import com.vaultview.app.MainActivity
import com.vaultview.app.Sfx
import com.vaultview.app.data.CrashLog
import com.vaultview.app.data.DownloadState
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Favorites
import com.vaultview.app.data.Game
import com.vaultview.app.data.Library
import com.vaultview.app.data.Playtime
import com.vaultview.app.data.Settings

/*
 * Second-screen deck for dual-screen handhelds such as the AYN Thor. The big screen keeps the box art
 * and browsing; the small touchscreen gets the buttons you'd otherwise reach for.
 *
 * It's a second Activity on the other display (Android 13 won't put a Presentation on a built-in
 * display). Its window has to be able to take focus: Android makes a screen the active one when it's
 * touched or opened, and if nothing there accepts buttons, the next press waits five seconds and then
 * "VaultView isn't responding" comes up. So it accepts them, passes every press to the main screen,
 * and hands focus back.
 */

/** A game the main screen is showing, and what its main button does. */
data class DeckGame(val game: Game, val label: String, val detail: String? = null, val exact: String? = null, val action: (() -> Unit)?)

/** Letter jumps for the system screen. */
data class DeckLetters(val sections: List<String>, val current: String, val pick: (String) -> Unit)

/** What the screens publish for the deck. Everything runs on the main thread. */
object Deck {
    /** The second screen is showing. */
    var up by mutableStateOf(false)
    var ports by mutableStateOf(false)
    /** An open Library panel's game. */
    var sheet by mutableStateOf<DeckGame?>(null)
    /** The game page's game. */
    var page by mutableStateOf<DeckGame?>(null)
    var letters by mutableStateOf<DeckLetters?>(null)

    var onBack: () -> Unit = {}
    var onSearch: () -> Unit = {}
    var onSurprise: () -> Unit = {}
    var onResume: () -> Unit = {}
    var onMode: (Boolean) -> Unit = {}
    var onTab: (String) -> Unit = {}
}

/**
 * Opens and closes the deck. The main activity starting and stopping, screens switching on and off and
 * the setting changing can all overlap, so this keeps one answer to "should it be up?" and makes the
 * deck match it, instead of each event opening or closing on its own.
 */
object DeckController {
    private var deck: DeckActivity? = null
    private var owner: Activity? = null
    private var launchedAt = 0L
    private val main = Handler(Looper.getMainLooper())
    private var listening = false

    /** The display the app itself is on (a launcher like iiSU may not use display 0 for it). */
    @Suppress("DEPRECATION")
    private fun home(a: Activity): Display? = runCatching { if (Build.VERSION.SDK_INT >= 30) a.display else a.windowManager.defaultDisplay }.getOrNull()

    /**
     * Another switched-on, public display that isn't bigger than the app's own. If someone opens
     * VaultView on the Thor's small screen, the big one is left alone.
     */
    fun secondDisplay(context: Context): Display? = runCatching {
        val home = (context as? Activity)?.let(::home) ?: return@runCatching null
        fun area(d: Display) = d.mode.physicalWidth.toLong() * d.mode.physicalHeight
        context.getSystemService(DisplayManager::class.java).displays.firstOrNull {
            it.displayId != home.displayId && it.state == Display.STATE_ON && (it.flags and Display.FLAG_PRIVATE) == 0 && area(it) <= area(home)
        }
    }.getOrNull()

    fun show(activity: Activity) { owner = activity; listen(activity.applicationContext); settle() }

    fun hide() { owner = null; settle() }

    /** Makes the deck match what's wanted now. Safe to call at any time, any number of times. */
    fun settle() {
        val a = owner
        val target = if (a == null || a.isFinishing || !Settings.secondScreen) null else secondDisplay(a)
        val up = deck
        if (up != null && (target == null || up.displayIdNow() != target.displayId)) { deck = null; Deck.up = false; CrashLog.deckShowing = false; runCatching { up.finishAndRemoveTask() } }
        if (a == null || target == null || deck != null) return
        // One launch at a time: the activity needs a moment before it reports in.
        val now = android.os.SystemClock.uptimeMillis()
        if (now - launchedAt < 1500) { main.postDelayed(::settle, 1600 - (now - launchedAt)); return }
        launchedAt = now
        runCatching {
            a.startActivity(
                Intent(a, DeckActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                ActivityOptions.makeBasic().setLaunchDisplayId(target.displayId).toBundle(),
            )
        }.onFailure { launchedAt = 0 }
    }

    private fun listen(context: Context) {
        if (listening) return
        listening = true
        context.getSystemService(DisplayManager::class.java).registerDisplayListener(object : DisplayManager.DisplayListener {
            override fun onDisplayAdded(id: Int) = later()
            override fun onDisplayRemoved(id: Int) = later()
            override fun onDisplayChanged(id: Int) = later()
            private fun later() { main.removeCallbacks(settleLater); main.postDelayed(settleLater, 250) }
        }, main)
    }
    private val settleLater = Runnable { settle() }

    /**
     * Opening or touching the second screen can make Android treat it as the active one. Buttons still
     * work then (it passes them on), but menus on the main screen wouldn't get them, so bring the main
     * screen's activity forward again (the same one, not a copy). Never while a finger is down.
     */
    fun keepFocusOnMain() { main.removeCallbacks(refocus); main.postDelayed(refocus, 120); main.postDelayed(refocus, 600) }
    private val refocus = Runnable {
        val a = owner ?: return@Runnable
        if (a.isFinishing || a.isDestroyed || deck?.touching == true) return@Runnable
        if (deck?.hasWindowFocus() != true && anyFocus(a)) return@Runnable
        val d = home(a)?.displayId ?: return@Runnable
        runCatching {
            a.startActivity(
                Intent(a, a.javaClass).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION),
                ActivityOptions.makeBasic().setLaunchDisplayId(d).toBundle(),
            )
        }
    }

    /** Menus are windows of their own, so ask all of them, not just the main one. */
    private fun anyFocus(a: Activity) = a.hasWindowFocus() ||
        (Build.VERSION.SDK_INT >= 29 && android.view.inspector.WindowInspector.getGlobalWindowViews().any { it.hasWindowFocus() })

    internal fun attached(a: DeckActivity) {
        launchedAt = 0
        // Not wanted any more, or a duplicate: close it straight away.
        if (owner == null || !Settings.secondScreen || (deck != null && deck !== a)) { a.finishAndRemoveTask(); return }
        deck = a
        Deck.up = true
        CrashLog.deckShowing = true
        keepFocusOnMain()
    }

    internal fun detached(a: DeckActivity) { if (deck === a) { deck = null; Deck.up = false; CrashLog.deckShowing = false } }
}

class DeckActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Typing happens in the main window; never bring a keyboard up for this one.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN)
        window.decorView.isSoundEffectsEnabled = false
        setContent { VaultTheme { CompositionLocalProvider(LocalContentColor provides Ink) { DeckScreen() } } }
        applyFullscreen()
        DeckController.attached(this)
    }

    @Suppress("DEPRECATION")
    fun displayIdNow(): Int = runCatching { if (Build.VERSION.SDK_INT >= 30) display!!.displayId else windowManager.defaultDisplay.displayId }.getOrDefault(-1)

    override fun onResume() { super.onResume(); applyFullscreen() }
    override fun onDestroy() { DeckController.detached(this); super.onDestroy() }

    var touching = false
        private set

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) { applyFullscreen(); DeckController.keepFocusOnMain() }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        Controls.lastInput = android.os.SystemClock.uptimeMillis()
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) touching = true
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) { touching = false; DeckController.keepFocusOnMain() }
        return super.dispatchTouchEvent(ev)
    }

    // If a button press does land here, hand it to the main screen.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean = MainActivity.current?.dispatchKeyEvent(event) ?: super.dispatchKeyEvent(event)
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean = MainActivity.current?.dispatchGenericMotionEvent(ev) ?: super.dispatchGenericMotionEvent(ev)
}

// ---- The deck's screen: 1240 x 1080 on a Thor, so everything is thumb-sized --------------------

@Composable
private fun DeckScreen() {
    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().background(if (Deck.ports) VimmNavy else VimmMaroon).padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            DeckTab("Vault", !Deck.ports) { Deck.onMode(false) }
            Spacer(Modifier.width(6.dp))
            DeckTab("Ports", Deck.ports) { Deck.onMode(true) }
            Spacer(Modifier.weight(1f))
            val d = Downloads.items.firstOrNull { it.active && it.state != DownloadState.QUEUED } ?: Downloads.items.firstOrNull { it.active }
            if (d != null) Text("${if (d.state == DownloadState.EXTRACTING) "Unpacking" else "Getting"} ${d.title}", maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = Color.White, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 16.dp).weight(3f, fill = false))
            if (d != null) Text("${(d.progress * 100).toInt()}%", color = Accent, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 10.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(14.dp)) {
            val game = Deck.sheet ?: Deck.page
            val letters = Deck.letters
            val typing = Typing.session
            when {
                typing != null -> DeckKeyboard(typing)
                game != null -> DeckGamePanel(game)
                letters != null && Nav.panels.isEmpty() -> DeckLettersPanel(letters)
                else -> DeckHome()
            }
        }
        Row(Modifier.fillMaxWidth().background(Panel).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            DeckNav("Back", BackIcon) { Deck.onBack() }
            DeckNav(if (Deck.ports) "Ports" else "Browse", if (Deck.ports) PortsIcon else BrowseIcon) { Deck.onTab(if (Deck.ports) "ports" else "home") }
            DeckNav("Library", LibraryIcon) { Deck.onTab("library") }
            DeckNav("Saved", Icons.Filled.Favorite) { Deck.onTab("saved") }
            DeckNav("Downloads", DownloadIcon) { Deck.onTab("downloads") }
        }
    }
}

@Composable
private fun DeckTab(label: String, on: Boolean, onClick: () -> Unit) {
    Box(Modifier.height(40.dp).clip(Corner).background(if (on) Ink else Color.Black.copy(alpha = 0.25f)).clickable { Sfx.tap(Sfx.Cue.SELECT); onClick() }.padding(horizontal = 18.dp), contentAlignment = Alignment.Center) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = if (on) Color(0xFF1B1804) else Color.White)
    }
}

@Composable
private fun DeckGamePanel(g: DeckGame) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.weight(1f).fillMaxWidth()) {
            CoverArt(g.game.id.takeIf { it > 0 }, g.game.title, Modifier.fillMaxHeight().weight(1f), g.game.system, g.game.regions, g.exact, Alignment.TopStart)
            Column(Modifier.weight(1.2f).padding(start = 16.dp)) {
                Text(g.game.title, style = MaterialTheme.typography.headlineSmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                g.game.system?.let { Text(it, color = Muted, style = MaterialTheme.typography.bodyLarge) }
                Spacer(Modifier.weight(1f))
                if (g.game.id > 0) {
                    val saved = Favorites.contains(g.game.id)
                    ToolButton(if (saved) "Saved" else "Save", { Favorites.toggle(g.game) }, icon = if (saved) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, height = 48.dp)
                }
            }
        }
        MainButton(g.label, { Sfx.tap(Sfx.Cue.SELECT); g.action?.invoke() }, Modifier.padding(top = 14.dp).fillMaxWidth(),
            if (g.label.startsWith("Play")) Icons.Filled.PlayArrow else DownloadIcon, g.detail, enabled = g.action != null, height = 84.dp)
    }
}

@Composable
private fun DeckLettersPanel(l: DeckLetters) {
    // 28 choices in 4 rows of 7: the whole alphabet without scrolling.
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        l.sections.chunked(7).forEach { row ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { s ->
                    val on = s == l.current
                    Box(Modifier.weight(1f).fillMaxHeight().clip(Corner).background(if (on) Accent else Panel).clickable { Sfx.tap(Sfx.Cue.MOVE); l.pick(s) }, contentAlignment = Alignment.Center) {
                        Text(if (s == "ALL") "All" else s, style = MaterialTheme.typography.titleLarge, color = if (on) Color(0xFF1B1804) else Ink)
                    }
                }
                repeat(7 - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
private fun DeckHome() {
    val last = remember(Library.games, Playtime.records.size, Playtime.records.values.sumOf { it.plays }) { lastPlayed() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (last != null) Row(Modifier.weight(1.5f).fillMaxWidth().clip(Corner).background(Panel).clickable { Sfx.tap(Sfx.Cue.SELECT); Deck.onResume() }, verticalAlignment = Alignment.CenterVertically) {
            CoverArt(last.gameId, null, Modifier.fillMaxHeight().weight(1f), last.system?.code, last.regions, last.baseName, Alignment.CenterStart)
            Column(Modifier.weight(1.5f).padding(16.dp)) {
                Text("Keep playing", color = Accent, style = MaterialTheme.typography.labelLarge)
                Text(last.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Playtime.of(last)?.let { Text("${Playtime.format(it.seconds)} so far", color = Muted) }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!Deck.ports) { DeckTile("Search", SearchLineIcon) { Deck.onSearch() }; DeckTile("Surprise me", DiceIcon) { Deck.onSurprise() } }
            DeckTile("Settings", Icons.Filled.Settings) { Deck.onTab("settings") }
        }
    }
}

@Composable
private fun RowScope.DeckTile(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.weight(1f).fillMaxHeight().clip(Corner).background(PanelHi).clickable { Sfx.tap(Sfx.Cue.SELECT); onClick() }.padding(14.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Icon(icon, null, Modifier.size(30.dp), tint = Ink)
        Text(label, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun RowScope.DeckNav(label: String, icon: ImageVector, onClick: () -> Unit) {
    Column(Modifier.weight(1f).height(62.dp).clip(Corner).clickable { Sfx.tap(Sfx.Cue.SELECT); onClick() }, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, null, Modifier.size(24.dp), tint = Ink)
        Text(label, style = MaterialTheme.typography.labelMedium, color = Muted, maxLines = 1)
    }
}
