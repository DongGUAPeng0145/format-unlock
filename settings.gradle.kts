pluginManagement {
    repositories {
        // 官方仓库优先；镜像作为兜底，只在需要时启用。
        // 默认关闭镜像（GitHub CI 直接走官方）；国内网络可设 USE_MAVEN_MIRRORS=1
        // 或保持 DSH_MAVEN_MIRRORS 未设为 "0" 来启用阿里云镜像。
        google()
        mavenCentral()
        gradlePluginPortal()
        val useMirrors = System.getenv("DSH_MAVEN_MIRRORS") != "0" ||
            System.getenv("USE_MAVEN_MIRRORS") == "1"
        if (useMirrors) {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/central") }
            maven { url = uri("https://maven.aliyun.com/repository/gradle-plugin") }
        }
    }
}

plugins {
    id("com.android.application") version "9.5.3" apply false
}

rootProject.name = "FormatUnlock"
include(":app")
