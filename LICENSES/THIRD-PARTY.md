# 第三方组件与许可清单

本文件列出「音乐解密及格式转换」分发物（APK）中包含的全部第三方组件、它们的许可、
以及许可正文在仓库中的位置。

本仓库整体以 **GPL-3.0-or-later** 发布（见根目录 `LICENSE`、`NOTICE`）。原因是
`ffmpeg-kit-full-gpl` 链接了 GPL 组件，分发物必须整体兼容 GPL-3.0。

---

## 1. 直接编译进 APK 的原生库（ffmpeg-kit full-gpl 3.0.0-beta01）

AAR 位置：`app/libs/ffmpeg-kit-full-gpl-3.0.0-beta01.aar`
构建产物：`lib/arm64-v8a/` 与 `lib/armeabi-v7a/` 下的
`libavcodec.so`、`libavdevice.so`、`libavfilter.so`、`libavformat.so`、
`libavutil.so`、`libswresample.so`、`libswscale.so`、`libffmpegkit.so`、
`libffmpegkit_abidetect.so`、`libc++_shared.so`。

| 组件 | 许可 | 来源 |
|---|---|---|
| ffmpeg-kit (full-gpl bundle) | LGPL-3.0-or-later（因 `--enable-gpl`，bundle 整体为 GPL-3.0-or-later） | https://github.com/sk3llo/ffmpeg-kit (tag `android-apple-9.1-beta.1`, commit `31275c679747`) |
| FFmpeg n9.1 | GPL-3.0-or-later（此构建） | https://github.com/FFmpeg/FFmpeg/tree/n9.1 |
| FFmpegKitNext（fftools 移植） | LGPL-3.0-or-later | https://github.com/arthenica/ffmpeg-kit-next |
| LLVM libc++（`libc++_shared.so`） | Apache-2.0 WITH LLVM-exception | Android NDK r29 (29.0.14206865) sysroot |

许可正文：
- `LICENSES/ffmpeg-kit/ffmpeg-kit/LICENSE`（LGPL-3.0）
- `LICENSES/ffmpeg-kit/FFmpeg/COPYING.GPLv3`（GPL-3.0）
- `LICENSES/ffmpeg-kit/FFmpeg/COPYING.GPLv2`（GPL-2.0）
- `LICENSES/ffmpeg-kit/FFmpeg/LICENSE.md`
- `LICENSES/ffmpeg-kit/ffmpeg-kit/FFTOOLS-CHANGES.txt`（fftools 改动清单）
- `LICENSES/ffmpeg-kit/NOTICE.txt`（ffmpeg-kit 上游完整第三方清单）

### 1.1 静态链接进上述 .so 的第三方库

以下 49 个库由 ffmpeg-kit 构建脚本编译进上述原生库。**每一行的许可正文都在
`LICENSES/ffmpeg-kit/third-party/<目录>/` 下**（目录名与下表“许可文件目录”列一致）。

| 组件 | 版本 | 许可 | 来源 | 许可文件目录 |
|---|---|---|---|---|
| Chromaprint | 1.6.2 | MIT AND LGPL-2.1-or-later | https://github.com/arthenica/chromaprint (v1.6.2) | `third-party/chromaprint/` |
| cpu_features | 0.11.0 | Apache-2.0 | https://github.com/arthenica/cpu_features (v0.11.0) | `third-party/cpu-features/` |
| dav1d | 1.5.5 | BSD-2-Clause | https://code.videolan.org/videolan/dav1d (1.5.5) | `third-party/dav1d/` |
| Expat | 2.10.0 | MIT | https://github.com/arthenica/libexpat (R_2_10_0) | `third-party/expat/` |
| Fontconfig | 2.18.4 | HPND-sell-variant | freedesktop.org (2.18.4) | `third-party/fontconfig/` |
| FreeType | 2.15.0 | FTL OR GPL-2.0-or-later | https://github.com/arthenica/freetype2 (VER-2-15-0) | `third-party/freetype/` |
| GNU FriBidi | 1.0.18 | LGPL-2.1-or-later | https://github.com/arthenica/fribidi (v1.0.18) | `third-party/fribidi/` |
| GIFLIB | 6.1.3 | MIT | https://github.com/arthenica/giflib (6.1.3) | `third-party/giflib/` |
| GNU MP | 6.3.0 | LGPL-3.0-or-later OR GPL-2.0-or-later | https://github.com/arthenica/gmp (v6.3.0) | `third-party/gmp/` |
| GnuTLS | 3.8.14 | LGPL-2.1-or-later | https://www.gnupg.org/ftp/gcrypt/gnutls/ (3.8.14) | `third-party/gnutls/` |
| HarfBuzz | 15.2.0 | MIT-Modern-Variant AND MIT | https://github.com/harfbuzz/harfbuzz (15.2.0) | `third-party/harfbuzz/` |
| libjpeg-turbo | 3.2.1 | IJG AND BSD-3-Clause AND Zlib | https://github.com/arthenica/libjpeg-turbo (3.2.1) | `third-party/jpeg/` |
| Kvazaar | 2.3.2 | BSD-3-Clause | https://github.com/arthenica/kvazaar (v2.3.2) | `third-party/kvazaar/` |
| LAME | 3.100 | LGPL-2.0-or-later | https://github.com/arthenica/lame (RELEASE__3_100) | `third-party/lame/` |
| Leptonica | 1.87.0 | BSD-2-Clause | https://github.com/arthenica/leptonica (1.87.0) | `third-party/leptonica/` |
| libaom | 3.15.3 | BSD-2-Clause | https://github.com/arthenica/libaom (v3.15.3) | `third-party/libaom/` |
| libass | 0.17.5 | ISC | https://github.com/arthenica/libass (0.17.5) | `third-party/libass/` |
| GNU libiconv | 1.19.1 | LGPL-2.1-or-later | https://ftp.gnu.org/gnu/libiconv/ (1.19.1) | `third-party/libiconv/` |
| libilbc | 3.0.4 | BSD-3-Clause | https://github.com/arthenica/libilbc (v3.0.4) | `third-party/libilbc/` |
| libogg | 1.3.6 | BSD-3-Clause | https://github.com/arthenica/ogg (v1.3.6) | `third-party/libogg/` |
| libpng | 1.6.59 | libpng-2.0 | https://github.com/arthenica/libpng (v1.6.59) | `third-party/libpng/` |
| libsamplerate | 0.2.2 | BSD-2-Clause | https://github.com/arthenica/libsamplerate (0.2.2) | `third-party/libsamplerate/` |
| GNU Libtasn1 | 4.21.0 | LGPL-2.1-or-later | https://ftp.gnu.org/gnu/libtasn1/ (4.21.0) | `third-party/libtasn1/` |
| libtheora | 1.2.0 | BSD-3-Clause | https://github.com/arthenica/theora (v1.2.0) | `third-party/libtheora/` |
| vid.stab | 1.1.2 | GPL-2.0-or-later | https://github.com/arthenica/vid.stab (v1.1.2) | `third-party/libvidstab/` |
| libvorbis | 1.3.7 | BSD-3-Clause | https://github.com/arthenica/vorbis (v1.3.7) | `third-party/libvorbis/` |
| libvpx | 1.17.0 | BSD-3-Clause | https://github.com/arthenica/libvpx (v1.17.0) | `third-party/libvpx/` |
| libwebp | 1.6.0 | BSD-3-Clause | https://github.com/arthenica/libwebp (v1.6.0) | `third-party/libwebp/` |
| libxml2 | 2.15.4 | MIT | https://github.com/arthenica/libxml2 (v2.15.4) | `third-party/libxml2/` |
| GNU Nettle | 3.10.2 | LGPL-3.0-or-later OR GPL-2.0-or-later | https://ftp.gnu.org/gnu/nettle/ (3.10.2) | `third-party/nettle/` |
| OpenCORE-AMR | 0.1.6 | Apache-2.0 | https://github.com/arthenica/opencore-amr (v0.1.6) | `third-party/opencore-amr/` |
| OpenH264 | 2.7.0 | BSD-2-Clause | https://github.com/arthenica/openh264 (v2.7.0) | `third-party/openh264/` |
| OpenSSL | 3.5.9 | Apache-2.0 | https://github.com/arthenica/openssl (openssl-3.5.9) | `third-party/openssl/` |
| Opus | 1.6.1 | BSD-3-Clause | https://github.com/arthenica/opus (v1.6.1) | `third-party/opus/` |
| Rubber Band Library | 4.0.0 | GPL-2.0-or-later | https://github.com/arthenica/rubberband (v4.0.0) | `third-party/rubberband/` |
| shine | 3.1.1 | LGPL-2.0-only | https://github.com/arthenica/shine (3.1.1) | `third-party/shine/` |
| Snappy | 1.3.1 | BSD-3-Clause | https://github.com/arthenica/snappy (1.3.1) | `third-party/snappy/` |
| SoX Resampler (libsoxr) | 0.1.3 | LGPL-2.1-or-later | https://github.com/arthenica/soxr (0.1.3) | `third-party/soxr/` |
| Speex | 1.2.1 | BSD-3-Clause | https://github.com/arthenica/speex (Speex-1.2.1) | `third-party/speex/` |
| SRT | 1.5.7 | MPL-2.0 | https://github.com/arthenica/srt (v1.5.7) | `third-party/srt/` |
| Tesseract | 5.5.4 | Apache-2.0 | https://github.com/arthenica/tesseract (5.5.4) | `third-party/tesseract/` |
| LibTIFF | 4.7.2 | libtiff | https://github.com/arthenica/libtiff (v4.7.2) | `third-party/tiff/` |
| TwoLAME | 0.4.0 | LGPL-2.1-or-later | https://github.com/arthenica/twolame (0.4.0) | `third-party/twolame/` |
| VisualOn AMR-WB encoder | 0.1.3 | Apache-2.0 | https://github.com/arthenica/vo-amrwbenc (v0.1.3) | `third-party/vo-amrwbenc/` |
| x264 | core 165 (`b35605ace3dd`) | GPL-2.0-or-later | https://github.com/arthenica/x264 | `third-party/x264/` |
| x265 | 4.2 | GPL-2.0-or-later | https://github.com/arthenica/x265 (4.2) | `third-party/x265/` |
| Xvid | 1.3.7 | GPL-2.0-or-later | https://github.com/arthenica/xvidcore (release-1_3_7) | `third-party/xvidcore/` |
| zimg | 3.0.6 | WTFPL | https://github.com/arthenica/zimg (release-3.0.6) | `third-party/zimg/` |
| LLVM libc++ | NDK r29 | Apache-2.0 WITH LLVM-exception | Android NDK 29.0.14206865 sysroot | `third-party/libc++/` |

> 上表由 `LICENSES/ffmpeg-kit/NOTICE.txt` 逐条核对生成；`NOTICE.txt` 是 ffmpeg-kit
> 上游发布的权威清单，含每个库被编译进哪些 `.so` 的说明。

---

## 2. 应用层 Kotlin/Java 依赖（打进 classes.dex）

| 组件 | 版本 | 许可 | 来源 |
|---|---|---|---|
| Kotlin Standard Library | 2.2.10 | Apache-2.0 | https://github.com/JetBrains/kotlin |
| kotlinx-coroutines-core / -android | 1.6.4 | Apache-2.0 | https://github.com/Kotlin/kotlinx.coroutines |
| androidx.appcompat:appcompat | 1.7.0 | Apache-2.0 | https://github.com/androidx/androidx |
| androidx.appcompat:appcompat-resources | 1.7.0 | Apache-2.0 | 同上 |
| androidx.core:core / core-ktx | 1.13.0 | Apache-2.0 | 同上 |
| androidx.activity:activity | 1.8.0 | Apache-2.0 | 同上 |
| androidx.fragment:fragment | 1.5.4 | Apache-2.0 | 同上 |
| androidx.viewpager2:viewpager2 | 1.0.0 | Apache-2.0 | 同上 |
| androidx.viewpager:viewpager | 1.0.0 | Apache-2.0 | 同上 |
| androidx.recyclerview:recyclerview | 1.1.0 | Apache-2.0 | 同上 |
| androidx.documentfile:documentfile | 1.0.0 | Apache-2.0 | 同上 |
| androidx.coordinatorlayout:coordinatorlayout | 1.1.0 | Apache-2.0 | 同上 |
| androidx.constraintlayout（传递依赖） | 2.0.1 | Apache-2.0 | 同上 |
| androidx.transition / dynamicanimation / cardview / drawerlayout / customview / loader / print / localbroadcastmanager / interpolator / cursoradapter / vectordrawable / legacy-support-core-utils | — | Apache-2.0 | 同上 |
| androidx.lifecycle:{common,runtime,viewmodel,viewmodel-savedstate,livedata,livedata-core,process} | 2.6.2 | Apache-2.0 | 同上 |
| androidx.arch.core:{core-common,core-runtime} | 2.2.0 | Apache-2.0 | 同上 |
| androidx.savedstate:savedstate | 1.2.1 | Apache-2.0 | 同上 |
| androidx.startup:startup-runtime | 1.1.1 | Apache-2.0 | 同上 |
| androidx.profileinstaller | 1.3.1 | Apache-2.0 | 同上 |
| androidx.annotation / annotation-experimental / collection / concurrent-futures / tracing / versionedparcelable / resourceinspection-annotation | — | Apache-2.0 | 同上 |
| androidx.emoji2:emoji2 / emoji2-views-helper | 1.3.0 / 1.3.0 | Apache-2.0 | 同上 |
| com.google.android.material:material | 1.12.0 | Apache-2.0 | https://github.com/material-components/material-components-android |
| com.google.guava:listenablefuture | 1.0 | Apache-2.0 | https://github.com/google/guava |
| com.google.errorprone:error_prone_annotations | 2.15.0 | Apache-2.0 | https://github.com/google/error-prone |
| org.jetbrains:annotations | 13.0 | Apache-2.0 | https://github.com/JetBrains/java-annotations |

许可正文：`LICENSES/Apache-2.0.txt`

> 完整解析结果可用 `./gradlew :app:dependencies --configuration arm64ReleaseRuntimeClasspath`
> 复现；上表按“最终解析版本”去重列出。

---

## 2.1 文字识别（OCR）— Google ML Kit

「扫描文档」页用 ML Kit 的 **bundled（随包分发）** 文字识别模型做离线 OCR。模型文件
直接打进 APK 的 `assets/mlkit-google-ocr-models/`，运行时**不联网、不需要 Google Play
Services**。

| 组件 | 版本 | 许可 | 来源 |
|---|---|---|---|
| com.google.mlkit:text-recognition | 16.0.1 | Apache-2.0 | https://developers.google.com/ml-kit/vision/text-recognition |
| com.google.mlkit:text-recognition-chinese | 16.0.1 | Apache-2.0 | 同上 |
| com.google.mlkit:text-recognition-bundled-common | 17.0.0 | Apache-2.0 | 同上 |
| com.google.mlkit:common | 18.11.0 | Apache-2.0 | 同上 |
| com.google.mlkit:vision-common / vision-interfaces | 17.3.0 / 16.3.0 | Apache-2.0 | 同上 |
| com.google.android.gms:play-services-mlkit-text-recognition | 19.0.1 | Apache-2.0 | https://developers.google.com/android/guides/setup |
| com.google.android.gms:play-services-mlkit-text-recognition-chinese | 16.0.1 | Apache-2.0 | 同上 |
| com.google.android.gms:play-services-mlkit-text-recognition-common | 19.1.0 | Apache-2.0 | 同上 |
| com.google.android.gms:play-services-base / -basement / -tasks | 18.5.0 / 18.4.0 / 18.2.0 | Apache-2.0 | 同上 |
| com.google.firebase:firebase-encoders / firebase-annotations | 16.1.0 / 16.0.0 | Apache-2.0 | https://github.com/firebase/firebase-android-sdk |
| javax.inject:javax.inject | 1 | Apache-2.0 | https://github.com/javax-inject/javax-inject |

模型本体是 Google 训练并发布的 TensorFlow Lite 权重（latin 识别器 + 中文识别器），
随 `text-recognition-bundled-common` / `text-recognition-chinese` 两个 AAR 的
`assets/` 目录分发，同样以 Apache-2.0 授权。许可正文：`LICENSES/Apache-2.0.txt`。

---

## 3. 解密算法来源（unlock-music）

| 项目 | 许可 | 来源 |
|---|---|---|
| unlock-music | MIT | https://github.com/ix64/unlock-music |

本项目以下文件是对 unlock-music 对应 TypeScript 源码的**逐字节 Kotlin 移植**：

| 本项目文件 | 上游文件 |
|---|---|
| `app/src/main/java/com/formatunlock/app/unlock/TeaCipher.kt` | `src/utils/tea.ts` |
| `app/src/main/java/com/formatunlock/app/unlock/QmcCipher.kt` | `src/decrypt/qmc_cipher.ts` |
| `app/src/main/java/com/formatunlock/app/unlock/NcmDecryptor.kt` | `src/decrypt/ncm.ts` |
| `app/src/main/java/com/formatunlock/app/unlock/KgmDecryptor.kt` | `src/decrypt/kgm.ts` |
| `app/src/main/java/com/formatunlock/app/unlock/UnlockCore.kt` | 编排逻辑，参考 `src/decrypt/index.ts` |
| `app/src/main/java/com/formatunlock/app/unlock/MiniJson.kt` | 本项目自写（无上游对应） |

测试夹具有 `app/src/test/resources/testdata/td_*.bin`（19 个文件）直接来自
unlock-music 仓库的 `testdata/` 目录。

此外 `app/src/main/assets/kgm.mask`（4 MiB KGM 掩码表，md5
`523b1a2eae8cb533fa6bd73831308f09`）同样取自 unlock-music v1.9.1。

许可正文：`LICENSES/unlock-music-MIT.txt`

---

## 4. 字体

| 文件 | 字体 | 许可 | 版权 |
|---|---|---|---|
| `app/src/main/res/font/akn_display.ttf` | Barlow Condensed SemiBold | SIL OFL 1.1 | Copyright 2017 The Barlow Project Authors |
| `app/src/main/res/font/akn_text.ttf` | Barlow Condensed Medium | SIL OFL 1.1 | 同上 |
| `app/src/main/res/font/akn_mono.ttf` | Chakra Petch SemiBold | SIL OFL 1.1 | Copyright 2018 The Chakra Petch Project Authors |
| `app/src/main/res/font/akn_mono_bold.ttf` | Chakra Petch Bold | SIL OFL 1.1 | 同上 |

- Barlow: https://github.com/jpt/barlow
- Chakra Petch: https://github.com/m4rc1e/Chakra-Petch
- 许可正文：`LICENSES/fonts/Barlow-OFL.txt`、`LICENSES/fonts/ChakraPetch-OFL.txt`

四个 ttf 均未修改（直接从 Google Fonts 静态分发端下载原文件），
因此不涉及 OFL 的 Reserved Font Name 改名义务。

---

## 5. 构建工具（不进入分发物）

| 工具 | 版本 | 许可 |
|---|---|---|
| Android Gradle Plugin | 9.1.0 | Apache-2.0 |
| Gradle | 9.3.1 | Apache-2.0 |
| Kotlin (AGP 内置) | 2.2.10 | Apache-2.0 |
| Android SDK Platform | 35 | Android SDK License |
| Android NDK（仅 ffmpeg-kit 预编译时用到） | r29 | Apache-2.0 / LLVM |

---

## 6. 重新生成校验

```bash
# 1. 确认 AAR 内的许可文件与仓库内一致
unzip -l app/libs/ffmpeg-kit-full-gpl-3.0.0-beta01.aar 'LICENSES/*'

# 2. 确认依赖清单
./gradlew :app:dependencies --configuration arm64ReleaseRuntimeClasspath

# 3. 确认 APK 内原生库
unzip -l app/build/outputs/apk/arm64/release/app-arm64-release.apk 'lib/*'
```
