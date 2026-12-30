package com.vaultview.app.ui

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class TypingTest {
    private var text = ""
    private var done = false
    private fun start() = Typing.start(Typing.Session(this, "x", false, { text }, { text = it }, { done = true }))
    private val at get() = Typing.rows[Typing.row][Typing.col].label

    @Test fun typesDeletesAndFinishes() {
        start(); Typing.type("a"); Typing.toggleShift(); assertEquals("Q", Typing.rows[1][0].label)
        Typing.type("B"); assertFalse("shift is for one letter", Typing.shift)
        Typing.type("\uD83D\uDE00"); Typing.delete(); assertEquals("aB", text) // an emoji goes in one press
        repeat(5) { Typing.delete() }; assertEquals("", text)
        Typing.done(); assertTrue(done); assertFalse(Typing.open)
    }

    @Test fun everyKeyCanBeReachedAndMovesNeverLeaveTheKeyboard() {
        start()
        val seen = mutableSetOf<String>()
        val dirs = listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP)
        val r = java.util.Random(1)
        repeat(20_000) { if (r.nextInt(50) == 0) Typing.toggleSymbols(); Typing.move(dirs[r.nextInt(4)]); if (!Typing.symbols) seen += at }
        assertTrue(seen.containsAll(listOf("1", "0", "q", "p", "'", "z", "/", "Shift", "Space", "Paste", "Delete", "Done")))
        Typing.close()
    }

    @Test fun downFromALetterGoesStraightDown() {
        start()
        assertEquals("q", at); Typing.move(KeyEvent.KEYCODE_DPAD_DOWN); assertEquals("a", at)
        Typing.move(KeyEvent.KEYCODE_DPAD_LEFT); assertEquals("'", at)
        repeat(2) { Typing.move(KeyEvent.KEYCODE_DPAD_DOWN) }; assertEquals("Done", at)
        Typing.close()
    }
}
