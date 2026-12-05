# Changelog

本项目遵循 [语义化版本](https://semver.org/lang/zh-CN/)；`versionCode` 随每次发布单调 +1。

## [7.0.1] - 2026-12-05

`versionCode 14`

### 修复

- **启动即闪退（严重）**：`MainActivity.onCreate` 在 `setContentView` 之后同步调用首页的
  扫描回调，而 `ViewPager2` 是懒加载的 —— 此刻首页的 `onCreateView` 还没跑过，
  15 个 `lateinit` 字段全部未初始化，一碰就抛 `UninitializedPropertyAccessException`。
  三条启动路径都会撞上：首次安装且未授权（走「需要权限」分支）、已授权（走开始扫描分支）、
  同进程第二次打开（走缓存回填分支）。
  - `ui/TabPage.kt` 新增 `val isCreated: Boolean`（视图是否已建好）作为统一的守卫入口。
  - `ui/HomePage.kt` 的 `onScanStarted()` / `onScanProgress()` / `onScanFinished()`
    全部加上 `isCreated` 守卫；视图建好之前收到的结果存进 `pendingResult`，
    等 `onCreateView` 末尾由 `replayPending()` 补播，不会丢也不会崩。
  - `ui/ConvertPage.kt` 的 `onFilesPicked()` 给 `Anim.bump(pickLabel)` 补上初始化守卫。
  - `MainActivity.onCreate` 把扫描启动移到 `switchPage(0)` 之后并推迟到下一帧
    （`root.post { }`），从顺序上根除同类问题。

  > 这个缺陷在本机无 emulator / adb 的环境里无法通过编译或单元测试发现，
  > 是靠逐行追调用链定位的。

## [7.0.0] - 2026-12-05

`versionCode 13`

界面整体推倒重建：旧的自绘切角面板、主题引擎与动画层全部删除，改为「资源令牌 + 纯
Drawable 皮肤 + 代码建视图」的新架构。同时新增启动即扫加密歌曲。

### 新增

- **自动扫描加密歌曲**：应用启动后在后台扫描本机存储，找出网易云音乐（`ncm`）、
  酷狗音乐（`kgm` / `kgma` / `vpr`）、QQ 音乐（`qmc*` / `mflac*` / `mgg*` / `tkm` /
  `bkcmp3`）等平台的加密音频，直接列在首页。
  - 加密扩展名没有 MIME，系统的 `MediaScanner` 不会把它们登记成音频，
    因此扫描走 `MediaStore.Files` 全表查询而不是音频表。
  - 三级筛选：扩展名白名单 → 最小体积（默认 16 KB，可在设置里调整）→
    文件头魔数（`CTENFDAM` / KGM / VPR）。QQ 音乐的 QMC 系列是直接加密的音频、
    没有容器头，只能凭扩展名识别。
  - 首页可逐个勾选或一键全选，点「全部解密」直接进队列。
  - 上次扫描后新出现的文件带「新」标记。
- **六套皮肤**：现代 · 极简（默认）、绝区零、崩坏：星穹铁道、终末地 · 武陵、
  明日方舟 · 莱茵生命、明日方舟 · 罗德岛。在设置页切换，切换后立即生效。
  - 皮肤只改颜色、圆角、切角、字体与描边，不改布局结构。
  - 六套皮肤全部通过 WCAG AA 正文级对比度校验（42 组文字 / 底色组合均 ≥ 4.5:1）。
- **全新应用图标**：渐变底 + 白色圆盘 + 音符 + 转换箭头徽标，
  方形、圆形遮罩、主题图标（单色剪影）三种形态都清晰可辨。

### 变更

- **界面层全部重写**。删除 39 个旧 UI 文件（自绘 `TechPanelLayout` / `HudPanelLayout` /
  `ChamferDrawable`、`ThemeEngine`、`Motion`、全部旧布局与旧主题），改为：
  - `res/values/attrs.xml` 声明 48 个 `th*` 令牌（颜色、圆角、切角、描边、字体、缩放）；
  - `ui/Tokens.kt` 统一读令牌，`ui/ShapeDrawable.kt` 提供纯 Drawable 形状
    （不参与测量布局）;
  - `ui/Painter.kt` 按 `android:tag` 标定的角色给整棵视图树上色;
  - `ui/Widgets.kt` 提供 20 个已上皮肤的控件工厂，页面全部用代码构建。
- **动画引擎重写**（`ui/Anim.kt`，496 行）。入场、弹出、分组错峰、文字交叉淡入、
  呼吸灯、按压反馈、进度过渡、页面切换变换器全部重新实现：
  - 链式动画第二段用「只接管不取消」的 `adopt`，避免自相取消导致文字停在半透明;
  - 入场动画无论正常结束还是被打断都会强制回到完全可见;
  - 呼吸灯重入时先停掉旧链;
  - 页面变换器在页面对齐时恒定不透明。
- **首页改版**：从「解锁 / 图片 / 音频 / 视频 / OCR 五个平铺页」改为四个标签页
  （首页 / 转换 / 工具 / 设置），图片、音频、视频、文档识别合并进「转换」页。
- **工具页**聚合文件扫描、输出文件、转换预设、任务历史、媒体信息、哈希校验、
  重复文件、开源许可八个入口。
- **设置页**集中皮肤切换、输出目录、并发线程数、自动扫描开关与最小体积、
  开源许可与版本号。

### 修复

- **选中胶囊不高亮**：`Chips.applyState()` 给背景设了 `ColorStateList.valueOf(TRANSPARENT)`
  的 tint，把实色填充和描边一起抹成透明。新皮肤层**永不触碰
  `backgroundTintList`**。
- **主题字号缩放不可逆**：旧实现只在首次记录基准字号后乘缩放系数，切回 1.0 倍主题
  时字号回不去。现在每次都从基准字号重算。
- **`crossFade` 同 View 自相取消**：全部调用点都是 `out === in`，旧实现假定两个 View，
  第二段启动时把第一段 cancel 掉，文字永久停在 `alpha = 0.02`。
  新实现走单链「淡出 → 换字 → 淡入」，被打断时也保证执行换字回调。
- **呼吸灯无限叠加**：每次调用都新建动画链且旧链没停。现在重入时先停旧链。
- **ffmpeg-kit 包名**：`TaskRunner` 里取消会话用的是已下架的 `com.arthenica.ffmpegkit`，
  与 `MediaConverter` 实际使用的 `com.antonkarpenko.ffmpegkit` 不一致。

### 校验

```
618ea3e14effabbfb09e91f395ac9300  formatunlock-arm64-v8a.apk
ae516d32385a632f2b893b7dfee7bf96  formatunlock-armeabi-v7a.apk
```

单测 8/8 通过；六套皮肤 48/48 令牌齐全、42 组文字 / 底色组合全部 ≥ 4.5:1；
签名与旧版一致（SHA-256 `8aa78691…7d4bc1`），可直接覆盖安装。

## [6.1.0] - 2026-12-05

`versionCode 12`

### 新增

- **媒体信息查看**（`InfoActivity`）：选任意音视频 / 图片，用 `FFprobeKit` 读出容器与每条流
  的完整参数——容器格式、时长、码率、文件大小、起始时间；视频流的分辨率、SAR / DAR、
  平均帧率、编码、像素格式；音频流的采样率、声道布局、采样格式；以及容器与流上的
  title / artist / album / language 等标签。结果按「容器 + 每条流」分卡展示，
  可一键复制为纯文本报告。
  - 直接通过 `FFmpegKitConfig.getSafParameterForRead` 把 SAF URI 交给 ffprobe，
    **不把文件拷进 cacheDir**，大文件也能秒开。
- **文件哈希校验**（`HashActivity`）：一次算出 MD5 / SHA-1 / SHA-256 三个摘要，
  64 KiB 流式读取、边算边报进度，可随时停止；每行摘要可单独复制。
  提供「与期望值比对」输入框：粘贴官方发布的校验值后自动判定一致 / 不一致
  （不区分大小写与首尾空白）。
- **重复文件检测**（`DuplicateActivity`）：扫描图片 / 音频 / 视频三类的重复文件，
  三级筛选避免全量读盘：
  1. 先按文件大小分桶，只有一个文件的桶直接丢弃；
  2. 同大小组再算「快速指纹」（文件大小 + 头尾各 128 KiB 的 MD5）；
  3. 只有指纹相同的组才做全量 SHA-256 定案。

  结果按「可释放空间」降序排列，每组自动勾选**除修改时间最新者之外的副本**，
  保留项标绿并注明「保留」。可一键删除已勾选的副本，或手动调整勾选；
  删除后自动重扫。全部读取与删除都在后台线程完成，主线程不阻塞。

### 变更

- 首页工具行由 5 个入口扩为 8 个（新增「信息」「校验」「查重」）。

### 修复

- `DuplicateActivity` 的线程命名与局部变量 `name` 冲突（`name = "dup"` 被解析为给
  `name` 赋值），改为 `this.name`。
- `DuplicateActivity` 的指纹循环里按大小分桶后未解构出 `size`，导致取指纹时拿不到文件大小。

### 校验

- `testArm64DebugUnitTest` 8/8 通过；`check_res.py` 静态引用审计 `MISSING 1`（仅
  `?attr/colorSurface`，Material 库自带属性，非本项目声明）；`verify_apk.py` 全部通过
  （四主题 50/50 attr、文字/底色组合全部 ≥4.5:1、标题字符串齐全）。
- 双 ABI `assembleArm64Release` + `assembleArm32Release` BUILD SUCCESSFUL。

## [6.0.1] - 2026-12-05

`versionCode 11`

### 修复

- **OCR 识别挂死会饿死整个任务池**：两处 `Tasks.await` 改为带 45 秒超时的重载。
  此前识别一旦卡住（模型初始化 / 超大图），这条池线程永不归还，默认 4 线程下
  4 个卡死的扫描任务会把音乐解密 / 图片 / 音频 / 视频全部堵在 `waiting`，
  且用户点「取消」对挂死的识别完全无效。
- **手机竖拍照识别不出文字**：`InputImage.fromBitmap(bmp, 0)` 旋转角写死 0，
  而手机竖拍照的像素矩阵是横的（EXIF orientation = 6/8），等于把字横着喂给识别器，
  结果基本是乱码或直接报「未识别到文字」。现在读 EXIF 换算成 0/90/180/270，
  读不到 EXIF（截图 / 无元数据）回退 0，绝不因此失败。
- **切页被打断时标题文字被写两遍**：`Motion.swapText` 的淡出动画里
  `onAnimationCancel` 与 `onAnimationEnd` 都会调 `onSwap()`，而 `Animator.cancel()`
  是「先 cancel 再 end」，两条回调都会进。已加标志位保证只执行一次。
  （同文件的 `crossFade` 双 View 分支早已修好，`swapText` 当时漏改。）
- **第 4、5 页的归位动画被静默跳过**：`Motion.settlePage` 用
  `host.getChildAt(position)` 取页，但 ViewPager2 的宿主是 RecyclerView，
  子 View 下标是「当前可见的哪几个」而非 adapter position，`offscreenPageLimit=1`
  下最多同时只有 3 个子 View，取第 4、5 页得到 null 后直接 return。改为遍历子 View
  用 `RecyclerView.getChildAdapterPosition` 匹配。
- **输出文件登记 / 转换预设可能丢记录**：`OutputRegistry.persist` 与
  `PresetStore.persist` 写入前没有净化自由文本字段。文件名（SAF 的 `DISPLAY_NAME`）
  和用户输入的预设名都可以含换行，而行分隔符就是 `\n` —— 一旦出现，
  这条记录会被切成两行、两行字段不足被 `list()` 丢弃，并污染下一条的字段对齐。
  两处都补上与 `HistoryStore` 同款的 `clean()`（压掉 `\n` / `\r` / 字段分隔符）。
- **扫描文档页旋转 / 切主题后选项丢失**：三个胶囊的选中项只存在字段里，
  没有 `onSaveInstanceState`。现在旋转或主题 `recreate()` 后会读回
  （已入队的任务不受影响，选项在入队那一刻就已定死）。
- **扫描文档页泄漏视图树**：`OcrFragment` 的 5 个 View 字段没有在
  `onDestroyView` 里置 null，每次旋转 / 主题 recreate 泄一整棵树。
- **识别期间无法取消**：识别过程中原本一个取消点都没有，只有进度回调里才检查。
- **AUTO 模式选错模型**：原先按 `text.length` 选「字数更多」的结果，
  错模型吐出的长噪声会压过正确结果。改为按有效字符数（汉字 / 字母 / 数字）
  加文本块结构分打分。
- **PDF 折行 O(n²)**：`wrap()` 逐字符 `measureText(sb + ch)`，长文本在池线程上
  耗时数秒。改用 `TextPaint.breakText` 一次测出一行能放几个字符。
- **Endfield 主题两处仍低于 4.5:1**：`thSuccess` 由 `#15803D`（4.40:1）压到
  `#14713A`（≈4.9:1）；`thLine` 由 `#9DB0AA`（1.47~1.75:1，分隔线肉眼几乎不可见）
  提到 `#A9B8B3`（≈2.1:1）。
- **中断标志被吞**：`recognize()` 的 `catch (t: Throwable)` 会连 `InterruptedException`
  一起吞掉且不复位中断标志，池被重建 / 关闭时线程无法正常回收。已单独捕获并
  `Thread.currentThread().interrupt()`。

### 校验

- `testArm64DebugUnitTest` 8/8 通过；`verify_apk.py` 全部通过（四主题 50/50 attr、
  文字/底色组合全部 ≥4.5:1、标题字符串齐全）。
- 双 ABI `assembleArm64Release` + `assembleArm32Release` BUILD SUCCESSFUL。

## [6.0.0] - 2026-12-05

`versionCode 10`

### 新增

- **四套主题，可在「主题」页实时切换**（切换后 Activity 自动 `recreate()` 生效）：

  | 主题 | 风格 | 主色 |
  | --- | --- | --- |
  | 罗德岛（默认） | 琥珀工业档案终端 | `#FFB92E` |
  | 终末地 · 武陵 | 浅色纸感 + 青绿 | `#0F9E85` |
  | 绝区零 | 高饱和荧光撞色 | `#D8F400` + `#FF3D8B` |
  | 崩坏：星穹铁道 | 深空蓝金 | `#F2C56B` + `#63C6F5` |

  形状（切角 / 圆角 / 描边粗细）、字体族、字号缩放全部由 `ThemeEngine` 运行时按主题绘制，
  布局文件只表达角色（`android:tag`），四套主题共用同一份布局。

- **文件扫描**（`ScanActivity`）：按「全部 / 音频 / 图片 / 视频 / 已加密」五类扫描 MediaStore，
  可多选后一键加入当前功能页队列；「已加密」类识别 `ncm` / `qmc*` / `mflac*` / `mgg*` /
  `kgm` / `kgma` / `vpr` / `tkm` / `bkcmp3` 等加密音乐扩展名。
- **图片扫描为文档**（`OcrFragment` + `convert/OcrScanner.kt`）：第五个功能页，把图片 / 截图 /
  照片里的文字识别出来，导出为可编辑文档。
  - 识别引擎用 Google ML Kit 的 **bundled 离线模型**（`text-recognition` 16.0.1 +
    `text-recognition-chinese` 16.0.1），模型权重随 APK 的
    `assets/mlkit-google-ocr-models/` 分发，**运行时不联网、不需要 Google Play Services、
    图片不上传**。
  - 三种输出格式：**TXT**（纯文本）、**DOCX**（手写 OOXML，Word / WPS / LibreOffice 可打开）、
    **PDF**（A4 自动折行分页）。
  - 三种识别语言：**中英混合**（latin + chinese 两个识别器各跑一遍取较长结果）、
    **中文优先**、**英文优先**；两种排版：**保留原版式** / **合并成段落**。
  - 复用 `ImageConverter` 的下采样解码（上限 600 万像素 / 8192 边长），大图不会 OOM；
    识别器进程内常驻、并发共用不关闭，任务走 `TaskHub` 线程池，与其它转换任务统一排队。
  - 文件扫描页在该功能页下会多出「文档图片」类型，只列 `jpg/jpeg/png/webp/bmp/heic/heif/tif/tiff`。
- **输出文件管理**（`OutputsActivity`）：记录每个成功任务的产物 URI、文件名、大小、时间，
  可打开所在位置或单条删除。
- **转换预设**（`PresetsActivity`）：保存「功能页 + 目标格式 + 参数」组合，下次一键套用。
- **任务历史**（`HistoryActivity`）：按天分组记录每个任务的成败、产物名与失败原因。
- 全部任务完成后自动写入「输出文件」与「任务历史」。

### 变更

- **布局动画代码全部重写**（`ui/Motion.kt`）：统一入场 / 弹出 / 交叉淡入 / 按压 / 呼吸 /
  退场 / 进度 / 页面切换插值器，动画被打断时强制复位可见，避免出现「永远透明的控件」。
- 五个页面布局全部重写为 `?attr/thXxx` 取色 + `android:tag` 角色标记，
  不再有任何硬编码颜色；首页新增工具行（扫描 / 扫描文档 / 输出 / 预设 / 主题）与「历史」入口，
  总览卡由三格扩为四格（新增「总计」）；页面由 4 个扩为 5 个（新增「扫描文档」）。
- 资源瘦身：删除 16 个无引用的旧版 `bg_*.xml` / `progress_*.xml` / `tile_*.xml`
  与 4 张无引用的 nodpi 贴图，`res/` 体积降到 596 KB。

### 修复

- `getParcelableArrayListExtra` 在 API 33+ 改用带 `Class` 参数的重载，消除弃用警告。
- `Motion.breathe` 的匿名 `Runnable` 改为具名内部类 `BreatheTask`，修掉 `this` 引用歧义。
- `Motion.crossFade` 在传入同一个 View 时不再自相 cancel（原先会让标题永久停在透明态）。
- `Motion.breathe` 改为记录活动链并在 `stopBreathe` 时显式停止，避免多条呼吸链叠加。
- `Motion.attachPress` 与 `Motion` 内部的 AnimatorSet 不再争抢同一个 View 的缩放。
- `ThemeEngine` 的字号缩放改为每次从原始字号重算，切回 1.0 倍主题时字号可还原。
- `LicensesActivity` 补上 `setTheme(...)` 与 `ThemeEngine.apply(...)`，修复主题化后
  许可页因骨架主题缺少 `thXxx` 属性而崩溃。
- `Widget.Tech.Dialog` 的 `backgroundTint` 改用 `?attr/colorSurface`，修复浅色主题下
  对话框黑底黑字。
- `ThemeEngine.button()` 增加 `TextView` 分支，工具页底部的普通按钮不再被丢弃样式。

### 体积

- 接入 ML Kit bundled OCR 模型后，APK 体积由约 53.6 MB 增至 **67.6 MB（arm64）** /
  **104.4 MB（arm32）**，增量主要是 OCR 模型权重与 `libmlkit_google_ocr_pipeline.so`。

---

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
