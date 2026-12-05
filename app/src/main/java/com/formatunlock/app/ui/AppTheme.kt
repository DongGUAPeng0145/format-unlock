package com.formatunlock.app.ui

import android.content.Context
import com.formatunlock.app.R
import com.formatunlock.app.util.Prefs

/**
 * 四套主题的元信息 + 持久化。
 *
 * 主题 id 存进 SharedPreferences，Activity 在 setContentView 之前 setTheme()。
 * 切换主题 = 存 id + recreate()，不需要任何运行时改色逻辑。
 */
enum class AppTheme(
    val id: String,
    val titleRes: Int,
    val descRes: Int,
    val styleRes: Int,
    /** 预览用的四个代表色（背景 / 面板 / 主色 / 文字），只用于主题卡片。 */
    val swatch: IntArray,
    val dark: Boolean
) {
    ARKNIGHTS(
        "arknights",
        R.string.theme_arknights_title,
        R.string.theme_arknights_desc,
        R.style.Theme_FormatUnlock_Arknights,
        intArrayOf(0xFF0B0E13.toInt(), 0xFF131820.toInt(), 0xFFFFB92E.toInt(), 0xFFE8EEF5.toInt()),
        true
    ),
    ENDFIELD(
        "endfield",
        R.string.theme_endfield_title,
        R.string.theme_endfield_desc,
        R.style.Theme_FormatUnlock_Endfield,
        intArrayOf(0xFFEDF1EF.toInt(), 0xFFFFFFFF.toInt(), 0xFF0A7563.toInt(), 0xFF15201D.toInt()),
        false
    ),
    ZENLESS(
        "zenless",
        R.string.theme_zenless_title,
        R.string.theme_zenless_desc,
        R.style.Theme_FormatUnlock_Zenless,
        intArrayOf(0xFF000000.toInt(), 0xFF1B1B1B.toInt(), 0xFFD8F400.toInt(), 0xFFFFFFFF.toInt()),
        true
    ),
    STARRAIL(
        "starrail",
        R.string.theme_starrail_title,
        R.string.theme_starrail_desc,
        R.style.Theme_FormatUnlock_StarRail,
        intArrayOf(0xFF0A0E1E.toInt(), 0xFF141A31.toInt(), 0xFFF2C56B.toInt(), 0xFFEAF0FF.toInt()),
        true
    );

    companion object {
        fun of(id: String?): AppTheme = values().firstOrNull { it.id == id } ?: ARKNIGHTS

        fun current(context: Context): AppTheme = of(Prefs.theme(context))

        fun set(context: Context, theme: AppTheme) = Prefs.setTheme(context, theme.id)
    }
}
