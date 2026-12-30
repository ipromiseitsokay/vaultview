package com.vaultview.app.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File

/**
 * Experiment: compares a finished download with the public No-Intro / Redump lists (as published by
 * libretro). They're kept by preservation groups and have nothing to do with vimm.net, so a match means
 * the file is a known good copy whatever happens to the site it came from.
 */
object KnownDumps {
    private const val BASE = "https://raw.githubusercontent.com/libretro/libretro-database/master/metadat"
    private val http = OkHttpClient.Builder().callTimeout(30, java.util.concurrent.TimeUnit.SECONDS).build()
    private val crcRe = Regex("""\bcrc\s+"?([0-9A-Fa-f]{8})""")

    internal fun parse(dat: String): Set<Long> = crcRe.findAll(dat).map { it.groupValues[1].toLong(16) }.toHashSet()

    /** The list for a system, downloaded once a month. Null when libretro has none. */
    private fun list(context: Context, system: GameSystem): Set<Long>? {
        val name = system.libretro ?: return null
        val file = File(context.filesDir, "dats/${system.code}.txt").apply { parentFile?.mkdirs() }
        if (!file.exists() || System.currentTimeMillis() - file.lastModified() > 30L * 86_400_000) {
            val enc = java.net.URLEncoder.encode(name, "UTF-8").replace("+", "%20")
            val text = listOf("no-intro", "redump").firstNotNullOfOrNull { group ->
                http.newCall(Request.Builder().url("$BASE/$group/$enc.dat").build()).execute().use { if (it.isSuccessful) it.body!!.string() else null }
            } ?: return null
            file.writeText(parse(text).joinToString("\n") { it.toString(16) })
        }
        return file.readLines().mapNotNullTo(HashSet()) { it.toLongOrNull(16) }
    }

    /** A line for the finished download, or null when there's nothing useful to say. */
    suspend fun check(context: Context, system: GameSystem?, crcs: Collection<Long>): String? = withContext(Dispatchers.IO) {
        if (system == null || crcs.isEmpty()) return@withContext null
        val known = runCatching { list(context, system) }.getOrNull() ?: return@withContext null
        if (crcs.any { it in known }) "Matches a known good copy" else "Not in the known-good lists (common for hacks and compressed discs)"
    }
}
