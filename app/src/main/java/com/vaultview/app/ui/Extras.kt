package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vaultview.app.data.Catalog
import com.vaultview.app.data.Game
import com.vaultview.app.data.Library
import com.vaultview.app.data.Playtime
import com.vaultview.app.data.RetroAchievements
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm

/** Today's pick: one of the systems' Top 10s, the same for everyone on a given day. */
fun gameOfTheDay(): Game? {
    val pool = Systems.all.flatMap { Catalog.systemNow(it.code)?.top.orEmpty() }.sortedBy { it.id }
    if (pool.isEmpty()) return null
    val day = System.currentTimeMillis() / 86_400_000L
    return pool[((day * 7919L) % pool.size).toInt()]
}

/** Today's pick: the box, what it is, and what it looks like running. */
@Composable
fun TodaysPick(game: Game, modifier: Modifier = Modifier, onOpen: () -> Unit) {
    var wide by remember(game.id) { mutableStateOf(true) }
    val room = LocalWide.current
    Row(modifier.fillMaxWidth().padding(top = 8.dp).height(150.dp).focusRing().clip(Corner).background(Panel).clickable(onClick = onOpen)) {
        CoverArt(game.id, game.title, Modifier.fillMaxHeight().aspectRatio(boxShape(game.system)), game.system, game.regions)
        Column(Modifier.weight(1f).fillMaxHeight().padding(horizontal = 18.dp, vertical = 14.dp)) {
            Text("Game of the day", color = Accent, style = MaterialTheme.typography.labelLarge)
            Text(game.title, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
            Spacer(Modifier.weight(1f))
            Text(listOfNotNull(game.system, game.rating?.let { "rated $it" }).joinToString(", "), color = Muted, style = MaterialTheme.typography.bodyMedium)
        }
        if (wide && room) AsyncImage(Vimm.screenshot(game.id), null, Modifier.fillMaxHeight().aspectRatio(4f / 3f).background(Color.Black), contentScale = ContentScale.Fit, onError = { wide = false })
    }
}

/** Your play history. */
@Composable
fun StatsPanel(onDismiss: () -> Unit) {
    val played = Library.games.mapNotNull { g -> Playtime.of(g)?.let { g to it } }
    val total = Playtime.records.values.sumOf { it.seconds }
    val sessions = Playtime.records.values.sumOf { it.plays }
    val top = played.sortedByDescending { it.second.seconds }.take(8)
    val bySystem = played.groupBy { it.first.system }.mapValues { (_, v) -> v.sumOf { it.second.seconds } }.entries.sortedByDescending { it.value }.take(8)

    SidePanel(onDismiss, "Your stats") {
        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Number(Playtime.format(total), "played"); Number("${played.size}", if (played.size == 1) "game" else "games")
            Number("$sessions", if (sessions == 1) "session" else "sessions")
            RetroAchievements.profile?.let { Number("%,d".format(it.points), "RA points") }
        }
        if (top.isNotEmpty()) {
            GroupTitle("Most played")
            val max = top.first().second.seconds.coerceAtLeast(1)
            top.forEach { (g, r) ->
                Row(Modifier.padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverArt(g.gameId, null, Modifier.size(46.dp), g.system?.code, g.regions, g.baseName, Alignment.Center)
                    Column(Modifier.weight(1f).padding(start = 12.dp)) { Bar(g.title, Playtime.format(r.seconds), r.seconds.toFloat() / max, g.system?.brand?.color) }
                }
            }
        }
        if (bySystem.size > 1) {
            GroupTitle("By system")
            val max = bySystem.first().value.coerceAtLeast(1)
            bySystem.forEach { (sys, secs) -> Bar(sys?.name ?: "Other", Playtime.format(secs), secs.toFloat() / max, sys?.brand?.color); Spacer(Modifier.height(8.dp)) }
        }
    }
}

@Composable
private fun Number(value: String, label: String) = Column {
    Text(value, style = MaterialTheme.typography.headlineLarge)
    Text(label, color = Muted, style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun Bar(label: String, value: String, fraction: Float, color: Color?) {
    Row {
        Text(label, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = Muted, style = MaterialTheme.typography.bodySmall)
    }
    Spacer(Modifier.height(4.dp))
    ProgressLine(fraction, color = color ?: Muted)
}

/**
 * Experiment: leave the controller alone for a minute and the screen fills with games being shown off,
 * the way arcade machines did. A opens the one on screen; anything else goes back.
 */
@Composable
fun IdleShow(onGame: (Game) -> Unit) {
    var game by remember { mutableStateOf<Game?>(null) }
    var misses by remember { mutableIntStateOf(0) }
    fun next() { Systems.all.randomOrNull()?.let { Catalog.systemNow(it.code)?.top?.randomOrNull() }?.let { game = it } }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(if (game == null) 2_000 else 7_000)
            val idle = android.os.SystemClock.uptimeMillis() - com.vaultview.app.Controls.lastInput > 60_000
            if (!idle) { game = null; continue }
            if (Nav.panels.isNotEmpty() || WebHost.showing) continue
            misses = 0
            next()
        }
    }
    DisposableEffect(Unit) {
        com.vaultview.app.Controls.onWake = { select ->
            val shown = game
            game = null
            if (shown != null && select) onGame(shown)
            shown != null
        }
        onDispose { com.vaultview.app.Controls.onWake = { _ -> false } }
    }
    val g = game ?: return
    Box(Modifier.fillMaxSize().background(Color.Black).clickable { game = null }) {
        AsyncImage(Vimm.screenshot(g.id), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit,
            // Not every game has a screenshot: move on, but not forever when offline.
            onError = { if (misses++ < 5) next() else game = null })
        Column(Modifier.align(Alignment.BottomStart).padding(24.dp).background(Bg).clickable { game = null; onGame(g) }.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(g.title, style = MaterialTheme.typography.headlineSmall)
            Text(g.system ?: "", color = Muted)
        }
    }
}
