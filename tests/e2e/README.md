# BLive 端到端测试（Python + uiautomator2）

对运行在 Android TV 模拟器或真机上的应用做黑盒集成测试。[开发指南](../../docs/development.md) 介绍 Android SDK 和本地构建的配置。

## 环境准备

需要 Python 3.10 或更高版本和可在 `PATH` 中找到的 `adb`。运行时只连接一台测试设备。安装 Debug 包后，使用 B 站客户端扫码登录，并确认关注列表中有正在直播的房间。以下命令在仓库根目录执行。

```bash
# 1. 启动 Android TV 模拟器（或连接真机），确认在线
adb devices

# 2. 确认模拟器时钟与宿主机一致（时钟偏移会导致 CDN SSL 校验失败！）
adb shell date && date

# 3. 安装依赖（建议虚拟环境）
python3 -m venv .venv && source .venv/bin/activate
python -m pip install -r tests/e2e/requirements.txt

# 4. 构建并安装被测应用
./gradlew installDebug
```

## 运行

```bash
pytest tests/e2e          # 全量
pytest tests/e2e -k hevc  # 只运行匹配 HEVC 的用例
```

## 实现要点（踩坑记录）

- **按键注入必须走 `adb shell input keyevent`**：uiautomator2 的 `d.press()` 事件
  到不了本 App（注入通道不同），因此 `core/device.py` 里按键统一走 adb。
- **uiautomator2 只负责断言与等待**：`wait(timeout)`、UI 层级、焦点元素读取。
- **视频/弹幕无 UI 层级**（SurfaceView / 自定义 View），用 logcat 标签断言：
  `PlayerManager`（播放）、`DanmuTcpClient`（弹幕连接）。
- **修改设置的用例必须恢复现场**：偏好是持久化的，测试结束要改回原值。
- 设备时钟错误会直接导致播放失败，conftest 会先做时钟预检。
