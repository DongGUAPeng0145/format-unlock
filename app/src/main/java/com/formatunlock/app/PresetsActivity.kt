package com.formatunlock.app

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.formatunlock.app.convert.ImageConverter
import com.formatunlock.app.convert.MediaConverter
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.PresetStore
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 转换预设：把「类型 + 目标格式 + 参数」存成一条，下次一键套用。
 *
 * 套用后的效果是给全局一份「待套用预设」，由 [MainActivity] 在创建下一页 Fragment 时
 * 消费（把 formatIndex / optionIndex 写进 ConvertFragment）。这样预设页本身不需要
 * 接触队列，也不影响正在跑的任务。
 */
class PresetsActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_presets)
        listBox = findViewById(R.id.presets_list)
        applyStatusBarInset()

        findViewById<View>(R.id.btn_presets_save).setOnClickListener { promptSave() }
        findViewById<View>(R.id.btn_presets_clear).setOnClickListener { confirmClear() }
        Motion.attachPress(findViewById(R.id.btn_presets_save), 0.96f)
        Motion.attachPress(findViewById(R.id.btn_presets_clear), 0.96f)

        ThemeEngine.apply(findViewById(R.id.presets_header))
        ThemeEngine.apply(findViewById(R.id.presets_footer))
        render()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.presets_header)
        val space = findViewById<Space>(R.id.status_bar_space)
        ViewCompat.setOnApplyWindowInsetsListener(header) { _, insets ->
            val top = insets.getInsets(
                androidx.core.view.WindowInsetsCompat.Type.systemBars()
            ).top
            space.layoutParams = space.layoutParams.apply { height = top }
            insets
        }
        ViewCompat.requestApplyInsets(header)
    }

    // ------------------------------------------------------------------ 渲染

    private fun render() {
        val ctx = this
        listBox.removeAllViews()
        val all = PresetStore.list(ctx)

        if (all.isEmpty()) {
            listBox.addView(TextView(ctx).apply {
                text = getString(R.string.presets_empty)
                textSize = 13f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@PresetsActivity)
                setTextColor(ThemeEngine.textMute(ctx))
                gravity = Gravity.CENTER
                setPadding(0, Motion.dp(ctx, 40f).toInt(), 0, Motion.dp(ctx, 40f).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            })
            return
        }

        all.forEachIndexed { i, p ->
            val row = row(p)
            listBox.addView(row)
            Motion.attachPress(row, 0.985f)
            if (i < 40) Motion.enter(row, (i * 14L).coerceAtMost(240L), Motion.dp(ctx, 6f))
        }
        ThemeEngine.apply(listBox)
    }

    private fun row(p: PresetStore.Preset): View {
        val ctx = this
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 11f).toInt(),
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 11f).toInt()
            )
            background = ThemeEngine.shape(
                ctx, ThemeEngine.panelRow(ctx), ThemeEngine.divider(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.radiusSmall(ctx), chamfer = ThemeEngine.cutSmall(ctx)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 8f).toInt() }
            setTag(R.id.tag_preset_id, p.id)
        }

        root.addView(TextView(ctx).apply {
            text = p.name
            textSize = 13f
            includeFontPadding = false
            typeface = ThemeEngine.textTypeface(this@PresetsActivity)
            setTextColor(ThemeEngine.text(ctx))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })

        root.addView(TextView(ctx).apply {
            text = describe(p)
            textSize = 11f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@PresetsActivity)
            setTextColor(ThemeEngine.textDim(ctx))
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 3f).toInt() }
        })

        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 9f).toInt() }
        }
        actions.addView(action(R.string.presets_apply) { apply(p) }, weight(1f))
        actions.addView(action(R.string.presets_remove) { remove(p) }, weight(1f))
        root.addView(actions)
        return root
    }

    private fun weight(w: Float) = LinearLayout.LayoutParams(0, Motion.dp(this, 34f).toInt(), w)
        .apply { marginEnd = Motion.dp(this@PresetsActivity, 6f).toInt() }

    private fun action(res: Int, block: () -> Unit): View {
        val ctx = this
        return TextView(ctx).apply {
            text = getString(res)
            textSize = 12f
            includeFontPadding = false
            gravity = Gravity.CENTER
            typeface = ThemeEngine.monoTypeface(this@PresetsActivity)
            letterSpacing = 0.05f
            setTextColor(ThemeEngine.text(ctx))
            background = ThemeEngine.shape(
                ctx, ThemeEngine.surface(ctx), ThemeEngine.line(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.chipRadius(ctx), chamfer = ThemeEngine.chipCut(ctx)
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { block() }
            Motion.attachPress(this, 0.94f)
        }
    }

    private fun describe(p: PresetStore.Preset): String {
        val formats = formatsOf(p.page)
        val options = optionsOf(p.page)
        val fmt = formats.getOrElse(p.formatIndex) { formats.first() }
        val opt = options.getOrElse(p.optionIndex) { options.first() }
        return "${kindName(p.page)} · $fmt · $opt"
    }

    private fun kindName(page: Int): String = getString(
        when (page) {
            1 -> R.string.presets_kind_image
            2 -> R.string.presets_kind_audio
            3 -> R.string.presets_kind_video
            else -> R.string.tab_unlock
        }
    )

    private fun formatsOf(page: Int): List<String> = when (page) {
        1 -> ImageConverter.FORMATS
        2 -> MediaConverter.AUDIO_FORMATS
        else -> MediaConverter.VIDEO_FORMATS
    }

    private fun optionsOf(page: Int): List<String> = when (page) {
        1 -> listOf(
            getString(R.string.opt_quality_high), getString(R.string.opt_quality_std),
            getString(R.string.opt_quality_mid), getString(R.string.opt_quality_low)
        )
        2 -> MediaConverter.AUDIO_OPTIONS
        else -> MediaConverter.VIDEO_OPTIONS
    }

    // ------------------------------------------------------------------ 操作

    private fun promptSave() {
        val page = currentPageForPreset()
        if (page !in 1..3) {
            toast(getString(R.string.presets_pick_page_first))
            return
        }
        val formats = formatsOf(page)
        val options = optionsOf(page)
        val defaultName = getString(R.string.presets_default_name, kindName(page), formats.first())
        val input = EditText(this).apply {
            setText(defaultName)
            setSelection(defaultName.length)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.presets_save)
            .setView(input)
            .setPositiveButton(R.string.dialog_yes) { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) return@setPositiveButton
                val main = MainActivity.instance
                val fi = main?.currentFormatIndex() ?: 0
                val oi = main?.currentOptionIndex() ?: 0
                PresetStore.add(this, name, page, fi.coerceIn(0, formats.lastIndex), oi.coerceIn(0, options.lastIndex))
                toast(getString(R.string.presets_saved, name))
                render()
            }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    /** 预设只能从图片 / 音频 / 视频三页存；解密页没有格式可选。 */
    private fun currentPageForPreset(): Int {
        val main = MainActivity.instance ?: return -1
        return main.currentPageForPreset()
    }

    private fun apply(p: PresetStore.Preset) {
        val main = MainActivity.instance
        if (main == null) {
            toast(getString(R.string.presets_apply_failed))
            return
        }
        main.applyPreset(p.page, p.formatIndex, p.optionIndex)
        toast(getString(R.string.presets_applied, p.name))
        finish()
    }

    private fun remove(p: PresetStore.Preset) {
        PresetStore.remove(this, p.id)
        toast(getString(R.string.presets_removed))
        render()
    }

    /** 清空是不可逆操作，必须二次确认（与 HistoryActivity / OutputsActivity 保持一致）。 */
    private fun confirmClear() {
        if (PresetStore.list(this).isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.presets_clear)
            .setMessage(R.string.presets_clear_msg)
            .setPositiveButton(R.string.dialog_yes) { _, _ ->
                PresetStore.clear(this)
                toast(getString(R.string.presets_cleared))
                render()
            }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
