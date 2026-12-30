package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridItemSpanScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultview.app.data.Brand
import com.vaultview.app.data.Catalog
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Game
import com.vaultview.app.data.GameSystem
import com.vaultview.app.data.Library
import com.vaultview.app.data.LibraryGame
import com.vaultview.app.data.Playtime
import com.vaultview.app.data.Systems

private val full: LazyGridItemSpanScope.() -> GridItemSpan = { GridItemSpan(maxLineSpan) }

/** Browse: what you were playing, today's pick, then every system grouped by who made it. */
@Composable
fun HomeScreen(onSystem: (String) -> Unit, onGame: (Game) -> Unit, onSearch: () -> Unit, onOwned: (LibraryGame) -> Unit, onRandom: () -> Unit) {
    val wide = LocalWide.current
    val pick = remember(Catalog.built) { gameOfTheDay() }
    val total = remember(Catalog.built) { Systems.all.sumOf { Catalog.systemNow(it.code)?.games?.size ?: 0 } }
    val playing = remember(Library.games, Playtime.records.size, Playtime.records.values.sumOf { it.plays }) {
        Library.games.mapNotNull { g -> Playtime.of(g)?.let { g to it } }.sortedByDescending { it.second.lastPlayed }.take(8)
    }
    val recent = remember(Downloads.items.size) { Downloads.library().take(10) }

    var opened by rememberSaveable { mutableStateOf<String?>(null) } // the tile to come back to
    LazyVerticalGrid(
        columns = GridCells.Adaptive(if (wide) 212.dp else 160.dp),
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxSize().mainList(),
    ) {
        item(span = full, key = "top") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    Modifier.weight(1f).height(44.dp).then(if (playing.isEmpty() && opened == null) Modifier.initialFocus() else Modifier)
                        .focusRing().clip(Corner).background(PanelHi).clickable(onClick = onSearch).padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(SearchLineIcon, null, Modifier.size(20.dp), tint = Muted)
                    Text(if (total > 0) "Search %,d games".format(total) else "Search the Vault", color = Muted, style = MaterialTheme.typography.bodyLarge,
                        maxLines = 1, modifier = Modifier.padding(start = 10.dp))
                }
                ToolButton("Surprise me", onRandom, icon = DiceIcon, height = 44.dp)
            }
        }
        if (playing.isNotEmpty()) {
            item(span = full, key = "playing-t") { GroupTitle("Keep playing") }
            item(span = full, key = "playing") {
                Shelf(playing, { it.first.key }) { i, (g, r) ->
                    ShelfTile(g.gameId, g.title, g.system?.code, g.regions, Playtime.format(r.seconds), g.baseName,
                        if (i == 0 && opened == null) Modifier.initialFocus() else Modifier) { onOwned(g) }
                }
            }
        }
        if (pick != null) item(span = full, key = "pick") { TodaysPick(pick, if (opened == "today") Modifier.initialFocus() else Modifier) { opened = "today"; onGame(pick) } }
        if (recent.isNotEmpty()) {
            item(span = full, key = "recent-t") { GroupTitle("Just downloaded") }
            item(span = full, key = "recent") {
                Shelf(recent, { it.key }) { _, d ->
                    ShelfTile(d.gameId, d.title, d.system?.code, emptyList(), d.system?.name ?: "") {
                        Library.games.firstOrNull { it.gameId == d.gameId }?.let(onOwned) ?: onGame(Game(d.gameId, d.title, d.system?.name))
                    }
                }
            }
        }
        Brand.entries.forEach { b ->
            val list = Systems.all.filter { it.brand == b }.sortedWith(compareBy({ it.handheld }, { it.year }))
            if (list.isEmpty()) return@forEach
            item(span = full, key = "h-${b.name}") { GroupTitle(b.label) }
            itemsIndexed(list, key = { _, s -> s.code }, contentType = { _, _ -> "system" }) { _, s ->
                SystemRow(s, if (s.code == opened) Modifier.initialFocus() else Modifier) { opened = s.code; onSystem(s.code) }
            }
        }
    }
}

@Composable
private fun <T> Shelf(items: List<T>, key: (T) -> Any, tile: @Composable (Int, T) -> Unit) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.Bottom,
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp), modifier = Modifier.bleed(6.dp).stopAtEnd(),
    ) { itemsIndexed(items, key = { _, t -> key(t) }) { i, t -> tile(i, t) } }
}

/** Boxes of different shapes stand on the same line, all the same height, like a real shelf. */
@Composable
private fun ShelfTile(
    id: Int?, title: String, system: String?, regions: List<String>, note: String, exact: String? = null,
    modifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val h = 132.dp
    val w = (h * boxShape(system)).coerceAtLeast(92.dp)
    Column(modifier.focusRing().clip(Corner).clickable(onClick = onClick).padding(4.dp).width(w)) {
        CoverArt(id, title, Modifier.height(h).fillMaxWidth().clip(CoverCorner), system, regions, exact)
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        Text(note, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** One system: its name, year and size, with its best-known box at the end of the row. */
@Composable
private fun SystemRow(sys: GameSystem, modifier: Modifier, onClick: () -> Unit) {
    val data = remember(sys.code, Catalog.built) { Catalog.systemNow(sys.code) }
    val top = data?.top?.let { l -> l.firstOrNull { !it.title.startsWith("[BIOS]") } ?: l.firstOrNull() }
    Row(
        modifier.fillMaxWidth().height(68.dp).focusRing().clip(Corner).background(Panel).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(sys.brand.color))
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(sys.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(if (data != null) "${sys.year}, %,d games".format(data.games.size) else "${sys.year}", color = Muted, style = MaterialTheme.typography.labelSmall)
        }
        if (top != null) CoverArt(top.id, null, Modifier.fillMaxHeight().aspectRatio(sys.boxShape.coerceAtMost(1.1f)), sys.code, top.regions, align = Alignment.CenterEnd)
    }
}
