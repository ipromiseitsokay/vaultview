package com.vaultview.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vaultview.app.data.Game
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Systems
import com.vaultview.app.data.Vimm

@Composable
fun SearchScreen(onGame: (Game) -> Unit, onBack: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var submitted by rememberSaveable { mutableStateOf("") }
    var system by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    // Results follow the typing: the whole catalog is on the device, so there's nothing to wait for.
    LaunchedEffect(query) { if (query.isNotBlank()) { kotlinx.coroutines.delay(250); submitted = query.trim() } else submitted = "" }
    val state by produceState<Load<List<Game>>?>(null, submitted, system, retry) {
        value = if (submitted.isBlank()) null else try { Load.Ok(Vimm.search(submitted, system)) } catch (e: Exception) { Load.Err(e.message ?: "Search failed") }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 8.dp, end = 14.dp, top = 10.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconPlate(BackIcon, "Back", onBack)
            SearchBox(query, { query = it }, "Game title", { submitted = query.trim() }, { query = ""; submitted = "" }, Modifier.weight(1f), autoFocus = true, startTyping = Settings.ownKeyboard && query.isEmpty())
            Box {
                ToolButton(system?.let { Systems.byCode(it)?.name } ?: "All systems", { menu = true }, trailing = Icons.Filled.ArrowDropDown, height = 44.dp)
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("All systems") }, onClick = { system = null; menu = false })
                    Systems.all.forEach { s -> DropdownMenuItem(text = { Text(s.name) }, onClick = { system = s.code; menu = false }) }
                }
            }
        }
        when (val s = state) {
            null -> CenterMessage("Type part of a title. Results appear as you go.")
            Load.Loading -> SkeletonGrid()
            is Load.Err -> CenterMessage(s.message, "Try again") { retry++ }
            is Load.Ok -> if (s.value.isEmpty()) CenterMessage("Nothing called “$submitted”.") else GameGrid(s.value, onGame, showSystem = system == null)
        }
    }
}
