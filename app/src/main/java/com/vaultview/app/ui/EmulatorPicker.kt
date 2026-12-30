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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.vaultview.app.data.Emulators
import com.vaultview.app.data.GameSystem
import com.vaultview.app.data.Installer
import kotlinx.coroutines.launch

/** Choose which emulator (and RetroArch core) plays a system's games. */
@Composable
fun EmulatorPicker(system: GameSystem, onDismiss: () -> Unit, onPicked: () -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val v = Emulators.version // re-check what's installed after returning from an install
    val current = Emulators.effectiveChoice(context, system.code)
    val options = remember(system.code, v) {
        Emulators.forSystem(system.code).map { it to (Emulators.installedPackage(context, it) != null) }
            .sortedWith(compareBy({ !it.second }, { it.first.id != current?.emulatorId }, { Emulators.rank(system.code, it.first.id) }))
    }
    fun pick(c: Emulators.Choice) { Emulators.setChoice(system.code, c); onPicked(); onDismiss() }

    SidePanel(onDismiss, "${system.name} emulator") {
        val have = options.filter { it.second }
        val get = options.filter { !it.second }
        var first = true
        have.forEach { (emu, _) ->
            if (emu.id == "retroarch") Emulators.cores[system.code].orEmpty().forEach { (label, core) ->
                Option("RetroArch", "$label core", current?.emulatorId == "retroarch" && current.core == core, first) { pick(Emulators.Choice("retroarch", core)) }
                first = false
            } else { Option(emu.name, null, current?.emulatorId == emu.id, first) { pick(Emulators.Choice(emu.id)) }; first = false }
        }
        Option("Ask every time", "Android shows a list of apps", current?.emulatorId == "other", first && get.isEmpty()) { pick(Emulators.Choice("other")) }
        if (get.isNotEmpty()) {
            GroupTitle(if (have.isEmpty()) "Get one of these" else "Others you could get")
            get.forEachIndexed { i, (emu, _) -> InstallRow(emu, first = have.isEmpty() && i == 0) { scope.launch { Installer.install(context, emu.id) } } }
        }
    }
}

@Composable
private fun Option(title: String, subtitle: String?, selected: Boolean, first: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp).then(if (first) Modifier.initialFocus() else Modifier)
            .focusRing().clip(Corner).background(if (selected) PanelHi else Panel).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        if (selected) Text("Using this", color = Accent, style = MaterialTheme.typography.labelLarge)
    }
}

/** An emulator that isn't installed, and a button to get it. */
@Composable
private fun InstallRow(emu: Emulators.Emulator, first: Boolean, onInstall: () -> Unit) {
    val source = Emulators.sources[emu.id]
    val p = Installer.progress[emu.id]
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(emu.name, style = MaterialTheme.typography.titleSmall)
            Text(Installer.messages[emu.id] ?: when (source) { is Emulators.Source.PlayStore -> "On Google Play"; null -> "Not available here"; else -> "Free, from its own developers" },
                style = MaterialTheme.typography.bodySmall, color = Muted)
            if (p != null) ProgressLine(p, Modifier.padding(top = 6.dp))
        }
        if (source != null) ToolButton(p?.let { "${(it * 100).toInt()}%" } ?: "Get", onInstall, if (first) Modifier.initialFocus() else Modifier, enabled = p == null)
    }
}
