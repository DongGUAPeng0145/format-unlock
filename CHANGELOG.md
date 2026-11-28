# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)；`versionCode` 随每次发布单调 +1。

## [5.2.0] - 2026-11-28

`versionCode 8`

### 新增

- **应用内「许可」页**：底部提示行右侧新增琥珀色「许可」入口，聚合展示随包分发的 11 份许可全文
  （第三方清单 / NOTICE / GPL-3.0 / LGPL-3.0 / LGPL-2.1 / GPL-2.0 / Apache-2.0 /
  unlock-music MIT / Barlow OFL / Chakra Petch OFL / FFmpegKit NOTICE）。
  满足 GPL-3.0「随分发物提供许可文本」与 Apache-2.0「保留 NOTICE」的要求。
- 仓库开源化：`LICENSE`（GPL-3.0）、`NOTICE`、`LICENSES/`（含 49 个静态链接库的完整清单）、
  `CONTRIBUTING.md`、`SECURITY.md`、Issue 模板、GitHub Actions 构建工作流。

### 变更

- 签名配置改为读取根目录 `keys.properties`，文件缺失时自动回退 debug 签名；私钥不入库。
- `ffmpeg-kit` 依赖优先使用 Maven 坐标 `com.antonkarpenko:ffmpeg-kit-full-gpl:3.0.0-beta01`，
  `app/libs/` 下存在同名 AAR 时改用本地文件（利于离线构建）。
- Gradle 仓库顺序调整为「官方优先、镜像兜底」，`USE_MAVEN_MIRRORS=1` 时启用阿里云镜像。

## [5.1.0] - 2026-11-28

`versionCode 7`

### 修复

- **选中的输出格式胶囊没有高亮**。根因是 `Chips.applyState()` 里的
  `backgroundTintList = ColorTransparent` 把 `GradientDrawable` 的实色填充与描边一起抹成了透明。
  移除该 tint 后，选中态改为「琥珀实底 + 近黑文字 + BOLD」，未选中态是「深灰底 + 细描边 + 灰字」。
- 点击格式胶囊后自动横向滚动到可见位置。

## [5.0.0] - 2026-11-28

`versionCode 6`

### 变更

- **移除全部自绘 View**（`TechPanelLayout` / `HudChipDrawable`），四个布局重写为标准控件 +
  shape drawable。此前部分机型上界面渲染异常，这一版把可疑层整体拿掉。
- `Chips` 改用标准 `GradientDrawable`，入场动画改为「先 addView 再 animate」，消除永久透明风险。
- 新增 `CrashGuard`，崩溃日志写到 `Android/data/com.formatunlock.app/files/log/crash-last.txt`。
- ViewPager2 相邻页 alpha 衰减从 0.65 降到 0.45，并在 `onPageSelected` 强制复位当前页。

## [4.0.0] - 2026-11-28

`versionCode 5`

### 变更

- 版面重排，参考 FLClash 与 SukiSU 的布局结构（顶部 AppBar + 总览卡 + 分页 + 底栏）。

## [3.0.0] - 2026-11-28

`versionCode 4`

### 变更

- **界面整体重做**：改为「明日方舟 / 终末地」风格——琥珀色强调、切角面板、等宽数字、
  等宽小标签。字体换成 Barlow Condensed + Chakra Petch（均为 SIL OFL 1.1）。
- 四个功能页改为 ViewPager2 左右滑动切换。

## [2.1.0] - 2026-11-28

`versionCode 3`

### 变更

- 所有可选项（输出格式、参数、输出目录、并发数）上提到首页，不再有二级页面。
- 删除底部导航栏，改用页码指示器 + 滑动进度条。

## [2.0.0] - 2026-11-28

`versionCode 2`

### 新增

- 全局任务引擎 `TaskHub`：有界线程池、可调并发、实时进度、单任务/整队取消。
- 输出目录可选（SAF `OpenDocumentTree` + 持久化授权），默认仍写系统「下载」目录。
- 深色配色、ViewPager2 切页动画。

### 变更

- 所有 `Executors.newSingleThreadExecutor()` 改为 `TaskHub` 提交，四类任务共享队列。
- 音视频转换改用 `FFmpegKit.executeAsync` + `Statistics` 回调上报进度，支持取消。

## [1.0.0] - 2026-11-28

`versionCode 1`

### 新增

- 首个版本：音乐解锁（NCM / QMC / KGM / VPR）+ 图片 / 音频 / 视频格式互转。
- 纯 Kotlin 解密核心，8 个单测对照 unlock-music 官方夹具。

[5.2.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.2.0
[5.1.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.1.0
[5.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.0.0
[4.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v4.0.0
[3.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v3.0.0
[2.1.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v2.1.0
[2.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v2.0.0
[1.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v1.0.0
