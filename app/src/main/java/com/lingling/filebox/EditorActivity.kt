package com.lingling.filebox

import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.Gravity
import android.view.View
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import android.net.Uri
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class EditorActivity : AppCompatActivity() {
    private lateinit var uriText: String
    private lateinit var filename: String
    private lateinit var editor: EditText
    private lateinit var preview: WebView
    private lateinit var editorPane: LinearLayout
    private lateinit var body: LinearLayout
    private lateinit var status: TextView
    private var previewAction: MaterialButton? = null
    private var dirty = false
    private var loaded = false
    private var restoring = false
    private var lastValue = ""
    private var previousValue = ""
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()
    private val handler = Handler(Looper.getMainLooper())
    private var previewMode = false
    private var findQuery = ""
    private val previewUpdate = Runnable { if (previewMode) renderPreview() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val incomingUri = intent.data
        uriText = intent.getStringExtra(MainActivity.EXTRA_URI) ?: incomingUri?.toString().orEmpty()
        filename = intent.getStringExtra(MainActivity.EXTRA_NAME) ?: incomingUri?.let(::displayName) ?: "未命名.txt"
        buildUi()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (!dirty) finish() else AlertDialog.Builder(this@EditorActivity)
                    .setTitle("保存更改？")
                    .setMessage("“$filename”有尚未保存的修改。")
                    .setNegativeButton("继续编辑", null)
                    .setNeutralButton("不保存") { _, _ -> finish() }
                    .setPositiveButton("保存") { _, _ -> saveFile(finishAfter = true) }
                    .show()
            }
        })
        loadFile()
    }

    private fun displayName(uri: Uri): String? {
        val providerName = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
        return providerName?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(getColor(R.color.pink_surface)); setPadding(dp(10), dp(6), dp(10), dp(8)) }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val title = TextView(this).apply { text = filename; textSize = 17f; maxLines = 1; setTextColor(getColor(R.color.pink_text)); typeface = android.graphics.Typeface.DEFAULT_BOLD }
        top.addView(title, LinearLayout.LayoutParams(0, dp(48), 1f))
        top.addView(action("保存") { saveFile() })
        root.addView(top)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        tools.addView(action("撤销") { undo() })
        tools.addView(action("重做") { redo() })
        tools.addView(action("查找") { showFindDialog() })
        if (isFormattable()) tools.addView(action("格式化") { formatDocument() })
        if (isPreviewable()) {
            val previewButton = action("实时预览") { togglePreview() }
            previewAction = previewButton
            tools.addView(previewButton)
        }
        root.addView(HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(tools, android.widget.FrameLayout.LayoutParams(-2, -2))
        }, LinearLayout.LayoutParams(-1, -2))

        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        editorPane = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        editor = EditText(this).apply {
            setTextColor(getColor(R.color.pink_text))
            setHintTextColor(getColor(R.color.pink_muted))
            setBackgroundColor(Color.WHITE)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            gravity = Gravity.TOP or Gravity.START
            textSize = 14f
            typeface = android.graphics.Typeface.MONOSPACE
            setSingleLine(false)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        editorPane.addView(editor, LinearLayout.LayoutParams(-1, 0, 1f))
        body.addView(editorPane, LinearLayout.LayoutParams(-1, 0, 1f))
        preview = WebView(this).apply {
            setBackgroundColor(Color.WHITE)
            settings.javaScriptEnabled = false
            settings.domStorageEnabled = false
            webViewClient = WebViewClient()
            visibility = View.GONE
        }
        body.addView(preview, LinearLayout.LayoutParams(-1, 0, 1f))
        root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        status = TextView(this).apply { textSize = 12f; setTextColor(getColor(R.color.pink_muted)); setPadding(dp(4), dp(6), dp(4), 0) }
        root.addView(status)
        setContentView(root)

        editor.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) { previousValue = s?.toString().orEmpty() }
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                handler.removeCallbacks(previewUpdate)
                if (previewMode && isPreviewable()) handler.postDelayed(previewUpdate, 280)
            }
            override fun afterTextChanged(s: Editable?) {
                val value = s?.toString().orEmpty()
                if (!restoring && value != lastValue) {
                    undoStack.addLast(lastValue)
                    while (undoStack.size > 80) undoStack.removeFirst()
                    redoStack.clear()
                    lastValue = value
                    dirty = true
                    updateStatus()
                }
                if (s != null && isHighlightable()) SyntaxHighlighter.apply(s, filename)
            }
        })
    }

    private fun loadFile() {
        lifecycleScope.launch {
            val text = withContext(Dispatchers.IO) {
                runCatching { StorageOps.openInput(this@EditorActivity, Uri.parse(uriText))?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
            }
            if (text == null) {
                Toast.makeText(this@EditorActivity, "读取失败，请检查文件权限", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            restoring = true
            editor.setText(text)
            lastValue = text
            previousValue = text
            readOriginalSnapshot = text
            dirty = false
            loaded = true
            restoring = false
            updateStatus()
        }
    }

    private fun saveFile(finishAfter: Boolean = false) {
        if (!loaded) { Toast.makeText(this, "文件尚未读取完成", Toast.LENGTH_SHORT).show(); return }
        val content = editor.text.toString()
        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) { StorageOps.writeText(this@EditorActivity, android.net.Uri.parse(uriText), content) }
            if (success) {
                readOriginalSnapshot = content
                dirty = editor.text.toString() != content
                updateStatus(if (dirty) "已保存先前版本" else "已保存")
                if (finishAfter && !dirty) finish()
            } else {
                Toast.makeText(this@EditorActivity, "保存失败，请检查文件权限或存储空间", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun undo() {
        if (undoStack.isEmpty()) return
        val current = editor.text.toString()
        redoStack.addLast(current)
        restoreText(undoStack.removeLast())
    }

    private fun redo() {
        if (redoStack.isEmpty()) return
        val current = editor.text.toString()
        undoStack.addLast(current)
        restoreText(redoStack.removeLast())
    }

    private fun restoreText(value: String) {
        restoring = true
        editor.setText(value)
        editor.setSelection(editor.text.length)
        lastValue = value
        dirty = value != readOriginalSnapshot
        restoring = false
        updateStatus()
    }

    private var readOriginalSnapshot: String = ""

    private fun showFindDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val find = EditText(this).apply { hint = "查找内容"; setText(findQuery) }
        val replace = EditText(this).apply { hint = "替换为（留空可删除）" }
        box.addView(find)
        box.addView(replace)
        val dialog = AlertDialog.Builder(this).setTitle("查找与替换").setView(box)
            .setNegativeButton("关闭", null)
            .setNeutralButton("下一个", null)
            .setPositiveButton("全部替换", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                findQuery = find.text.toString()
                findNext(findQuery)
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val query = find.text.toString()
                if (query.isNotEmpty()) {
                    val old = editor.text.toString()
                    val changed = old.replace(query, replace.text.toString())
                    if (old != changed) editor.setText(changed)
                    Toast.makeText(this, "已替换 ${Regex(Regex.escape(query)).findAll(old).count()} 处", Toast.LENGTH_SHORT).show()
                }
            }
        }
        dialog.show()
    }

    private fun findNext(query: String) {
        if (query.isBlank()) return
        val text = editor.text.toString()
        val start = (editor.selectionStart.coerceAtLeast(0) + 1).coerceAtMost(text.length)
        val index = text.indexOf(query, start, ignoreCase = true).let { if (it >= 0) it else text.indexOf(query, 0, ignoreCase = true) }
        if (index >= 0) { editor.requestFocus(); editor.setSelection(index, index + query.length) }
        else Toast.makeText(this, "没有找到匹配内容", Toast.LENGTH_SHORT).show()
    }

    private fun formatDocument() {
        val result = TextFormatter.formatForFile(filename, editor.text.toString())
        if (result.isSuccess) {
            val formatted = result.text.orEmpty()
            if (formatted != editor.text.toString()) {
                editor.setText(formatted)
                editor.setSelection(formatted.length)
            }
            Toast.makeText(this, "格式化成功", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, result.error ?: "格式化失败，原内容未改变", Toast.LENGTH_LONG).show()
        }
    }

    private fun togglePreview() {
        previewMode = !previewMode
        editorPane.visibility = View.VISIBLE
        preview.visibility = if (previewMode) View.VISIBLE else View.GONE
        previewAction?.text = if (previewMode) "关闭预览" else "实时预览"
        if (previewMode) renderPreview()
    }

    private fun renderPreview() {
        val text = editor.text.toString()
        val html = if (filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("md", "markdown")) StorageOps.markdownToHtml(text) else text
        preview.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
    }

    private fun isPreviewable() = filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("html", "htm", "md", "markdown")
    private fun isFormattable() = filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("json", "xml")
    private fun isHighlightable() = filename.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("json", "kt", "kts", "java", "js", "ts", "py", "html", "xml", "css", "sh")
    private fun updateStatus(prefix: String? = null) {
        status.text = (prefix?.let { "$it · " } ?: if (dirty) "未保存 · " else "已保存 · ") + "${editor.text?.length ?: 0} 字符"
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    private fun action(label: String, onClick: () -> Unit) = MaterialButton(this).apply { text = label; textSize = 11f; insetTop = 0; insetBottom = 0; setPadding(dp(5), 0, dp(5), 0); setOnClickListener { onClick() } }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        preview.destroy()
        super.onDestroy()
    }
}
