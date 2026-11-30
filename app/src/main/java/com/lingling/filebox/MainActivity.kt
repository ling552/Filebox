package com.lingling.filebox

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.addCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var page: LinearLayout
    private lateinit var listArea: LinearLayout
    private var rootDir: DocumentFile? = null
    private var currentDir: DocumentFile? = null
    private val selected = linkedMapOf<String, DocumentFile>()
    private var searchQuery = ""
    private var sortMode = SortMode.NAME_ASC
    private var directoriesFirst = true

    private val folderPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            val flags = result.data?.flags ?: 0
            val grantedFlags = flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            val persisted = if (grantedFlags != 0) try {
                contentResolver.takePersistableUriPermission(uri, grantedFlags)
                true
            } catch (_: Exception) { false } else false
            val picked = DocumentFile.fromTreeUri(this, uri)
            val pickedReadable = runCatching { picked?.canRead() == true }.getOrDefault(false)
            if (picked != null && pickedReadable) {
                rootDir = picked
                currentDir = picked
                selected.clear()
                searchQuery = ""
                val prefs = getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                if (persisted) prefs.putString(KEY_TREE, uri.toString()) else prefs.remove(KEY_TREE)
                prefs.apply()
                render()
                if (!persisted) toast("此目录本次可用，但系统未允许永久授权；下次启动时需要重新选择")
            } else toast("无法读取所选目录")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, true)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        sortMode = runCatching { SortMode.valueOf(prefs.getString(KEY_SORT, SortMode.NAME_ASC.name) ?: SortMode.NAME_ASC.name) }.getOrDefault(SortMode.NAME_ASC)
        directoriesFirst = prefs.getBoolean(KEY_DIRS_FIRST, true)
        val saved = prefs.getString(KEY_TREE, null)
        val savedRoot = saved?.let { runCatching { DocumentFile.fromTreeUri(this, Uri.parse(it)) }.getOrNull() }
        val savedRootValid = runCatching { savedRoot?.canRead() == true }.getOrDefault(false)
        if (saved != null && !savedRootValid) prefs.edit().remove(KEY_TREE).apply()
        rootDir = savedRoot?.takeIf { savedRootValid } ?: DocumentFile.fromFile(filesDir)
        currentDir = rootDir
        page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setBackgroundColor(getColor(R.color.pink_surface))
        }
        setContentView(page)
        if (saved != null && !savedRootValid) toast("之前选择的外部目录授权已失效，请重新选择目录")
        onBackPressedDispatcher.addCallback(this) {
            val root = rootDir
            val parent = currentDir?.parentFile
            if (root != null && currentDir?.uri != root.uri && parent != null) {
                currentDir = parent
                selected.clear()
                searchQuery = ""
                render()
            } else if (selected.isNotEmpty()) {
                selected.clear()
                render()
            } else finish()
        }
        render()
    }

    override fun onResume() {
        super.onResume()
        if (::page.isInitialized) render()
    }

    private fun render() {
        if (!::page.isInitialized) return
        page.removeAllViews()
        val current = currentDir ?: rootDir ?: DocumentFile.fromFile(filesDir).also { rootDir = it; currentDir = it }
        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; orientation = LinearLayout.HORIZONTAL }
        val title = TextView(this).apply {
            text = "FileBox"
            textSize = 24f
            setTextColor(getColor(R.color.pink_text))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        header.addView(title, LinearLayout.LayoutParams(dp(100), dp(52)))
        header.addView(button("目录") { pickFolder() })
        header.addView(button("搜索") { showSearchDialog() })
        header.addView(button("排序") { showSortDialog() })
        header.addView(button("历史") { showHistoryDialog() })
        header.addView(button("刷新") { selected.clear(); render() })
        page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(header) })

        val path = TextView(this).apply {
            text = currentPath(current) + if (searchQuery.isNotBlank()) " · 搜索：$searchQuery" else ""
            textSize = 13f
            setTextColor(getColor(R.color.pink_muted))
            setPadding(dp(4), dp(3), dp(4), dp(10))
        }
        page.addView(path)

        val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        actions.addView(button("新建") { showCreateMenu() })
        if (selected.isNotEmpty()) {
            actions.addView(TextView(this).apply {
                text = "已选 ${selected.size} 项"
                setTextColor(getColor(R.color.pink_primary_dark))
                setPadding(dp(8), 0, dp(4), 0)
            }, LinearLayout.LayoutParams(0, dp(46), 1f))
            actions.addView(button("复制") { chooseDirectory { target -> copySelected(target) } })
            actions.addView(button("移动") { chooseDirectory { target -> moveSelected(target) } })
            actions.addView(button("删除") { confirmDelete(selected.values.toList()) })
            actions.addView(button("更多") { showBatchMenu() })
        } else {
            actions.addView(button("全选") { visibleChildren().forEach { selected[it.uri.toString()] = it }; render() })
            actions.addView(TextView(this).apply { text = "${visibleChildren().size} 项"; gravity = Gravity.CENTER; setTextColor(getColor(R.color.pink_muted)) }, LinearLayout.LayoutParams(dp(72), dp(46)))
        }
        page.addView(HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false; addView(actions) })

        val scroll = ScrollView(this)
        listArea = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(6), 0, dp(20)) }
        scroll.addView(listArea)
        page.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        val entries = sortedEntries(visibleChildren())
        if (entries.isEmpty()) {
            listArea.addView(TextView(this).apply {
                text = if (searchQuery.isBlank()) getString(R.string.empty_folder) else "没有匹配的文件"
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(getColor(R.color.pink_muted))
                setPadding(0, dp(40), 0, dp(40))
            })
        } else entries.forEach { addEntryRow(it) }
    }

    private fun listChildren(): List<DocumentFile> = try { currentDir?.listFiles()?.toList().orEmpty() } catch (_: Exception) { emptyList() }
    private fun visibleChildren(): List<DocumentFile> = listChildren().filter { searchQuery.isBlank() || it.name.orEmpty().contains(searchQuery, ignoreCase = true) }

    private fun addEntryRow(entry: DocumentFile) {
        val selectedNow = selected.containsKey(entry.uri.toString())
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(4), dp(5), dp(4))
            setBackgroundColor(getColor(if (selectedNow) R.color.pink_selected else R.color.pink_card))
        }
        val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(8), dp(7), dp(4), dp(7)) }
        val icon = if (entry.isDirectory) "▰" else when (entry.name?.substringAfterLast('.', "")?.lowercase(Locale.ROOT)) {
            "jpg", "jpeg", "png", "gif", "webp", "bmp" -> "▧"
            "mp4", "mkv", "webm", "mov" -> "▷"
            "zip" -> "▱"
            else -> "◇"
        }
        val name = TextView(this).apply {
            text = "$icon  ${entry.name ?: "未命名"}"
            textSize = 16f
            setTextColor(getColor(R.color.pink_text))
            maxLines = 1
        }
        val info = TextView(this).apply {
            text = if (entry.isDirectory) "文件夹" else "${formatBytes(entry.length())} · ${modified(entry.lastModified())}"
            textSize = 12f
            setTextColor(getColor(R.color.pink_muted))
        }
        details.addView(name)
        details.addView(info)
        row.addView(details, LinearLayout.LayoutParams(0, -2, 1f))
        val more = TextView(this).apply {
            text = "⋮"
            textSize = 24f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.pink_primary_dark))
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { showEntryMenu(entry, this) }
        }
        row.addView(more, LinearLayout.LayoutParams(dp(42), dp(48)))
        row.setOnClickListener {
            if (selected.isNotEmpty()) toggleSelected(entry) else openEntry(entry)
        }
        row.setOnLongClickListener { toggleSelected(entry); true }
        val lp = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(5) }
        listArea.addView(row, lp)
    }

    private fun toggleSelected(entry: DocumentFile) {
        val key = entry.uri.toString()
        if (selected.containsKey(key)) selected.remove(key) else selected[key] = entry
        render()
    }

    private fun openEntry(entry: DocumentFile) {
        if (entry.isDirectory) { currentDir = entry; selected.clear(); searchQuery = ""; render(); return }
        val name = entry.name.orEmpty()
        recordHistory(entry)
        when {
            ArchiveOps.isArchive(name) -> startActivity(Intent(this, ArchiveActivity::class.java).putExtra(EXTRA_URI, entry.uri.toString()).putExtra(EXTRA_NAME, name))
            name.lowercase(Locale.ROOT).endsWith(".apk.1") || name.lowercase(Locale.ROOT).endsWith(".apk") -> installApk(entry)
            isImage(name) || isVideo(name) -> startActivity(Intent(this, PreviewActivity::class.java).putExtra(EXTRA_URI, entry.uri.toString()).putExtra(EXTRA_NAME, name).putExtra(EXTRA_VIDEO, isVideo(name)))
            else -> startActivity(Intent(this, EditorActivity::class.java).putExtra(EXTRA_URI, entry.uri.toString()).putExtra(EXTRA_NAME, name))
        }
    }

    private fun showCreateMenu() {
        AlertDialog.Builder(this).setTitle("新建").setItems(arrayOf("文本文件", "JSON 文件", "文件夹")) { _, which ->
            when (which) { 0 -> createFileDialog("txt"); 1 -> createFileDialog("json"); 2 -> createFolderDialog() }
        }.show()
    }

    private fun createFileDialog(extension: String) {
        val input = EditText(this).apply { hint = if (extension == "json") "例如 config.json" else "例如 notes.txt"; setText(if (extension == "json") "new.json" else "new.txt") }
        AlertDialog.Builder(this).setTitle("新建 $extension 文件").setView(input)
            .setNegativeButton("取消", null).setPositiveButton("创建") { _, _ ->
                var name = input.text.toString().trim()
                if (name.isBlank()) name = "new.$extension"
                if (!name.contains('.')) name += ".$extension"
                val parent = currentDir ?: return@setPositiveButton
                val created = parent.createFile(StorageOps.mimeType(name), StorageOps.uniqueName(parent, name))
                if (created == null) toast("创建失败，请检查目录权限") else {
                    render()
                    startActivity(Intent(this, EditorActivity::class.java).putExtra(EXTRA_URI, created.uri.toString()).putExtra(EXTRA_NAME, created.name ?: name))
                }
            }.show()
    }

    private fun createFolderDialog() {
        val input = EditText(this).apply { hint = "文件夹名称" }
        AlertDialog.Builder(this).setTitle("新建文件夹").setView(input)
            .setNegativeButton("取消", null).setPositiveButton("创建") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isBlank()) toast("请输入名称")
                else if (currentDir?.createDirectory(StorageOps.uniqueName(currentDir!!, name)) == null) toast("创建失败") else render()
            }.show()
    }

    private fun showEntryMenu(entry: DocumentFile, anchor: View) {
        val popup = android.widget.PopupMenu(this, anchor)
        popup.menu.add("打开")
        popup.menu.add("重命名")
        popup.menu.add("属性")
        popup.menu.add("分享")
        popup.menu.add("删除")
        if (ArchiveOps.isArchive(entry.name.orEmpty())) popup.menu.add("解压到此处")
        popup.setOnMenuItemClickListener { item ->
            when (item.title.toString()) {
                "打开" -> openEntry(entry)
                "重命名" -> rename(entry)
                "属性" -> showDetails(entry)
                "分享" -> share(listOf(entry))
                "删除" -> confirmDelete(listOf(entry))
                "解压到此处" -> extractArchive(entry, currentDir ?: return@setOnMenuItemClickListener true)
            }
            true
        }
        popup.show()
    }

    private fun showBatchMenu() {
        val choices = mutableListOf("压缩", "分享", "取消选择")
        AlertDialog.Builder(this).setTitle("批量操作").setItems(choices.toTypedArray()) { _, which ->
            when (which) {
                0 -> compressSelected()
                1 -> share(selected.values.toList())
                2 -> { selected.clear(); render() }
            }
        }.show()
    }

    private fun rename(entry: DocumentFile) {
        val input = EditText(this).apply { setText(entry.name ?: ""); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("重命名").setView(input).setNegativeButton("取消", null).setPositiveButton("保存") { _, _ ->
            val newName = input.text.toString().trim()
            if (newName.isBlank()) toast("名称不能为空")
            else if (!entry.renameTo(newName)) toast("重命名失败，可能是存储提供方不支持")
            selected.clear(); render()
        }.show()
    }

    private fun showDetails(entry: DocumentFile) {
        val kind = if (entry.isDirectory) "文件夹" else StorageOps.mimeType(entry.name.orEmpty())
        val text = "名称：${entry.name}\n类型：$kind\n大小：${if (entry.isDirectory) "—" else formatBytes(entry.length())}\n修改时间：${modified(entry.lastModified())}\n可读取：${entry.canRead()}\n可写入：${entry.canWrite()}\n位置：${entry.uri}"
        AlertDialog.Builder(this).setTitle("文件属性").setMessage(text).setPositiveButton("关闭", null).show()
    }

    private fun confirmDelete(items: List<DocumentFile>) {
        if (items.isEmpty()) return
        AlertDialog.Builder(this).setTitle("删除 ${items.size} 项？").setMessage("删除操作无法撤销。")
            .setNegativeButton("取消", null).setPositiveButton("删除") { _, _ ->
                lifecycleScope.launch {
                    val removed = withContext(Dispatchers.IO) { items.count { it.delete() } }
                    selected.clear(); render(); toast("已删除 $removed 项")
                }
            }.show()
    }

    private fun compressSelected() {
        val items = selected.values.toList()
        if (items.isEmpty()) return
        val formats = ArchiveOps.Format.values()
        AlertDialog.Builder(this).setTitle("选择压缩格式").setItems(formats.map { it.label() }.toTypedArray()) { _, which ->
            val format = formats[which]
            val extension = format.extension()
            val defaultName = if (items.size == 1) "${items.first().name ?: "archive"}.$extension" else "FileBox-${System.currentTimeMillis()}.$extension"
            val input = EditText(this).apply { setText(defaultName); setSelection(text.length) }
            AlertDialog.Builder(this).setTitle("压缩为 ${format.label()}").setView(input).setNegativeButton("取消", null).setPositiveButton("压缩") { _, _ ->
                var name = input.text.toString().trim()
                if (!name.endsWith(".$extension", true)) name += ".$extension"
                lifecycleScope.launch {
                    val result = withContext(Dispatchers.IO) { ArchiveOps.compress(this@MainActivity, items, currentDir ?: return@withContext null, name, format) }
                    if (result == null) toast("压缩失败") else toast("已创建 ${result.name}")
                    selected.clear(); render()
                }
            }.show()
        }.setNegativeButton("取消", null).show()
    }

    private fun extractArchive(archive: DocumentFile, destination: DocumentFile) {
        lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) { ArchiveOps.extract(this@MainActivity, archive.uri, archive.name.orEmpty(), destination) } }
            val count = result.getOrDefault(0)
            if (count == 0) toast("解压失败或没有内容；请检查压缩包及目录权限") else toast("已解压 $count 项")
            render()
        }
    }

    private fun showSearchDialog() {
        val input = EditText(this).apply { hint = "输入当前目录中的文件名"; setText(searchQuery); setSelection(text.length) }
        AlertDialog.Builder(this).setTitle("搜索当前目录").setView(input)
            .setNeutralButton("清除") { _, _ -> searchQuery = ""; selected.clear(); render() }
            .setNegativeButton("查看全部") { _, _ -> searchQuery = ""; selected.clear(); render() }
            .setPositiveButton("搜索") { _, _ -> searchQuery = input.text.toString().trim(); selected.clear(); render() }.show()
    }

    private fun showSortDialog() {
        val labels = arrayOf("名称升序", "名称降序", "大小", "修改时间", "类型", "目录置前：${if (directoriesFirst) "开" else "关"}")
        AlertDialog.Builder(this).setTitle("排序方式").setItems(labels) { dialog, which ->
            if (which == SortMode.values().size) {
                directoriesFirst = !directoriesFirst
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(KEY_DIRS_FIRST, directoriesFirst).apply()
            } else {
                sortMode = SortMode.values()[which]
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_SORT, sortMode.name).apply()
            }
            dialog.dismiss(); render()
        }.setNegativeButton("取消", null).show()
    }

    private fun sortedEntries(entries: List<DocumentFile>): List<DocumentFile> = entries.sortedWith { a, b ->
        val dirCompare = if (directoriesFirst) compareValues(!a.isDirectory, !b.isDirectory) else 0
        if (dirCompare != 0) dirCompare else when (sortMode) {
            SortMode.NAME_ASC -> compareValues(a.name.orEmpty().lowercase(Locale.ROOT), b.name.orEmpty().lowercase(Locale.ROOT))
            SortMode.NAME_DESC -> compareValues(b.name.orEmpty().lowercase(Locale.ROOT), a.name.orEmpty().lowercase(Locale.ROOT))
            SortMode.SIZE -> compareValues(a.length(), b.length())
            SortMode.MODIFIED -> compareValues(a.lastModified(), b.lastModified())
            SortMode.TYPE -> compareValues(StorageOps.mimeType(a.name.orEmpty()), StorageOps.mimeType(b.name.orEmpty()))
        }
    }

    private fun recordHistory(entry: DocumentFile) {
        if (entry.isDirectory) return
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val old = prefs.getString(KEY_HISTORY, "").orEmpty().split("\n").filter { it.isNotBlank() && !it.startsWith(entry.uri.toString() + "\t") }
        val record = "${entry.uri}\t${Uri.encode(entry.name.orEmpty())}\t${System.currentTimeMillis()}"
        prefs.edit().putString(KEY_HISTORY, (listOf(record) + old).take(20).joinToString("\n")).apply()
    }

    private fun showHistoryDialog() {
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val history = prefs.getString(KEY_HISTORY, "").orEmpty().split("\n").filter { it.isNotBlank() }
        if (history.isEmpty()) { toast("暂无最近打开文件"); return }
        val labels = history.map { it.split("\t").getOrNull(1)?.let { name -> Uri.decode(name) } ?: it.substringBefore("\t") }.toTypedArray()
        AlertDialog.Builder(this).setTitle("最近打开").setItems(labels) { _, which -> openHistory(history[which]) }
            .setNegativeButton("清空") { _, _ -> prefs.edit().remove(KEY_HISTORY).apply(); toast("最近打开记录已清空") }.show()
    }

    private fun openHistory(record: String) {
        val uri = runCatching { Uri.parse(record.substringBefore("\t")) }.getOrNull() ?: return
        val entry = if (uri.scheme == "file") DocumentFile.fromFile(File(uri.path ?: return)) else DocumentFile.fromSingleUri(this, uri)
        if (entry == null || !runCatching { entry.canRead() }.getOrDefault(false)) { toast("文件已失效或授权已撤回"); return }
        openEntry(entry)
    }

    private enum class SortMode { NAME_ASC, NAME_DESC, SIZE, MODIFIED, TYPE }
    private fun ArchiveOps.Format.label() = when (this) { ArchiveOps.Format.ZIP -> "ZIP"; ArchiveOps.Format.TAR -> "TAR"; ArchiveOps.Format.TAR_GZ -> "TAR.GZ"; ArchiveOps.Format.SEVEN_Z -> "7Z" }
    private fun ArchiveOps.Format.extension() = when (this) { ArchiveOps.Format.ZIP -> "zip"; ArchiveOps.Format.TAR -> "tar"; ArchiveOps.Format.TAR_GZ -> "tar.gz"; ArchiveOps.Format.SEVEN_Z -> "7z" }

    private fun chooseDirectory(onPicked: (DocumentFile) -> Unit) {
        fun show(dir: DocumentFile) {
            val folders = try { dir.listFiles().filter { it.isDirectory }.sortedBy { it.name?.lowercase(Locale.ROOT) } } catch (_: Exception) { emptyList() }
            val names = folders.map { "▰  ${it.name ?: "未命名"}" }.toTypedArray()
            val builder = AlertDialog.Builder(this).setTitle("目标：${dir.name ?: "根目录"}")
                .setItems(names) { _, which -> show(folders[which]) }
                .setNegativeButton("取消", null)
                .setPositiveButton("选择此目录") { _, _ -> onPicked(dir) }
            val parent = dir.parentFile
            if (parent != null && rootDir?.uri != dir.uri) builder.setNeutralButton("上一级") { _, _ -> show(parent) }
            builder.show()
        }
        show(rootDir ?: currentDir ?: DocumentFile.fromFile(filesDir))
    }

    private fun copySelected(target: DocumentFile) {
        val items = selected.values.toList()
        if (items.any { it.isDirectory && isSameOrDescendant(target, it) }) { toast("不能将文件夹复制到自身或其子目录"); return }
        lifecycleScope.launch {
            val copied = withContext(Dispatchers.IO) { items.count { StorageOps.copyFile(this@MainActivity, it, target) != null } }
            selected.clear(); render(); toast("复制完成：$copied/${items.size} 项")
        }
    }

    private fun moveSelected(target: DocumentFile) {
        val items = selected.values.toList()
        if (items.any { it.parentFile?.uri == target.uri }) { toast("所选项已在目标目录中"); return }
        if (items.any { it.isDirectory && isSameOrDescendant(target, it) }) { toast("不能将文件夹移动到自身或其子目录"); return }
        lifecycleScope.launch {
            val moved = withContext(Dispatchers.IO) { items.count { StorageOps.moveFile(this@MainActivity, it, target) } }
            selected.clear(); render(); toast("移动完成：$moved/${items.size} 项")
        }
    }

    private fun isSameOrDescendant(candidate: DocumentFile, ancestor: DocumentFile): Boolean {
        var node: DocumentFile? = candidate
        var depth = 0
        while (node != null && depth++ < 100) {
            if (node.uri == ancestor.uri) return true
            node = node.parentFile
        }
        return false
    }

    private fun share(items: List<DocumentFile>) {
        if (items.isEmpty()) return
        try {
            val uris = ArrayList<Uri>()
            items.forEach { file ->
                val uri = if (file.uri.scheme == "file") FileProvider.getUriForFile(this, "$packageName.fileprovider", File(file.uri.path!!)) else file.uri
                uris.add(uri)
            }
            val intent = if (uris.size == 1) Intent(Intent.ACTION_SEND).setType(StorageOps.mimeType(items.first().name.orEmpty())).putExtra(Intent.EXTRA_STREAM, uris.first())
                         else Intent(Intent.ACTION_SEND_MULTIPLE).setType("*/*").putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, "分享文件"))
        } catch (e: Exception) { toast("分享失败：${e.localizedMessage}") }
    }

    private fun installApk(entry: DocumentFile) {
        lifecycleScope.launch {
            val staged = withContext(Dispatchers.IO) {
                val out = File(cacheDir, "filebox-install-${System.currentTimeMillis()}.apk")
                val input = StorageOps.openInput(this@MainActivity, entry.uri) ?: return@withContext null
                runCatching {
                    input.use { i -> out.outputStream().use { o -> i.copyTo(o) } }
                    out
                }.getOrElse { out.delete(); null }
            }
            if (staged == null) { toast("无法读取 APK 文件"); return@launch }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
                val settings = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName"))
                startActivity(settings)
                toast("请允许 FileBox 安装未知应用，然后重新打开 APK.1 文件")
                return@launch
            }
            val uri = FileProvider.getUriForFile(this@MainActivity, "$packageName.fileprovider", staged)
            val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            try { startActivity(intent) } catch (e: Exception) { toast("系统安装器无法打开此文件：${e.localizedMessage}") }
        }
    }

    private fun pickFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        }
        folderPicker.launch(intent)
    }

    private fun currentPath(file: DocumentFile): String {
        val names = mutableListOf<String>()
        var node: DocumentFile? = file
        var steps = 0
        while (node != null && steps++ < 20) { names.add(node.name ?: "目录"); if (node.uri == rootDir?.uri) break; node = node.parentFile }
        val rootLabel = if (rootDir?.uri?.scheme == "file") "应用私有目录" else "已选目录"
        return "$rootLabel / " + names.asReversed().drop(1).joinToString(" / ").ifBlank { "根目录" }
    }

    private fun isImage(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic")
    private fun isVideo(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("mp4", "mkv", "webm", "mov", "3gp")
    private fun formatBytes(size: Long): String = when { size < 1024 -> "$size B"; size < 1024 * 1024 -> "%.1f KB".format(size / 1024.0); else -> "%.1f MB".format(size / (1024.0 * 1024)) }
    private fun modified(time: Long): String = if (time <= 0) "未知时间" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(time))
    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    private fun button(label: String, action: () -> Unit): MaterialButton = MaterialButton(this).apply {
        text = label
        textSize = 12f
        insetTop = 0; insetBottom = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { action() }
    }

    companion object {
        const val EXTRA_URI = "filebox.uri"
        const val EXTRA_NAME = "filebox.name"
        const val EXTRA_VIDEO = "filebox.video"
        private const val PREFS = "filebox"
        private const val KEY_TREE = "tree_uri"
        private const val KEY_SORT = "sort_mode"
        private const val KEY_DIRS_FIRST = "directories_first"
        private const val KEY_HISTORY = "recent_history"
    }
}
