package com.lingling.filebox

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.Locale

class ArchiveActivity : AppCompatActivity() {
    private lateinit var archiveUri: Uri
    private lateinit var archiveName: String
    private lateinit var content: LinearLayout
    private var entries: List<ArchiveOps.Entry> = emptyList()
    private val folderPicker = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri == null) return@registerForActivityResult
        val destination = DocumentFile.fromTreeUri(this, uri) ?: return@registerForActivityResult
        lifecycleScope.launch {
            try {
                val count = withContext(Dispatchers.IO) { ArchiveOps.extract(this@ArchiveActivity, archiveUri, archiveName, destination) }
                Toast.makeText(this@ArchiveActivity, if (count > 0) "已提取 $count 项" else "提取失败", Toast.LENGTH_SHORT).show()
            } catch (e: SecurityException) {
                showArchiveError(e)
            } catch (e: IOException) {
                showArchiveError(e)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        archiveUri = Uri.parse(intent.getStringExtra(MainActivity.EXTRA_URI).orEmpty())
        archiveName = intent.getStringExtra(MainActivity.EXTRA_NAME) ?: "archive.zip"
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), dp(8), dp(14), dp(8)); setBackgroundColor(getColor(R.color.pink_surface)) }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply { text = archiveName; textSize = 19f; maxLines = 1; setTextColor(getColor(R.color.pink_text)); typeface = android.graphics.Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, dp(52), 1f))
        header.addView(MaterialButton(this).apply { text = "提取全部"; setOnClickListener { folderPicker.launch(null) } })
        header.addView(MaterialButton(this).apply { text = "关闭"; setOnClickListener { finish() } })
        root.addView(header)
        root.addView(TextView(this).apply { text = "压缩包内容 · 点击文件可直接打开\n内部文件为临时副本，修改不会写回原压缩包"; textSize = 13f; setTextColor(getColor(R.color.pink_muted)); setPadding(dp(4), dp(2), dp(4), dp(10)) })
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
            val result = runCatching { withContext(Dispatchers.IO) { ArchiveOps.list(this@ArchiveActivity, archiveUri, archiveName) } }
            entries = result.getOrNull().orEmpty()
            if (result.isFailure) Toast.makeText(this@ArchiveActivity, result.exceptionOrNull()?.message ?: "无法读取压缩包", Toast.LENGTH_LONG).show()
            if (entries.isEmpty()) content.addView(TextView(this@ArchiveActivity).apply { text = "无法读取压缩包，或压缩包为空"; gravity = Gravity.CENTER; setPadding(0, dp(30), 0, dp(30)) })
            entries.forEach { entry ->
                val row = TextView(this@ArchiveActivity).apply {
                    text = (if (entry.isDirectory) "▰  " else "◇  ") + entry.name + if (!entry.isDirectory) "  (${entry.size} bytes)" else ""
                    textSize = 15f; setTextColor(getColor(R.color.pink_text)); setBackgroundColor(getColor(R.color.pink_card)); setPadding(dp(12), dp(13), dp(12), dp(13))
                    setOnClickListener { if (!entry.isDirectory) openEntry(entry.name) }
                }
                content.addView(row, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) })
            }
        }
    }

    private fun openEntry(name: String) {
        lifecycleScope.launch {
            val file = try {
                withContext(Dispatchers.IO) { ArchiveOps.extractEntryToCache(this@ArchiveActivity, archiveUri, archiveName, name, cacheDir) }
            } catch (e: SecurityException) {
                showArchiveError(e)
                return@launch
            } catch (e: IOException) {
                showArchiveError(e)
                return@launch
            }
            if (file == null) { Toast.makeText(this@ArchiveActivity, "无法读取该条目", Toast.LENGTH_SHORT).show(); return@launch }
            val uri = Uri.fromFile(file)
            val lower = name.lowercase(Locale.ROOT)
            val target = if (ArchiveOps.isArchive(name.substringAfterLast('/'))) {
                Intent(this@ArchiveActivity, ArchiveActivity::class.java)
            } else when {
                lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".gif") || lower.endsWith(".webp") || lower.endsWith(".bmp") || lower.endsWith(".heic") -> Intent(this@ArchiveActivity, PreviewActivity::class.java).putExtra(MainActivity.EXTRA_VIDEO, false)
                lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".webm") || lower.endsWith(".mov") || lower.endsWith(".3gp") -> Intent(this@ArchiveActivity, PreviewActivity::class.java).putExtra(MainActivity.EXTRA_VIDEO, true)
                else -> Intent(this@ArchiveActivity, EditorActivity::class.java)
            }
            target.putExtra(MainActivity.EXTRA_URI, uri.toString()).putExtra(MainActivity.EXTRA_NAME, name.substringAfterLast('/'))
            startActivity(target)
        }
    }

    private fun showArchiveError(error: Exception) {
        Toast.makeText(this, error.message ?: "无法处理压缩包", Toast.LENGTH_LONG).show()
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
