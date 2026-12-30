package com.vaultview.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vaultview.app.Controls
import com.vaultview.app.Sfx
import com.vaultview.app.data.Settings

/**
 * The app's own keyboard. It lives inside the app's window, so nothing covers the results and the
 * controller works on it the same way as everywhere else. With a second screen in use it shows there
 * instead, sized for thumbs, and the controller still moves the highlighted key.
 *
 * The highlighted key is kept here rather than as Compose focus: the field being typed into keeps its
 * own highlight, and both screens can draw the same keyboard.
 */
object Typing {
    /** What's being typed into. [owner] tells fields apart. */
    class Session(val owner: Any, val label: String, val secret: Boolean, val text: () -> String, val change: (String) -> Unit, val done: () -> Unit)

    enum class Does { TYPE, SHIFT, SYMBOLS, SPACE, PASTE, DELETE, DONE }
    class Key(val label: String, val does: Does = Does.TYPE, val weight: Float = 1f, val button: String? = null)

    var session by mutableStateOf<Session?>(null); private set
    val open get() = session != null
    var shift by mutableStateOf(false); private set
    var symbols by mutableStateOf(false); private set
    var row by mutableIntStateOf(1); private set
    var col by mutableIntStateOf(0); private set

    private fun chars(s: String) = s.map { Key(it.toString()) }
    private val digits = chars("1234567890")
    private val letters = listOf(digits, chars("qwertyuiop"), chars("asdfghjkl'"), chars("zxcvbnm-./"))
    private val capitals = listOf(digits, chars("QWERTYUIOP"), chars("ASDFGHJKL'"), chars("ZXCVBNM-./"))
    private val signs = listOf(digits, chars("@#$%&*()+="), chars("_:;!?\"~[]\\"), chars(",<>{}|^`€£"))
    private fun bottom(symbols: Boolean) = listOf(
        Key("Shift", Does.SHIFT, 1.5f, "L2"), Key(if (symbols) "abc" else "#+=", Does.SYMBOLS, 1.3f, "R2"), Key("Space", Does.SPACE, 3.2f, "Y"),
        Key("Paste", Does.PASTE, 1.3f), Key("Delete", Does.DELETE, 1.6f, "X"), Key("Done", Does.DONE, 1.7f, "Start"),
    )
    private val bottomLetters = bottom(false)
    private val bottomSigns = bottom(true)
    val rows: List<List<Key>> get() = (if (symbols) signs else if (shift) capitals else letters).plusElement(if (symbols) bottomSigns else bottomLetters)

    fun start(s: Session) {
        if (session?.owner !== s.owner) { shift = false; symbols = false; row = 1; col = 0 }
        session = s
    }

    fun close() { session = null }
    fun close(owner: Any) { if (session?.owner === owner) session = null }

    fun type(s: String) {
        val t = session ?: return
        t.change(t.text() + s)
        shift = false
    }

    fun delete() {
        val t = session ?: return
        val s = t.text()
        if (s.isNotEmpty()) t.change(s.substring(0, s.offsetByCodePoints(s.length, -1)))
    }

    fun done() { val t = session ?: return; session = null; t.done() }
    fun toggleShift() { symbols = false; shift = !shift }
    fun toggleSymbols() { shift = false; symbols = !symbols }

    fun press(k: Key, context: Context) {
        when (k.does) {
            Does.TYPE -> type(k.label)
            Does.SHIFT -> toggleShift()
            Does.SYMBOLS -> toggleSymbols()
            Does.SPACE -> type(" ")
            Does.DELETE -> delete()
            Does.DONE -> done()
            Does.PASTE -> runCatching {
                context.getSystemService(ClipboardManager::class.java).primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                    ?.replace(Regex("\\s+"), " ")?.trim()?.take(300)?.let { type(it) }
            }
        }
    }

    fun pressHighlighted(context: Context) = press(rows[row][col], context)

    /** Moves the highlighted key. Left and right wrap; up and down go to whatever key is nearest. */
    fun move(code: Int) {
        val r = rows
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT -> col = (col - 1 + r[row].size) % r[row].size
            KeyEvent.KEYCODE_DPAD_RIGHT -> col = (col + 1) % r[row].size
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> {
                val at = middle(r[row], col)
                row = (row + (if (code == KeyEvent.KEYCODE_DPAD_UP) -1 else 1) + r.size) % r.size
                col = r[row].indices.minBy { kotlin.math.abs(middle(r[row], it) - at) }
            }
        }
    }

    /** Where a key's middle is across the row, from 0 to 1. */
    internal fun middle(keys: List<Key>, i: Int): Float {
        val before = keys.take(i).fold(0f) { a, k -> a + k.weight }
        return (before + keys[i].weight / 2) / keys.fold(0f) { a, k -> a + k.weight }
    }
}

/** Connects a field to the keyboard for as long as it's on screen. Returns what opens it. */
@Composable
fun rememberTyping(label: String, value: String, onChange: (String) -> Unit, secret: Boolean = false, onDone: () -> Unit = {}): Pair<Boolean, () -> Unit> {
    val owner = remember { Any() }
    // Keeps up with typing faster than the screen redraws.
    var latest by remember { mutableStateOf(value) }
    LaunchedEffect(value) { latest = value }
    val change by rememberUpdatedState(onChange)
    val done by rememberUpdatedState(onDone)
    DisposableEffect(owner) { onDispose { Typing.close(owner) } }
    val open = { latest = value; Typing.start(Typing.Session(owner, label, secret, { latest }, { latest = it; change(it) }, { done() })) }
    return (Typing.session?.owner === owner) to open
}

/** The keyboard along the bottom of the main screen, unless the second screen is showing it. */
@Composable
fun KeyboardBar() {
    if (!Typing.open) return
    BackHandler { Typing.close() }
    if (Deck.up) return
    Column(Modifier.fillMaxWidth().background(Panel).padding(horizontal = 10.dp, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Keys(Modifier.widthIn(max = 760.dp).fillMaxWidth().height(204.dp))
    }
}

/** The same keyboard filling the second screen, with what's typed above it. */
@Composable
fun DeckKeyboard(s: Typing.Session) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().height(56.dp).clip(Corner).background(PanelHi).border(2.dp, Accent, Corner).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            TypedText(s.text(), s.label, s.secret, Modifier.weight(1f))
        }
        Keys(Modifier.fillMaxWidth().weight(1f), big = true)
    }
}

/** Text with a caret at the end; the end is what stays visible when it's long. */
@Composable
fun TypedText(text: String, label: String, secret: Boolean, modifier: Modifier = Modifier) {
    val shown = if (secret) "•".repeat(text.length.coerceAtMost(40)) else text.takeLast(60)
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        if (shown.isNotEmpty()) Text(shown, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Clip, softWrap = false, modifier = Modifier.weight(1f, fill = false))
        Box(Modifier.padding(horizontal = 1.dp).width(2.dp).height(20.dp).background(Accent))
        if (shown.isEmpty()) Text(label, color = Muted, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun Keys(modifier: Modifier, big: Boolean = false) {
    val context = LocalContext.current
    val gap = if (big) 6.dp else 4.dp
    // The controller moves its own highlighted key, so Compose focus never needs to come in here.
    Column(modifier.focusProperties { canFocus = false }, verticalArrangement = Arrangement.spacedBy(gap)) {
        Typing.rows.forEachIndexed { r, keys ->
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(gap)) {
                keys.forEachIndexed { c, k ->
                    val on = Controls.usingController && Typing.row == r && Typing.col == c
                    val lit = (k.does == Typing.Does.SHIFT && Typing.shift) || (k.does == Typing.Does.SYMBOLS && Typing.symbols)
                    val back = when { on -> Accent; k.does == Typing.Does.DONE -> VimmRed; lit -> Ink; k.does == Typing.Does.TYPE || k.does == Typing.Does.SPACE -> PanelHi; else -> Line }
                    val ink = if (on || lit) Color(0xFF1B1804) else Color.White
                    Column(
                        Modifier.weight(k.weight).fillMaxHeight().clip(Corner).background(back)
                            .focusProperties { canFocus = false }.clickable { Sfx.tap(Sfx.Cue.MOVE); Typing.press(k, context) },
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
                    ) {
                        Text(k.label, color = ink, maxLines = 1, style = if (big) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium)
                        if (k.button != null && Settings.hints) Text(k.button, color = ink.copy(alpha = 0.6f), maxLines = 1, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}
