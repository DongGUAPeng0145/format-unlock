package com.formatunlock.app

import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.HistoryStore
import com.formatunlock.app.util.OutputRegistry
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 任务历史：按天分组列出每一次任务终态（成功 / 失败 / 取消），可整体清空。
 *
 * 重新加入队列需要原始 Uri，而历史只记了文件名，所以这里不提供重做入口 ——
 * 保留「清空」与统计，够用且不引入拿不到文件的假入口。
 */
class HistoryActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var summary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_history)
        listBox = findViewById(R.id.history_list)
        summary = findViewById(R.id.history_summary)
        applyStatusBarInset()

        findViewById<View>(R.id.btn_history_clear).setOnClickListener { confirmClear() }
        Motion.attachPress(findViewById(R.id.btn_history_clear), 0.95f)

        ThemeEngine.apply(findViewById(R.id.history_header))
        ThemeEngine.apply(findViewById(R.id.history_footer))
        render()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.history_header)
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
        val all = HistoryStore.list(ctx)

        if (all.isEmpty()) {
            summary.text = getString(R.string.history_desc)
            listBox.addView(TextView(ctx).apply {
                text = getString(R.string.history_empty)
                textSize = 13f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@HistoryActivity)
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

        val okCount = all.count { it.ok }
        val failCount = all.size - okCount
        // ⚠️ 历史里只存了产出**文件名**，不是 content uri —— 旧版这里
        // `OutputRegistry.sizeOf(ctx, Uri.parse(e.outName))` 必然抛异常被 runCatching 吞掉，
        // 每项都是 0 → humanSize(0) 返回 "—" → 汇总永远显示「共 —」。
        // 改成从登记表按文件名反查体积：登记表里已经存了 size，不需要任何 IPC。
        val sizes = HashMap<String, Long>()
        OutputRegistry.list(ctx).forEach { sizes[it.name] = it.size }
        val totalBytes = all.filter { it.ok }.sumOf { e -> sizes[e.outName] ?: 0L }
        summary.text = getString(
            R.string.history_summary, okCount, failCount, OutputRegistry.humanSize(totalBytes)
        )

        val today = HistoryStore.dayKey(System.currentTimeMillis())
        val yesterday = HistoryStore.dayKey(System.currentTimeMillis() - 86_400_000L)
        var lastGroup = ""
        all.forEachIndexed { i, item ->
            val key = HistoryStore.dayKey(item.time)
            val title = when (key) {
                today -> getString(R.string.history_group_today)
                yesterday -> getString(R.string.history_group_yesterday)
                else -> getString(R.string.history_group_earlier)
            }
            if (title != lastGroup) {
                lastGroup = title
                listBox.addView(groupHeader(title))
            }
            val row = row(item)
            listBox.addView(row)
            Motion.attachPress(row, 0.985f)
            if (i < 40) Motion.enter(row, (i * 14L).coerceAtMost(240L), Motion.dp(ctx, 6f))
        }
        ThemeEngine.apply(listBox)
    }

    private fun groupHeader(title: String): View {
        val ctx = this
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = Motion.dp(ctx, 12f).toInt()
                bottomMargin = Motion.dp(ctx, 6f).toInt()
            }
            addView(View(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    Motion.dp(ctx, 3f).toInt(), Motion.dp(ctx, 12f).toInt()
                ).apply { marginEnd = Motion.dp(ctx, 8f).toInt() }
                background = ThemeEngine.shape(ctx, ThemeEngine.primary(ctx), 0)
            })
            addView(TextView(ctx).apply {
                text = title
                textSize = 10f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@HistoryActivity)
                letterSpacing = 0.16f
                setTextColor(ThemeEngine.textMute(ctx))
            })
        }
    }

    private fun row(item: HistoryStore.Item): View {
        val ctx = this
        val color = if (item.ok) ThemeEngine.success(ctx) else ThemeEngine.error(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 10f).toInt(),
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 10f).toInt()
            )
            background = ThemeEngine.shape(
                ctx, ThemeEngine.panelRow(ctx), ThemeEngine.divider(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.radiusSmall(ctx), chamfer = ThemeEngine.cutSmall(ctx)
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 6f).toInt() }
        }

        root.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(
                Motion.dp(ctx, 4f).toInt(), Motion.dp(ctx, 20f).toInt()
            ).apply { marginEnd = Motion.dp(ctx, 10f).toInt() }
            background = ThemeEngine.shape(ctx, color, 0)
        })

        root.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addView(TextView(ctx).apply {
                text = item.name
                textSize = 13f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@HistoryActivity)
                setTextColor(ThemeEngine.text(ctx))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
            })
            addView(TextView(ctx).apply {
                text = if (item.ok) {
                    item.outName.ifBlank { getString(R.string.done) }
                } else {
                    item.message.ifBlank { getString(R.string.failed) }
                }
                textSize = 11f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@HistoryActivity)
                setTextColor(ThemeEngine.textDim(ctx))
                letterSpacing = 0.03f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Motion.dp(ctx, 3f).toInt() }
            })
        })

        root.addView(TextView(ctx).apply {
            text = clock(item.time)
            textSize = 11f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@HistoryActivity)
            setTextColor(ThemeEngine.textMute(ctx))
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = Motion.dp(ctx, 8f).toInt() }
        })
        return root
    }

    private fun clock(time: Long): String {
        val c = java.util.Calendar.getInstance()
        c.timeInMillis = time
        return "%02d:%02d".format(
            c.get(java.util.Calendar.HOUR_OF_DAY),
            c.get(java.util.Calendar.MINUTE)
        )
    }

    // ------------------------------------------------------------------ 操作

    private fun confirmClear() {
        if (HistoryStore.list(this).isEmpty()) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.history_clear)
            .setMessage(R.string.dialog_clear_msg)
            .setPositiveButton(R.string.dialog_yes) { _, _ ->
                HistoryStore.clear(this)
                toast(getString(R.string.history_cleared))
                render()
            }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
