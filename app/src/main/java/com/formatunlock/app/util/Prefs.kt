package com.formatunlock.app.util

import android.content.Context
import android.net.Uri

/**
 * 轻量持久化：输出目录、并发任务数、上次使用的格式等。
 * 全部走 SharedPreferences，不引入额外依赖。
 */
object Prefs {

    private const val FILE = "format_unlock_prefs"
    private const val K_DIR = "output_dir_uri"
    private const val K_DIR_LABEL = "output_dir_label"
    private const val K_CONCURRENCY = "concurrency"

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    // ------------------------------------------------------------ 输出目录

    fun outputDir(context: Context): Uri? {
        val raw = sp(context).getString(K_DIR, null) ?: return null
        return runCatching { Uri.parse(raw) }.getOrNull()
    }

    fun outputDirLabel(context: Context): String? = sp(context).getString(K_DIR_LABEL, null)

    fun setOutputDir(context: Context, uri: Uri?, label: String?) {
        sp(context).edit().apply {
            if (uri == null) {
                remove(K_DIR)
                remove(K_DIR_LABEL)
            } else {
                putString(K_DIR, uri.toString())
                putString(K_DIR_LABEL, label)
            }
        }.apply()
    }

    /** 检查目录授权是否还有效（用户可能在系统设置里撤销了）。 */
    fun hasWritePermission(context: Context, uri: Uri): Boolean {
        return context.contentResolver.persistedUriPermissions.any {
            it.uri == uri && it.isWritePermission
        }
    }

    // ------------------------------------------------------------ 并发数

    fun maxConcurrency(): Int = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)

    fun concurrency(context: Context): Int {
        val def = maxConcurrency().coerceAtMost(4)
        return sp(context).getInt(K_CONCURRENCY, def).coerceIn(1, maxConcurrency())
    }

    fun setConcurrency(context: Context, n: Int) {
        sp(context).edit().putInt(K_CONCURRENCY, n.coerceIn(1, maxConcurrency())).apply()
    }
}
