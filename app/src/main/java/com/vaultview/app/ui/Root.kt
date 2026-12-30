package com.vaultview.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.vaultview.app.Controls
import com.vaultview.app.R
import com.vaultview.app.Sfx
import com.vaultview.app.data.CrashLog
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Game
import com.vaultview.app.data.Library
import com.vaultview.app.data.LibraryGame
import com.vaultview.app.data.Playtime
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Updater
import kotlinx.coroutines.launch

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Browse", BrowseIcon), Tab("library", "Library", LibraryIcon), Tab("saved", "Saved", Icons.Filled.Favorite),
    Tab("downloads", "Downloads", DownloadIcon), Tab("settings", "Settings", Icons.Filled.Settings),
)

fun gameRoute(g: Game) = "game/${g.id}?title=${Uri.encode(g.title)}&system=${Uri.encode(g.system ?: "")}"

/** The game played most recently, if it's still in the ROMs folder. */
fun lastPlayed(): LibraryGame? = Library.games.mapNotNull { g -> Playtime.of(g)?.let { g to it.lastPlayed } }.maxByOrNull { it.second }?.first

@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun VaultRoot() {
    // Opened with buttons (from a launcher or frontend): the highlight should be ready from the start.
    val root = androidx.compose.ui.platform.LocalView.current
    remember { if (!root.isInTouchMode) Controls.usingController = true; true }
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    var owned by remember { mutableStateOf<LibraryGame?>(null) }
    var rolling by remember { mutableStateOf(false) }
    var ports by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val wide = config.screenWidthDp > config.screenHeightDp

    // Start: bring up the game you played last, with Play ready.
    LaunchedEffect(Controls.startPresses) { if (Controls.startPresses > 0) lastPlayed()?.let { owned = it } }
    LaunchedEffect(Unit) { Updater.check(quiet = true) }
    // Read the ROMs folder early so Keep playing and the Library are ready.
    LaunchedEffect(Settings.folderUri) { if (Library.needsRescan()) Library.scan(context) }

    val shownTabs = if (ports) listOf(Tab("ports", "Ports", PortsIcon)) + tabs.drop(1) else tabs
    val deep = route?.startsWith("system/") == true || route?.startsWith("game/") == true || route == "search"
    fun isActive(t: Tab) = route == t.route || (deep && t == shownTabs[0])
    fun to(r: String) = nav.navigate(r) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true; restoreState = true
    }
    // Tabs: the highlight stays on the tab until someone moves off it.
    var hops by remember { mutableIntStateOf(0) }
    fun tab(r: String) { Nav.stay(); to(r); hops++ }
    LaunchedEffect(hops) {
        if (hops == 0 || !Controls.usingController) return@LaunchedEffect
        repeat(2) { withFrameNanos { } }
        Nav.exactly { Nav.rail.requestFocus() }
    }
    fun closePanels() { Nav.panels.toList().asReversed().forEach { it.dismiss() } }
    fun mode(p: Boolean) { if (p != ports) { ports = p; closePanels(); val there = Nav.onRail; Nav.stay(); to(if (p) "ports" else "home"); if (!there) hops++ } }
    val onGame: (Game) -> Unit = { Sfx.tap(Sfx.Cue.SELECT); Nav.land(); nav.navigate(gameRoute(it)) { launchSingleTop = true } }
    // Only changes when a download starts or ends, not on every progress tick.
    val active by remember { derivedStateOf { Downloads.items.count { it.active } } }

    SideEffect {
        // The gamepad's other buttons.
        Controls.onY = { if (ports || Nav.panels.isNotEmpty() || route == "search") false else { Nav.land(); nav.navigate("search"); true } }
        Controls.onX = { if (ports || Nav.panels.isNotEmpty()) false else { rolling = true; true } }
        Controls.onTab = { d ->
            if (Nav.panels.isNotEmpty()) false else {
                val at = shownTabs.indexOfFirst { isActive(it) }.coerceAtLeast(0)
                tab(shownTabs[(at + d + shownTabs.size) % shownTabs.size].route); true
            }
        }
        // The second screen's buttons.
        Deck.ports = ports
        Deck.onBack = { Nav.panels.lastOrNull()?.dismiss?.invoke() ?: if (WebHost.showing) (context as? androidx.activity.ComponentActivity)?.onBackPressedDispatcher?.onBackPressed() else nav.popBackStack().let { } }
        Deck.onSearch = { closePanels(); Nav.land(); nav.navigate("search") { launchSingleTop = true } }
        Deck.onSurprise = { closePanels(); rolling = true }
        Deck.onMode = { mode(it) }
        Deck.onTab = { r -> closePanels(); tab(r) }
        Deck.onResume = { closePanels(); lastPlayed()?.let { owned = it } }
    }

    SideEffect { Nav.railShown = wide && shownTabs.any { isActive(it) } }
    val content = remember { FocusRequester() }
    DisposableEffect(Unit) { Nav.content = content; onDispose { Nav.content = null } }
    // After changing screens with a controller, make sure the highlight is on the new screen. Most pick
    // their own starting point; this catches the ones still loading or empty.
    var inContent by remember { mutableStateOf(false) }
    LaunchedEffect(entry?.id) {
        if (!Nav.onRail && !Nav.tabbed) Nav.landing = true // left a page from inside it
        if (!Controls.usingController) return@LaunchedEffect
        kotlinx.coroutines.delay(280)
        if (Nav.landing && !Typing.open && !inContent && Nav.panels.isEmpty() && Controls.usingController) runCatching { content.requestFocus() }
    }

    CompositionLocalProvider(LocalWide provides wide, LocalContentColor provides Ink) {
        Column(Modifier.fillMaxSize().background(Bg)) {
        Box(Modifier.weight(1f).fillMaxWidth().onFocusChanged { Nav.hasFocus = it.hasFocus }) {
            val screens: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    UpdateBanner()
                    Box(Modifier.weight(1f).onFocusChanged { inContent = it.hasFocus }.focusRequester(content).focusProperties { enter = { Nav.enter() } }.focusGroup()) {
                        // The one vimm.net page, under every screen (56dp leaves the game page's top bar clear).
                        WebHost.Host(Modifier.fillMaxSize().padding(top = 56.dp))
                        Host(nav, ports, onGame, { owned = it }, { rolling = true }, Modifier.fillMaxSize())
                    }
                }
            }
            if (wide) Column(Modifier.fillMaxSize()) {
                Row(Modifier.weight(1f)) {
                    Rail(ports, { mode(it) }, shownTabs, ::isActive, active) { Sfx.tap(Sfx.Cue.SELECT); tab(it.route) }
                    screens(Modifier.weight(1f).windowInsetsPadding(WindowInsets.safeDrawing))
                }
                if (Settings.hints && !Typing.open) Hints(route, ports)
            } else Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                screens(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth().background(if (ports) VimmNavy else VimmMaroon)) {
                    shownTabs.forEach { t -> RailTab(t, isActive(t), active, if (isActive(t)) Modifier.weight(1f).focusRequester(Nav.rail) else Modifier.weight(1f)) { Sfx.tap(Sfx.Cue.SELECT); tab(t.route) } }
                    RailTab(if (ports) Tab("", "Vault", BrowseIcon) else Tab("", "Ports", PortsIcon), false, 0, Modifier.weight(1f)) { mode(!ports) }
                }
            }

            if (rolling) RandomSheet({ rolling = false }, onGame, { owned = it })
            owned?.let { g -> LibraryPanel(g, { owned = null }) { id -> owned = null; onGame(Game(id, g.title, g.system?.name)) } }
            CrashReport()
            PanelHost()
            if (Settings.expIdle) IdleShow(onGame)
        }
        KeyboardBar()
        }
    }
}

@Composable
private fun Rail(ports: Boolean, onMode: (Boolean) -> Unit, shown: List<Tab>, isActive: (Tab) -> Boolean, active: Int, go: (Tab) -> Unit) {
    Column(
        Modifier.width(88.dp).fillMaxHeight().background(if (ports) VimmNavy else VimmMaroon).windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)).focusGroup(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.vimm_logo), "Vimm's Lair", Modifier.padding(top = 10.dp, bottom = 8.dp).size(38.dp))
        ModeRow("Vault", !ports) { onMode(false) }
        ModeRow("Ports", ports) { onMode(true) }
        Spacer(Modifier.weight(1f))
        shown.forEach { t -> RailTab(t, isActive(t), active, if (isActive(t)) Modifier.fillMaxWidth().focusRequester(Nav.rail) else Modifier.fillMaxWidth()) { go(t) } }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun ModeRow(label: String, on: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.width(66.dp).height(28.dp).focusRing(rail = true).clip(Corner).background(if (on) Ink else Color.Transparent).clickable { Sfx.tap(Sfx.Cue.SELECT); onClick() },
        contentAlignment = Alignment.Center,
    ) { Text(label, style = MaterialTheme.typography.titleSmall, color = if (on) Color(0xFF1B1804) else Color.White.copy(alpha = 0.75f)) }
}

@Composable
private fun RailTab(t: Tab, on: Boolean, active: Int, modifier: Modifier, onClick: () -> Unit) {
    val badge = if (t.route == "downloads" && active > 0) "$active" else if (t.route == "settings" && Updater.available != null) "1" else null
    Box(modifier.padding(horizontal = 4.dp).height(50.dp).focusRing(rail = true).clip(Corner).background(if (on) Color.Black.copy(alpha = 0.32f) else Color.Transparent).clickable(onClick = onClick)) {
        val tint = if (on) Accent else Color.White.copy(alpha = 0.85f)
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Icon(t.icon, null, Modifier.size(21.dp), tint = tint)
            Text(t.label, style = MaterialTheme.typography.labelSmall, color = tint, maxLines = 1)
        }
        if (badge != null) Text(badge, color = Color(0xFF1B1804), style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).background(Accent, Corner).padding(horizontal = 5.dp))
    }
}

/** What the buttons do right now. Always there or never, by the setting, so nothing shifts between touch and buttons. */
@Composable
private fun Hints(route: String?, ports: Boolean) {
    val panel = Nav.panels.isNotEmpty()
    Row(Modifier.fillMaxWidth().height(26.dp).background(Panel).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Hint("A", "Select"); Hint("B", if (panel) "Close" else "Back")
        if (!panel) {
            if (!ports) { if (route != "search") Hint("Y", "Search"); Hint("X", "Surprise me") }
            Hint("L1 R1", "Tabs")
            if (route?.startsWith("system/") == true) Hint("L2 R2", "Letters") else if (route == "library" && !ports) Hint("L2 R2", "Sections")
            if (Playtime.records.isNotEmpty()) Hint("Start", "Last game")
        }
    }
}

@Composable
private fun Hint(button: String, does: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Text(button, style = MaterialTheme.typography.labelSmall, color = Ink, modifier = Modifier.border(1.dp, Muted, Corner).padding(horizontal = 5.dp))
    Text(does, style = MaterialTheme.typography.labelSmall, color = Muted, modifier = Modifier.padding(start = 6.dp))
}

@Composable
private fun Host(nav: NavHostController, ports: Boolean, onGame: (Game) -> Unit, onOwned: (LibraryGame) -> Unit, onRandom: () -> Unit, modifier: Modifier) {
    NavHost(nav, startDestination = "home", modifier = modifier,
        enterTransition = { fadeIn(tween(110)) }, exitTransition = { fadeOut(tween(70)) }, popEnterTransition = { fadeIn(tween(110)) }, popExitTransition = { fadeOut(tween(70)) }) {
        composable("home") {
            HomeScreen({ Sfx.tap(Sfx.Cue.SELECT); Nav.land(); nav.navigate("system/$it") }, onGame, { Sfx.tap(Sfx.Cue.SELECT); Nav.land(); nav.navigate("search") },
                { Sfx.tap(Sfx.Cue.SELECT); onOwned(it) }, { Sfx.tap(Sfx.Cue.SELECT); onRandom() })
        }
        composable("system/{code}") { e -> SystemScreen(e.arguments?.getString("code").orEmpty(), { nav.popBackStack() }, onGame) }
        composable("ports") { PortsScreen(onGame) }
        composable("search") { SearchScreen(onGame) { nav.popBackStack() } }
        composable("library") {
            // In Ports mode the Library is your installed ports; in the Vault it's your ROMs folder.
            if (ports) PortsLibraryScreen(onGame) else LibraryScreen { Sfx.tap(Sfx.Cue.SELECT); onOwned(it) }
        }
        composable("saved") { SavedScreen(onGame) }
        composable("downloads") { DownloadsScreen(onGame) { Sfx.tap(Sfx.Cue.SELECT); onOwned(it) } }
        composable("settings") { SettingsScreen() }
        composable("game/{id}?title={title}&system={system}") { e ->
            GameScreen(e.arguments?.getString("id")?.toIntOrNull() ?: 0, e.arguments?.getString("title").orEmpty(),
                e.arguments?.getString("system")?.ifBlank { null }, { nav.popBackStack() }, { nav.navigate("downloads") })
        }
    }
}

@Composable
private fun UpdateBanner() {
    val rel = Updater.available ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().background(PanelHi).padding(start = 18.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("${rel.name} is ready", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        ToolButton(if (Updater.busy) "${(Updater.progress * 100).toInt()}%" else "Install", { scope.launch { Updater.install(context) } }, enabled = !Updater.busy, height = 34.dp)
    }
}

/** After a crash: offer to share the saved report. */
@Composable
private fun CrashReport() {
    val context = LocalContext.current
    var report by remember { mutableStateOf(CrashLog.pending()) }
    val withDeck = remember { CrashLog.crashedWithDeck() }
    val text = report ?: return
    fun close() { CrashLog.clear(); report = null }
    SidePanel(::close, "VaultView closed unexpectedly") {
        Text("What went wrong was saved on this device. Share it and it can be fixed." +
            if (withDeck) "\n\nThe second screen was in use, so it's off for now. Turn it back on in Settings, Screen and controls." else "", style = MaterialTheme.typography.bodyLarge)
        MainButton("Share the report", {
            runCatching {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(Intent.EXTRA_SUBJECT, "VaultView crash report").putExtra(Intent.EXTRA_TEXT, text), "Share crash report"))
            }
            close()
        }, Modifier.padding(top = 18.dp).initialFocus())
    }
}
