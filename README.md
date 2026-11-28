# 格式转换及音乐解锁 · Format Unlock

一款**完全离线**的 Android 工具：把加密音乐文件还原成普通音频，并在图片 / 音频 / 视频之间互转格式。

界面是「明日方舟 / 终末地」式的暗色工业 HUD 风——琥珀色强调、切角面板、等宽数字；四个功能页左右滑动切换，所有操作项都直接摆在首页，没有二级页面。

> 所有文件都在本机处理，**不上传任何数据**，APP 不声明 `INTERNET` 权限。

## 支持

| 类型 | 格式 |
|---|---|
| 音乐解锁 | 网易云 `.ncm`；QQ 音乐 `.qmc` `.qmc0` `.qmc3` `.qmcflac` `.qmcogg` `.mflac` `.mflac0` `.mgg` `.mgg0` `.mgg1` `.mggl`；酷狗 `.kgm` `.vpr` |
| 图片 | PNG · JPG · WEBP · BMP · ICO（质量 95 / 85 / 70 / 50%） |
| 音频 | MP3 · FLAC · WAV · M4A · OGG · OPUS（码率 128 / 192 / 256 / 320 kbps） |
| 视频 | MP4 · WEBM · MKV · MOV · AVI · GIF（分辨率 原始 / 1080p / 720p / 480p） |

加密头自动识别，无需手选算法；网易云文件会还原「歌手 - 歌名」作为文件名。

所有任务共用一个有界线程池，并发数可在首页实时调整；支持单任务与整队取消，进度实时上报；输出目录默认系统「下载」，也可用 SAF 任选并持久化授权。

## 下载

从 [Releases](https://github.com/DongGUAPeng0145/format-unlock/releases) 下载最新 APK，或从 [Actions](https://github.com/DongGUAPeng0145/format-unlock/actions) 取最近一次构建产物。

| 架构 | 适用设备 |
|---|---|
| `arm64-v8a` | 绝大多数 2018 年后的手机 |
| `armeabi-v7a` | 老设备 / 32 位系统 |

不确定就先试 `arm64-v8a`，装不上再换 `armeabi-v7a`。

## 文档

- [构建与签名](docs/BUILD.md) —— 环境要求、命令行、小内存构建、CI 签名密钥配置
- [架构](docs/ARCHITECTURE.md) —— 模块划分与实现要点
- [第三方组件与许可](LICENSES/THIRD-PARTY.md) —— 49 个静态链接库 + 全部依赖清单

## 许可证

以 **GNU General Public License v3.0 or later** 发布，全文见 [LICENSE](LICENSE)。

**为什么是 GPL：** 本项目通过 ffmpeg-kit full-gpl 链接 FFmpeg 9.1（`--enable-gpl`），其中包含 x264、x265、Xvid、vid.stab、Rubber Band 等 GPL 组件，因此整个分发物必须以 GPL-3.0 兼容条款发布。闭源分发的替代路径见 [NOTICE](NOTICE)。

`app/src/main/java/com/formatunlock/app/unlock/` 下的解密实现是 [unlock-music](https://github.com/ix64/unlock-music)（MIT）的 Kotlin 移植，`app/src/test/resources/testdata/` 的夹具与 `app/src/main/assets/kgm.mask` 也来自该项目。

许可正文在 [`LICENSES/`](LICENSES/)，同时随 APK 打包在 `assets/licenses/`，可在应用内「许可」页直接阅读。

## 免责声明

本项目仅供**个人**将自己合法购买或已获授权的音乐文件转换为可自由播放的格式。请勿用于传播受版权保护的内容或规避付费服务；因使用本项目产生的任何法律风险由使用者自行承担。本项目与网易云音乐、QQ 音乐、酷狗音乐均无关联。
