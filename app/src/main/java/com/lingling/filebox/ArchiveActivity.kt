package com.lingling.filebox

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipInputStream

class ArchiveActivity : AppCompatActivity() {
    private lateinit var archiveUri: Uri
    private lateinit var archiveName: String
    private lateinit var content: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        archiveUri = Uri.parse(intent.getStringExtra(MainActivity.EXTRA_URI).orEmpty())
        archiveName = intent.getStringExtra(MainActivity.EXTRA_NAME) ?: "archive.zip"
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(getColor(R.color.pink_surface)) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = archiveName; textSize = 19f; maxLines = 1; setTextColor(getColor(R.color.pink_text)); typeface = android.graphics.Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(MaterialButton(this).apply { text = "关闭"; setOnClickListener { finish() } })
        root.addView(header)
        root.addView(TextView(this).apply { text = "压缩包内容 · 点击文件可直接打开"; textSize = 13f; setTextColor(getColor(R.color.pink_muted)); setPadding(dp(4), dp(2), dp(4), dp(10)) })
        val scroll = ScrollView(this)
        content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        loadEntries()
    }

    private fun loadEntries() {
        content.removeAllViews()
        lifecycleScope.launch {
            val entries = withContext(Dispatchers.IO) {
                StorageOps.openInput(this@ArchiveActivity, archiveUri)?.use { input ->
                    ZipInputStream(input.buffered()).use { zip ->
                        buildList {
                            var entry = zip.nextEntry
                            while (entry != null) {
                                val safe = !entry.name.startsWith('/') && entry.name.replace('\\', '/').split('/').none { it == ".." }
                                if (safe) add(entry.name)
                                zip.closeEntry()
                                entry = zip.nextEntry
                            }
                        }
                    }
                }.orEmpty()
            }
            if (entries.isEmpty()) content.addView(TextView(this@ArchiveActivity).apply { text = "无法读取压缩包，或压缩包为空"; gravity = Gravity.CENTER; setPadding(0, dp(30), 0, dp(30)) })
            entries.forEach { name ->
                val row = TextView(this@ArchiveActivity).apply {
                    text = (if (name.endsWith('/')) "▰  " else "◇  ") + name
                    textSize = 15f
                    setTextColor(getColor(R.color.pink_text))
                    setBackgroundColor(getColor(R.color.pink_card))
                    setPadding(dp(12), dp(13), dp(12), dp(13))
                    setOnClickListener { if (!name.endsWith('/')) openEntry(name) }
                }
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            }
        }
    }

    private fun openEntry(name: String) {
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { extractToCache(name) }
            if (file == null) { Toast.makeText(this@ArchiveActivity, "无法读取该条目", Toast.LENGTH_SHORT).show(); return@launch }
            val uri = Uri.fromFile(file)
            val lower = name.lowercase()
            val target = when {
                lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".heic") -> Intent(this@ArchiveActivity, PreviewActivity::class.java).putExtra(MainActivity.EXTRA_VIDEO, false)
                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".3gp") -> Intent(this@ArchiveActivity, PreviewActivity::class.java).putExtra(MainActivity.EXTRA_VIDEO, true)
                else -> Intent(this@ArchiveActivity, EditorActivity::class.java)
            }
            target.putExtra(MainActivity.EXTRA_URI, uri.toString()).putExtra(MainActivity.EXTRA_NAME, name.substringAfterLast('/'))
            startActivity(target)
        }
    }

    private fun extractToCache(wanted: String): File? {
        val segments = wanted.replace('\\', '/').split('/')
        if (segments.any { it == ".." } || wanted.startsWith('/')) return null
        val output = File(cacheDir, "archive-preview/${segments.joinToString("/")}").canonicalFile
        if (!output.toPath().startsWith(File(cacheDir, "archive-preview").canonicalFile.toPath())) return null
        output.parentFile?.mkdirs()
        val input = StorageOps.openInput(this, archiveUri) ?: return null
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name.replace('\\', '/') == wanted) {
                    output.outputStream().use { zip.copyTo(it) }
                    return output
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return null
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
