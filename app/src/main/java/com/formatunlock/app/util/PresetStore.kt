package com.formatunlock.app.util

import android.content.Context
import android.net.Uri

/**
 * 转换预设：把「页 + 目标格式 + 选项」存成一条，之后一键套用。
 *
 * 序列化：与 [OutputRegistry] 相同的 `\u0001` 分隔行文本，避开 MiniJson 的写入缺失
 * （MiniJson 只能解析，不能序列化）。
 */
object PresetStore {

    data class Preset(
        val id: Long,
        val name: String,
        val page: Int,      // 1 图片 / 2 音频 / 3 视频
        val formatIndex: Int,
        val optionIndex: Int
    )

    private const val FILE = "format_unlock_presets"
    private const val KEY = "presets"
    private const val SEP = "\u0001"
    private const val MAX = 100

    private fun sp(c: Context) =
        c.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun list(context: Context): List<Preset> {
        val raw = sp(context).getString(KEY, null) ?: return emptyList()
        return raw.split('\n')
            .asSequence()
            .filter { it.isNotBlank() }
            .mapNotNull { line ->
                val p = line.split(SEP)
                if (p.size < 5) return@mapNotNull null
                Preset(
                    id = p[0].toLongOrNull() ?: return@mapNotNull null,
                    name = p[1],
                    page = p[2].toIntOrNull() ?: 1,
                    formatIndex = p[3].toIntOrNull() ?: 0,
                    optionIndex = p[4].toIntOrNull() ?: 0
                )
            }
            .toList()
    }

    @Synchronized
    fun add(context: Context, name: String, page: Int, formatIndex: Int, optionIndex: Int): Preset {
        val ctx = context.applicationContext
        val all = list(ctx).toMutableList()
        // 主键不能只用时间戳：同一毫秒内连存两条会撞 id，remove(id) 一次删掉两条。
        val id = maxOf(all.maxOfOrNull { it.id } ?: 0L, System.currentTimeMillis()) + 1L
        all.add(0, Preset(id, name, page, formatIndex, optionIndex))
        while (all.size > MAX) all.removeAt(all.size - 1)
        persist(ctx, all)
        return all.first()
    }

    @Synchronized
    fun remove(context: Context, id: Long) {
        val ctx = context.applicationContext
        persist(ctx, list(ctx).filterNot { it.id == id })
    }

    @Synchronized
    fun clear(context: Context) {
        sp(context).edit().remove(KEY).commit()
    }

    /**
     * 净化预设名。名字来自用户输入的 EditText：换行会破坏行分隔，
     * `\r` 可以从粘贴板进来，`\u0001` 是字段分隔符——三者都必须压掉。
     */
    private fun clean(s: String): String = s
        .replace('\n', ' ')
        .replace('\r', ' ')
        .replace(SEP, " ")

    private fun persist(context: Context, all: List<Preset>) {
        val text = all.joinToString("\n") {
            listOf(
                it.id.toString(), clean(it.name), it.page.toString(),
                it.formatIndex.toString(), it.optionIndex.toString()
            ).joinToString(SEP)
        }
        sp(context).edit().putString(KEY, text).commit()
    }
}
