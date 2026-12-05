package com.formatunlock.app.ui

import android.app.Activity
import android.content.Context
import androidx.annotation.StyleRes
import com.formatunlock.app.R
import com.formatunlock.app.util.Prefs

/**
 * v7.0 可切换皮肤。
 *
 * 6 套皮肤共用同一份布局与同一套组件，差别只在
 * `res/values/themes.xml` 里的 th* 颜色令牌与 shape 令牌。
 *
 * 换肤流程：`Activity.setTheme(skin.styleRes)` → `Painter.apply(root)`。
 * 骨架主题 `Theme.FormatUnlock` / `Theme.FormatUnlock.Light` **一个颜色都不给**，
 * 只设窗口级开关；具体皮肤用字面量补齐全部 th*，避免 `?attr/thXxx` 自引用导致的循环解析。
 */
enum class Skin(
    val id: String,
    val titleRes: Int,
    val descRes: Int,
    @StyleRes val styleRes: Int,
    /** 预览色条：主色 / 强调 / 面板 / 背景 */
    val swatch: IntArray,
    val light: Boolean,
) {
    MODERN(
        id = "modern",
        titleRes = R.string.skin_modern_title,
        descRes = R.string.skin_modern_desc,
        styleRes = R.style.Theme_FormatUnlock_Modern,
        swatch = intArrayOf(0xFF4F8BFF.toInt(), 0xFF34D3B4.toInt(), 0xFF1B2330.toInt(), 0xFF0E1218.toInt()),
        light = false,
    ),
    ZENLESS(
        id = "zenless",
        titleRes = R.string.skin_zenless_title,
        descRes = R.string.skin_zenless_desc,
        styleRes = R.style.Theme_FormatUnlock_Zenless,
        swatch = intArrayOf(0xFFD8F400.toInt(), 0xFFFF579A.toInt(), 0xFF1B1B1B.toInt(), 0xFF0F0F0F.toInt()),
        light = false,
    ),
    STARRAIL(
        id = "starrail",
        titleRes = R.string.skin_starrail_title,
        descRes = R.string.skin_starrail_desc,
        styleRes = R.style.Theme_FormatUnlock_StarRail,
        swatch = intArrayOf(0xFFF2C56B.toInt(), 0xFF63C6F5.toInt(), 0xFF141A31.toInt(), 0xFF0B0F1E.toInt()),
        light = false,
    ),
    ENDFIELD(
        id = "endfield",
        titleRes = R.string.skin_endfield_title,
        descRes = R.string.skin_endfield_desc,
        styleRes = R.style.Theme_FormatUnlock_Endfield,
        swatch = intArrayOf(0xFF0A705F.toInt(), 0xFFA34C1A.toInt(), 0xFFFFFFFF.toInt(), 0xFFEDF1EF.toInt()),
        light = true,
    ),
    RHINE(
        id = "rhine",
        titleRes = R.string.skin_rhine_title,
        descRes = R.string.skin_rhine_desc,
        styleRes = R.style.Theme_FormatUnlock_Rhine,
        swatch = intArrayOf(0xFF3FC9A8.toInt(), 0xFF8FA3FF.toInt(), 0xFF152224.toInt(), 0xFF0C1416.toInt()),
        light = false,
    ),
    RHODES(
        id = "rhodes",
        titleRes = R.string.skin_rhodes_title,
        descRes = R.string.skin_rhodes_desc,
        styleRes = R.style.Theme_FormatUnlock_Rhodes,
        swatch = intArrayOf(0xFF23B4D8.toInt(), 0xFFE8553C.toInt(), 0xFF151B22.toInt(), 0xFF0B0E12.toInt()),
        light = false,
    ),
    ;

    companion object {
        val DEFAULT = MODERN

        fun of(id: String?): Skin = entries.firstOrNull { it.id == id } ?: DEFAULT

        fun all(): List<Skin> = entries.toList()

        fun current(ctx: Context): Skin = of(Prefs.skin(ctx))

        fun set(ctx: Context, skin: Skin) = Prefs.setSkin(ctx, skin.id)

        /**
         * 在 `Activity.onCreate` 的 `setContentView` 之前调用。
         *
         * 不在这里调 `recreate()` —— 换肤的重建由 [MainActivity] 统一处理，
         * 避免「设置页 recreate 自己 → onResume 又检测到变化 → 再 recreate」的死循环。
         */
        fun applyTo(activity: Activity, skin: Skin = current(activity)) {
            activity.setTheme(skin.styleRes)
        }
    }
}
