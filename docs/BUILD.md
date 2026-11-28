# 构建与签名

## 环境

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

## 命令

```bash
export JAVA_HOME=/path/to/jdk-17

# 单元测试（解密核心，8 个用例对照 unlock-music 官方夹具）
./gradlew :app:testArm64DebugUnitTest

# 分 ABI 出包
./gradlew :app:assembleArm64Release    # arm64-v8a
./gradlew :app:assembleArm32Release    # armeabi-v7a
```

产物：`app/build/outputs/apk/arm64/release/app-arm64-release.apk`、`app/build/outputs/apk/arm32/release/app-arm32-release.apk`。

## 内存受限构建（2 核 / 1.9 GiB 实测通过）

`gradle.properties` 把构建固定在小内存区间，避免 OOM：

```properties
org.gradle.jvmargs=-Xmx1280m -XX:MaxMetaspaceSize=384m -XX:ReservedCodeCacheSize=128m -XX:+HeapDumpOnOutOfMemoryError
kotlin.compiler.execution.strategy=in-process   # 不另起 Kotlin 守护进程
org.gradle.workers.max=2
org.gradle.parallel=false
org.gradle.vfs.watch=false
```

在这套配置下 arm64 + arm32 双包构建峰值稳定在 ~1.9 GiB（含 swap），未触发 OOM。内存宽裕的机器可以把 `-Xmx` 调到 2–4 GiB 换更快的构建。

## 签名

仓库**不包含私钥**。`app/build.gradle.kts` 会读取根目录的 `keys.properties`：

```properties
storeFile=release.jks
storePassword=****
keyAlias=****
keyPassword=****
```

文件不存在时自动回退到 debug 签名，仍可直接 `assembleRelease` 出可安装包。`*.jks` / `*.keystore` / `keys.properties` 均在 `.gitignore` 中。

CI 上没有 `keys.properties`，因此 **Release 里由 GitHub Actions 产出的 APK 是 debug 签名**，与本地自签包不能互相覆盖安装。需要正式签名时请自行本地构建。
