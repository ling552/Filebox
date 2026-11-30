# FileBox —— 安卓文件查看与编辑器

FileBox 是以原生 Kotlin 重建的 Android 文件管理工具，使用 Android 系统目录选择器访问用户授权的目录，支持 Android 8.0（API 26）及以上版本。

## 功能

- 浏览应用私有目录或系统授权目录，在当前目录按文件名搜索，按名称、大小、修改时间或类型排序，查看最近打开的文件。
- 新建、重命名、删除、复制、移动和分享文件，支持多选与批量操作。
- 编辑文本和常见代码文件，支持查找替换、撤销重做、语法着色及 JSON/XML 格式化；可从其他应用打开文本文件。
- 压缩及解压 ZIP、TAR、TAR.GZ 和 7z，浏览压缩包并打开内部文件及嵌套压缩包。浏览时打开的是临时副本，修改不会写回压缩包；请先提取文件再进行持久编辑。加密压缩包不在当前支持范围内。
- 图片支持缩放和拖动；视频提供播放、暂停、前进/后退、进度拖动和倍速控制（实际可播放格式取决于设备）。
- HTML 和 Markdown 源码支持同屏预览；APK 和 APK.1 交由 Android 系统安装器安装。

## 安装兼容性

本版本使用旧版 1.3.0 的包名 `com.ling.filebox`，但旧安装包的签名证书与目前发布密钥不同，因此 Android 不允许直接覆盖安装旧版。卸载旧版会删除其应用私有数据，请先备份；外部存储文件不会因卸载而删除，但目录授权需要重新选择。

此前的 FileBox 2.0.0 使用不同的包名 `com.lingling.filebox`，与本版本是独立应用，不能直接覆盖升级；两者可以共存，私有数据也不会自动迁移。

## 构建和发布

需要 JDK 17、Android SDK 35 和 Gradle Wrapper：

```bash
./gradlew :app:assembleDebug :app:testDebugUnitTest
```

Debug APK 输出至 `app/build/outputs/apk/debug/app-debug.apk`。推送如 `v2.1.0` 的 Git 标签后，GitHub Actions 会运行单元测试、构建并签名 APK，再上传至对应 GitHub Release。也可在 Actions 中手动运行工作流，仅生成签名构建产物。

发布签名使用仓库的 `ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD` 和 `ANDROID_KEY_PASSWORD` secrets，密钥别名为 `filebox-release`。请安全备份 keystore 和密码，并在后续版本继续使用同一密钥。

## 授权协议

本项目采用 [MIT License](LICENSE) 授权。使用或分发时须保留原版权声明和 MIT 许可证文本。软件按“现状”提供，不附带明示或默示保证，具体以 `LICENSE` 文件为准。

## 交流与反馈

- 邮箱：`linglin195@qq.com`
- 提交 Issue 前请附带系统版本、设备型号和复现步骤。
