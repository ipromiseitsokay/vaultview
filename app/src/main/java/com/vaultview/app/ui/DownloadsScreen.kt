package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultview.app.data.DownloadItem
import com.vaultview.app.data.DownloadState
import com.vaultview.app.data.Downloads
import com.vaultview.app.data.Game
import com.vaultview.app.data.Library
import com.vaultview.app.data.LibraryGame
import com.vaultview.app.data.Settings

@Composable
fun DownloadsScreen(onGame: (Game) -> Unit, onOwned: (LibraryGame) -> Unit = {}) {
    val active = Downloads.items.filter { it.active }
    val failed = Downloads.items.filter { it.state == DownloadState.FAILED || it.state == DownloadState.CANCELLED }
    val done = Downloads.items.filter { it.state == DownloadState.DONE }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Downloads", Settings.folderLabel()?.let { "into $it" }) {
            if (done.isNotEmpty() || failed.isNotEmpty()) ToolButton("Clear list", { Downloads.clearFinished() })
        }
        if (Downloads.items.isEmpty()) { CenterMessage("Nothing here yet. Games you download show their progress on this page."); return@Column }
        LazyColumn(Modifier.fillMaxSize().mainList(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (active.isNotEmpty()) { item { GroupTitle("Downloading") }; items(active, key = { it.key }) { ActiveRow(it) } }
            if (failed.isNotEmpty()) { item { GroupTitle("Didn't finish") }; items(failed, key = { it.key }) { FailedRow(it, onGame) } }
            if (done.isNotEmpty()) { item { GroupTitle("Done") }; items(done, key = { it.key }) { DoneRow(it, onGame, onOwned) } }
        }
    }
}

private fun eta(d: DownloadItem): String? {
    if (d.speed <= 0 || d.total <= 0) return null
    val s = (d.total - d.bytes) / d.speed
    return if (s < 60) "${s}s left" else "${s / 60} min left"
}

@Composable
private fun Line(d: DownloadItem, modifier: Modifier = Modifier, middle: @Composable ColumnScope.() -> Unit, end: @Composable RowScope.() -> Unit) {
    Row(modifier.fillMaxWidth().background(Panel).padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
        CoverArt(d.gameId, null, Modifier.size(56.dp), d.system?.code, align = Alignment.Center)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(d.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            middle()
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically, content = end)
    }
}

@Composable
private fun ActiveRow(d: DownloadItem) = Line(d, middle = {
    ProgressLine(if (d.state == DownloadState.QUEUED) null else d.progress, Modifier.padding(vertical = 6.dp))
    Text(when (d.state) {
        DownloadState.QUEUED -> "Waiting for the one before it"
        DownloadState.EXTRACTING -> "Unpacking, ${(d.progress * 100).toInt()}%"
        else -> listOfNotNull(if (d.total > 0) "${fileSize(d.bytes)} of ${fileSize(d.total)}" else fileSize(d.bytes), d.speed.takeIf { it > 0 }?.let { "${fileSize(it)}/s" }, eta(d)).joinToString("   ")
    }, color = Muted, style = MaterialTheme.typography.bodySmall)
}) {
    Text("${(d.progress * 100).toInt()}%", style = MaterialTheme.typography.titleMedium)
    IconPlate(Icons.Filled.Close, "Cancel", { Downloads.cancel(d) })
}

@Composable
private fun FailedRow(d: DownloadItem, onGame: (Game) -> Unit) {
    val context = LocalContext.current
    Line(d, middle = {
        Text(if (d.state == DownloadState.CANCELLED) "Cancelled" else d.message ?: "Failed", color = if (d.state == DownloadState.CANCELLED) Muted else Bad,
            style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }) {
        // A blocked file isn't a hiccup, so there's no quick retry: go back to the game's page instead.
        if (d.request != null && !d.blocked) ToolButton("Retry", { Downloads.retry(context, d) })
        else ToolButton("Open", { onGame(Game(d.gameId, d.title, d.system?.name)) })
        IconPlate(Icons.Filled.Close, "Remove", { Downloads.remove(d) })
    }
}

@Composable
private fun DoneRow(d: DownloadItem, onGame: (Game) -> Unit, onOwned: (LibraryGame) -> Unit) {
    val owned = remember(d.key, Library.games) { Library.games.firstOrNull { it.gameId == d.gameId } }
    val open = { owned?.let(onOwned) ?: onGame(Game(d.gameId, d.title, d.system?.name)) }
    Line(d, Modifier.focusRing().clip(Corner).clickable(onClick = open), middle = {
        Text(listOfNotNull(d.system?.name, d.finishedAt.takeIf { it > 0 }?.let { android.text.format.DateUtils.getRelativeTimeSpanString(it).toString() }).joinToString(", "),
            color = Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1)
        d.check?.let { Text(it, color = if (it.startsWith("Matches")) Good else Muted, style = MaterialTheme.typography.bodySmall, maxLines = 1) }
    }) {
        if (owned != null) ToolButton("Play", open)
        IconPlate(Icons.Filled.Close, "Remove from list", { Downloads.remove(d) })
    }
}
