# BLive 发布指南

本指南面向同时维护 GitHub 和 Gitee 的发布者。分支、版本和授权约定见 [AGENTS.md](../AGENTS.md)。命令从仓库根目录执行，后续步骤复用同一个 shell 中设置的变量。

## 1. 核对分支与版本

准备 JDK 17、Android SDK 34、Android SDK Build Tools 和上一正式版使用的签名密钥。签名配置见 [开发指南](development.md#签名构建)。下载上一正式版 APK 到构建目录以外的临时路径，留作签名校验。GitHub 可用 `gh`，Gitee 可用网页或已登录的 `gitee` CLI。命令行上传与验证还会用到 `jq` 和 `curl`。

首次维护的 checkout 如缺少 `gitee` 远程，可用 `git remote add gitee git@gitee.com:kola96/BLive.git` 添加。

```bash
version=X.Y.Z
tag="v$version"
apk="app/build/outputs/apk/release/BLive-release-$tag.apk"
notes=/path/to/release-notes.md

git status --short --branch
git remote -v
for remote in origin gitee; do
    git fetch --no-tags "$remote"
    git ls-remote --refs "$remote" refs/heads/dev refs/heads/master "refs/tags/$tag"
done
```

把 `X.Y.Z` 换成本次版本，并将 `notes` 指向本地的 UTF-8 Markdown 更新说明。根据上一正式版后的改动撰写用户可见的变更和升级说明。

确认两个远程的 `dev` 和 `master` 同步，工作区和暂存区里的改动都已核对。新发布的标签应尚未被使用。若已有对应标签，按本文末尾的续办流程判断是否属于一次未完成的发布。

```bash
git switch dev
git merge --ff-only origin/dev
```

在 `dev` 同时更新 [`app/build.gradle`](../app/build.gradle) 的 `versionName` 和 `versionCode`。`versionCode` 必须大于上一正式版。

```bash
git diff --check
git diff -- app/build.gradle
git commit -m "chore: 版本号升至 $version" -- app/build.gradle

git push origin dev
if ! git remote get-url --push --all origin | grep -qi 'gitee\.com.*kola96/BLive'; then
    git push gitee dev
fi
```

## 2. 合并发布分支并构建

确认本地 `master` 与已核对的远程 `master` 对齐，再合并 `dev`。在合并后的 `master` 上构建。若改用其他工作区构建，先确认其 Git 树与发布提交完全一致。

```bash
git switch master
git merge --ff-only origin/master
git merge --no-ff dev -m "merge: 合并 dev 分支发布 $tag"
release_commit=$(git rev-parse HEAD)

./gradlew assembleRelease testReleaseUnitTest
test -f "$apk"
```

从 Android SDK 的 `build-tools/<版本>/` 运行 `aapt2` 和 `apksigner`，也可以先将该目录加到 `PATH`。

```bash
aapt2 dump badging "$apk" | sed -n '/^package: /p'
apksigner verify --print-certs "$apk"
shasum -a 256 "$apk"
```

核对包名 `com.blive.tv`、本次 `versionName` 和 `versionCode`。对上一正式版的 APK 同样运行 `apksigner verify --print-certs`，比较签名证书的 SHA-256 摘要。记下新 APK 的 SHA-256 以便上传后核对。

## 3. 推送发布分支和标签

```bash
git tag -a "$tag" -m "BLive $tag" "$release_commit"
git push origin master "refs/tags/$tag"
if ! git remote get-url --push --all origin | grep -qi 'gitee\.com.*kola96/BLive'; then
    git push gitee master "refs/tags/$tag"
fi

for remote in origin gitee; do
    git ls-remote "$remote" refs/heads/dev refs/heads/master "refs/tags/$tag^{}"
done
```

两边的 `dev` 应指向版本提交或已核对的集成提交，`master` 和标签解引用后的 SHA 均应为 `release_commit`。

## 4. 创建双平台 Release

GitHub 使用 `--verify-tag` 引用已经推送的标签。创建正式版时一并传入签名 APK。

```bash
gh release create "$tag" "$apk" --repo Kola96/BLive \
    --title "BLive $tag" --notes-file "$notes" --verify-tag --latest
```

Gitee 可在仓库网页的**发行版**中选择同一个标签，填入相同标题和说明，上传同一个 APK 后发布正式版。也可以使用命令行。`gitee release create` 创建发行版，附件通过 Gitee API 上传。

```bash
gitee release create --repo kola96/BLive --tag "$tag" \
    --name "BLive $tag" --target "$release_commit" --body "$(cat "$notes")"

gitee_release_id=$(gitee release view "$tag" --repo kola96/BLive --json=id | jq -er '.id')
gitee auth token --hostname gitee.com \
    | awk 'NF { printf "header = \"Authorization: Bearer %s\"\n", $0 }' \
    | curl --fail --silent --show-error --config - \
        --form "file=@$apk;type=application/vnd.android.package-archive" \
        "https://gitee.com/api/v5/repos/kola96/BLive/releases/$gitee_release_id/attach_files"
```

上传时通过管道将令牌交给 `curl`。保持终端日志和文档中没有令牌值。

## 5. 验证两边均可升级

应用内更新同时读取两边的 `releases/latest`，从附件里查找可下载的 APK。确认两边的最新正式版都是本次标签，附件名均为 `BLive-release-vX.Y.Z.apk`。

```bash
gh api repos/Kola96/BLive/releases/latest \
    --jq '{tag_name, draft, prerelease, assets: [.assets[] | {name, browser_download_url}]}'
gitee api /repos/kola96/BLive/releases/latest \
    | jq '{tag_name, prerelease, assets: [.assets[] | {name, browser_download_url}]}'
```

分别下载两个 Release 附件，比较下载文件和本地 APK 的 SHA-256。确认签名一致、测试通过后，向用户提供两个 Release 页面链接。需要继续开发时切回 `dev`。

```bash
verify_dir=$(mktemp -d)
apk_name=$(basename "$apk")
curl -fsSL "https://github.com/Kola96/BLive/releases/download/$tag/$apk_name" -o "$verify_dir/github.apk"
curl -fsSL "https://gitee.com/kola96/BLive/releases/download/$tag/$apk_name" -o "$verify_dir/gitee.apk"
shasum -a 256 "$apk" "$verify_dir/github.apk" "$verify_dir/gitee.apk"
cmp "$apk" "$verify_dir/github.apk"
cmp "$apk" "$verify_dir/gitee.apk"

git switch dev
```

## 发布中断后的续办

- 推送部分完成时，先核对两个远程的分支和标签指向，再补推缺失的引用。
- 已有标签或 Release 时，核对版本、提交和已有附件。GitHub 可用 `gh release upload` 补齐附件，再将草稿转为正式版。Gitee 使用同一个发行版 ID 上传。上传超时后先列出附件再决定是否重试。
- 已公开的 APK 需要修正时，递增版本重新走发布流程，并在新 Release 说明修复内容。
