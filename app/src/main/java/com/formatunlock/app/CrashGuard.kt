package com.formatunlock.app

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 崩溃自留证据。
 *
 * 这个应用在没有 adb 的环境里只能靠用户把日志带出来，所以：
 *  - 安装全局未捕获异常处理器，把堆栈写到 getExternalFilesDir/log/crash-last.txt
 *  - 主界面初始化出错时也调用 [record]，让用户能截图/复制到报错信息
 *
 * 注意：这里刻意不依赖任何第三方库，也不在主线程做重活。
 */
object CrashGuard {

    private const val DIR = "log"
    private const val FILE_LAST = "crash-last.txt"
    private const val FILE_ALL = "crash-history.txt"

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        installed = true
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val text = describe(error)
                record(app, "未捕获异常 @ ${thread.name}", text)
            }
            previous?.uncaughtException(thread, error)
        }
    }

    /** 记录一段文字到日志目录，返回落盘路径（失败返回 null）。 */
    fun record(context: Context, title: String, body: String): String? = runCatching {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR)
        if (!dir.exists()) dir.mkdirs()
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val block = "===== $stamp | $title =====\n$body\n\n"
        File(dir, FILE_LAST).writeText(block)
        File(dir, FILE_ALL).appendText(block)
        File(dir, FILE_LAST).absolutePath
    }.getOrNull()

    /** 读取上一次记录（没有则 null）。 */
    fun lastReport(context: Context): String? = runCatching {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, DIR)
        File(dir, FILE_LAST).takeIf { it.exists() }?.readText()
    }.getOrNull()

    fun describe(error: Throwable): String {
        val sw = StringWriter()
        PrintWriter(sw).use { error.printStackTrace(it) }
        return sw.toString()
    }
}
