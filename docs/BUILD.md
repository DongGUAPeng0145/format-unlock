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

### 维护者：配置 CI 签名密钥

Release 页面上的 APK 需要用**同一把 key** 签名，才能覆盖安装旧版本。仓库里不放私钥，
改为通过 GitHub Secrets 注入，工作流在构建前还原。

在仓库 **Settings → Secrets and variables → Actions** 里添加下面 4 个 secret：

| Secret 名 | 值 |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | keystore 文件的 base64（单行，`base64 -w0 formatunlock.jks`） |
| `SIGNING_STORE_PASSWORD` | keystore 口令 |
| `SIGNING_KEY_ALIAS` | 密钥别名 |
| `SIGNING_KEY_PASSWORD` | 密钥口令 |

或用仓库自带的脚本一次性配置：

```bash
./scripts/set-signing-secrets.sh
```

它会从 `keys.properties` 读口令与别名，先用 `keytool` 校验，再写入 4 个 secret。

四个 secret 缺任意一个时，工作流会打一条 `::warning::` 并回退 **debug 签名**——
包能装能跑，但用户无法覆盖安装正式版，所以只在测试时这么用。
构建日志的 Job summary 会标注本次是「正式密钥」还是「debug」，`Verify signature` 步骤会打印证书指纹。

> 所需 token 权限：修改变量/secret 需要 **Fine-grained token 的 Secrets: Read and write**，
> 或 classic token 的 `repo` + `workflow` scope。
