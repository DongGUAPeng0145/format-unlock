# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)；`versionCode` 随每次发布单调 +1。

## [5.3.0] - 2026-11-29

`versionCode 9`

### 变更

- **应用更名**：`格式转换及音乐解锁` → **`音乐解密及格式转换`**。
  桌面图标名、顶栏页签（音乐解密 / 图片转换 / 音频转换 / 视频转换）、
  解锁页标题、按钮文案（开始解密 / 解密中… / 已解密）与 `NOTICE`、第三方清单、
  应用内许可页同步更新。
- 包名、签名、数据目录不变，可直接覆盖安装，已选的文件与输出目录设置保留。

---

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

## [5.1.0] - 2026-11-28

`versionCode 7`

### 修复

- **目标格式胶囊看不到选中状态**：`Chips.applyState()` 里残留的
  `backgroundTintList = ColorStateList.valueOf(Color.TRANSPARENT)`
  把实色填充与描边一并抹成透明，导致整排格式胶囊都像"没有底"。
  删掉该 tint 后选中项恢复为琥珀实底 + 近黑粗体字，未选中为深灰底 + 灰字。
- 点击胶囊后自动横向滚动到可见位置。

## [5.0.0] - 2026-11-28

`versionCode 6`

### 变更

- **移除全部自绘控件**。`TechPanelLayout`（切角面板）与 `HudChipDrawable`（八边形胶囊）
  从关键路径删除，四个界面全部改为标准 `LinearLayout` / `MaterialButton` / `ProgressBar`
  加纯 shape 背景；`Chips` 改用 `GradientDrawable`。
- 胶囊入场动画重排：先 `addView` 再启动动画，消除动画未执行导致的永久透明。
- ViewPager2 相邻页透明度衰减从 0.65 降到 0.45，并在 `onPageSelected` 兜底复位当前页 alpha。
- 新增 `CrashGuard`：捕获未处理异常写入 `files/log/crash-last.txt`，便于用户反馈。

## [4.0.0] - 2026-11-28

`versionCode 5`

### 变更

- 界面排布参考 FLClash / SukiSU 重组：顶部 hero + 总览卡（统计 / 输出目录 / 并发）+ 分页内容 + 底部页签指示条。

## [3.0.0] - 2026-11-28

`versionCode 4`

### 变更

- **整体视觉重做**，放弃原有青蓝 HUD，改为琥珀工业「档案终端」风：
  近黑石墨底、四角切角面板、双线描边、等宽数字（Chakra Petch）与窄体标题（Barlow Condensed）。

## [2.1.0] - 2026-11-28

`versionCode 3`

### 变更

- 所有可选项前置到首页（输出目录、并发线程、格式、参数），取消二级设置页。
- 界面切换改为纯左右滑动，底部导航栏替换为页签文字 + 进度指示条。

## [2.0.0] - 2026-11-28

`versionCode 2`

### 新增

- 采用 Material 3 + 渐变头部的现代化界面，ViewPager2 左右滑动切页。
- **用户可选输出目录**：SAF `OpenDocumentTree` + 持久化授权，默认仍为系统「下载」。
- **全局多线程任务引擎** `TaskHub`：有界线程池、并发数可调、单任务与整队取消、进度节流。
- 音视频转换改用 `FFmpegKit.executeAsync` + `Statistics` 实时进度，取消时同步 `FFmpegKit.cancel(sessionId)`。
- 图片转换增加降采样与 `OutOfMemoryError` 兜底；BMP 改逐行写出。

## [1.0.0] - 2026-11-28

`versionCode 1`

### 新增

- 首个版本：音乐解密（NCM / QMC / KGM / VPR）+ 图片 / 音频 / 视频格式互转。
- 纯 Kotlin 解密核心，8 个单测对照 unlock-music 官方夹具。

[5.3.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.3.0
[5.2.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.2.0
[5.1.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.1.0
[5.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v5.0.0
[4.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v4.0.0
[3.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v3.0.0
[2.1.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v2.1.0
[2.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v2.0.0
[1.0.0]: https://github.com/DongGUAPeng0145/format-unlock/releases/tag/v1.0.0
