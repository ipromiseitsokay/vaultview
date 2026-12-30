package com.vaultview.app.data

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.IOException

/** A download that was stopped because it didn't look like a game from vimm.net. */
class BlockedDownload(message: String) : IOException(message)

/**
 * Checks every download at each step, because on 21 December 2026 an attacker got into vimm.net and made
 * every download serve Windows malware, first as "Installer-setup.exe", later under real game titles
 * with a .zip name. So the address alone proves little; what matters is also what the file *is*.
 *
 *  1. The link, and every redirect after it, must stay on https vimm.net servers.
 *  2. The server's file name can't be a program, and its size must be near what the page lists.
 *  3. The first bytes must match the name: a .zip that starts like a program is stopped before saving.
 *  4. Before unpacking, the archive's file list can't contain programs or scripts; while unpacking,
 *     no file may start like one.
 */
object DownloadGuard {
    /** Programs and scripts for computers and phones. No console game is delivered as one of these. */
    private val programs = setOf(
        "exe", "msi", "msix", "appx", "scr", "pif", "bat", "cmd", "ps1", "psm1", "vbs", "vbe", "js", "jse", "wsf", "wsh", "hta",
        "lnk", "reg", "jar", "apk", "apks", "xapk", "sh", "command", "dmg", "pkg", "deb", "rpm", "appimage", "scpt",
    )

    fun isVimm(host: String): Boolean = host.equals("vimm.net", true) || host.endsWith(".vimm.net", true)

    /** Throws unless [url] is an https address on vimm.net itself. */
    fun checkUrl(url: HttpUrl) {
        if (!isVimm(url.host)) throw BlockedDownload("Blocked: this download points to ${url.host}, not vimm.net. Nothing was downloaded.")
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty())
            throw BlockedDownload("Blocked: this download doesn't use vimm.net's normal secure address. Nothing was downloaded.")
    }

    fun checkUrl(url: String) = checkUrl(url.toHttpUrlOrNull() ?: throw BlockedDownload("Blocked: this download has no valid address."))

    fun checkName(name: String) {
        if (isProgram(name)) throw BlockedDownload("Blocked: the server sent a program (“${name.take(60)}”) instead of a game. Don't open it if you got it elsewhere.")
    }

    /** Looks past trailing dots and spaces, which Windows ignores ("game.exe ."). */
    fun isProgram(name: String) = name.substringAfterLast('/').trimEnd('.', ' ').substringAfterLast('.', "").lowercase() in programs

    /** Compares the server's size with the one on the game page ("680 MB"), allowing for rounding and units. */
    fun checkSize(bytes: Long, listed: String?) {
        val want = parseSize(listed) ?: return
        if (bytes <= 0 || want < 64 * 1024) return
        val ratio = bytes.toDouble() / want
        if (ratio < 0.5 || ratio > 2.0)
            throw BlockedDownload("Blocked: vimm.net lists this game as $listed, but the server sent ${show(bytes)}. That's what a swapped file looks like.")
    }

    internal fun parseSize(s: String?): Long? {
        val m = Regex("""([\d.]+)\s*(KB|MB|GB)""", RegexOption.IGNORE_CASE).find(s ?: return null) ?: return null
        val n = m.groupValues[1].toDoubleOrNull() ?: return null
        return (n * when (m.groupValues[2].uppercase()) { "KB" -> 1024.0; "MB" -> 1048576.0; else -> 1073741824.0 }).toLong()
    }

    private fun show(b: Long) = if (b >= 1 shl 20) "%.1f MB".format(b / 1048576.0) else "${b / 1024} KB"

    enum class Kind { ZIP, SEVEN_ZIP, PROGRAM, WEB_PAGE, OTHER }

    /** What a file is, from its first bytes. */
    fun kind(head: ByteArray): Kind {
        fun at(i: Int) = if (i < head.size) head[i].toInt() and 0xFF else -1
        fun starts(vararg b: Int) = b.withIndex().all { (i, v) -> at(i) == v }
        return when {
            starts(0x50, 0x4B, 0x03, 0x04) || starts(0x50, 0x4B, 0x05, 0x06) -> Kind.ZIP
            starts(0x37, 0x7A, 0xBC, 0xAF, 0x27, 0x1C) -> Kind.SEVEN_ZIP
            isWindowsProgram(head) || starts(0x7F, 0x45, 0x4C, 0x46) || starts(0x64, 0x65, 0x78, 0x0A) ||
                starts(0xD0, 0xCF, 0x11, 0xE0, 0xA1, 0xB1, 0x1A, 0xE1) -> Kind.PROGRAM // PE, ELF, dex, MSI
            String(head, 0, minOf(head.size, 256), Charsets.ISO_8859_1).trimStart().lowercase()
                .let { it.startsWith("<!doctype") || it.startsWith("<html") } -> Kind.WEB_PAGE
            else -> Kind.OTHER
        }
    }

    /** "MZ" plus a believable PE header offset, or "MZ" alone when too little was read to tell. */
    private fun isWindowsProgram(h: ByteArray): Boolean {
        if (h.size < 2 || h[0] != 'M'.code.toByte() || h[1] != 'Z'.code.toByte()) return false
        if (h.size < 0x40) return true
        fun b(i: Int) = h[i].toInt() and 0xFF
        val pe = b(0x3C) or (b(0x3D) shl 8) or (b(0x3E) shl 16) or (b(0x3F) shl 24)
        if (pe < 0 || pe > 1 shl 20) return false
        return pe + 1 >= h.size || (h[pe] == 'P'.code.toByte() && h[pe + 1] == 'E'.code.toByte())
    }

    /** The first bytes must fit the file's name. */
    fun checkHead(name: String, head: ByteArray) {
        val k = kind(head)
        val ext = name.substringAfterLast('.', "").lowercase()
        when {
            k == Kind.PROGRAM -> throw BlockedDownload("Blocked: “${name.take(60)}” is really a program pretending to be a game. It was not saved.")
            k == Kind.WEB_PAGE -> throw IOException("Got a web page instead of a file. Open the game again and retry.")
            ext == "zip" && k != Kind.ZIP || ext == "7z" && k != Kind.SEVEN_ZIP ->
                throw BlockedDownload("Blocked: “${name.take(60)}” isn't really a .$ext file. It was not saved.")
        }
    }

    /** No programs in the archive's file list. */
    fun checkEntries(names: List<String>) {
        names.firstOrNull(::isProgram)?.let {
            throw BlockedDownload("Blocked: the archive contains a program (“${it.substringAfterLast('/').take(60)}”). Nothing was unpacked.")
        }
    }

    /** Wraps an output file so its first bytes are checked before anything is written. */
    fun watch(name: String, open: () -> java.io.OutputStream): java.io.OutputStream = object : java.io.OutputStream() {
        private var head: java.io.ByteArrayOutputStream? = java.io.ByteArrayOutputStream(512)
        private var real: java.io.OutputStream? = null
        private fun pass() {
            val h = head ?: return
            head = null
            if (kind(h.toByteArray()) == Kind.PROGRAM)
                throw BlockedDownload("Blocked: “${name.substringAfterLast('/').take(60)}” inside the archive is really a program. It was not saved.")
            real = open().also { it.write(h.toByteArray()) }
        }
        override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
        override fun write(b: ByteArray, off: Int, len: Int) {
            val h = head
            if (h == null) { real!!.write(b, off, len); return }
            h.write(b, off, len)
            if (h.size() >= 512) pass()
        }
        override fun flush() { real?.flush() }
        override fun close() { try { pass() } finally { real?.close() } }
    }

    /** The archive type from its contents, so a file can't steer the unpacker into some other format. */
    fun archiveKind(f: File): Kind = f.inputStream().use { i -> val b = ByteArray(512); kind(b.copyOf(i.read(b).coerceAtLeast(0))) }
}
