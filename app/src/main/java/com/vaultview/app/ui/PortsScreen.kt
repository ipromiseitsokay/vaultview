package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vaultview.app.Controls
import com.vaultview.app.Sfx
import com.vaultview.app.data.Game
import com.vaultview.app.data.Installer
import com.vaultview.app.data.Library
import com.vaultview.app.data.Port
import com.vaultview.app.data.Ports
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Sort(val label: String) { LIKED("Best liked"), NEW("Newest release"), NAME("A to Z") }

/** What the ports list is narrowed to. Null means the front page. */
private data class Browse(val title: String, val console: String? = null, val genre: String? = null, val owned: Boolean = false, val sort: Sort = Sort.LIKED)

private fun consoleName(c: String?) = c?.let { Ports.consoleNames[it] ?: it.uppercase() }

/**
 * Ports: games rebuilt to run on Android without an emulator, from Quiver Launcher's catalog. The front
 * page answers "what can I play now?"; everything else is behind a console, a genre or a search.
 */
@Composable
fun PortsScreen(onGame: (Game) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { Ports.load(context); Ports.refreshInstalled(context) }
    LifecycleResumed { Ports.refreshInstalled(context) }
    var browse by remember { mutableStateOf<Browse?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var open by remember { mutableStateOf<Port?>(null) }
    var syncing by remember { mutableStateOf(false) }
    val pick: (Port) -> Unit = { Sfx.tap(Sfx.Cue.SELECT); open = it }

    Column(Modifier.fillMaxSize()) {
        val b = browse
        when {
            submitted.isNotBlank() -> ScreenTitle("“$submitted”", onBack = { submitted = ""; query = "" })
            b != null -> ScreenTitle(b.title, onBack = { browse = null })
            else -> Row(Modifier.padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SearchBox(query, { query = it }, if (Ports.items.isEmpty()) "Search ports" else "Search ${Ports.items.size} Android ports",
                    { submitted = query.trim() }, { query = ""; submitted = "" }, Modifier.weight(1f), autoFocus = Ports.installed.isEmpty())
                ToolButton("Sync", { syncing = true }, icon = SyncIcon, height = 44.dp)
                QuiverButton()
            }
        }
        when {
            Ports.items.isEmpty() && Ports.error != null -> CenterMessage(Ports.error!!, "Try again") { scope.launch { Ports.load(context, force = true) } }
            Ports.items.isEmpty() -> SkeletonGrid(2f / 3f)
            submitted.isNotBlank() -> PortResults(Browse(submitted), submitted, pick)
            b != null -> PortResults(b, null, pick)
            else -> PortsFront(pick) { browse = it }
        }
    }
    if (browse != null || submitted.isNotBlank()) androidx.activity.compose.BackHandler(Nav.panels.isEmpty()) {
        if (submitted.isNotBlank()) { submitted = ""; query = "" } else browse = null
    }
    if (syncing) SyncPanel { syncing = false }
    open?.let { p -> PortPanel(p, { open = null }) { open = null; onGame(it) } }
}

@Composable
private fun PortsFront(pick: (Port) -> Unit, go: (Browse) -> Unit) {
    val context = LocalContext.current
    val library = Library.games
    val installed = Ports.installed
    // Sorting 900 ports by several measures happens off the main thread.
    val s by produceState<Sections?>(null, Ports.items, library, installed) {
        value = withContext(Dispatchers.Default) {
            val own = Ports.ownIndex(library)
            val runs = Ports.items.filter { it.verdict != "Often doesn't run" }
            Sections(
                mine = Ports.items.filter { it.slug in installed }.map { it to Ports.hasUpdate(context, it) }.sortedWith(compareBy({ !it.second }, { it.first.name })),
                ready = runs.filter { it.slug !in installed && Ports.owned(it, own) != null }.sortedByDescending { it.score },
                liked = runs.filter { it.slug !in installed }.sortedByDescending { it.score }.take(18),
                fresh = runs.sortedByDescending { it.updated }.distinctBy { it.gameTitle ?: it.name }.take(18),
                consoles = Ports.items.groupingBy { it.consoles.firstOrNull() ?: "pc" }.eachCount().entries.sortedByDescending { it.value }.map { it.key to it.value },
                genres = Ports.items.flatMap { it.genres }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(14).map { it.key to it.value },
            )
        }
    }
    val v = s ?: return
    LazyVerticalGrid(
        GridCells.Adaptive(150.dp), Modifier.fillMaxSize().mainList(),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        fun shelf(key: String, title: String, list: List<Port>, more: Browse?, note: (Port) -> String?) {
            if (list.isEmpty()) return
            item(span = { GridItemSpan(maxLineSpan) }, key = "$key-t") {
                Row(verticalAlignment = Alignment.Bottom) {
                    GroupTitle(title, Modifier.weight(1f))
                    if (more != null) ToolButton("See all", { go(more) }, height = 32.dp)
                }
            }
            item(span = { GridItemSpan(maxLineSpan) }, key = key) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp), modifier = Modifier.bleed(6.dp).stopAtEnd()) {
                    items(list, key = { it.slug }) { p -> PortTile(p, Modifier.width(112.dp), note(p)) { pick(p) } }
                }
            }
        }
        val updates = v.mine.filter { it.second }.map { it.first.slug }.toSet()
        shelf("mine", "On this handheld", v.mine.map { it.first }, null) { if (it.slug in updates) "Update ready" else consoleName(it.consoles.firstOrNull()) }
        shelf("ready", "You already have the game", v.ready.take(18), Browse("You already have the game", owned = true)) { it.verdict ?: "No reviews yet" }
        shelf("liked", "Players like these", v.liked, Browse("All ports")) { it.verdict }
        shelf("fresh", "Fresh releases", v.fresh, Browse("Fresh releases", sort = Sort.NEW)) {
            android.text.format.DateUtils.getRelativeTimeSpanString(it.updated, System.currentTimeMillis(), 86_400_000L).toString()
        }
        item(span = { GridItemSpan(maxLineSpan) }, key = "c-t") { GroupTitle("By original console") }
        items(v.consoles, key = { "c-" + it.first }, contentType = { "row" }) { (c, n) -> CountRow(consoleName(c) ?: c, n) { go(Browse(consoleName(c) ?: c, console = c)) } }
        item(span = { GridItemSpan(maxLineSpan) }, key = "g-t") { GroupTitle("By genre") }
        items(v.genres, key = { "g-" + it.first }, contentType = { "row" }) { (g, n) -> CountRow(genreName(g), n) { go(Browse(genreName(g), genre = g)) } }
        item(span = { GridItemSpan(maxLineSpan) }, key = "credit") {
            Text("Listed by Quiver Launcher (quiverlauncher.com). Each port comes from its own developer and is checked against Quiver's checksum before installing.",
                color = Muted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

private class Sections(
    val mine: List<Pair<Port, Boolean>>, val ready: List<Port>, val liked: List<Port>, val fresh: List<Port>,
    val consoles: List<Pair<String, Int>>, val genres: List<Pair<String, Int>>,
)

private fun genreName(g: String) = when (g) { "rpg" -> "RPG"; "fps" -> "FPS"; else -> g.replace('-', ' ').replaceFirstChar { it.uppercase() } }

@Composable
private fun CountRow(name: String, count: Int, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(44.dp).focusRing().clip(Corner).background(Panel).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", color = Muted, style = MaterialTheme.typography.labelMedium)
    }
}

/** A filtered, sorted grid of ports. */
@Composable
private fun PortResults(b: Browse, query: String?, pick: (Port) -> Unit) {
    var sort by remember(b) { mutableStateOf(b.sort) }
    var hideAi by rememberSaveable { mutableStateOf(false) }
    var hideBroken by rememberSaveable { mutableStateOf(true) }
    var menu by remember { mutableStateOf(false) }
    val list by produceState<List<Port>?>(null, b, query, sort, hideAi, hideBroken, Ports.items, Library.games) {
        value = withContext(Dispatchers.Default) {
            fun norm(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD).replace(Regex("[^a-z0-9 ]"), "")
            val words = query?.let { norm(it).split(' ').filter(String::isNotBlank) }
            val own = if (b.owned) Ports.ownIndex(Library.games) else null
            Ports.items.filter { p ->
                (b.console == null || b.console in p.consoles) && (b.genre == null || b.genre in p.genres) &&
                    (own == null || Ports.owned(p, own) != null) && (!hideAi || !p.aiMade) &&
                    (!hideBroken || words != null || p.verdict != "Often doesn't run") &&
                    (words == null || norm("${p.name} ${p.project ?: ""} ${p.gameTitle ?: ""}").let { t -> words.all { it in t } })
            }.let { l -> when (sort) { Sort.LIKED -> l.sortedByDescending { it.score }; Sort.NEW -> l.sortedByDescending { it.updated }; Sort.NAME -> l.sortedBy { it.name.lowercase() } } }
        }
    }
    val grid = rememberLazyGridState()
    LaunchedEffect(sort) { grid.scrollToItem(0) }
    Row(Modifier.padding(horizontal = 14.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box {
            ToolButton(sort.label, { menu = true }, trailing = Icons.Filled.ArrowDropDown, height = 34.dp)
            DropdownMenu(menu, { menu = false }) { Sort.entries.forEach { o -> DropdownMenuItem({ Text(o.label) }, { sort = o; menu = false }) } }
        }
        Tag("Hide ones that don't run", hideBroken, { hideBroken = !hideBroken })
        Tag("Hide AI-made", hideAi, { hideAi = !hideAi })
        Spacer(Modifier.weight(1f))
        list?.let { Text("${it.size}", color = Muted, style = MaterialTheme.typography.labelLarge) }
    }
    val l = list
    when {
        l == null -> SkeletonGrid(2f / 3f)
        l.isEmpty() -> CenterMessage("No ports match.")
        else -> LazyVerticalGrid(
            GridCells.Adaptive(116.dp), Modifier.fillMaxSize().mainList(), grid, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(l, key = { it.slug }, contentType = { 0 }) { p ->
                PortTile(p, if (p === l[0]) Modifier.initialFocus() else Modifier, p.verdict ?: consoleName(p.consoles.firstOrNull())) { pick(p) }
            }
        }
    }
}

@Composable
private fun PortArt(p: Port, modifier: Modifier) {
    var stage by remember(p.slug) { mutableIntStateOf(0) }
    val model = listOfNotNull(p.capsule, p.icon).getOrNull(stage)
    Box(modifier.placeholder()) {
        if (model == null) Text(p.name, color = Muted, style = MaterialTheme.typography.titleSmall, maxLines = 5, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
        else AsyncImage(model, p.name, Modifier.matchParentSize(), onError = { stage++ },
            contentScale = if (p.capsule != null && stage == 0) ContentScale.Crop else ContentScale.Fit)
    }
}

@Composable
internal fun PortTile(p: Port, modifier: Modifier, note: String?, onClick: () -> Unit) {
    Column(modifier.focusRing().clip(Corner).clickable(onClick = onClick).padding(4.dp)) {
        PortArt(p, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(CoverCorner))
        Text(p.name, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (note != null) Text(note, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = when (note) { "Update ready" -> Accent; "Runs great", "Runs well" -> Good; "Often doesn't run", "Runs with problems" -> Bad; else -> Muted })
    }
}

/** Open Quiver Launcher if it's installed, or get the official build. */
@Composable
fun QuiverButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var installed by remember { mutableStateOf(Ports.isInstalled(context, Ports.QUIVER_PACKAGE)) }
    LifecycleResumed { installed = Ports.isInstalled(context, Ports.QUIVER_PACKAGE) }
    val busy = Installer.progress["quiver"]
    ToolButton(
        when { busy != null -> "Quiver ${(busy * 100).toInt()}%"; installed -> "Open Quiver"; else -> "Get Quiver" },
        {
            if (installed) Ports.launch(context, Ports.QUIVER_PACKAGE)
            else scope.launch {
                Installer.installGitHub(context, "quiver", Ports.QUIVER_REPO) { names ->
                    names.filter { it.endsWith(".apk", true) }.let { a -> a.firstOrNull { "arm64" in it.lowercase() } ?: a.firstOrNull { "android" in it.lowercase() } ?: a.firstOrNull() }
                }
            }
        },
        modifier = modifier, enabled = busy == null, height = 44.dp,
    )
}

/** Runs [block] every time the app comes back to the front (e.g. after an install prompt). */
@Composable
fun LifecycleResumed(block: () -> Unit) {
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    val current by rememberUpdatedState(block)
    DisposableEffect(owner) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, e -> if (e == androidx.lifecycle.Lifecycle.Event.ON_RESUME) current() }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
}

/** Everything about one port, in the order you'd ask: what is it, does it run, what do I need, get it. */
@Composable
internal fun PortPanel(p: Port, onDismiss: () -> Unit, onGame: (Game) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    LaunchedEffect(p.slug) { Ports.refreshInstalled(context) }
    LifecycleResumed { Ports.refreshInstalled(context) }
    val pkg = Ports.installed[p.slug]
    val update = remember(pkg, p) { Ports.hasUpdate(context, p) }
    val vimm by produceState<Game?>(null, p.slug) { value = Ports.vimmGame(p) }
    val owned = remember(vimm, Library.games) {
        Ports.owned(p, Ports.ownIndex(Library.games)) ?: vimm?.let { v -> Library.games.firstOrNull { it.gameId == v.id } }
    }
    val busy = Ports.progress[p.slug]

    SidePanel(onDismiss, p.name) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            PortArt(p, Modifier.width(150.dp).aspectRatio(2f / 3f).clip(CoverCorner))
            Column(Modifier.weight(1f)) {
                Text(listOfNotNull(p.project?.takeIf { it != p.name }, p.developer?.let { "by $it" }).joinToString(" "), color = Accent, style = MaterialTheme.typography.labelLarge)
                p.about?.let { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)) }
                p.verdict?.let { Text(it, color = if (it.startsWith("Runs great") || it == "Runs well") Good else Bad, style = MaterialTheme.typography.titleSmall) }
                Text(if (p.reviews == 0) "No reviews on Quiver yet" else "${p.likes} of ${p.reviews} players recommend it" +
                    (if (p.broken > 0) ", ${p.broken} couldn't run it" else ""), color = Muted, style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            when {
                busy != null -> MainButton("Downloading", {}, Modifier.weight(1f), detail = "${(busy * 100).toInt()}%", progress = busy)
                pkg != null -> {
                    MainButton("Play", { Ports.launch(context, pkg) }, Modifier.weight(1f).focusRequester(focus), Icons.Filled.PlayArrow)
                    if (update) ToolButton("Update to ${p.version}", { scope.launch { Ports.install(context, p) } }, height = 54.dp)
                }
                else -> MainButton("Install", { scope.launch { Ports.install(context, p) } }, Modifier.weight(1f).focusRequester(focus), DownloadIcon, p.version)
            }
        }
        Ports.messages[p.slug]?.let { Text(it, color = Accent, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }

        // The original game, which most ports read their graphics and sound from.
        val v = vimm
        if (p.needs.isNotEmpty() || p.vimmSystem != null) {
            GroupTitle("The original game")
            when {
                owned != null -> Text("You have it: ${owned.fileName} in ${owned.folder.ifEmpty { "your ROMs folder" }}. If the port asks for a file, pick that one.",
                    color = Good, style = MaterialTheme.typography.bodyMedium)
                else -> {
                    Text(if (p.needs.isNotEmpty()) "This port asks for: " + p.needs.joinToString(", ") + "." else "Most ports need a copy of the original to run.",
                        style = MaterialTheme.typography.bodyMedium)
                    if (v != null) ToolButton("Find ${v.title} in the Vault", { onGame(v) }, Modifier.padding(top = 8.dp))
                }
            }
        }
        GroupTitle("Details")
        Fact("Original", listOfNotNull(p.gameTitle ?: p.name, consoleName(p.consoles.firstOrNull())).joinToString(", "), 100.dp)
        p.version?.let { Fact("Version", it, 100.dp) }
        if (p.updated > 0) Fact("Released", android.text.format.DateUtils.getRelativeTimeSpanString(p.updated, System.currentTimeMillis(), 86_400_000L).toString(), 100.dp)
        if (p.genres.isNotEmpty()) Fact("Genre", p.genres.take(4).joinToString(", ") { genreName(it) }, 100.dp)
        if (p.aiMade) Fact("Made with", "Mostly AI-generated code, says the catalog", 100.dp)
    }
    LaunchedEffect(Unit) { if (Controls.usingController) runCatching { kotlinx.coroutines.delay(120); focus.requestFocus() } }
}

/** Sync with Quiver Launcher: finds ports installed on this device and follows your shared Quiver list. */
@Composable
fun SyncPanel(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<String?>(null) }
    var link by remember { mutableStateOf(Ports.listSlug(context)?.let { "quiverlauncher.com/lists/$it" } ?: "") }
    var bad by remember { mutableStateOf(false) }
    fun run() { busy = true; scope.launch { result = Ports.sync(context); busy = false } }
    LaunchedEffect(Unit) { run() }
    SidePanel(onDismiss, "Sync with Quiver") {
        Text("Finds every port on this handheld, whether you installed it here or with Quiver, and puts it in your Library.", style = MaterialTheme.typography.bodyMedium)
        Text(if (busy) "Looking…" else result ?: "", color = if (busy) Muted else Good, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(vertical = 12.dp))
        GroupTitle("Follow a Quiver list")
        Text("Share a list from Quiver and enter its link here. Its games show up in your Library, ready to install.", color = Muted, style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(bottom = 8.dp))
        TapField(link, { link = it; bad = false }, "quiverlauncher.com/lists/…")
        if (bad) Text("That doesn't look like a Quiver list link.", color = Bad, style = MaterialTheme.typography.bodySmall)
        MainButton("Sync now", {
            val slug = if (link.isBlank()) null else Ports.parseListSlug(link)
            if (link.isNotBlank() && slug == null) bad = true else { Ports.setList(context, slug); run() }
        }, Modifier.padding(top = 14.dp).initialFocus(), SyncIcon, enabled = !busy)
    }
}

/** Library in Ports mode: the ports on this handheld, ready to play, plus your Quiver list. */
@Composable
fun PortsLibraryScreen(onGame: (Game) -> Unit) {
    val context = LocalContext.current
    var open by remember { mutableStateOf<Port?>(null) }
    var syncing by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        Ports.load(context)
        Ports.refreshInstalled(context)
        if (Ports.lastSync == null) Ports.sync(context) // first visit: look for ones installed with Quiver
    }
    LifecycleResumed { Ports.refreshInstalled(context) }
    val installed = remember(Ports.items, Ports.installed) {
        Ports.items.filter { it.slug in Ports.installed }.map { it to Ports.hasUpdate(context, it) }.sortedWith(compareBy({ !it.second }, { it.first.name.lowercase() }))
    }
    val list = Ports.list
    val fromList = list?.ports?.filter { it.slug !in Ports.installed }.orEmpty()

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Your ports", if (installed.isEmpty()) null else "${installed.size} installed") {
            ToolButton("Sync", { syncing = true }, icon = SyncIcon); QuiverButton()
        }
        if (installed.isEmpty() && fromList.isEmpty()) {
            CenterMessage(if (Ports.items.isEmpty()) "Loading ports…" else "No ports on this handheld yet. Install one from Ports, or press Sync to find ones you got with Quiver.")
        } else LazyVerticalGrid(
            GridCells.Adaptive(130.dp), Modifier.fillMaxSize().mainList(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(installed, key = { "i-" + it.first.slug }) { (p, update) ->
                PortTile(p, if (p === installed[0].first) Modifier.initialFocus() else Modifier, if (update) "Update ready" else consoleName(p.consoles.firstOrNull())) {
                    Sfx.tap(Sfx.Cue.SELECT); open = p
                }
            }
            if (fromList.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { GroupTitle("From your list “${list!!.name}”", note = "not installed yet") }
                items(fromList, key = { "l-" + it.slug }) { p -> PortTile(p, Modifier, p.verdict) { Sfx.tap(Sfx.Cue.SELECT); open = p } }
            }
        }
    }
    if (syncing) SyncPanel { syncing = false }
    open?.let { p -> PortPanel(p, { open = null }) { open = null; onGame(it) } }
}
