package com.vaultview.app.ui

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vaultview.app.Sfx
import com.vaultview.app.data.Emulators
import com.vaultview.app.data.Frontends
import com.vaultview.app.data.GameSystem
import com.vaultview.app.data.Library
import com.vaultview.app.data.RetroAchievements
import com.vaultview.app.data.Settings
import com.vaultview.app.data.Updater
import kotlinx.coroutines.launch

private val pages = listOf("Downloads", "Screen and controls", "Emulators", "Frontends", "RetroAchievements", "Experiments", "About and updates")

/** Settings: subjects on the left, that subject's choices on the right. */
@Composable
fun SettingsScreen() {
    var page by rememberSaveable { mutableStateOf(pages[0]) }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Settings")
        if (LocalWide.current) Row(Modifier.fillMaxSize()) {
            Column(Modifier.width(196.dp).padding(start = 14.dp, top = 4.dp).focusGroup()) {
                pages.forEachIndexed { i, t -> PageRow(t, t == page, i == 0) { page = t } }
            }
            key(page) {
                Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(start = 14.dp, end = 18.dp, bottom = 20.dp).widthIn(max = 640.dp)) { Page(page) }
            }
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 14.dp).padding(bottom = 20.dp)) {
            pages.forEach { GroupTitle(it); Page(it) }
        }
    }
}

@Composable
private fun PageRow(title: String, on: Boolean, first: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 1.dp).then(if (first) Modifier.initialFocus() else Modifier).focusRing().clip(Corner)
        .background(if (on) PanelHi else Bg).clickable(onClick = onClick).height(40.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(if (on) Accent else Bg))
        Text(title, color = if (on) Ink else Muted, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun Note(text: String) = Text(text, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp))

@Composable
private fun FolderRow(title: String, value: String, button: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        ToolButton(button, onClick)
    }
}

@Composable
private fun Page(page: String) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val activity = context as? Activity
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { if (it != null) Settings.setFolder(context, it) }
    val pickEsde = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) {
        if (it != null) { Settings.setEsdeFolder(context, it); Settings.updateFrontendExport(true) }
    }
    when (page) {
        "Downloads" -> {
            FolderRow("Games go in", Settings.folderLabel() ?: "Not chosen yet", if (Settings.folderUri == null) "Choose" else "Change") { pickFolder.launchSafely(context) }
            Toggle("Unzip when finished", "Unpacks .zip and .7z files, then removes the archive", Settings.autoExtract) { Settings.updateAutoExtract(it) }
            Toggle("Sort by system", "Into snes, psx, gba and so on, the names ES-DE, iiSU and RetroArch look for", Settings.systemFolders) { Settings.updateSystemFolders(it) }
            GroupTitle("Safety checks", Modifier.padding(horizontal = 10.dp))
            Note("Always on. Every download has to come from vimm.net over a secure connection, including after redirects. Its name, size and first bytes have to look like a game, and no program or script inside an archive is ever unpacked. " +
                "This was added after vimm.net was attacked on 21 December 2026 and served malware under game titles.")
        }
        "Screen and controls" -> {
            Toggle("Full screen", "Hides Android's bars. Swipe in from an edge to see them", Settings.fullscreen) { Settings.updateFullscreen(it); activity?.applyFullscreen() }
            Toggle("Controller hints", "What each button does, along the bottom. On keeps them there with touch too, off never shows them", Settings.hints) { Settings.updateHints(it) }
            Toggle("VaultView keyboard", "The app's own keyboard, on the second screen if there is one. Off uses Android's", Settings.ownKeyboard) { Settings.updateOwnKeyboard(it) }
            val found = remember { DeckController.secondDisplay(context) != null }
            Toggle("Use the second screen", if (found) "Download button, letters and progress on the other screen" else "For the AYN Thor and similar. No second screen here right now", Settings.secondScreen) {
                Settings.updateSecondScreen(it)
                if (it && activity != null) DeckController.show(activity) else DeckController.hide()
            }
            GroupTitle("Menu sounds", Modifier.padding(horizontal = 10.dp))
            Row { Sfx.themes.forEach { (key, label) -> Choice(label, Settings.soundTheme == key, { Settings.updateSoundTheme(key); Sfx.play(Sfx.Cue.SUCCESS, key) }) } }
            if (Settings.soundTheme != "off") Slider(Settings.soundVolume, { Settings.updateSoundVolume(it) }, Modifier.padding(horizontal = 10.dp).widthIn(max = 380.dp),
                valueRange = 0.1f..1f, onValueChangeFinished = { Sfx.play(Sfx.Cue.SELECT) })
        }
        "Emulators" -> {
            val systems = Library.games.mapNotNull { it.system }.distinct().sortedWith(compareBy({ it.brand.ordinal }, { it.year }))
            var picking by remember { mutableStateOf<GameSystem?>(null) }
            val v = Emulators.version
            Note(if (systems.isEmpty()) "Once your Library has games, choose which emulator plays each system here." else "Which emulator opens each system in your Library.")
            systems.forEach { sys ->
                val choice = remember(sys.code, v) { Emulators.effectiveChoice(context, sys.code) }
                Row(Modifier.fillMaxWidth().focusRing().clip(Corner).clickable { picking = sys }.padding(horizontal = 10.dp, vertical = 11.dp)) {
                    Text(sys.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    Text(Emulators.label(choice, sys.code).replace(" · ", ", "), color = if (choice == null) Bad else Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            picking?.let { EmulatorPicker(it, onDismiss = { picking = null }) }
        }
        "Frontends" -> {
            Note("Gives ES-DE and iiSU box art, screenshots and details for your games, so nothing needs scraping. Never overwrites what's already there.")
            FolderRow("ES-DE folder", Frontends.folderLabel() ?: "Not chosen yet. Usually Internal storage/ES-DE", if (Settings.esdeUri == null) "Choose" else "Change") { pickEsde.launchSafely(context) }
            if (Settings.esdeUri != null) {
                Toggle("Add each new download", null, Settings.frontendExport) { Settings.updateFrontendExport(it) }
                val busy = Frontends.busy
                FolderRow("Everything I already have", Frontends.lastResult?.replace(" · ", ", ") ?: "Adds the games in your Library", busy?.let { "${(it * 100).toInt()}%" } ?: "Export") {
                    if (busy == null) scope.launch { Frontends.exportLibrary(context) }
                }
            }
            Note("In iiSU, open Settings, ROM Import, turn on “link ES-DE metadata” and choose the same ROMs folder. “Sort by system” has to be on.")
        }
        "RetroAchievements" -> Column(Modifier.padding(horizontal = 10.dp)) { RetroAchievementsSettings() }
        "Experiments" -> {
            Note("Ideas that may or may not stay. Turn on what sounds good and say which ones to keep.")
            Toggle("List view", "Games as a plain list with the box and a screenshot beside it. Much faster to move through", Settings.expList) { Settings.updateExpList(it) }
            Toggle("Boxes only", "No titles under the art, and more games on screen", Settings.expCovers) { Settings.updateExpCovers(it) }
            Toggle("Arcade idle show", "After a minute without input, shows off random games full screen. A opens the one showing", Settings.expIdle) { Settings.updateExpIdle(it) }
            Toggle("Known good copy check", "Compares finished downloads with the No-Intro and Redump lists, which aren't connected to vimm.net", Settings.expVerify) { Settings.updateExpVerify(it) }
        }
        else -> {
            FolderRow("VaultView ${Updater.currentVersion}", Updater.status ?: if (Updater.repo.isBlank()) "Built without an update source" else "Updates come from github.com/${Updater.repo}",
                when { Updater.busy -> "${(Updater.progress * 100).toInt()}%"; Updater.available != null -> "Install ${Updater.available!!.name}"; else -> "Check" }) {
                if (!Updater.busy) scope.launch { if (Updater.available != null) Updater.install(context) else Updater.check() }
            }
            Note("An unofficial app for browsing vimm.net. Game pages, the human check and the files all come from vimm.net. Ports come from their own developers through Quiver Launcher's catalog.")
        }
    }
}

@Composable
private fun RetroAchievementsSettings() {
    val scope = rememberCoroutineScope()
    var user by remember { mutableStateOf("") }
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(RetroAchievements.connected) { if (RetroAchievements.connected) RetroAchievements.refreshProfile() }

    if (RetroAchievements.connected) {
        val p = RetroAchievements.profile
        Row(verticalAlignment = Alignment.CenterVertically) {
            coil.compose.AsyncImage(
                model = p?.avatar, contentDescription = null,
                modifier = Modifier.size(56.dp).background(PanelHi),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(RetroAchievements.user ?: "", style = MaterialTheme.typography.titleMedium)
                Text(p?.let { "${it.points} points" + if (it.softcorePoints > 0) ", ${it.softcorePoints} softcore" else "" } ?: "Loading…",
                    color = VimmTitle, style = MaterialTheme.typography.bodySmall)
                p?.motto?.let { Text("“$it”", color = Muted, style = MaterialTheme.typography.labelSmall) }
            }
            ToolButton("Disconnect", { RetroAchievements.disconnect() })
        }
        Text("Your progress shows on each game in your Library. Log in to RetroAchievements inside your emulator too (RetroArch, DuckStation, PPSSPP, Dolphin…) to earn them.",
            color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp))
    } else {
        Text("See your achievement progress for each game. Your Web API key is on retroachievements.org under Settings → Keys.",
            color = Muted, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(10.dp))
        TapField(user, { user = it }, "Username", modifier = Modifier.widthIn(max = 420.dp))
        Spacer(Modifier.height(8.dp))
        TapField(key, { key = it }, "Web API key", secret = true, modifier = Modifier.widthIn(max = 420.dp))
        error?.let { Text(it, color = Bad, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(10.dp))
        ToolButton(if (busy) "Checking…" else "Connect", {
            busy = true; error = null
            scope.launch {
                try { RetroAchievements.connect(user, key); key = "" }
                catch (e: Exception) { error = e.message ?: "Couldn't connect" }
                finally { busy = false }
            }
        }, enabled = !busy && user.isNotBlank() && key.isNotBlank())
    }
}
