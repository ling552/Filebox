package com.lingling.filebox

import android.content.Context
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object StorageOps {
    fun openInput(context: Context, uri: Uri): InputStream? {
        return try {
            if (uri.scheme == "file") uri.path?.let { File(it).inputStream() }
            else context.contentResolver.openInputStream(uri)
        } catch (_: Exception) { null }
    }

    fun readText(context: Context, uri: Uri): String = openInput(context, uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""

    fun writeText(context: Context, uri: Uri, text: String): Boolean {
        return try {
            if (uri.scheme == "file") {
                val path = uri.path ?: return false
                File(path).writeText(text, Charsets.UTF_8)
            } else {
                val output = context.contentResolver.openOutputStream(uri, "wt") ?: return false
                output.bufferedWriter(Charsets.UTF_8).use { it.write(text) }
            }
            true
        } catch (_: Exception) { false }
    }

    fun mimeType(name: String): String {
        if (name.lowercase(Locale.ROOT).endsWith(".apk.1")) return "application/vnd.android.package-archive"
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "md", "markdown" -> "text/markdown"
            "zip" -> "application/zip"
            else -> "application/octet-stream"
        }
    }

    fun uniqueName(parent: DocumentFile, preferred: String): String {
        if (parent.findFile(preferred) == null) return preferred
        val dot = preferred.lastIndexOf('.')
        val base = if (dot > 0) preferred.substring(0, dot) else preferred
        val ext = if (dot > 0) preferred.substring(dot) else ""
        var n = 2
        while (parent.findFile("$base ($n)$ext") != null) n++
        return "$base ($n)$ext"
    }

    fun copyFile(context: Context, source: DocumentFile, targetDir: DocumentFile, requestedName: String = source.name ?: "file"): DocumentFile? {
        if (source.isDirectory) {
            val dir = targetDir.createDirectory(uniqueName(targetDir, requestedName)) ?: return null
            source.listFiles().forEach { child ->
                val ok = if (child.isDirectory) copyFile(context, child, dir, child.name ?: "folder") != null
                         else copyFile(context, child, dir, child.name ?: "file") != null
                if (!ok) return null
            }
            return dir
        }
        val mime = mimeType(requestedName)
        val out = targetDir.createFile(mime, uniqueName(targetDir, requestedName)) ?: return null
        return try {
            val input = openInput(context, source.uri) ?: run { out.delete(); return null }
            val output = context.contentResolver.openOutputStream(out.uri, "w") ?: run { out.delete(); return null }
            input.use { i -> output.use { o -> i.copyTo(o) } }
            out
        } catch (_: Exception) { out.delete(); null }
    }

    fun moveFile(context: Context, source: DocumentFile, targetDir: DocumentFile): Boolean {
        val copied = copyFile(context, source, targetDir) ?: return false
        if (source.delete()) return true
        copied.delete()
        return false
    }

    fun zip(context: Context, items: List<DocumentFile>, targetDir: DocumentFile, archiveName: String): DocumentFile? {
        val archive = targetDir.createFile("application/zip", uniqueName(targetDir, archiveName)) ?: return null
        return try {
            val output = context.contentResolver.openOutputStream(archive.uri, "w") ?: run { archive.delete(); return null }
            ZipOutputStream(BufferedOutputStream(output)).use { zip ->
                items.forEach { item -> addToZip(context, zip, item, item.name ?: "item") }
            }
            archive
        } catch (_: Exception) { archive.delete(); null }
    }

    private fun addToZip(context: Context, zip: ZipOutputStream, file: DocumentFile, path: String) {
        if (file.isDirectory) {
            zip.putNextEntry(ZipEntry(if (path.endsWith('/')) path else "$path/"))
            zip.closeEntry()
            val children = try { file.listFiles() } catch (e: Exception) { throw IOException("Cannot list folder: $path", e) }
            children.forEach { child -> addToZip(context, zip, child, "$path/${child.name ?: "item"}") }
            return
        }
        zip.putNextEntry(ZipEntry(path))
        val input = openInput(context, file.uri) ?: throw IOException("Cannot read file: $path")
        input.use { it.copyTo(zip) }
        zip.closeEntry()
    }

    fun unzip(context: Context, archive: DocumentFile, destination: DocumentFile): Int {
        var count = 0
        val input = openInput(context, archive.uri) ?: return 0
        ZipInputStream(BufferedInputStream(input)).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val parts = entry.name.replace('\\', '/').split('/').filter { it.isNotBlank() }
                if (parts.isNotEmpty() && parts.none { it == "." || it == ".." } && !entry.name.startsWith('/')) {
                    var dir = destination
                    val parents = if (entry.isDirectory) parts else parts.dropLast(1)
                    var parentsReady = true
                    for (segment in parents) {
                        val next = dir.findFile(segment)?.takeIf { it.isDirectory } ?: dir.createDirectory(segment)
                        if (next == null) { parentsReady = false; break }
                        dir = next
                    }
                    if (parentsReady && entry.isDirectory) count++
                    else if (parentsReady) {
                        val name = parts.last()
                        val out = dir.createFile(mimeType(name), uniqueName(dir, name))
                        if (out != null) {
                            try {
                                val output = context.contentResolver.openOutputStream(out.uri, "w") ?: throw IllegalStateException("No output stream")
                                output.use { zip.copyTo(it) }
                                count++
                            } catch (_: Exception) { out.delete() }
                        }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return count
    }

    fun markdownToHtml(markdown: String): String {
        fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val body = StringBuilder()
        var inCode = false
        var inList = false
        markdown.lines().forEach { raw ->
            val line = raw.trimEnd()
            if (line.startsWith("```")) {
                if (inList) { body.append("</ul>"); inList = false }
                if (inCode) body.append("</code></pre>") else body.append("<pre><code>")
                inCode = !inCode
            } else if (inCode) body.append(escape(line)).append('\n')
            else {
                val heading = Regex("^(#{1,6})\\s+(.+)$").matchEntire(line)
                val bullet = Regex("^\\s*[-*+]\\s+(.+)$").matchEntire(line)
                when {
                    line.isBlank() -> { if (inList) { body.append("</ul>"); inList = false } }
                    heading != null -> {
                        if (inList) { body.append("</ul>"); inList = false }
                        val level = heading.groupValues[1].length
                        body.append("<h$level>").append(inline(escape(heading.groupValues[2]))).append("</h$level>")
                    }
                    bullet != null -> {
                        if (!inList) { body.append("<ul>"); inList = true }
                        body.append("<li>").append(inline(escape(bullet.groupValues[1]))).append("</li>")
                    }
                    else -> {
                        if (inList) { body.append("</ul>"); inList = false }
                        body.append("<p>").append(inline(escape(line))).append("</p>")
                    }
                }
            }
        }
        if (inList) body.append("</ul>")
        if (inCode) body.append("</code></pre>")
        return """<!doctype html><html><head><meta name="viewport" content="width=device-width,initial-scale=1"><meta charset="utf-8"><style>body{font:16px sans-serif;line-height:1.65;color:#402832;background:#fff7fa;padding:16px}pre{white-space:pre-wrap;background:#f7eaf0;padding:12px;border-radius:8px}code{font-family:monospace}a{color:#a9466b}blockquote{border-left:3px solid #d96a91;padding-left:12px}</style></head><body>$body</body></html>"""
    }

    private fun inline(value: String): String = value
        .replace(Regex("`([^`]+)`"), "<code>$1</code>")
        .replace(Regex("\\*\\*(.+?)\\*\\*"), "<strong>$1</strong>")
        .replace(Regex("\\*(.+?)\\*"), "<em>$1</em>")
        .replace(Regex("\\[([^]]+)]\\((https?://[^)]+)\\)"), "<a href=\"$2\">$1</a>")
}
