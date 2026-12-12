# BLive 开发指南

本文档涵盖本地构建、安装和调试。分支与版本约定见 [AGENTS.md](../AGENTS.md)，双平台发布命令见 [发布指南](release.md)。

## 环境要求

- JDK 17。Android Studio 的 Gradle JDK 也选用 JDK 17。
- Android SDK Platform 34、Build Tools 和 Platform Tools。应用的最低支持版本为 API 21。
- Android TV 真机或 Android TV 模拟器。项目通过 `./gradlew` 使用仓库指定的 Gradle 版本。

## 构建和运行 Debug 包

```bash
git clone https://github.com/Kola96/BLive.git
cd BLive
git switch dev
./gradlew assembleDebug testDebugUnitTest
```

也可以在 Android Studio 打开仓库根目录，完成 Gradle Sync 后选择 TV 设备运行。命令行可在设备连接后执行以下步骤。

```bash
adb devices
./gradlew installDebug
adb shell am start -n com.blive.tv/.MainActivity
```

Debug APK 位于 `app/build/outputs/apk/debug/`，文件名为 `BLive-debug-vX.Y.Z.apk`。

## 签名构建

Debug 构建使用本机的调试密钥。官方 Release 使用上一正式版的签名密钥，以便用户直接覆盖升级。在仓库根目录的 `local.properties` 中配置以下字段，替换为本地实际值。

```properties
sdk.dir=/path/to/Android/sdk
storeFile=/path/to/your/keystore.jks
storePassword=your_store_password
keyAlias=your_signing_key_alias
keyPassword=your_key_password
```

签名文件和 `local.properties` 保存在本地。构建后还要验证 APK 的签名和版本，详情见 [发布指南](release.md#2-合并发布分支并构建)。

```bash
./gradlew assembleRelease testReleaseUnitTest
```

Release APK 位于 `app/build/outputs/apk/release/`，文件名为 `BLive-release-vX.Y.Z.apk`。

## TV 调试

真机启用 ADB 后可通过网络连接，将示例地址替换为电视的实际地址。已有 APK 可以用 `adb install -r` 覆盖安装，前提是设备上的应用与该 APK 使用相同签名。调试包和正式包签名不同时，使用独立测试设备或模拟器。

```bash
adb connect 192.168.1.50
adb install -r /path/to/BLive-release-vX.Y.Z.apk
```

扫码、列表或播放请求出现 HTTPS 证书校验错误时，先用 `adb shell date` 和 `date` 核对设备与宿主机的时钟。模拟器时钟不准时可冷启动，重新联网后确认时间同步。如果 Android TV 模拟器启动后未连接虚拟 Wi‑Fi，可运行 `scripts/fix-emu-wifi.sh` 补连。

遥控器焦点、播放和弹幕的自动化测试见 [端到端测试指南](../tests/e2e/README.md)。
