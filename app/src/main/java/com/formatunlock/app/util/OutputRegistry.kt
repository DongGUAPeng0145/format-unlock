package com.formatunlock.app.util

import android.content.Context
import android.net.Uri

/**
 * 本次以及历史运行产出的文件登记表。
 *
 * 转换 / 解密任务成功后把最终 Uri 记进来，输出管理页据此提供
 * 打开 / 分享 / 重命名 / 删除。数据落 SharedPreferences（纯文本行），重启后仍在。
 *
 * 序列化：`uri\u0001name\u0001size\u0001time\u0001page`，行之间用 `\n` 分隔。
 * `\u0001` 在文件名与 Uri 里不会出现，所以不需要转义。
 */
object OutputRegistry {

    data class Entry(
        val uri: String,
        val name: String,
        val size: Long,
        val time: Long,
        val page: Int
    )

    private const val FILE = "format_unlock_outputs"
    private const val KEY = "entries"
    private const val MAX = 500
    private const val SEP = "\u0001"

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    /** 记一条产出。uri 为空（极少数老路径拿不到 Uri）时忽略。 */
    @Synchronized
    fun record(context: Context, uri: Uri?, name: String, page: Int) {
        if (uri == null) return
        val raw = uri.toString()
        if (raw.isBlank()) return
        val ctx = context.applicationContext
        val size = sizeOf(ctx, uri)
        val all = list(ctx).filterNot { it.uri == raw }.toMutableList()
        all.add(0, Entry(raw, name, size, System.currentTimeMillis(), page))
        while (all.size > MAX) all.removeAt(all.size - 1)
        persist(ctx, all)
    }

    @Synchronized
    fun list(context: Context): List<Entry> {
        val raw = sp(context).getString(KEY, null) ?: return emptyList()
        return raw.split('\n')
            .asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val p = line.split(SEP)
                if (p.size < 5) return@mapNotNull null
                Entry(
                    uri = p[0],
                    name = p[1],
                    size = p[2].toLongOrNull() ?: 0L,
                    time = p[3].toLongOrNull() ?: 0L,
                    page = p[4].toIntOrNull() ?: 0
                )
            }
            .sortedByDescending { it.time }
            .toList()
    }

    @Synchronized
    fun remove(context: Context, uri: String) {
        val ctx = context.applicationContext
        persist(ctx, list(ctx).filterNot { it.uri == uri })
    }

    /** 只改登记表里的显示名（真实文件由 DocumentsContract.renameDocument 负责）。 */
    @Synchronized
    fun rename(context: Context, uri: String, newName: String) {
        val ctx = context.applicationContext
        persist(ctx, list(ctx).map { if (it.uri == uri) it.copy(name = newName) else it })
    }

    /**
     * 重命名后换 Uri。
     *
     * SAF 的 DocumentsContract.renameDocument 返回的是**新** document uri，旧 uri 随即失效。
     * 只改显示名会让这一行之后的打开 / 分享 / 删除全部失败，所以必须连 uri 一起换掉。
     */
    @Synchronized
    fun replaceUri(context: Context, oldUri: String, newUri: String, newName: String) {
        val ctx = context.applicationContext
        persist(
            ctx,
            list(ctx).map {
                if (it.uri == oldUri) it.copy(uri = newUri, name = newName) else it
            }
        )
    }

    @Synchronized
    fun clear(context: Context) {
        sp(context).edit().remove(KEY).commit()
    }

    /**
     * 净化自由文本字段。
     *
     * `name` 来自 SAF 的 DISPLAY_NAME，**文件名里完全可以含换行**（Android 允许）。
     * 行分隔符就是 `\n`，一旦字段带换行，这条记录会被切成两行、两行都不足 5 字段
     * 被 list() 丢弃，并连带污染下一条的字段对齐。与 HistoryStore 是同一个坑。
     */
    private fun clean(s: String): String = s
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(SEP, " ")

    private fun persist(context: Context, all: List<Entry>) {
        val text = all.joinToString("\n") {
            listOf(it.uri, clean(it.name), it.size.toString(), it.time.toString(), it.page.toString())
                .joinToString(SEP)
        }
        // commit()：产出登记丢一条就等于文件"消失"，不能接受异步落盘前被杀进程。
        sp(context).edit().putString(KEY, text).commit()
    }

    /**
     * 尽量取真实体积；取不到返回 0。
     *
     * ⚠️ 这是**跨进程 IPC**（openFileDescriptor），只允许在后台线程调用。
     * UI 线程上要体积请直接读 [Entry.size]（登记时已经存好了）。
     */
    fun sizeOf(context: Context, uri: Uri): Long = runCatching {
        context.contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize.coerceAtLeast(0L) }
            ?: 0L
    }.getOrDefault(0L)

    /** 人类可读的体积。Locale.US：避免阿拉伯语等环境下小数点变逗号。 */
    fun humanSize(bytes: Long): String = when {
        bytes <= 0L -> "—"
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
        bytes < 1024L * 1024L * 1024L ->
            String.format(java.util.Locale.US, "%.1f MB", bytes / 1024.0 / 1024.0)
        else -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1024.0 / 1024.0 / 1024.0)
    }
}
