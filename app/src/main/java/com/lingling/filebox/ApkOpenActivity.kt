package com.lingling.filebox

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ApkOpenActivity : AppCompatActivity() {
    private var stagedApk: File? = null
    private var waitingForInstallPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val source = intent.data
        if (source == null) {
            Toast.makeText(this, "无法读取安装包位置", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        lifecycleScope.launch {
            val staged = withContext(Dispatchers.IO) {
                val input = StorageOps.openInput(this@ApkOpenActivity, source) ?: return@withContext null
                val output = File(cacheDir, "filebox-external-${System.currentTimeMillis()}.apk")
                try {
                    input.use { sourceStream -> output.outputStream().use(sourceStream::copyTo) }
                    output
                } catch (_: Exception) {
                    output.delete()
                    null
                }
            }
            if (staged == null) {
                Toast.makeText(this@ApkOpenActivity, "无法读取该安装包", Toast.LENGTH_LONG).show()
                finish()
                return@launch
            }
            stagedApk = staged
            AlertDialog.Builder(this@ApkOpenActivity)
                .setTitle("打开 APK 安装包？")
                .setMessage("FileBox 将把文件交给 Android 系统安装器。请只安装来自可信来源的应用。")
                .setNegativeButton("取消") { _, _ -> finish() }
                .setPositiveButton("继续") { _, _ -> requestInstall(staged) }
                .setOnCancelListener { finish() }
                .show()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!waitingForInstallPermission) return
        waitingForInstallPermission = false
        val apk = stagedApk ?: run {
            finish()
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageManager.canRequestPackageInstalls()) {
            launchInstaller(apk)
        } else {
            Toast.makeText(this, "未获得安装未知应用的许可", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun requestInstall(apk: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !packageManager.canRequestPackageInstalls()) {
            waitingForInstallPermission = true
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                waitingForInstallPermission = false
                Toast.makeText(this, "无法打开安装权限设置", Toast.LENGTH_LONG).show()
                finish()
            }
        } else {
            launchInstaller(apk)
        }
    }

    private fun launchInstaller(apk: File) {
        try {
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", apk)
            val installer = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(installer)
            finish()
        } catch (_: Exception) {
            Toast.makeText(this, "无法打开 Android 系统安装器", Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
