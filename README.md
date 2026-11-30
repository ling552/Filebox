# FileBox —— 安卓通用文件查看与编辑器

FileBox 是一款基于 Android Storage Access Framework（SAF）的文件浏览与文本编辑工具，面向 Android 8.0 及以上设备。当前版本从零以原生 Kotlin 重建，保持轻量、好用的马卡龙粉主题。

## 功能

- **文件浏览与选择**：浏览应用私有目录，或通过系统目录选择器授予外部目录访问权限；支持刷新。
- **文件操作**：新建文本、JSON 和文件夹；重命名、删除、查看属性；复制、移动、分享；支持长按多选与批量操作。
- **文本编辑**：编辑常见文本和 JSON，提供基础语法着色、查找与替换、撤销与重做。
- **ZIP 工具**：压缩、解压 ZIP；浏览压缩包内容并直接打开其中的文件。
- **媒体预览**：内置图片查看器，支持双指缩放和拖动；使用 Android 系统播放器播放视频。
- **网页与 Markdown**：编辑 HTML/Markdown 源码时可开启同屏实时预览；Markdown 在预览中转换为 HTML。
- **APK.1 打开**：尝试交由系统安装器打开 `.apk.1` 文件，安装前仍由 Android 系统执行安全确认。

## 构建

需要 JDK 17 或更高版本。项目使用 Gradle Wrapper、Android Gradle Plugin 8.7.3 和 Android SDK 35。最低支持 Android API 26。

```bash
./gradlew :app:assembleDebug
```

Debug APK 输出到 `app/build/outputs/apk/debug/app-debug.apk`。

## GitHub Actions 发布

推送形如 `v2.0.1` 的 Git 标签后，GitHub Actions 会构建并验证已签名的 Release APK，再上传到对应的 GitHub Release。也可在 Actions 中手动运行工作流以生成已签名的构建产物，不会创建 Release。

签名使用仓库的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD` 和 `ANDROID_KEY_PASSWORD` 加密 secrets，密钥别名为 `filebox-release`。请安全备份 keystore 和密码，并在后续版本继续使用同一密钥；更换密钥可能导致 Android 无法直接升级已安装的应用。以前发布的未签名 APK 不会自动变成已签名文件。

## 授权协议

本项目采用 [MIT License](LICENSE) 授权。你可以自由使用、复制、修改、合并、发布、分发、再授权和/或销售本软件及其副本，包括用于商业用途；使用或分发时须保留原版权声明和 MIT 许可证文本。软件按“现状”提供，不附带明示或默示保证，具体以 `LICENSE` 文件为准。

## 交流与反馈

- 邮箱：`linglin195@qq.com`
- 提交 Issue 前请附带：系统版本、设备型号、复现步骤
