# BLive 仓库协作指南

BLive 是 Android TV 应用，应用模块在 `app/`，包名为 `com.blive.tv`。项目文档从 [文档索引](docs/README.md) 进入。

## 分支与提交

- `dev` 用于日常开发和改动集成。开展工作前查看当前分支、工作区和暂存区，保留用户已有改动。
- `master` 用于正式发布。发布时从已验证的 `dev` 创建一个保留分支历史的合并提交。确需单独同步的维护改动按用户指定的分支处理。
- GitHub 仓库为 `Kola96/BLive`，Gitee 镜像为 `kola96/BLive`。`origin` 通常从 GitHub 拉取，维护者可以为它配置两个推送地址。推送前用 `git remote -v` 确认目标，完成后分别核对两边的远程引用。
- 提交按任务范围选择文件，使用 `feat:`、`fix:`、`docs:`、`chore:` 等前缀，说明改动目的。提交、推送和发布按用户授权的范围执行。只要求提交时，提交留在本地。
- 共享分支用普通快进推送。远程有未知提交或发生分叉时先核对差异，禁止用强推解决。已发布的标签和 APK 作为历史快照保留。

## 版本管理

- `app/build.gradle` 的 `defaultConfig` 是应用版本来源。正式发布时在 `dev` 单独提交 `versionName` 和 `versionCode` 的更新，例如 `chore: 版本号升至 1.1.2`。
- 正式版本的 `versionName` 使用 `X.Y.Z`，`versionCode` 比上一正式版本大，通常递增 1。版本号以本次发布约定为准。
- 标签使用 `vX.Y.Z`，打在 `master` 的对应发布提交上。发布标题为 `BLive vX.Y.Z`，APK 名称为 `BLive-release-vX.Y.Z.apk`。GitHub 和 Gitee 使用同一个标签、更新说明和 APK。

## 构建与发布

- 使用 JDK 17、Android SDK 34 和仓库的 Gradle Wrapper。日常验证运行 `./gradlew assembleDebug testDebugUnitTest`。涉及遥控器交互、焦点、列表或播放时，在 Android TV 模拟器或真机上走相关路径。环境与排查见 [开发指南](docs/development.md)，自动化操作见 [端到端测试](tests/e2e/README.md)。
- 发布前从 `master` 的发布源码运行 `./gradlew assembleRelease testReleaseUnitTest`。核对 APK 的包名、版本、签名、输出文件名和 SHA-256。同包名要支持覆盖升级，必须沿用上一正式版的签名密钥。
- APK 验证通过后推送 `master` 和发布标签。两边创建正式 Release，并上传同一次构建的 APK。分别核对标签指向、Release 公开状态、最新正式版接口、下载链接和下载文件的 SHA-256。完整命令见 [发布指南](docs/release.md)。
- 发布步骤中断时先核对远程分支、标签、Release 和附件，补齐缺失步骤。已发布 APK 需要修正时递增版本重新发布。
- 将 `local.properties`、签名密钥、密码和平台令牌存放在本地。把 APK 上传为 Release 附件，保持构建输出在 Git 忽略目录内。

## 文档维护

- [README](README.md) 面向用户，记录安装、操作和项目入口。[文档索引](docs/README.md) 维护开发、测试、发布和历史资料的导航。
- 发布规则更新到本文件，具体命令更新到 [发布指南](docs/release.md)。版本更新内容写入两个平台的 Release 说明。
- 根目录用于长期项目入口。把保留价值的已完成设计与计划归入 `docs/archive/`，临时任务清单留在本地或任务管理工具。
