# 架构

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
│   ├── UnlockFragment.kt      # 音乐解密页
│   ├── TaskRow.kt             # 单个任务卡：状态点、进度、百分比、移除
│   └── Chips.kt               # 格式胶囊，选中态交叉淡入 + 缩放
└── util/
    ├── OutputSink.kt          # 统一落盘：SAF 目录 / MediaStore Downloads / 传统 Downloads
    └── Prefs.kt               # 输出目录与并发数持久化
```

## 几个实现要点

- **解密核心零依赖**：TEA、QMC 三种流密码、NCM、KGM/VPR 全部是纯 Kotlin，不依赖 FFmpeg 或任何 native 库，因此单测可以在纯 JVM 上跑（`testArm64DebugUnitTest`）。
- **大文件不整块读入内存**：解密走 `FileChannel` + 256 KiB 分块流式处理；图片解码先 `inJustDecodeBounds` 计算降采样比例，超限图最多 `inSampleSize = 64`，并捕获 `OutOfMemoryError` 给出明确提示。
- **BMP / ICO 手写封装**：避免额外依赖；BMP 逐行 `getPixels` 写出，不再分配整幅 `IntArray`。
- **视频/音频任务的参数在选文件那一刻定格**，之后再切胶囊不会影响已入队的任务。
