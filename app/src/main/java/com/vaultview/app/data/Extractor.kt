package com.vaultview.app.data

import org.apache.commons.compress.archivers.sevenz.SevenZFile
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipFile

/** Somewhere to write extracted files; paths use '/' between folders. */
fun interface FileSink {
    fun create(path: String): OutputStream
}

/** Unpacks .zip and .7z archives (the formats vimm.net serves). */
object Extractor {
    fun canExtract(name: String) = name.endsWith(".zip", true) || name.endsWith(".7z", true)

    /** Returns the relative paths of the files written. */
    fun extract(
        archive: File,
        sink: FileSink,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
        crcs: MutableCollection<Long>? = null,
    ): List<String> {
        // Every file is checked as it's written: programs never reach the ROMs folder.
        val sink = FileSink { path -> DownloadGuard.watch(path) { sink.create(path) }.let { if (crcs == null) it else CrcStream(it, path, crcs) } }
        if (NativeExtractor.available) {
            try {
                return NativeExtractor.extract(archive, sink, onProgress, isCancelled)
            } catch (e: InterruptedException) {
                throw e
            } catch (e: BlockedDownload) {
                throw e
            } catch (e: Throwable) {
                // Fall through to the Java unpacker; it overwrites anything half-written.
                android.util.Log.w("Extractor", "Native unpack failed, using fallback", e)
            }
        }
        return extractJava(archive, sink, onProgress, isCancelled)
    }

    /** Pure-Java unpacking: slower, but works everywhere (and in unit tests). */
    fun extractJava(
        archive: File,
        sink: FileSink,
        onProgress: (Float) -> Unit = {},
        isCancelled: () -> Boolean = { false },
    ): List<String> = when (DownloadGuard.archiveKind(archive)) { // by contents, not by name
        DownloadGuard.Kind.ZIP -> extractZip(archive, sink, onProgress, isCancelled)
        DownloadGuard.Kind.SEVEN_ZIP -> extract7z(archive, sink, onProgress, isCancelled)
        else -> throw IOException("This isn't a .zip or .7z archive")
    }

    /** Drops "..", ".", drive letters and empty segments so entries can't escape the folder. */
    fun safePath(name: String): String? =
        name.replace('\\', '/').split('/')
            .filter { it.isNotBlank() && it != "." && it != ".." && !it.endsWith(":") }
            .joinToString("/").ifEmpty { null }

    private fun extractZip(archive: File, sink: FileSink, onProgress: (Float) -> Unit, isCancelled: () -> Boolean): List<String> {
        val written = mutableListOf<String>()
        ZipFile(archive).use { zip ->
            val entries = zip.entries().toList().filter { !it.isDirectory }
            DownloadGuard.checkEntries(entries.map { it.name })
            val total = entries.sumOf { it.size.coerceAtLeast(0) }.coerceAtLeast(1)
            var done = 0L
            for (e in entries) {
                val path = safePath(e.name) ?: continue
                zip.getInputStream(e).use { input ->
                    java.io.BufferedOutputStream(sink.create(path), 1 shl 20).use { out -> done = copy(input, out, done, total, onProgress, isCancelled) }
                }
                written += path
            }
        }
        return written
    }

    private fun extract7z(archive: File, sink: FileSink, onProgress: (Float) -> Unit, isCancelled: () -> Boolean): List<String> {
        val written = mutableListOf<String>()
        SevenZFile.builder().setFile(archive).get().use { sz ->
            DownloadGuard.checkEntries(sz.entries.filter { !it.isDirectory }.map { it.name })
            val total = sz.entries.filter { !it.isDirectory }.sumOf { it.size }.coerceAtLeast(1)
            var done = 0L
            var entry = sz.nextEntry
            val buf = ByteArray(1 shl 20)
            while (entry != null) {
                if (!entry.isDirectory) {
                    val path = safePath(entry.name)
                    if (path != null) {
                        java.io.BufferedOutputStream(sink.create(path), 1 shl 20).use { out ->
                            while (true) {
                                if (isCancelled()) throw InterruptedException("Cancelled")
                                val n = sz.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                onProgress(done.toFloat() / total)
                            }
                        }
                        written += path
                    }
                }
                entry = sz.nextEntry
            }
        }
        return written
    }

    private fun copy(input: InputStream, out: OutputStream, start: Long, total: Long,
                     onProgress: (Float) -> Unit, isCancelled: () -> Boolean): Long {
        val buf = ByteArray(1 shl 20)
        var done = start
        while (true) {
            if (isCancelled()) throw InterruptedException("Cancelled")
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            done += n
            onProgress(done.toFloat() / total)
        }
        return done
    }
}

/** Notes each file's CRC-32 as it goes by (and, for .nes files, the CRC without the 16-byte header). */
private class CrcStream(private val out: OutputStream, path: String, private val into: MutableCollection<Long>) : OutputStream() {
    private val crc = java.util.zip.CRC32()
    private val bare = if (path.endsWith(".nes", true)) java.util.zip.CRC32() else null
    private var skip = 16
    override fun write(b: Int) = write(byteArrayOf(b.toByte()), 0, 1)
    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len); crc.update(b, off, len)
        if (bare != null) { val s = minOf(skip, len); skip -= s; bare.update(b, off + s, len - s) }
    }
    override fun flush() = out.flush()
    override fun close() { out.close(); into += crc.value; bare?.let { into += it.value } }
}
