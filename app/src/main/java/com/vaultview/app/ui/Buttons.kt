package com.vaultview.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** The one loud button on a screen: Download, Play, Install. [progress] fills it from the left. */
@Composable
fun MainButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null,
    detail: String? = null, enabled: Boolean = true, progress: Float? = null, height: Dp = 54.dp,
) {
    Box(
        modifier.height(height).focusRing().clip(Corner).background(if (enabled && progress == null) VimmRed else PanelHi)
            .semantics { if (!enabled) disabled() }.clickable(role = Role.Button) { if (enabled) onClick() },
    ) {
        if (progress != null) Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(VimmRed))
        Row(Modifier.fillMaxHeight().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            val tint = if (enabled) Color.White else Muted
            if (icon != null) { Icon(icon, null, Modifier.size(22.dp), tint = tint); Spacer(Modifier.width(12.dp)) }
            Column {
                Text(text, color = tint, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (detail != null) Text(detail, color = tint.copy(alpha = 0.85f), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Every other button: a flat plate with a short label. */
@Composable
fun ToolButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null,
    enabled: Boolean = true, trailing: ImageVector? = null, height: Dp = 40.dp,
) {
    Row(
        modifier.height(height).focusRing().clip(Corner).background(PanelHi)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val tint = if (enabled) Ink else Muted
        if (icon != null) { Icon(icon, null, Modifier.size(18.dp), tint = tint); Spacer(Modifier.width(8.dp)) }
        Text(text, color = tint, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailing != null) { Spacer(Modifier.width(4.dp)); Icon(trailing, null, Modifier.size(18.dp), tint = Muted) }
    }
}

/** A button that's only an icon. */
@Composable
fun IconPlate(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier, tint: Color = Ink, badge: String? = null) {
    Box(
        modifier.size(40.dp).focusRing().clip(Corner).clickable(onClickLabel = label, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, Modifier.size(22.dp), tint = tint)
        if (badge != null) Text(badge, color = Color(0xFF1B1804), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).background(Accent, Corner).padding(horizontal = 4.dp))
    }
}

/** A choice in a row of choices: plain text, underlined in yellow when it's the current one. */
@Composable
fun Choice(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, pad: Dp = 12.dp) {
    Box(
        modifier.height(36.dp).focusRing().clip(Corner).clickable(role = Role.Tab, onClick = onClick).padding(horizontal = pad),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Ink else Muted, maxLines = 1,
            fontWeight = if (on) FontWeight.Bold else FontWeight.Medium)
        if (on) Box(Modifier.align(Alignment.BottomCenter).size(18.dp, 3.dp).background(Accent))
    }
}

/** A multi-select tag: outlined, filled when picked. */
@Composable
fun Tag(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.height(34.dp).focusRing().clip(Corner).background(if (on) Accent else Color.Transparent)
            .border(1.dp, if (on) Accent else Line, Corner).clickable(role = Role.Checkbox, onClick = onClick).padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = if (on) Color(0xFF1B1804) else Ink, maxLines = 1)
    }
}

/** A settings switch: the whole row is the target, and the state is spelled out. */
@Composable
fun Toggle(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().focusRing().clip(Corner).toggleable(checked, role = Role.Switch, onValueChange = onChange)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, color = Muted, style = MaterialTheme.typography.bodySmall)
        }
        Spacer(Modifier.width(16.dp))
        Text(if (checked) "On" else "Off", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
            color = if (checked) Color(0xFF1B1804) else Muted,
            modifier = Modifier.width(44.dp).background(if (checked) Accent else PanelHi, Corner).padding(vertical = 5.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

/** A heading for a group of things. */
@Composable
fun GroupTitle(text: String, modifier: Modifier = Modifier, note: String? = null) {
    Row(modifier.padding(top = 14.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Text(text, style = MaterialTheme.typography.titleMedium)
        if (note != null) Text(note, color = Muted, style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 10.dp, bottom = 1.dp))
    }
}

/** One line of a details table. */
@Composable
fun Fact(label: String, value: String, width: Dp = 84.dp) {
    Row(Modifier.padding(vertical = 2.dp)) {
        Text(label, color = Muted, style = MaterialTheme.typography.bodySmall, modifier = Modifier.width(width))
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

/** A plain progress bar. */
@Composable
fun ProgressLine(progress: Float?, modifier: Modifier = Modifier, color: Color = Accent) {
    Box(modifier.fillMaxWidth().height(6.dp).background(PanelHi)) {
        if (progress != null) Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0.01f, 1f)).background(color))
    }
}

private fun filled(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(d).toNodes(), fill = SolidColor(Color.Black),
        pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd)
    .build()

private fun lined(name: String, d: String) = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
    .addPath(PathParser().parsePathString(d).toNodes(), stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
    .build()

/** A plain arrow back. */
val BackIcon: ImageVector by lazy { lined("Back", "M11,5l-7,7l7,7 M4.5,12h15.5") }

/** A die showing five. */
val DiceIcon: ImageVector by lazy {
    filled("Dice",
        "M6,3h12a3,3 0 0,1 3,3v12a3,3 0 0,1 -3,3h-12a3,3 0 0,1 -3,-3v-12a3,3 0 0,1 3,-3z" +
            "M8,6.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z M16,6.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z" +
            "M12,10.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z" +
            "M8,14.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z M16,14.5a1.5,1.5 0 1,0 0,3a1.5,1.5 0 1,0 0,-3z")
}

/** Three bars on a baseline. */
val StatsIcon: ImageVector by lazy {
    filled("Stats", "M3.5,19.5h17v1.8h-17z M5,11.5a1,1 0 0,1 1,-1h1.6a1,1 0 0,1 1,1v6.5h-3.6z" +
        "M10.2,5.5a1,1 0 0,1 1,-1h1.6a1,1 0 0,1 1,1v12.5h-3.6z M15.4,13.5a1,1 0 0,1 1,-1h1.6a1,1 0 0,1 1,1v4.5h-3.6z")
}

/** A line-drawn globe. */
val GlobeIcon: ImageVector by lazy {
    lined("Globe", "M12,3a9,9 0 1,0 0,18a9,9 0 1,0 0,-18z" +
        "M12,3c-2.4,2.6 -3.6,5.6 -3.6,9s1.2,6.4 3.6,9 M12,3c2.4,2.6 3.6,5.6 3.6,9s-1.2,6.4 -3.6,9 M3.5,9.2h17 M3.5,14.8h17")
}

/** A magnifier, line-drawn to match. */
val SearchLineIcon: ImageVector by lazy {
    lined("Search", "M10.5,4a6.5,6.5 0 1,0 0,13a6.5,6.5 0 1,0 0,-13z M15.3,15.3l4.7,4.7")
}

/** An arrow going down into a tray, for saving art. */
val SaveArtIcon: ImageVector by lazy {
    lined("SaveArt", "M12,4v10 M7.5,9.8l4.5,4.5l4.5,-4.5 M4.5,15.5v2.5a2,2 0 0,0 2,2h11a2,2 0 0,0 2,-2v-2.5")
}

/** Two arrows passing each other: switch between Vault and Ports, or over to another app. */
val SwapIcon: ImageVector by lazy {
    lined("Swap", "M7,4l-3,3l3,3 M4,7h12a4,4 0 0,1 4,4 M17,20l3,-3l-3,-3 M20,17h-12a4,4 0 0,1 -4,-4")
}

/** A gamepad outline, for the Ports tab. */
val PortsIcon: ImageVector by lazy {
    ImageVector.Builder("Ports", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString(
            "M7,7h10a5,5 0 0,1 4.9,6l-0.6,3a2.6,2.6 0 0,1 -4.5,1.2l-1.8,-2.2h-6l-1.8,2.2a2.6,2.6 0 0,1 -4.5,-1.2l-0.6,-3a5,5 0 0,1 4.9,-6z" +
                "M7,9.5h1.6v1.4h1.4v1.6h-1.4v1.4h-1.6v-1.4h-1.4v-1.6h1.4z" +
                "M16,9.6a1.1,1.1 0 1,0 0,2.2a1.1,1.1 0 1,0 0,-2.2z M18.2,11.8a1.1,1.1 0 1,0 0,2.2a1.1,1.1 0 1,0 0,-2.2z"
        ).toNodes(), fill = SolidColor(Color.Black), pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd)
        .build()
}

/** Two arrows chasing each other round: sync. */
val SyncIcon: ImageVector by lazy {
    lined("Sync", "M19.5,12a7.5,7.5 0 0,1 -12.8,5.3 M4.5,12a7.5,7.5 0 0,1 12.8,-5.3 M17.5,3v4h-4 M6.5,21v-4h4")
}
