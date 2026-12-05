package com.formatunlock.app.util

import android.content.Context
import android.net.Uri

/**
 * 轻量持久化：输出目录、并发任务数、主题、预设、扫描范围等。
 * 全部走 SharedPreferences，不引入额外依赖。
 */
object Prefs {

    private const val FILE = "format_unlock_prefs"
    private const val K_DIR = "output_dir_uri"
    private const val K_DIR_LABEL = "output_dir_label"
    private const val K_CONCURRENCY = "concurrency"
    private const val K_THEME = "theme_id"
    private const val K_SCAN_MIN_SIZE = "scan_min_size_kb"
    private const val K_SCAN_INCLUDE_CACHE = "scan_include_cache"
    private const val K_FIRST_RUN = "first_run_done"
    private const val K_HISTORY = "history_json"
    private const val K_PRESETS = "presets_json"
    private const val K_SKIN = "skin_id"
    private const val K_LOCKED_SCAN_AT = "locked_scan_at"
    private const val K_AUTO_SCAN = "auto_scan_locked"
    private const val K_SEEN_SKINS = "seen_skins"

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

    // ------------------------------------------------------------ 主题

    fun theme(context: Context): String? = sp(context).getString(K_THEME, null)

    fun setTheme(context: Context, id: String) {
        sp(context).edit().putString(K_THEME, id).apply()
    }

    // ------------------------------------------------------------ 皮肤（v7.0）

    /** 当前皮肤 id（[com.formatunlock.app.ui.Skin.id]），未设置返回 null。 */
    fun skin(context: Context): String? = sp(context).getString(K_SKIN, null)

    fun setSkin(context: Context, id: String) {
        sp(context).edit().putString(K_SKIN, id).apply()
    }

    /** 已经看过哪些皮肤的引导（用于首次切换皮肤时给一次提示）。 */
    fun seenSkins(context: Context): Set<String> =
        sp(context).getStringSet(K_SEEN_SKINS, emptySet()) ?: emptySet()

    fun markSkinSeen(context: Context, id: String) {
        val now = seenSkins(context).toMutableSet().apply { add(id) }
        sp(context).edit().putStringSet(K_SEEN_SKINS, now).apply()
    }

    // ------------------------------------------------------------ 加密歌曲自动扫描（v7.0）

    /** 上次成功扫描的时间戳（毫秒）；用于把结果标记成「新增」。 */
    fun lastLockedScanAt(context: Context): Long = sp(context).getLong(K_LOCKED_SCAN_AT, 0L)

    fun setLastLockedScanAt(context: Context, at: Long) {
        sp(context).edit().putLong(K_LOCKED_SCAN_AT, at).apply()
    }

    /** 启动时是否自动扫描加密歌曲（默认开）。 */
    fun autoScanLocked(context: Context): Boolean = sp(context).getBoolean(K_AUTO_SCAN, true)

    fun setAutoScanLocked(context: Context, on: Boolean) {
        sp(context).edit().putBoolean(K_AUTO_SCAN, on).apply()
    }

    // ------------------------------------------------------------ 扫描

    /** 扫描时忽略小于这个体积（KB）的文件，0 表示不过滤。 */
    fun scanMinSizeKb(context: Context): Int = sp(context).getInt(K_SCAN_MIN_SIZE, 16).coerceAtLeast(0)

    fun setScanMinSizeKb(context: Context, kb: Int) {
        sp(context).edit().putInt(K_SCAN_MIN_SIZE, kb.coerceAtLeast(0)).apply()
    }

    /** 扫描是否包含 App 自己的缓存目录 / 私有目录。 */
    fun scanIncludeCache(context: Context): Boolean = sp(context).getBoolean(K_SCAN_INCLUDE_CACHE, false)

    fun setScanIncludeCache(context: Context, on: Boolean) {
        sp(context).edit().putBoolean(K_SCAN_INCLUDE_CACHE, on).apply()
    }

    // ------------------------------------------------------------ 首次运行

    fun firstRunDone(context: Context): Boolean = sp(context).getBoolean(K_FIRST_RUN, false)

    fun markFirstRunDone(context: Context) {
        sp(context).edit().putBoolean(K_FIRST_RUN, true).apply()
    }

    // ------------------------------------------------------------ 历史 / 预设（原始 JSON 文本）

    fun historyJson(context: Context): String? = sp(context).getString(K_HISTORY, null)

    fun setHistoryJson(context: Context, json: String) {
        sp(context).edit().putString(K_HISTORY, json).apply()
    }

    fun presetsJson(context: Context): String? = sp(context).getString(K_PRESETS, null)

    fun setPresetsJson(context: Context, json: String) {
        sp(context).edit().putString(K_PRESETS, json).apply()
    }
}
