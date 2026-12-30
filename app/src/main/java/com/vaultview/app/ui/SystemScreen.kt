package com.vaultview.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vaultview.app.Controls
import com.vaultview.app.data.Game
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val ALL = "ALL"
private val sections = listOf(ALL, "#") + ('A'..'Z').map { it.toString() }

@Composable
fun SystemScreen(code: String, onBack: () -> Unit, onGame: (Game) -> Unit) {
    val sys = Systems.byCode(code) ?: return CenterMessage("Unknown system")
    val wide = LocalWide.current
    var section by rememberSaveable { mutableStateOf(ALL) }
    var byRating by rememberSaveable { mutableStateOf(true) }
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var region by rememberSaveable { mutableStateOf<String?>(null) }
    // Second screen: letter jumps. L2 and R2 step through them too.
    SideEffect {
        Deck.letters = DeckLetters(sections, section) { section = it }
        Controls.onSection = { d -> if (submitted.isBlank()) { section = sections[(sections.indexOf(section) + d + sections.size) % sections.size]; region = null; true } else false }
    }
    DisposableEffect(code) { onDispose { Deck.letters = null; Controls.onSection = { false } } }
    var pagesDone by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    var retry by remember { mutableIntStateOf(0) }

    val state by produceState<Load<List<Game>>>(Load.Loading, section, submitted, retry) {
        value = Load.Loading
        pagesDone = 0
        value = try {
            Load.Ok(
                when {
                    submitted.isNotBlank() -> Vimm.search(submitted, code)
                    section == ALL -> Vimm.allGames(code) { partial, n ->
                        pagesDone = n
                        if (partial.isNotEmpty()) value = Load.Ok(partial)
                    }
                    else -> Vimm.section(code, section)
                }
            ).also { pagesDone = Vimm.sections.size }
        } catch (e: Exception) {
            Load.Err(e.message ?: "Couldn't reach vimm.net")
        }
    }
    val raw = (state as? Load.Ok)?.value.orEmpty()
    // vimm's own Top 10 for the system leads the "Top rated" order.
    val topIds by produceState(emptyList<Int>(), code) { value = runCatching { Vimm.topGames(code).map { it.id } }.getOrDefault(emptyList()) }
    // Sort off the main thread; big systems have thousands of games.
    val games by produceState(raw, raw, byRating, topIds) {
        value = withContext(Dispatchers.Default) {
            if (byRating) rankTopRated(raw, topIds) else raw.sortedBy { it.title.lowercase() }
        }
    }
    LaunchedEffect(games.take(30).map { it.id }) { prefetchArt(context, games, 30) }
    val regions = remember(games) { games.flatMap { it.regions }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(10).map { it.key } }

    val shown = remember(games, region) { if (region == null) games else games.filter { region in it.regions } }
    val grid = rememberLazyGridState()
    LaunchedEffect(section, byRating, region, submitted) { grid.scrollToItem(0) }
    val headerShown = rememberHeaderVisible(grid)
    var searching by rememberSaveable { mutableStateOf(false) }

    // Results follow the typing, like the main search.
    LaunchedEffect(query) { if (searching && query.isNotBlank()) { kotlinx.coroutines.delay(300); submitted = query.trim(); region = null } else if (searching) submitted = "" }

    Column(Modifier.fillMaxSize()) {
        if (headerShown || state !is Load.Ok) {
            ScreenTitle(sys.name, if (state is Load.Ok) "%,d games".format(shown.size) else "", onBack) {
                if (wide || !searching) {
                    if (searching) SearchBox(query, { query = it }, "Search ${sys.name}", { submitted = query.trim(); region = null },
                        { query = ""; submitted = ""; searching = false }, Modifier.width(260.dp), startTyping = submitted.isBlank())
                    else ToolButton("Find", { searching = true }, icon = SearchLineIcon)
                    RegionPicker(regions, region) { region = it }
                }
            }
            if (!wide && searching) SearchBox(query, { query = it }, "Search ${sys.name}", { submitted = query.trim(); region = null },
                { query = ""; submitted = ""; searching = false }, Modifier.fillMaxWidth().padding(horizontal = 14.dp), startTyping = submitted.isBlank())
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                if (submitted.isBlank()) {
                    LazyRow(Modifier.weight(1f), state = rememberLazyListState(sections.indexOf(section).coerceAtLeast(0))) {
                        items(sections) { s -> Choice(if (s == ALL) "All" else s, s == section, { section = s; region = null }, pad = if (s == ALL) 10.dp else 6.dp) }
                    }
                } else Text("Results for “$submitted”", color = Muted, modifier = Modifier.weight(1f).padding(start = 8.dp))
                Choice("Best rated", byRating, { byRating = true }); Choice("A to Z", !byRating, { byRating = false })
            }
            if (section == ALL && submitted.isBlank() && Vimm.incomplete && state is Load.Ok)
                Text("Only the Top 10 is saved on this device yet. Pick a letter for more.", color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(start = 20.dp))
        }
        when (val s = state) {
            Load.Loading -> SkeletonGrid(sys.boxShape)
            is Load.Err -> CenterMessage(s.message, "Try again") { retry++ }
            is Load.Ok -> if (shown.isEmpty() && raw.isEmpty()) CenterMessage("No games here.") else GameGrid(shown, onGame, state = grid)
        }
    }
}

@Composable
private fun RegionPicker(regions: List<String>, selected: String?, onPick: (String?) -> Unit) {
    if (regions.size < 2 && selected == null) return
    var open by remember { mutableStateOf(false) }
    Box {
        ToolButton(selected ?: "All regions", { open = true }, trailing = Icons.Filled.ArrowDropDown)
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("All regions") }, onClick = { onPick(null); open = false })
            regions.forEach { r -> DropdownMenuItem(text = { Text(r) }, onClick = { onPick(r); open = false }) }
        }
    }
}

/** Re-releases, chips, pirates, demos and the like: they tend to have a perfect score from a vote or two. */
private val sideRelease = Regex(
    """\((?:[^)]*\b)?(Virtual Console|Switch Online|Classic Mini|Enhancement Chip|Competition|Pirate|Proto|Prototype|Beta|Demo|Sample|Kiosk|BIOS|Program|Test|Collection|Evercade|Aftermarket|Unl)\b""",
    RegexOption.IGNORE_CASE,
)

/**
 * "Top rated" order: vimm's Top 10 first, then regular releases by rating (a lone 10.0 usually
 * means one or two votes, so it counts a little lower), then side releases, then unrated games.
 */
internal fun rankTopRated(games: List<Game>, topIds: List<Int>): List<Game> {
    fun junk(g: Game) = sideRelease.containsMatchIn(g.title) || g.tags.any { it == "Unlicensed" || it == "Hack" || it == "Prototype" }
    fun score(g: Game): Double = g.rating?.toDoubleOrNull()?.let { if (it >= 9.95) it - 1.2 else it } ?: -1.0
    return games.sortedWith(
        compareBy<Game> { topIds.indexOf(it.id).let { i -> if (i < 0) Int.MAX_VALUE else i } }
            .thenBy { if (it.rating == null) 2 else if (junk(it)) 1 else 0 }
            .thenByDescending { score(it) }
            .thenBy { it.title.lowercase() }
    )
}
