package com.vaultview.app

import com.vaultview.app.ui.applyFullscreen
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vaultview.app.ui.Nav
import com.vaultview.app.ui.Typing
import com.vaultview.app.ui.VaultRoot
import com.vaultview.app.ui.VaultTheme
import kotlin.math.abs

/** How the person is driving the app, and what the gamepad's extra buttons do. */
object Controls {
    /** Buttons (true) or touch (false), whichever was used last. */
    var usingController by mutableStateOf(false)
    /** Counts presses of Start; the app opens your last game when it changes. */
    var startPresses by mutableStateOf(0)
    /** Last time anything was pressed or touched. */
    var lastInput = SystemClock.uptimeMillis()

    // Set by the screens. Each returns true if it did something.
    var onY: () -> Boolean = { false }
    var onX: () -> Boolean = { false }
    var onTab: (Int) -> Boolean = { false }
    var onSection: (Int) -> Boolean = { false }
    /** Closes the idle slideshow; true if it was open. */
    var onWake: (select: Boolean) -> Boolean = { false }
}

class MainActivity : ComponentActivity() {
    private val main = Handler(Looper.getMainLooper())
    private val lastMove = LongArray(4)          // per direction, when we last moved
    private var held = 0                         // direction keycode held on the stick/hat
    private var repeater: Runnable? = null
    // Pacing for held directions: one move per drawn frame, never a backlog, and a stop at the end.
    private var framePending = false
    private var lastRepeatAt = 0L
    private var edge = 0                          // direction that just ran into the end of a list
    private val frameDone = android.view.Choreographer.FrameCallback { framePending = false }

    /** Sends one move to the UI. Returns false when nothing could take focus that way (an edge). */
    private fun step(down: KeyEvent): Boolean {
        if (Typing.open) { Typing.move(down.keyCode); Sfx.key(Sfx.Cue.MOVE); return true }
        framePending = true
        android.view.Choreographer.getInstance().postFrameCallback(frameDone)
        val moved = super.dispatchKeyEvent(down)
        if (moved) { Nav.landing = false; Sfx.key(Sfx.Cue.MOVE) } else edge = down.keyCode
        return moved
    }
    private var lastPress = 0L                  // last A-type or B-type press
    private var lastPressKind = 0               // 1 = select, 2 = back
    private var lastPressCode = 0
    private val swallowUp = mutableSetOf<Int>() // releases of presses we dropped

    companion object {
        /** The top-screen activity, for the bottom-screen deck to hand stray button presses to. */
        var current: MainActivity? = null
            private set
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this
        enableEdgeToEdge()
        setContent { VaultTheme { VaultRoot() } }
        applyFullscreen()
        // The app plays its own sounds; turn off Android's clicks so nothing doubles.
        window.decorView.isSoundEffectsEnabled = false
        findViewById<ViewGroup>(android.R.id.content)?.let { root ->
            root.isSoundEffectsEnabled = false
            root.post { for (i in 0 until root.childCount) root.getChildAt(i).isSoundEffectsEnabled = false }
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            Controls.usingController = false; Controls.lastInput = SystemClock.uptimeMillis()
        }
        return super.dispatchTouchEvent(ev)
    }

    /**
     * After a touch, Android stays in "touch mode", where nothing can hold the controller highlight. It
     * leaves that mode by itself only for keys it understands, and this app handles the D-pad, stick, A
     * and B itself, so it never did. (Pressing Y worked by accident: Android turns an unused Y into
     * Space.) On Android 13 the mode is shared by every screen, so touching a Thor's bottom screen also
     * switched off the controller up top. So: leave touch mode ourselves, on any button.
     *
     * Returns true when this press only brought the highlight back, so it isn't also used as a move.
     */
    private fun takeOver(): Boolean {
        Controls.usingController = true
        Controls.lastInput = SystemClock.uptimeMillis()
        val view = composeView ?: return false
        val lost = view.isInTouchMode
        if (!lost && Nav.hasFocus) return false
        if (lost || !view.isFocused) {
            Nav.settling = true
            view.requestFocusFromTouch() // the public way out of touch mode
            Nav.settling = false
        }
        return Nav.reclaim()
    }

    private val composeView: android.view.View?
        get() = findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)?.let { v ->
            // setContent's ComposeView wraps the view that really takes focus.
            (v as? ViewGroup)?.getChildAt(0) ?: v
        }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val pressed = event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0
        if (pressed && isPad(event) && Controls.onWake(code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_DPAD_CENTER)) { swallowUp += code; Controls.lastInput = SystemClock.uptimeMillis(); return true }
        if (Typing.open) typingKey(event)?.let { return it }
        // Buttons with one job each. They work straight after a touch too.
        val action: (() -> Boolean)? = when (code) {
            KeyEvent.KEYCODE_BUTTON_START -> { { Controls.startPresses++; true } }
            KeyEvent.KEYCODE_BUTTON_Y -> { { Controls.onY() } }
            KeyEvent.KEYCODE_BUTTON_X -> { { Controls.onX() } }
            KeyEvent.KEYCODE_BUTTON_L1 -> { { Controls.onTab(-1) } }
            KeyEvent.KEYCODE_BUTTON_R1 -> { { Controls.onTab(1) } }
            KeyEvent.KEYCODE_BUTTON_L2 -> { { Controls.onSection(-1) } }
            KeyEvent.KEYCODE_BUTTON_R2 -> { { Controls.onSection(1) } }
            else -> null
        }
        if (action != null) {
            if (pressed) { takeOver(); if (action()) Sfx.key(Sfx.Cue.SELECT) }
            swallowUp.remove(code)
            return true
        }
        if (dirIndex(code) >= 0) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                val now = SystemClock.uptimeMillis()
                if (event.repeatCount == 0) {
                    // Many handhelds report the D-pad both as keys and as a hat axis; keep only one.
                    if (recentlyMoved(code)) return true
                    edge = 0
                    if (takeOver()) { markMoved(code); Sfx.key(Sfx.Cue.MOVE); return true }
                } else {
                    // Held D-pad: Android repeats fast. Drop repeats (never queue them) while the last
                    // move is still being drawn, pace them like the stick, and stop at the end of a list.
                    if (code == edge || framePending || now - lastRepeatAt < 110) return true
                    lastRepeatAt = now
                }
                markMoved(code)
                step(event)
                return true
            }
            if (event.action == KeyEvent.ACTION_UP && code == edge) edge = 0
            return super.dispatchKeyEvent(event)
        }
        // Gamepad A and B are turned into select and back here, exactly once per press.
        // Some handhelds also send their own select/back next to A/B; that twin is dropped.
        val kind = when (code) {
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> 1
            KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_BACK -> 2
            else -> 0
        }
        if (kind != 0) {
            val gamepad = code == KeyEvent.KEYCODE_BUTTON_A || code == KeyEvent.KEYCODE_BUTTON_B
            val mapped = when (code) {
                KeyEvent.KEYCODE_BUTTON_A -> KeyEvent.KEYCODE_DPAD_CENTER
                KeyEvent.KEYCODE_BUTTON_B -> KeyEvent.KEYCODE_BACK
                else -> code
            }
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount > 0) return if (gamepad || Typing.open) true else super.dispatchKeyEvent(event)
                    val now = SystemClock.uptimeMillis()
                    if (kind == lastPressKind && code != lastPressCode && now - lastPress < 180) {
                        swallowUp += code
                        return true
                    }
                    lastPress = now; lastPressKind = kind; lastPressCode = code
                    // A right after a touch: show where the highlight is first, don't press something unseen.
                    if (isPad(event) && takeOver() && kind == 1) { swallowUp += code; Sfx.key(Sfx.Cue.MOVE); return true }
                    if (Typing.open) {
                        swallowUp += code
                        if (kind == 2) { Typing.close(); Sfx.key(Sfx.Cue.BACK) } else { Typing.pressHighlighted(this); Sfx.key(Sfx.Cue.SELECT) }
                        return true
                    }
                    Sfx.key(if (kind == 1) Sfx.Cue.SELECT else Sfx.Cue.BACK)
                    if (gamepad) {
                        super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_DOWN, mapped, 0))
                        return true
                    }
                }
                KeyEvent.ACTION_UP -> {
                    if (swallowUp.remove(code)) return true
                    if (gamepad) {
                        super.dispatchKeyEvent(KeyEvent(event.downTime, event.eventTime, KeyEvent.ACTION_UP, mapped, 0))
                        return true
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** Buttons with their own job while typing, and a real keyboard if one is attached. Null: not one of those. */
    private fun typingKey(e: KeyEvent): Boolean? {
        val down = e.action == KeyEvent.ACTION_DOWN
        val first = down && e.repeatCount == 0
        when (e.keyCode) {
            KeyEvent.KEYCODE_BUTTON_X, KeyEvent.KEYCODE_DEL -> if (down) Typing.delete()
            KeyEvent.KEYCODE_BUTTON_Y -> if (first) Typing.type(" ")
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> if (first) Typing.done()
            KeyEvent.KEYCODE_BUTTON_L2 -> if (first) Typing.toggleShift()
            KeyEvent.KEYCODE_BUTTON_R2 -> if (first) Typing.toggleSymbols()
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1 -> {}
            else -> {
                if (isPad(e) || e.isCtrlPressed || e.unicodeChar < 32) return null
                if (down) Typing.type(String(Character.toChars(e.unicodeChar)))
                return true
            }
        }
        if (first && isPad(e)) { takeOver(); Sfx.key(Sfx.Cue.MOVE) }
        return true
    }

    /** D-pad hat and left stick, handled here so Android doesn't invent extra key presses. */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.isFromSource(InputDevice.SOURCE_JOYSTICK) && ev.actionMasked == MotionEvent.ACTION_MOVE) {
            val hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
            val sx = ev.getAxisValue(MotionEvent.AXIS_X)
            val sy = ev.getAxisValue(MotionEvent.AXIS_Y)
            val x = if (abs(hx) > 0.5f) hx else sx
            val y = if (abs(hy) > 0.5f) hy else sy
            // Press at 0.6, release below 0.35, so a resting stick never jitters.
            val keep = when (held) {
                KeyEvent.KEYCODE_DPAD_LEFT -> x < -0.35f
                KeyEvent.KEYCODE_DPAD_RIGHT -> x > 0.35f
                KeyEvent.KEYCODE_DPAD_UP -> y < -0.35f
                KeyEvent.KEYCODE_DPAD_DOWN -> y > 0.35f
                else -> false
            }
            val dir = when {
                keep -> held
                abs(x) >= abs(y) && abs(x) > 0.6f -> if (x > 0) KeyEvent.KEYCODE_DPAD_RIGHT else KeyEvent.KEYCODE_DPAD_LEFT
                abs(y) > 0.6f -> if (y > 0) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_UP
                else -> 0
            }
            if (dir != 0 && dir != held && Controls.onWake(false)) { held = dir; return true }
            if (dir != held) {
                stopRepeat()
                held = dir
                if (dir != 0) {
                    move(dir, fresh = true)
                    startRepeat(dir)
                }
            }
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private fun move(code: Int, fresh: Boolean) {
        if (fresh) {
            if (recentlyMoved(code)) return
            edge = 0
            if (takeOver()) { markMoved(code); Sfx.key(Sfx.Cue.MOVE); return }
        }
        else if (code == edge || framePending) return
        markMoved(code)
        val t = SystemClock.uptimeMillis()
        val moved = step(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
        super.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, code, 0))
        if (!moved) stopRepeat()
    }

    private fun startRepeat(code: Int) {
        var delay = 380L
        val r = object : Runnable {
            override fun run() {
                if (held != code) return
                move(code, fresh = false)
                delay = 110L
                main.postDelayed(this, delay)
            }
        }
        repeater = r
        main.postDelayed(r, delay)
    }

    private fun stopRepeat() { repeater?.let { main.removeCallbacks(it) }; repeater = null }

    /** Buttons from a gamepad, remote or D-pad; not the on-screen keyboard or the volume keys. */
    private fun isPad(e: KeyEvent) = KeyEvent.isGamepadButton(e.keyCode) || dirIndex(e.keyCode) >= 0 ||
        e.keyCode == KeyEvent.KEYCODE_DPAD_CENTER || e.isFromSource(InputDevice.SOURCE_GAMEPAD)

    private fun dirIndex(code: Int) = when (code) {
        KeyEvent.KEYCODE_DPAD_UP -> 0; KeyEvent.KEYCODE_DPAD_DOWN -> 1
        KeyEvent.KEYCODE_DPAD_LEFT -> 2; KeyEvent.KEYCODE_DPAD_RIGHT -> 3
        else -> -1
    }
    private fun recentlyMoved(code: Int) = SystemClock.uptimeMillis() - lastMove[dirIndex(code)] < 90
    private fun markMoved(code: Int) { lastMove[dirIndex(code)] = SystemClock.uptimeMillis() }

    override fun onPause() { stopRepeat(); held = 0; super.onPause() }

    override fun onDestroy() { if (current === this) current = null; super.onDestroy() }

    override fun onStart() {
        super.onStart()
        // Dual-screen handhelds: put the buttons and downloads on the bottom screen.
        com.vaultview.app.ui.DeckController.show(this)
    }

    override fun onStop() {
        // Leaving the app (or starting a game): give the bottom screen back, e.g. to a DS emulator.
        if (!isChangingConfigurations) com.vaultview.app.ui.DeckController.hide()
        super.onStop()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        // Moved to the other screen, or a screen changed size: put the deck where it now belongs.
        com.vaultview.app.ui.DeckController.settle()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Dialogs, the keyboard and other apps can bring the bars back; hide them again.
        if (hasFocus) applyFullscreen()
    }

    override fun onResume() {
        super.onResume()
        applyFullscreen()
        // Back from an emulator: count the time played.
        com.vaultview.app.data.Playtime.finish()
        // Might be back from installing an emulator.
        com.vaultview.app.data.Emulators.refresh()
    }
}
