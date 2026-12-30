package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultview.app.Sfx
import com.vaultview.app.data.Brand
import com.vaultview.app.data.Game
import com.vaultview.app.data.GameSystem
import com.vaultview.app.data.Library
import com.vaultview.app.data.LibraryGame
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One result from the roller: something to download, or something already on the device. */
private sealed interface Pick {
    val id: Int?; val title: String; val system: String?; val regions: List<String>; val exact: String?
    data class Vault(val g: Game) : Pick {
        override val id get() = g.id; override val title get() = g.title; override val system get() = g.system
        override val regions get() = g.regions; override val exact: String? get() = null
    }
    data class Owned(val g: LibraryGame) : Pick {
        override val id get() = g.gameId; override val title get() = g.title; override val system get() = g.system?.code
        override val regions get() = g.regions; override val exact: String? get() = g.baseName
    }
}

/** "Surprise me": spins through box art and lands on a random game, from the Vault or your Library. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RandomSheet(onDismiss: () -> Unit, onGame: (Game) -> Unit, onOwned: (LibraryGame) -> Unit) {
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val wide = LocalWide.current
    var fromLibrary by rememberSaveable { mutableStateOf(false) }
    var topOnly by rememberSaveable { mutableStateOf(true) }
    var brands by remember { mutableStateOf(setOf<Brand>()) }
    var systems by remember { mutableStateOf(setOf<String>()) }
    var frame by remember { mutableStateOf<Pick?>(null) }
    var result by remember { mutableStateOf<Pick?>(null) }
    var rolling by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val rollFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val takeFocus = remember { androidx.compose.ui.focus.FocusRequester() }

    // Which systems the roll can come from.
    fun allowed(): List<GameSystem> {
        val owned = if (fromLibrary) Library.games.mapNotNull { it.system }.toSet() else null
        return Systems.all.filter { s ->
            (owned == null || s in owned) &&
                (systems.isEmpty() || s.code in systems) &&
                (brands.isEmpty() || s.brand in brands || s.code in systems)
        }
    }

    suspend fun pickOne(): Pick? {
        val pool = allowed()
        if (pool.isEmpty()) return null
        if (fromLibrary) {
            val codes = pool.map { it.code }.toSet()
            return Library.games.filter { it.system?.code in codes }.randomOrNull()?.let { Pick.Owned(it) }
        }
        repeat(6) {
            val sys = pool.random()
            val list = if (topOnly) Vimm.topGames(sys.code)
                else Vimm.section(sys.code, Vimm.sections.random())
            val good = list.filter { g -> g.tags.none { it == "Unlicensed" || it == "Hack" } }
            good.randomOrNull()?.let { return Pick.Vault(it.copy(system = it.system ?: sys.name)) }
        }
        return null
    }

    fun roll() {
        if (rolling) return
        rolling = true; problem = null; result = null
        scope.launch {
            val answer = async { runCatching { pickOne() }.getOrNull() }
            // Faces for the reel: anything already loaded, so the spin starts instantly.
            val faces: List<Pick> = if (fromLibrary) Library.games.shuffled().take(30).map { Pick.Owned(it) }
                else allowed().flatMap { s -> Vimm.savedNow("top:${s.code}").orEmpty() }
                    .shuffled().take(30).map { Pick.Vault(it) }
            var wait = 55L
            var spins = 0
            while (spins < 18 || !answer.isCompleted) {
                if (faces.isNotEmpty()) frame = faces[spins % faces.size]
                Sfx.play(Sfx.Cue.MOVE)
                delay(wait)
                spins++
                if (spins > 10) wait = (wait * 1.12).toLong().coerceAtMost(240)
                if (spins > 80) break
            }
            val p = answer.await()
            if (p == null) {
                problem = if (allowed().isEmpty()) "Nothing matches those choices." else "Couldn't reach vimm.net. Try again."
                frame = null
            } else {
                frame = p; result = p
                Sfx.play(Sfx.Cue.SUCCESS)
            }
            rolling = false
            if (result != null && com.vaultview.app.Controls.usingController) runCatching { delay(120); takeFocus.requestFocus() }
        }
    }

    SidePanel(onDismiss, "Surprise me", if (wide) 680.dp else 560.dp) {
        val f = frame
        val r = result
        Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Box(Modifier.size(196.dp).background(Bg), contentAlignment = Alignment.Center) {
                if (f != null) CoverArt(f.id, f.title, Modifier.fillMaxSize().padding(10.dp), f.system, f.regions, f.exact, Alignment.Center)
                else Icon(DiceIcon, null, Modifier.size(56.dp), tint = Line)
            }
            Column(Modifier.weight(1f)) {
                Text(if (f == null) "Not sure what to play?" else f.title, style = MaterialTheme.typography.titleLarge, maxLines = 3, overflow = TextOverflow.Ellipsis, minLines = 2)
                Text(if (f == null) "Pick where to look, then roll." else f.system?.let { Systems.find(it)?.name ?: it } ?: "", color = Muted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (r != null && !rolling) MainButton(if (r is Pick.Owned) "Play it" else "See the game", {
                        onDismiss()
                        when (r) { is Pick.Vault -> onGame(r.g); is Pick.Owned -> onOwned(r.g) }
                    }, Modifier.weight(1f).focusRequester(takeFocus))
                    if (r == null) MainButton(if (rolling) "Rolling" else "Roll", { roll() }, Modifier.weight(1f).focusRequester(rollFocus), DiceIcon)
                    else ToolButton("Again", { roll() }, icon = DiceIcon, height = 54.dp)
                }
                problem?.let { Text(it, color = Bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
        GroupTitle("Look in")
        Row { Choice("The Vault", !fromLibrary, { fromLibrary = false }); Choice("My Library", fromLibrary, { fromLibrary = true }) }
        if (!fromLibrary) Toggle("Only well-known games", "From each system's Top 10", topOnly) { topOnly = it }
        GroupTitle("Made by", note = "any, unless you pick")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Brand.entries.forEach { b -> Tag(b.label, b in brands, { brands = if (b in brands) brands - b else brands + b }) }
        }
        GroupTitle("Systems")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Systems.all.filter { brands.isEmpty() || it.brand in brands }.forEach { s ->
                Tag(s.name, s.code in systems, { systems = if (s.code in systems) systems - s.code else systems + s.code })
            }
        }
    }
    LaunchedEffect(Unit) { if (com.vaultview.app.Controls.usingController) runCatching { delay(300); rollFocus.requestFocus() } }
    // Load a few Top 10 lists (saved on disk after the first time) so the reel has covers to spin through.
    LaunchedEffect(brands, systems, fromLibrary) {
        if (!fromLibrary) allowed().shuffled().take(5).forEach { s ->
            runCatching { prefetchArt(context, Vimm.topGames(s.code), 10) }
        }
    }
}
