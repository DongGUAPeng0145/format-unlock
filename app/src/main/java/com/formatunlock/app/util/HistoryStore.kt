package com.formatunlock.app.util

import android.content.Context

/**
 * 任务历史：每次任务落到终态时记一条，供历史页按天分组查看与「重新加入队列」。
 *
 * 序列化：与 [OutputRegistry] 相同的 `\u0001` 分隔行文本。
 */
object HistoryStore {

    data class Item(
        val time: Long,
        val name: String,
        val ok: Boolean,
        val outName: String,
        val page: Int,
        val message: String
    )

    private const val FILE = "format_unlock_history"
    private const val KEY = "items"
    private const val SEP = "\u0001"
    private const val MAX = 400

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun list(context: Context): List<Item> {
        val raw = sp(context).getString(KEY, null) ?: return emptyList()
        return raw.split('\n')
            .asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val p = line.split(SEP)
                if (p.size < 6) return@mapNotNull null
                Item(
                    time = p[0].toLongOrNull() ?: 0L,
                    name = p[1],
                    ok = p[2] == "1",
                    outName = p[3],
                    page = p[4].toIntOrNull() ?: 0,
                    message = p[5]
                )
            }
            .sortedByDescending { it.time }
            .toList()
    }

    @Synchronized
    fun record(
        context: Context,
        name: String,
        ok: Boolean,
        outName: String,
        page: Int,
        message: String
    ) {
        val ctx = context.applicationContext
        val all = list(ctx).toMutableList()
        all.add(0, Item(System.currentTimeMillis(), name, ok, outName, page, message))
        while (all.size > MAX) all.removeAt(all.size - 1)
        persist(ctx, all)
    }

    @Synchronized
    fun clear(context: Context) {
        sp(context).edit().remove(KEY).commit()
    }

    /**
     * 字段净化。
     *
     * `message` 来自 TaskHub 捕获的异常文本，**完全可能含换行**。行分隔符就是 `\n`，
     * 一旦字段里带换行，这条记录会在 list() 里被切成两行、两行都不足 6 字段被丢弃，
     * 并连带污染下一条的字段对齐。所以写入前把换行和分隔符一律压掉。
     */
    private fun clean(s: String): String = s
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(SEP, " ")

    private fun persist(context: Context, all: List<Item>) {
        val text = all.joinToString("\n") {
            listOf(
                it.time.toString(), clean(it.name), if (it.ok) "1" else "0",
                clean(it.outName), it.page.toString(), clean(it.message)
            ).joinToString(SEP)
        }
        // commit()：历史记录丢一条等于任务凭空消失，不能接受异步落盘前被杀进程。
        sp(context).edit().putString(KEY, text).commit()
    }

    /** 分组标题用的日期键（本地时区 yyyyMMdd）。 */
    fun dayKey(time: Long): String {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = time
        return "%04d%02d%02d".format(
            c.get(java.util.Calendar.YEAR),
            c.get(java.util.Calendar.MONTH) + 1,
            c.get(java.util.Calendar.DAY_OF_MONTH)
        )
    }
}
