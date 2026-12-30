package com.vaultview.app.data

import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DownloadGuardTest {
    private fun blocked(f: () -> Unit) { try { f() } catch (e: BlockedDownload) { return }; fail("should have been blocked") }
    /** A minimal Windows program header, like the December 2026 payload. */
    private val exe = ByteArray(1024).also { it[0] = 'M'.code.toByte(); it[1] = 'Z'.code.toByte(); it[0x3C] = 0x80.toByte(); it[0x80] = 'P'.code.toByte(); it[0x81] = 'E'.code.toByte() }
    private fun zip(vararg files: Pair<String, ByteArray>): File = File.createTempFile("guard", ".zip").apply {
        deleteOnExit(); ZipOutputStream(outputStream()).use { z -> files.forEach { (n, b) -> z.putNextEntry(ZipEntry(n)); z.write(b); z.closeEntry() } }
    }

    @Test fun onlyVimmAddresses() {
        listOf("https://dl3.vimm.net/?mediaId=1", "https://vimm.net/vault/1").forEach { DownloadGuard.checkUrl(it) }
        listOf("https://evilvimm.net/x", "https://vimm.net.evil.com/x", "https://dl3-vimm.net/x", "http://dl3.vimm.net/x",
            "https://dl3.vimm.net:8443/x", "https://vimm.net@evil.com/x", "https://1.2.3.4/x", "nonsense").forEach { blocked { DownloadGuard.checkUrl(it) } }
    }

    @Test fun decemberAttackIsStopped() {
        blocked { DownloadGuard.checkName("Installer-setup.exe") }
        blocked { DownloadGuard.checkName("setup-instaler.EXE") }
        blocked { DownloadGuard.checkHead("Mario Kart 64 (USA).zip", exe) }        // the disguised one
        blocked { DownloadGuard.checkHead("Mario Kart 64 (USA).z64", exe) }
        blocked { DownloadGuard.checkSize(5L shl 20, "680 MB") }
    }

    @Test fun realGamesPass() {
        listOf("Tetris DS (USA).nds", "Halo (USA).iso", "Sonic (USA).md", "Game.7z", "default.xbe", "Vimm's Lair.txt").forEach { DownloadGuard.checkName(it) }
        DownloadGuard.checkHead("a.zip", byteArrayOf(0x50, 0x4B, 3, 4, 0))
        DownloadGuard.checkHead("a.7z", byteArrayOf(0x37, 0x7A, 0xBC.toByte(), 0xAF.toByte(), 0x27, 0x1C))
        DownloadGuard.checkSize(6_990_000, "6.67 MB"); DownloadGuard.checkSize(-1, "6.67 MB"); DownloadGuard.checkSize(100, null)
        // A cartridge dump that just happens to begin with "MZ" isn't a Windows program.
        assertEquals(DownloadGuard.Kind.OTHER, DownloadGuard.kind(ByteArray(512) { 0x7F }.also { it[0] = 'M'.code.toByte(); it[1] = 'Z'.code.toByte() }))
    }

    @Test fun mislabelledArchivesAreStopped() {
        blocked { DownloadGuard.checkHead("a.zip", ByteArray(512) { 7 }) }
        blocked { DownloadGuard.checkHead("a.7z", byteArrayOf(0x50, 0x4B, 3, 4, 0)) }
    }

    @Test fun programsInsideArchivesNeverReachTheFolder() {
        val saved = mutableMapOf<String, ByteArrayOutputStream>()
        val sink = FileSink { p -> ByteArrayOutputStream().also { saved[p] = it } }
        blocked { Extractor.extract(zip("Game.z64" to ByteArray(2000) { 1 }, "readme/Setup.exe" to exe), sink) }
        assertTrue(saved.isEmpty())
        blocked { Extractor.extract(zip("Game (USA).z64" to exe), sink) }              // disguised inside the zip too
        assertTrue(saved.isEmpty())
        val tiny = zip("Game.gb" to ByteArray(300) { 2 }, "Vimm's Lair.txt" to "hi".toByteArray(), "empty.sav" to ByteArray(0))
        assertEquals(3, Extractor.extract(tiny, sink).size)
        assertEquals(300, saved["Game.gb"]!!.size()); assertEquals("hi", saved["Vimm's Lair.txt"].toString())
    }
}
