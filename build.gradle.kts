allprojects {
    repositories {
        // 与 settings.gradle.kts 的 pluginManagement 保持一致：官方仓库优先，
        // 设置 USE_MAVEN_MIRRORS=1（或 DSH_MAVEN_MIRRORS 未设为 "0"）时启用阿里云镜像。
        google()
        mavenCentral()
        val useMirrors = System.getenv("DSH_MAVEN_MIRRORS") != "0" ||
            System.getenv("USE_MAVEN_MIRRORS") == "1"
        if (useMirrors) {
            maven { url = uri("https://maven.aliyun.com/repository/google") }
            maven { url = uri("https://maven.aliyun.com/repository/central") }
        }
    }
}

tasks.register<Delete>("clean") {
    delete(rootProject.layout.buildDirectory)
}
