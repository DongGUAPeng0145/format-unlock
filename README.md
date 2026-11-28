# 格式转换及音乐解锁 · Format Unlock

[![Build APK](https://github.com/DongGUAPeng0145/format-unlock/actions/workflows/build.yml/badge.svg)](https://github.com/DongGUAPeng0145/format-unlock/actions/workflows/build.yml)
[![License: GPL-3.0](https://img.shields.io/badge/license-GPL--3.0--or--later-blue.svg)](LICENSE)
[![minSdk](https://img.shields.io/badge/minSdk-26-brightgreen.svg)](app/build.gradle.kts)
[![Platform](https://img.shields.io/badge/platform-arm64--v8a%20%7C%20armeabi--v7a-lightgrey.svg)](#下载)

一款**完全离线**的 Android 工具：把加密音乐文件还原成普通音频，并在图片 / 音频 / 视频之间互转格式。

界面是「明日方舟 / 终末地」式的暗色工业 HUD 风——琥珀色强调、切角面板、等宽数字、等宽小标签；四个功能页通过左右滑动切换，所有操作项（输出格式、参数、输出目录、并发线程数）都直接摆在首页，没有二级页面。

> 所有文件都在本机处理，**不上传任何数据**，APP 不声明 `INTERNET` 权限。

---

## 功能

### 音乐解锁

自动识别加密头，无需手动选算法，批量解锁：

| 平台 | 支持扩展名 |
|---|---|
| 网易云音乐 | `.ncm` |
| QQ 音乐 | `.qmc` `.qmc0` `.qmc3` `.qmcflac` `.qmcogg` `.mflac` `.mflac0` `.mgg` `.mgg0` `.mgg1` `.mggl` |
| 酷狗音乐 | `.kgm` `.vpr` |

输出为普通音频（`mp3` / `flac` / `m4a` / `ogg` / `wav`，按容器头自动嗅探）。网易云文件会还原「歌手 - 歌名」作为文件名。

### 格式转换

| 类型 | 格式 | 可调参数 |
|---|---|---|
| 图片 | PNG · JPG · WEBP · BMP · ICO | 质量 95% / 85% / 70% / 50% |
| 音频 | MP3 · FLAC · WAV · M4A · OGG · OPUS | 码率 128 / 192 / 256 / 320 kbps |
| 视频 | MP4 · WEBM · MKV · MOV · AVI · GIF | 分辨率 原始 / 1080p / 720p / 480p |

### 任务与输出

- **多线程**：所有任务（解锁 / 图片 / 音频 / 视频）共用一个任务队列与有界线程池，并发数可在首页 `+ / -` 实时调整（上限为 CPU 核心数）。
- **实时进度**：FFmpeg 通过 `Statistics` 回调上报时间轴进度；图片与解锁按已处理字节数推进。
- **可取消**：单个任务或整队取消，音视频会同步 `FFmpegKit.cancel(sessionId)`。
- **输出目录可选**：默认保存到系统「下载」目录（MediaStore），也可用 SAF 选择任意目录，授权持久化保存。
- **明确提示**：每个任务卡片有状态点、状态文案、百分比与进度条；成功显示保存位置，失败显示原因（长按 / 点按状态文字看详情）。

---

## 下载

从 [Releases](https://github.com/DongGUAPeng0145/format-unlock/releases) 下载最新 APK，或在每次 push 后从
[Actions 构建产物](https://github.com/DongGUAPeng0145/format-unlock/actions/workflows/build.yml) 取最近一次的 artifact。

| 架构 | 适用设备 |
|---|---|
| `arm64-v8a` | 绝大多数 2018 年后的手机 |
| `armeabi-v7a` | 老设备 / 32 位系统 |

不确定选哪个就先试 `arm64-v8a`，装不上再换 `armeabi-v7a`。两个包签名相同，可互相覆盖安装。

## 构建

### 环境

| 工具 | 版本 |
|---|---|
| JDK | 17 |
| Android SDK | compileSdk 35 / build-tools 36.0.0 |
| Gradle | 9.3.1（wrapper） |
| AGP | 9.1.0（`android.builtInKotlin=true`，不需要单独装 Kotlin 插件） |
| minSdk | 26 |

`local.properties` 需指向本机 SDK：

```properties
sdk.dir=/path/to/Android/sdk
```

### 命令

```bash
export JAVA_HOME=/path/to/jdk-17

# 单元测试（解密核心，8 个用例对照 unlock-music 官方夹具）
./gradlew :app:testArm64DebugUnitTest

# 分 ABI 出包
./gradlew :app:assembleArm64Release    # arm64-v8a
./gradlew :app:assembleArm32Release    # armeabi-v7a
```

产物：`app/build/outputs/apk/arm64/release/app-arm64-release.apk`、`app/build/outputs/apk/arm32/release/app-arm32-release.apk`。

### 签名

仓库**不包含私钥**。`app/build.gradle.kts` 会读取根目录的 `keys.properties`：

```properties
storeFile=release.jks
storePassword=****
keyAlias=****
keyPassword=****
```

文件不存在时自动回退到 debug 签名，仍可直接 `assembleRelease` 出可安装包。`*.jks` / `*.keystore` / `keys.properties` 均在 `.gitignore` 中。

### 内存受限构建（2 核 / 1.9 GiB 实测通过）

`gradle.properties` 把构建固定在小内存区间，避免 OOM：

```properties
org.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=384m -XX:ReservedCodeCacheSize=128m -XX:+HeapDumpOnOutOfMemoryError
kotlin.compiler.execution.strategy=in-process   # 不另起 Kotlin 守护进程
org.gradle.workers.max=2
org.gradle.parallel=false
org.gradle.vfs.watch=false
```

在这套配置下 arm64 + arm32 双包构建峰值稳定在 ~1.9 GiB（含 swap），未触发 OOM。内存宽裕的机器可以把 `-Xmx` 调到 2–4 GiB 换更快的构建。

---

## 架构

```
app/src/main/java/com/formatunlock/app/
├── MainActivity.kt            # ViewPager2 四页滑动 + 顶部状态/统计 + 全局输出目录与并发控制
├── App.kt                     # Application，安装 CrashGuard
├── CrashGuard.kt              # 全局崩溃捕获，写 files/log/crash-last.txt（便于用户反馈）
├── task/
│   └── TaskHub.kt             # 全局任务队列：有界线程池、状态机、进度节流、取消信号
├── unlock/                    # 解密核心（纯 Kotlin 移植，无 JNI）
│   ├── TeaCipher.kt           # TEA / Tencent TEA / QMC 密钥派生
│   ├── QmcCipher.kt           # QMC static / map / RC4 三种流密码
│   ├── NcmDecryptor.kt        # 网易云 .ncm
│   ├── KgmDecryptor.kt        # 酷狗 .kgm / .vpr
│   ├── MiniJson.kt            # NCM 元数据 JSON 轻量解析
│   └── UnlockCore.kt          # 格式识别 + 编排（QTag / 尾部密钥长度解析）
├── convert/
│   ├── ImageConverter.kt      # Bitmap 编解码 + 手写 24-bit BMP / ICO 封装
│   └── MediaConverter.kt      # ffmpeg-kit 命令构造 + executeAsync 进度 + 取消
├── ui/
│   ├── AppPages.kt            # 四页定义（标题/副标题/图标/任务分组）
│   ├── BaseTaskFragment.kt    # 选文件 → 建任务 → 任务卡列表 → 开始/取消/清空
│   ├── ConvertFragment.kt     # 图片/音频/视频三页共用（格式胶囊 + 参数胶囊）
│   ├── UnlockFragment.kt      # 音乐解锁页
│   ├── TaskRow.kt             # 单个任务卡：状态点、进度、百分比、移除
│   └── Chips.kt               # 格式胶囊，选中态交叉淡入 + 缩放
└── util/
    ├── OutputSink.kt          # 统一落盘：SAF 目录 / MediaStore Downloads / 传统 Downloads
    └── Prefs.kt               # 输出目录与并发数持久化
```

### 几个实现要点

- **解密核心零依赖**：TEA、QMC 三种流密码、NCM、KGM/VPR 全部是纯 Kotlin，不依赖 FFmpeg 或任何 native 库，因此单测可以在纯 JVM 上跑（`testArm64DebugUnitTest`）。
- **大文件不整块读入内存**：解锁走 `FileChannel` + 256 KiB 分块流式处理；图片解码先 `inJustDecodeBounds` 计算降采样比例，超限图最多 `inSampleSize = 64`，并捕获 `OutOfMemoryError` 给出明确提示。
- **BMP / ICO 手写封装**：避免额外依赖；BMP 逐行 `getPixels` 写出，不再分配整幅 `IntArray`。
- **视频/音频任务的参数在选文件那一刻定格**，之后再切胶囊不会影响已入队的任务。

---

## 维护者：配置签名密钥

Release 页面上的 APK 需要用**同一把 key** 签名，才能覆盖安装旧版本。仓库里不放私钥，
改为通过 GitHub Secrets 注入，工作流在构建前还原。

在仓库 **Settings → Secrets and variables → Actions** 里添加下面 4 个 secret：

| Secret 名 | 值 |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | keystore 文件的 base64（单行，`base64 -w0 formatunlock.jks`） |
| `SIGNING_STORE_PASSWORD` | keystore 口令 |
| `SIGNING_KEY_ALIAS` | 密钥别名 |
| `SIGNING_KEY_PASSWORD` | 密钥口令 |

或用命令行一次性配置：

```bash
REPO=<你的用户名>/format-unlock
base64 -w0 formatunlock.jks | gh secret set SIGNING_KEYSTORE_BASE64 --repo "$REPO"
printf '%s' '<store_password>' | gh secret set SIGNING_STORE_PASSWORD --repo "$REPO"
printf '%s' '<key_alias>'      | gh secret set SIGNING_KEY_ALIAS      --repo "$REPO"
printf '%s' '<key_password>'   | gh secret set SIGNING_KEY_PASSWORD   --repo "$REPO"
```

四个 secret 缺任意一个时，工作流会打一条 `::warning::` 并回退 **debug 签名**——
包能装能跑，但用户无法覆盖安装正式版，所以只在测试时这么用。
构建日志的 Job summary 会标注本次是「正式密钥」还是「debug」，`Verify signature` 步骤会打印证书指纹。

> 所需 token 权限：修改变量/secret 需要 **Fine-grained token 的 Secrets: Read and write**，
> 或 classic token 的 `repo` + `workflow` scope。

## 许可证

本项目以 **GNU General Public License v3.0 or later** 发布，全文见 [LICENSE](LICENSE)。

**为什么是 GPL：** 本项目通过 [ffmpeg-kit full-gpl 3.0.0-beta01](https://central.sonatype.com/artifact/com.antonkarpenko/ffmpeg-kit-full-gpl) 链接 FFmpeg 9.1（`--enable-gpl`），其中包含 x264、x265、Xvid、vid.stab、Rubber Band 等 GPL 组件。GPL 具有传染性，因此整个分发物必须以 GPL-3.0 兼容的条款发布。

如果你想以闭源方式分发本项目，需要**移除 GPL 组件**：把 ffmpeg-kit 换成不含 GPL 的变体（如 `min-gpl` / `https`），并去掉对 `libx264` / `libx265` / `libxvid` / `libvidstab` 的编码器调用，改用 `mpeg4` / `libvpx` 等非 GPL 编码器。详见 [NOTICE](NOTICE)。

### 第三方组件

完整的第三方清单（49 个静态链接库 + 全部 Kotlin/Java 依赖 + 移植来源 + 字体）见 **[LICENSES/THIRD-PARTY.md](LICENSES/THIRD-PARTY.md)**。

要点：

| 组件 | 用途 | 许可证 |
|---|---|---|
| [ffmpeg-kit full-gpl 3.0.0-beta01](https://github.com/sk3llo/ffmpeg-kit) + FFmpeg 9.1 | 音视频转码 | LGPL-3.0（wrapper）/ GPL-3.0-or-later（构建物整体） |
| FFmpeg 静态链接的 49 个库 | 编解码 / 滤镜 / 字体 | 各自许可，逐一列出（GPL / LGPL / BSD / MIT / Apache-2.0 / ISC / MPL-2.0 …） |
| [unlock-music](https://github.com/ix64/unlock-music) | 解密算法参考实现与测试夹具 | MIT |
| [Barlow Condensed](https://github.com/jpt/barlow) | UI 字体（数字/拉丁） | SIL OFL 1.1 |
| [Chakra Petch](https://github.com/m4rc1e/Chakra-Petch) | UI 字体（等宽标签/数字） | SIL OFL 1.1 |
| AndroidX / Material Components / Kotlin | 应用框架 | Apache-2.0 |

许可正文都在 [`LICENSES/`](LICENSES/) 目录，也会随 APK 一起打包在 `assets/licenses/` 内。

### 关于 unlock-music

`app/src/main/java/com/formatunlock/app/unlock/` 下的解密实现是 [unlock-music](https://github.com/ix64/unlock-music)（MIT）的 Kotlin 移植，逐字节对齐其行为：

| 本项目 | 上游 |
|---|---|
| `TeaCipher.kt` | `src/utils/tea.ts` |
| `QmcCipher.kt` | `src/decrypt/qmc_cipher.ts` |
| `NcmDecryptor.kt` | `src/decrypt/ncm.ts` |
| `KgmDecryptor.kt` | `src/decrypt/kgm.ts` |
| `UnlockCore.kt` | `src/decrypt/index.ts` |

`app/src/test/resources/testdata/` 下的 19 个 `td_*.bin` 夹具与 `app/src/main/assets/kgm.mask`（4 MiB 静态掩码）也来自 unlock-music v1.9.1。感谢原作者。

---

## 免责声明

- 本项目仅供**个人**将自己合法购买 / 已获授权的音乐文件转换为可自由播放的格式。
- 请勿用于传播受版权保护的内容，或规避任何付费服务。因使用本项目产生的任何法律风险由使用者自行承担。
- 本项目与网易云音乐、QQ 音乐、酷狗音乐均无关联。

## 致谢

- [unlock-music](https://github.com/ix64/unlock-music) —— 解密算法与测试夹具
- [ffmpeg-kit](https://github.com/sk3llo/ffmpeg-kit) / [FFmpeg](https://ffmpeg.org/) —— 音视频处理
- [Barlow](https://github.com/jpt/barlow) / [Chakra Petch](https://github.com/m4rc1e/Chakra-Petch) —— 字体
- [明日方舟](https://ak.hypergryph.com/) / [终末地](https://endfield.hypergryph.com/) —— 界面视觉参考
