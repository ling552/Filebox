package com.lingling.filebox

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import org.apache.commons.compress.archivers.ArchiveEntry
import org.apache.commons.compress.archivers.ArchiveInputStream
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.channels.FileChannel
import java.nio.file.StandardOpenOption
import java.util.Locale

object ArchiveOps {
    enum class Format { ZIP, TAR, TAR_GZ, SEVEN_Z }
    data class Entry(val name: String, val isDirectory: Boolean, val size: Long)

    fun isArchive(name: String): Boolean = runCatching { formatOf(name) }.isSuccess

    fun list(context: Context, archiveUri: Uri, archiveName: String): List<Entry> {
        return when (formatOf(archiveName)) {
            Format.SEVEN_Z -> withSevenZ(context, archiveUri) { seven ->
                buildList {
                    var entry = seven.nextEntry
                    while (entry != null) {
                        validateEntryName(entry.name)
                        add(Entry(entry.name, entry.isDirectory, entry.size.coerceAtLeast(0L)))
                        entry = seven.nextEntry
                    }
                }
            }
            else -> withArchiveInput(context, archiveUri, formatOf(archiveName)) { input ->
                buildList {
                    var entry = input.nextEntry
                    while (entry != null) {
                        validateEntryName(entry.name)
                        add(Entry(entry.name, entry.isDirectory, entry.size.coerceAtLeast(0L)))
                        drain(input)
                        entry = input.nextEntry
                    }
                }
            }
        }
    }

    fun extractEntryToCache(context: Context, archiveUri: Uri, archiveName: String, wanted: String, cacheDir: File): File? {
        val requested = validateEntryName(wanted)
        val root = File.createTempFile("archive-preview-", "", cacheDir).also {
            if (!it.delete() || !it.mkdirs()) throw IOException("Cannot create preview cache")
        }.canonicalFile
        val output = File(root, requested).canonicalFile
        if (!output.toPath().startsWith(root.toPath()) || output == root) {
            root.deleteRecursively()
            throw SecurityException("Unsafe cache path")
        }
        return try {
            val result = when (formatOf(archiveName)) {
                Format.SEVEN_Z -> withSevenZ(context, archiveUri) { seven ->
                    var entry = seven.nextEntry
                    while (entry != null) {
                        val safe = validateEntryName(entry.name)
                        if (safe == requested) {
                            if (entry.isDirectory) return@withSevenZ null
                            output.parentFile?.mkdirs()
                            FileOutputStream(output).use { out -> copySevenEntry(seven, out) }
                            return@withSevenZ output
                        }
                        entry = seven.nextEntry
                    }
                    null
                }
                else -> withArchiveInput(context, archiveUri, formatOf(archiveName)) { input ->
                    var entry = input.nextEntry
                    while (entry != null) {
                        val safe = validateEntryName(entry.name)
                        if (safe == requested) {
                            if (entry.isDirectory) return@withArchiveInput null
                            output.parentFile?.mkdirs()
                            FileOutputStream(output).use { input.copyTo(it) }
                            return@withArchiveInput output
                        }
                        drain(input)
                        entry = input.nextEntry
                    }
                    null
                }
            }
            if (result == null) root.deleteRecursively()
            result
        } catch (e: SecurityException) {
            root.deleteRecursively()
            throw e
        } catch (_: Exception) {
            root.deleteRecursively()
            null
        }
    }

    fun extract(context: Context, archiveUri: Uri, archiveName: String, destination: DocumentFile): Int {
        if (!destination.isDirectory || !destination.canWrite()) return 0
        val created = ArrayList<DocumentFile>()
        return try {
            when (formatOf(archiveName)) {
                Format.SEVEN_Z -> withSevenZ(context, archiveUri) { seven ->
                    var count = 0
                    var entry = seven.nextEntry
                    while (entry != null) {
                        val safe = validateEntryName(entry.name)
                        val made = writeEntry(context, destination, safe, entry.isDirectory, entry.size, { out -> copySevenEntry(seven, out) }, created)
                        if (made) count++
                        entry = seven.nextEntry
                    }
                    count
                }
                else -> withArchiveInput(context, archiveUri, formatOf(archiveName)) { input ->
                    var count = 0
                    var entry = input.nextEntry
                    while (entry != null) {
                        val safe = validateEntryName(entry.name)
                        val made = writeEntry(context, destination, safe, entry.isDirectory, entry.size, { out -> input.copyTo(out) }, created)
                        if (made) count++
                        entry = input.nextEntry
                    }
                    count
                }
            }
        } catch (e: SecurityException) {
            created.asReversed().forEach { it.delete() }
            throw e
        } catch (_: Exception) {
            created.asReversed().forEach { it.delete() }
            0
        }
    }

    fun compress(context: Context, items: List<DocumentFile>, targetDir: DocumentFile, archiveName: String, format: Format): DocumentFile? {
        if (!targetDir.isDirectory || !targetDir.canWrite() || items.any { !it.exists() }) return null
        val requested = normalizedArchiveName(archiveName, format)
        val output = targetDir.createFile(mimeFor(format), StorageOps.uniqueName(targetDir, requested)) ?: return null
        val temp = File.createTempFile("filebox-archive-", ".tmp", context.cacheDir)
        return try {
            when (format) {
                Format.ZIP -> FileOutputStream(temp).use { file -> ZipArchiveOutputStream(BufferedOutputStream(file)).use { zip -> items.forEach { addZip(context, zip, it, cleanPart(it.name)) } } }
                Format.TAR -> FileOutputStream(temp).use { file -> TarArchiveOutputStream(BufferedOutputStream(file)).use { tar -> items.forEach { addTar(context, tar, it, cleanPart(it.name)) } } }
                Format.TAR_GZ -> FileOutputStream(temp).use { file -> org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream(BufferedOutputStream(file)).use { gz -> TarArchiveOutputStream(gz).use { tar -> items.forEach { addTar(context, tar, it, cleanPart(it.name)) } } } }
                Format.SEVEN_Z -> SevenZOutputFile(temp).use { seven -> items.forEach { addSeven(context, seven, it, cleanPart(it.name)) } }
            }
            context.contentResolver.openOutputStream(output.uri, "w")?.use { out -> temp.inputStream().use { it.copyTo(out) } } ?: throw IOException("Cannot open output")
            temp.delete()
            output
        } catch (_: Exception) {
            temp.delete()
            output.delete()
            null
        }
    }

    private fun formatOf(name: String): Format {
        val n = name.lowercase(Locale.ROOT)
        return when {
            n.endsWith(".tar.gz") || n.endsWith(".tgz") -> Format.TAR_GZ
            n.endsWith(".tar") -> Format.TAR
            n.endsWith(".7z") -> Format.SEVEN_Z
            n.endsWith(".zip") -> Format.ZIP
            else -> throw IllegalArgumentException("Unsupported archive format")
        }
    }

    private fun normalizedArchiveName(name: String, format: Format): String {
        val clean = name.substringAfterLast('/').substringAfterLast('\\').ifBlank { "archive" }
        val lower = clean.lowercase(Locale.ROOT)
        return when (format) {
            Format.TAR_GZ -> if (lower.endsWith(".tar.gz")) clean else clean.substringBeforeLast('.', clean) + ".tar.gz"
            Format.TAR -> if (lower.endsWith(".tar")) clean else "$clean.tar"
            Format.SEVEN_Z -> if (lower.endsWith(".7z")) clean else "$clean.7z"
            Format.ZIP -> if (lower.endsWith(".zip")) clean else "$clean.zip"
        }
    }

    private fun mimeFor(format: Format) = when (format) {
        Format.ZIP -> "application/zip"
        Format.TAR, Format.TAR_GZ -> "application/x-tar"
        Format.SEVEN_Z -> "application/x-7z-compressed"
    }

    private fun validateEntryName(name: String): String {
        if (name.isBlank() || name.indexOf('\u0000') >= 0 || name.startsWith('/') || name.startsWith('\\')) throw SecurityException("Unsafe archive entry")
        val normalized = name.replace('\\', '/')
        val parts = normalized.split('/').filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { it == "." || it == ".." } || Regex("^[A-Za-z]:").containsMatchIn(normalized)) throw SecurityException("Unsafe archive entry: $name")
        return parts.joinToString("/")
    }

    private fun cleanPart(name: String?): String = validateEntryName(name?.takeIf { it.isNotBlank() } ?: "item")

    private fun <T> withArchiveInput(context: Context, uri: Uri, format: Format, block: (ArchiveInputStream<out ArchiveEntry>) -> T): T {
        val raw = StorageOps.openInput(context, uri) ?: throw IOException("Cannot open archive")
        val stream: InputStream = when (format) {
            Format.ZIP -> raw
            Format.TAR -> raw
            Format.TAR_GZ -> GzipCompressorInputStream(BufferedInputStream(raw))
            Format.SEVEN_Z -> throw IllegalArgumentException("7z requires random access")
        }
        val input: ArchiveInputStream<out ArchiveEntry> = when (format) {
            Format.ZIP -> ZipArchiveInputStream(BufferedInputStream(stream))
            Format.TAR, Format.TAR_GZ -> TarArchiveInputStream(BufferedInputStream(stream))
            Format.SEVEN_Z -> error("unreachable")
        }
        return input.use { block(it) }
    }

    private fun <T> withSevenZ(context: Context, uri: Uri, block: (SevenZFile) -> T): T {
        val temp = File.createTempFile("filebox-7z-", ".7z", context.cacheDir)
        return try {
            StorageOps.openInput(context, uri)?.use { input -> temp.outputStream().use { input.copyTo(it) } } ?: throw IOException("Cannot open archive")
            SevenZFile(temp).use(block)
        } finally { temp.delete() }
    }

    private fun drain(input: InputStream) { val buffer = ByteArray(DEFAULT_BUFFER_SIZE); while (input.read(buffer) >= 0) {} }

    private fun copySevenEntry(seven: SevenZFile, out: OutputStream) {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = seven.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            out.write(buffer, 0, read)
        }
    }

    private fun writeEntry(context: Context, destination: DocumentFile, name: String, directory: Boolean, size: Long, copy: (OutputStream) -> Unit, created: MutableList<DocumentFile>): Boolean {
        val parts = name.split('/')
        var dir = destination
        parts.dropLast(1).forEach { segment ->
            val existing = dir.findFile(segment)
            val next = if (existing != null) {
                if (!existing.isDirectory) throw IOException("Path collision: $segment")
                existing
            } else {
                dir.createDirectory(segment)?.also { created += it } ?: throw IOException("Cannot create directory")
            }
            dir = next
        }
        if (directory) {
            val existing = dir.findFile(parts.last())
            if (existing != null) {
                if (!existing.isDirectory) throw IOException("Path collision: ${parts.last()}")
                return true
            }
            val made = dir.createDirectory(parts.last()) ?: throw IOException("Cannot create directory")
            created += made
            return true
        }
        if (dir.findFile(parts.last()) != null) throw IOException("Path collision: ${parts.last()}")
        val file = dir.createFile(StorageOps.mimeType(parts.last()), parts.last()) ?: throw IOException("Cannot create file")
        created += file
        try { context.contentResolver.openOutputStream(file.uri, "w")?.use(copy) ?: throw IOException("Cannot open output") } catch (e: Exception) { throw e }
        return true
    }

    private fun addZip(context: Context, zip: ZipArchiveOutputStream, file: DocumentFile, path: String) {
        if (file.isDirectory) { zip.putArchiveEntry(ZipArchiveEntry("$path/")); zip.closeArchiveEntry(); file.listFiles().forEach { addZip(context, zip, it, "$path/${cleanPart(it.name)}") } }
        else { zip.putArchiveEntry(ZipArchiveEntry(path)); StorageOps.openInput(context, file.uri)?.use { it.copyTo(zip) } ?: throw IOException("Cannot read $path"); zip.closeArchiveEntry() }
    }

    private fun addTar(context: Context, tar: TarArchiveOutputStream, file: DocumentFile, path: String) {
        if (file.isDirectory) { tar.putArchiveEntry(TarArchiveEntry("$path/")); tar.closeArchiveEntry(); file.listFiles().forEach { addTar(context, tar, it, "$path/${cleanPart(it.name)}") } }
        else { val entry = TarArchiveEntry(path); entry.size = file.length().coerceAtLeast(0L); tar.putArchiveEntry(entry); StorageOps.openInput(context, file.uri)?.use { it.copyTo(tar) } ?: throw IOException("Cannot read $path"); tar.closeArchiveEntry() }
    }

    private fun addSeven(context: Context, seven: SevenZOutputFile, file: DocumentFile, path: String) {
        if (file.isDirectory) { seven.putArchiveEntry(SevenZArchiveEntry().apply { name = "$path/"; isDirectory = true }); seven.closeArchiveEntry(); file.listFiles().forEach { addSeven(context, seven, it, "$path/${cleanPart(it.name)}") } }
        else {
            seven.putArchiveEntry(SevenZArchiveEntry().apply { name = path })
            StorageOps.openInput(context, file.uri)?.use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) { val read = input.read(buffer); if (read < 0) break; if (read > 0) seven.write(buffer, 0, read) }
            } ?: throw IOException("Cannot read $path")
            seven.closeArchiveEntry()
        }
    }
}
