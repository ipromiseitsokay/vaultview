package com.vaultview.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.vaultview.app.data.Game
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Err(val message: String) : Load<Nothing>
}

/** Regions the way box collectors write them. */
fun regionTag(region: String) = when (region) {
    "Japan" -> "JPN"; "Europe" -> "EUR"; "Germany" -> "GER"; "France" -> "FRA"; "Spain" -> "ESP"; "Italy" -> "ITA"
    "Australia" -> "AUS"; "Korea" -> "KOR"; "Brazil" -> "BRA"; "China" -> "CHN"; "Canada" -> "CAN"; "United Kingdom" -> "UK"
    "Taiwan" -> "TWN"; "Hong Kong" -> "HK"; "Netherlands" -> "NED"; "Sweden" -> "SWE"; else -> if (region.length <= 5) region else region.take(3).uppercase()
}

fun fileSize(b: Long) = when {
    b >= 1L shl 30 -> "%.2f GB".format(b / 1073741824.0)
    b >= 1L shl 20 -> "%.1f MB".format(b / 1048576.0)
    else -> "%.0f KB".format(b / 1024.0)
}

/** How a system's boxes are shaped (width / height). */
fun boxShape(system: String?) = Systems.find(system)?.boxShape ?: 0.72f

/**
 * Box art at its real proportions, never cropped or padded with filler. If vimm.net has none, tries the
 * libretro thumbnail archive, then the screenshot, then prints the title.
 */
@Composable
fun CoverArt(
    id: Int?, title: String?, modifier: Modifier = Modifier, system: String? = null, regions: List<String> = emptyList(),
    exactName: String? = null, align: Alignment = Alignment.BottomStart,
) {
    val sources = remember(id, system, regions, exactName) {
        (listOfNotNull(id?.let { Vimm.boxArt(it) }, exactName?.let { Vimm.libretroExact(system, it) }) +
            Vimm.libretroBoxArt(system, title, regions) + listOfNotNull(id?.let { Vimm.screenshot(it) })).distinct()
    }
    var stage by remember(sources) { mutableIntStateOf(0) }
    var loaded by remember(sources) { mutableStateOf(false) }
    val ctx = LocalContext.current
    Box(if (loaded) modifier else modifier.placeholder()) {
        if (stage >= sources.size) {
            Text(title ?: "No picture", color = Muted, style = MaterialTheme.typography.titleSmall,
                maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
            return@Box
        }
        val model = sources[stage]
        AsyncImage(
            model = model, contentDescription = title, contentScale = ContentScale.Fit, alignment = align,
            modifier = Modifier.matchParentSize(),
            onSuccess = { st ->
                // Art cached before the app knew about every vimm "not found" picture: those files
                // are tiny. Drop them from the cache and move on to the next source.
                val r = st.result
                val key = r.diskCacheKey
                val stale = r.dataSource == coil.decode.DataSource.DISK && key != null && model.contains("image.php") &&
                    runCatching {
                        coil.Coil.imageLoader(ctx).diskCache?.openSnapshot(key)?.use { it.data.toFile().length() < 4096 }
                    }.getOrNull() == true
                if (stale) {
                    coil.Coil.imageLoader(ctx).diskCache?.remove(key!!)
                    r.memoryCacheKey?.let { coil.Coil.imageLoader(ctx).memoryCache?.remove(it) }
                    stage++
                } else loaded = true
            },
            onError = { stage++ },
        )
    }
}

/** A game on a shelf: the box, its name, and one quiet line. */
@Composable
fun GameTile(
    id: Int?, title: String, system: String?, regions: List<String>, left: String, right: String?, shape: Float,
    modifier: Modifier = Modifier, exactName: String? = null, plain: Boolean = false, onClick: () -> Unit,
) {
    Column(modifier.focusRing().clip(Corner).clickable(onClick = onClick).padding(4.dp)) {
        CoverArt(id, title, Modifier.fillMaxWidth().aspectRatio(shape).clip(CoverCorner), system, regions, exactName)
        if (plain) return@Column
        Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 2, minLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp))
        Row {
            Text(left, style = MaterialTheme.typography.labelSmall, color = Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (right != null) Text(right, style = MaterialTheme.typography.labelSmall, color = Accent)
        }
    }
}

/** Column width that gives each box shape a sensible size. */
fun tileWidth(shape: Float): Dp = when { shape > 1.3f -> 146.dp; shape > 0.95f -> 122.dp; else -> 112.dp }

@Composable
fun GameGrid(
    games: List<Game>, onGame: (Game) -> Unit, showSystem: Boolean = false, state: LazyGridState = rememberLazyGridState(),
) {
    if (Settings.expList && LocalWide.current) { GameList(games, onGame, showSystem); return }
    val shape = if (showSystem) 0.85f else boxShape(games.firstOrNull()?.system)
    val plain = Settings.expCovers
    // Coming back from a game, the highlight belongs on that game, not on the first one.
    var opened by rememberSaveable { mutableIntStateOf(-1) }
    val start = remember(games, opened) { games.indexOfFirst { it.id == opened }.coerceAtLeast(0) }
    LazyVerticalGrid(
        state = state,
        columns = GridCells.Adaptive(tileWidth(shape) * if (plain) 0.8f else 1f),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(if (plain) 4.dp else 10.dp),
        modifier = Modifier.fillMaxSize().mainList(),
    ) {
        itemsIndexed(games, key = { _, g -> g.id }, contentType = { _, _ -> 0 }) { i, g ->
            GameTile(g.id, g.title, g.system, g.regions,
                left = if (showSystem) g.system ?: "" else g.regions.take(3).joinToString(" ") { regionTag(it) },
                right = g.rating, shape = shape, plain = plain,
                modifier = if (i == start) Modifier.initialFocus() else Modifier) { opened = g.id; onGame(g) }
        }
    }
}

/** Experiment: a dense text list, with the highlighted game's box and screenshot beside it. */
@Composable
private fun GameList(games: List<Game>, onGame: (Game) -> Unit, showSystem: Boolean) {
    var opened by rememberSaveable { mutableIntStateOf(-1) }
    val start = remember(games, opened) { games.indexOfFirst { it.id == opened }.coerceAtLeast(0) }
    var looking by remember(games) { mutableStateOf(games.getOrNull(start)) }
    Row(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1.35f).fillMaxHeight().mainList(), contentPadding = PaddingValues(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 16.dp)) {
            itemsIndexed(games, key = { _, g -> g.id }) { i, g ->
                Row(
                    Modifier.fillMaxWidth().then(if (i == start) Modifier.initialFocus() else Modifier)
                        .onFocusChanged { if (it.isFocused) looking = g }.focusRing().clip(Corner)
                        .clickable { if (looking == g || com.vaultview.app.Controls.usingController) { opened = g.id; onGame(g) } else looking = g }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(g.title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(if (showSystem) g.system ?: "" else g.regions.take(2).joinToString(" ") { regionTag(it) }, color = Muted, style = MaterialTheme.typography.labelMedium)
                    Text(g.rating ?: "", color = Accent, style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(38.dp).padding(start = 10.dp))
                }
            }
        }
        // Wait until the highlight rests before loading pictures.
        val shown by produceState(looking, looking) { kotlinx.coroutines.delay(140); value = looking }
        shown?.let { g ->
            Column(Modifier.weight(1f).fillMaxHeight().background(Panel).padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CoverArt(g.id, g.title, Modifier.weight(1.2f).fillMaxWidth(), g.system, g.regions, align = Alignment.TopStart)
                AsyncImage(Vimm.screenshot(g.id), null, Modifier.weight(1f).fillMaxWidth(), contentScale = ContentScale.Fit, alignment = Alignment.TopStart)
            }
        }
    }
}

/** Empty plates while a list loads. */
@Composable
fun SkeletonGrid(shape: Float = 0.72f) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(tileWidth(shape)), userScrollEnabled = false,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        items(12) { Box(Modifier.padding(4.dp).fillMaxWidth().aspectRatio(shape).placeholder()) }
    }
}

@Composable
fun CenterMessage(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = Muted, style = MaterialTheme.typography.bodyLarge, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.widthIn(max = 460.dp))
        if (action != null) ToolButton(action, onAction, Modifier.padding(top = 14.dp).initialFocus())
    }
}

/** The name of a screen, with whatever controls it needs on the right. */
@Composable
fun ScreenTitle(title: String, note: String? = null, onBack: (() -> Unit)? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = if (onBack == null) 18.dp else 8.dp, end = 14.dp, top = 10.dp, bottom = 4.dp).heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { IconPlate(BackIcon, "Back", onBack); Spacer(Modifier.width(6.dp)) }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.headlineMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (note != null) Text(note, color = Muted, style = MaterialTheme.typography.labelLarge, maxLines = 1, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
    }
}

/** Opens a vimm.net page in a real browser tab, where verification and downloads work as normal. */
fun openOnSite(context: Context, url: String) {
    val uri = Uri.parse(url)
    try {
        CustomTabsIntent.Builder()
            .setDefaultColorSchemeParams(
                CustomTabColorSchemeParams.Builder().setToolbarColor(Bg.toArgb()).build()
            )
            .setShowTitle(true)
            .build()
            .launchUrl(context, uri)
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    }
}

/**
 * Opens Android's folder picker. Some handheld builds ship without one, or refuse it from a second
 * screen; say so instead of crashing.
 */
fun androidx.activity.result.ActivityResultLauncher<android.net.Uri?>.launchSafely(context: android.content.Context) {
    try {
        launch(null)
    } catch (e: Exception) {
        android.widget.Toast.makeText(context,
            "Couldn't open Android's folder picker on this device (${e.javaClass.simpleName}).",
            android.widget.Toast.LENGTH_LONG).show()
    }
}
