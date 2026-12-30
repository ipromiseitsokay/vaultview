package com.vaultview.app.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vaultview.app.Controls
import com.vaultview.app.Sfx
import com.vaultview.app.data.Emulators
import com.vaultview.app.data.Library
import com.vaultview.app.data.LibraryGame
import com.vaultview.app.data.Playtime
import com.vaultview.app.data.RetroAchievements
import com.vaultview.app.data.Settings
import kotlinx.coroutines.launch

private enum class Grouping(val label: String) { SYSTEM("Systems"), MAKER("Makers"), PLAYED("Last played"), RECENT("Newest") }

@Composable
fun LibraryScreen(onOpen: (LibraryGame) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var groupingName by rememberSaveable { mutableStateOf(Grouping.SYSTEM.name) }
    val grouping = Grouping.valueOf(groupingName)
    val grid = rememberLazyGridState()
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) { Settings.setFolder(context, uri); scope.launch { Library.scan(context) } }
    }
    LaunchedEffect(Settings.folderUri) { if (Library.needsRescan() || Library.games.isEmpty()) Library.scan(context) }

    // Group the games into titled sections.
    val sections: List<Pair<String, List<LibraryGame>>> = remember(Library.games, grouping, Playtime.records.size, Playtime.records.values.sumOf { it.plays }) {
        val g = Library.games
        when (grouping) {
            Grouping.SYSTEM -> g.groupBy { it.system }.entries
                .sortedWith(compareBy({ it.key == null }, { it.key?.brand?.ordinal }, { it.key?.year }))
                .map { (s, list) -> (s?.name ?: "Other") to list }
            Grouping.MAKER -> g.groupBy { it.system?.brand }.entries
                .sortedWith(compareBy({ it.key == null }, { it.key?.ordinal }))
                .map { (b, list) -> (b?.label ?: "Other") to list.sortedWith(compareBy({ it.system?.year }, { it.title })) }
            Grouping.RECENT -> listOf("Newest first" to g.sortedByDescending { it.modified })
            Grouping.PLAYED -> {
                val played = g.filter { Playtime.of(it) != null }.sortedByDescending { Playtime.of(it)!!.lastPlayed }
                if (played.isEmpty()) emptyList() else listOf("Recently played" to played)
            }
        }
    }
    // Where each section header sits in the grid, for the quick-jump chips.
    val headerIndex = remember(sections) {
        var i = 0
        sections.map { (name, list) -> (name to i).also { i += 1 + list.size } }
    }

    val headerShown = rememberHeaderVisible(grid)
    var stats by remember { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    if (stats) StatsPanel { stats = false }
    // L2 / R2 hop between sections.
    SideEffect {
        Controls.onSection = { d ->
            val at = headerIndex.indexOfLast { it.second <= grid.firstVisibleItemIndex }.coerceAtLeast(0)
            headerIndex.getOrNull(at + d)?.let { (_, i) -> scope.launch { grid.scrollToItem(i) }; true } ?: false
        }
    }
    DisposableEffect(Unit) { onDispose { Controls.onSection = { false } } }

    Column(Modifier.fillMaxSize()) {
        if (headerShown || Library.games.isEmpty()) {
            val time = Playtime.records.values.sumOf { it.seconds }
            ScreenTitle("Library", when {
                Settings.folderUri == null -> null
                Library.scanning && Library.games.isEmpty() -> "Looking through ${Settings.folderLabel()}…"
                else -> "${Library.games.size} games" + if (time > 0) ", ${Playtime.format(time)} played" else ""
            }) {
                if (Playtime.records.isNotEmpty()) ToolButton("Stats", { stats = true }, icon = StatsIcon)
                if (Settings.folderUri != null) IconPlate(Icons.Filled.Refresh, "Look for new games", { scope.launch { Library.scan(context) } }, tint = if (Library.scanning) Muted else Ink)
            }
            if (Library.games.isNotEmpty()) Row(Modifier.padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                LazyRow(Modifier.weight(1f)) {
                    items(Grouping.entries) { g -> Choice(g.label, g == grouping, { groupingName = g.name; scope.launch { grid.scrollToItem(0) } }) }
                }
                if (headerIndex.size > 2) Box {
                    ToolButton("Jump to", { jump = true }, trailing = Icons.Filled.ArrowDropDown, height = 34.dp)
                    DropdownMenu(jump, { jump = false }) {
                        headerIndex.forEach { (name, i) -> DropdownMenuItem({ Text(name) }, { jump = false; scope.launch { grid.scrollToItem(i) } }) }
                    }
                }
            }
        }
        when {
            Settings.folderUri == null -> CenterMessage("Your Library shows every game in your ROMs folder, including ones you didn't get here.", "Choose ROMs folder") { pickFolder.launchSafely(context) }
            Library.error != null -> CenterMessage(Library.error!!, "Try again") { scope.launch { Library.scan(context) } }
            Library.games.isEmpty() && Library.scanning -> SkeletonGrid()
            grouping == Grouping.PLAYED && sections.isEmpty() -> CenterMessage("Games you play from here show up with their playtime.")
            Library.games.isEmpty() -> CenterMessage("No games in ${Settings.folderLabel()} yet. They belong in system folders, like snes or psx.")
            else -> LazyVerticalGrid(
                state = grid, columns = GridCells.Adaptive(126.dp), modifier = Modifier.fillMaxSize().mainList(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                sections.forEachIndexed { si, (name, list) ->
                    item(span = { GridItemSpan(maxLineSpan) }, key = "h-$name", contentType = "h") { GroupTitle(name, note = "${list.size}") }
                    // One system per section means one box shape per section.
                    val shape = if (grouping == Grouping.SYSTEM) list.first().system?.boxShape ?: 0.72f else 0.85f
                    itemsIndexed(list, key = { _, g -> g.key }, contentType = { _, _ -> "g" }) { i, g ->
                        GameTile(g.gameId, g.title, g.system?.code, g.regions, plain = Settings.expCovers,
                            left = if (grouping == Grouping.SYSTEM) g.regions.take(2).joinToString(" ") { regionTag(it) } else g.system?.name ?: "",
                            right = Playtime.of(g)?.let { Playtime.format(it.seconds) }, shape = shape, exactName = g.baseName,
                            modifier = if (si == 0 && i == 0) Modifier.initialFocus() else Modifier) { onOpen(g) }
                    }
                }
            }
        }
    }
}

/** A game on the device: play it, and what you've done in it. */
@Composable
fun LibraryPanel(g: LibraryGame, onDismiss: () -> Unit, onVimm: (Int) -> Unit) {
    val context = LocalContext.current
    var picking by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val v = Emulators.version // re-read the choice after it changes or an emulator gets installed
    val choice = remember(g.key, v) { Emulators.effectiveChoice(context, g.system?.code) }
    val played = Playtime.of(g)
    val ra by produceState<RaState>(RaState.Loading, g.key) {
        value = if (!RetroAchievements.connected) RaState.Off
        else runCatching { RetroAchievements.progressFor(g)?.let { RaState.Ready(it) } ?: RaState.None }
            .getOrElse { RaState.Failed(it.message ?: "Couldn't reach RetroAchievements") }
    }
    val playFocus = remember { FocusRequester() }
    fun play() {
        val c = choice
        if (c == null) { picking = true; return }
        when (val r = Emulators.launch(context, g, c)) {
            Emulators.Result.Started -> { Playtime.start(g); problem = null; onDismiss() }
            is Emulators.Result.Problem -> problem = r.message
        }
    }

    // Second screen: a big Play button while this is open.
    SideEffect {
        Deck.sheet = DeckGame(com.vaultview.app.data.Game(g.gameId ?: 0, g.title, g.system?.code, g.regions), "Play", Emulators.label(choice, g.system?.code).replace(" · ", ", "), g.baseName) { play() }
    }
    DisposableEffect(g.key) { onDispose { Deck.sheet = null } }

    SidePanel(onDismiss, g.title) {
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            val shape = boxShape(g.system?.code)
            CoverArt(g.gameId, g.title, Modifier.width(if (shape > 1.2f) 220.dp else 150.dp).aspectRatio(shape).clip(CoverCorner), g.system?.code, g.regions, g.baseName)
            Column(Modifier.weight(1f)) {
                Text(g.system?.name ?: "", color = Accent, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                if (played != null) {
                    Text("${Playtime.format(played.seconds)} played", style = MaterialTheme.typography.titleMedium)
                    Text("Last ${android.text.format.DateUtils.getRelativeTimeSpanString(played.lastPlayed)}, ${played.plays} ${if (played.plays == 1) "session" else "sessions"}", color = Muted, style = MaterialTheme.typography.bodySmall)
                } else Text("Not played yet", color = Muted)
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MainButton("Play", { Sfx.tap(Sfx.Cue.SELECT); play() }, Modifier.weight(1f).focusRequester(playFocus), Icons.Filled.PlayArrow, Emulators.label(choice, g.system?.code).replace(" · ", ", "))
            if (g.system != null) ToolButton("Emulator", { picking = true }, height = 54.dp)
            g.gameId?.let { id -> ToolButton("Vault page", { onVimm(id) }, height = 54.dp) }
        }
        problem?.let { Text(it, color = Bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
        Achievements(ra)
        GroupTitle("File")
        Fact("Name", g.fileName); Fact("Size", fileSize(g.size))
        if (g.regions.isNotEmpty()) Fact("Region", g.regions.joinToString(", "))
    }
    LaunchedEffect(Unit) { if (Controls.usingController) runCatching { kotlinx.coroutines.delay(120); playFocus.requestFocus() } }
    if (picking && g.system != null) EmulatorPicker(g.system, onDismiss = { picking = false })
}

private sealed interface RaState {
    data object Loading : RaState
    data object Off : RaState
    data object None : RaState
    data class Failed(val message: String) : RaState
    data class Ready(val p: RetroAchievements.Progress) : RaState
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Achievements(state: RaState) {
    if (state == RaState.Off) return
    GroupTitle("RetroAchievements", note = (state as? RaState.Ready)?.p?.let { "${it.earned} of ${it.total}" })
    when (state) {
        is RaState.Ready -> {
            val p = state.p
            ProgressLine(if (p.total == 0) 0f else p.earned.toFloat() / p.total)
            Text("${p.pointsEarned} of ${p.pointsTotal} points" + if (p.earnedHardcore > 0) ", ${p.earnedHardcore} in hardcore" else "",
                color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp, bottom = 8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                p.achievements.take(24).forEach { a -> AsyncImage(a.badge, a.title, Modifier.size(40.dp)) }
            }
        }
        else -> Text(when (state) { RaState.Loading -> "Checking…"; is RaState.Failed -> state.message; else -> "No achievement set for this game." }, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
}
