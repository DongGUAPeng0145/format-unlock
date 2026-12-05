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
        versionCode = 10
        versionName = "6.0.0"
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
}
