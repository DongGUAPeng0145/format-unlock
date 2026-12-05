import java.util.Properties

plugins {
    id("com.android.application")
}

/*
 * 签名配置从仓库根目录的 keys.properties 读取，**该文件不入库**（见 .gitignore）。
 * 文件缺失时自动回退到 debug 签名，任何人都能直接 assembleRelease 出可安装的包。
 *
 * keys.properties 格式：
 *   storeFile=release.jks
 *   storePassword=xxxx
 *   keyAlias=xxxx
 *   keyPassword=xxxx
 */
val keysFile = rootProject.file("keys.properties")
val keys = Properties().apply {
    if (keysFile.exists()) keysFile.inputStream().use { load(it) }
}
val releaseKeystore: File? = keys.getProperty("storeFile")
    ?.let { rootProject.file(it) }
    ?.takeIf { it.exists() && keys.getProperty("storePassword") != null }

android {
    namespace = "com.formatunlock.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.formatunlock.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 16
        versionName = "7.0.3"
        vectorDrawables.useSupportLibrary = true
    }

    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = keys.getProperty("storePassword")
                keyAlias = keys.getProperty("keyAlias")
                keyPassword = keys.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            // 关闭 R8/混淆：工程很小，省一次高内存的全量优化，构建更稳
            isMinifyEnabled = false
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                logger.lifecycle("keys.properties 缺失或密钥不存在，release 使用 debug 签名")
                signingConfigs.getByName("debug")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // 按 ABI 出包：FFmpeg 原生库较大，单 ABI APK 更小
    flavorDimensions += "abi"
    productFlavors {
        create("arm64") {
            dimension = "abi"
            ndk { abiFilters += "arm64-v8a" }
        }
        create("arm32") {
            dimension = "abi"
            ndk { abiFilters += "armeabi-v7a" }
        }
    }

    lint {
        checkReleaseBuilds = false
    }

    // Robolectric 单测：必须在 JVM 上真实加载 res/values/themes.xml 与 attrs.xml，
    // 否则 MainActivity.onCreate 里的 Skin.applyTo / Tokens 取不到主题属性。
    // 同时把单元测试 JVM 的内存卡住，避免和主构建抢内存（本机 2 核 / 1967 MiB）。
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // 纯 JUnit 用例里误调 android.* 时返回默认值，而不是抛 "not mocked"。
            isReturnDefaultValues = true
            all {
                it.maxHeapSize = "448m"
                it.jvmArgs("-XX:MaxMetaspaceSize=192m", "-XX:+UseSerialGC")
            }
        }
    }
}

// AGP 9.1 内置 Kotlin（android.builtInKotlin=true），沿用 KGP 的 compilerOptions DSL
kotlin {
    compilerOptions {
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    // 页面切换容器
    implementation("androidx.viewpager2:viewpager2:1.0.0")
    implementation("androidx.recyclerview:recyclerview:1.1.0")
    implementation("androidx.core:core-ktx:1.13.0")

    // ffmpeg-kit 社区延续版（原 com.arthenica 已下架），FFmpeg 9.1 全量 GPL 构建。
    // 仓库不提交这个 118 MB 的 AAR：公开 clone 后由 Maven Central 拉取。
    // 若在 app/libs/ 下放了同名 AAR（例如离线构建），则优先使用本地文件。
    // 注意：full-gpl 变体启用 --enable-gpl，整个分发物必须遵循 GPL-3.0-or-later，
    // 详见根目录 NOTICE 与 LICENSES/THIRD-PARTY.md。
    val localFfmpegKitAar = file("libs/ffmpeg-kit-full-gpl-3.0.0-beta01.aar")
    if (localFfmpegKitAar.exists()) {
        implementation(files(localFfmpegKitAar))
    } else {
        implementation("com.antonkarpenko:ffmpeg-kit-full-gpl:3.0.0-beta01")
    }

    // OCR「图片扫描为文档」：ML Kit 文字识别，bundled 模型随包分发，离线可用、无需 Google Play Services。
    // latin(默认) + chinese 两个识别器，覆盖中英文混排文档；模型文件在 assets/mlkit-google-ocr-models/。
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("com.google.mlkit:text-recognition-chinese:16.0.1")

    testImplementation("junit:junit:4.13.2")

    // Robolectric：在 JVM 上跑真实的 Android 框架（阴影实现），用于复现启动闪退。
    // 4.14.1 支持到 SDK 34（下方 @Config(sdk = [34])）且与 AGP 9.1 / JDK 17 兼容。
    // 备选：4.13（更保守，SDK 较旧）与 4.15.1（更新，但需确认对 AGP 9.1 的支持）——
    // 若 4.14.1 拉取或运行失败，先试 4.15.1，仍失败再退回 4.13。
    testImplementation("org.robolectric:robolectric:4.14.1")
    // ApplicationProvider.getApplicationContext() 等测试核心 API。
    testImplementation("androidx.test:core:1.6.1")
    // ActivityScenario / AndroidJUnit4 之外，本用例只用 Robolectric 的 buildActivity，
    // 但保留 ext:junit 以便后续用 @RunWith(AndroidJUnit4::class) 的写法。
    testImplementation("androidx.test.ext:junit:1.2.1")
}
