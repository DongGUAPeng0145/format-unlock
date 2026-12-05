package com.formatunlock.app

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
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

/**
 * 主题选择页：四张卡片，每张带四色预览条。
 *
 * 选中后立即写入 Prefs，并把自己 recreate 一次让新主题生效；
 * MainActivity 在 onResume 里检测到主题 id 变了会自己 recreate。
 */
class ThemeActivity : AppCompatActivity() {

    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_theme)
        list = findViewById(R.id.theme_list)
        applyStatusBarInset()
        build()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.theme_header)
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

    private fun build() {
        list.removeAllViews()
        val ctx = this
        val current = AppTheme.current(ctx)
        AppTheme.values().forEachIndexed { index, theme ->
            val card = card(theme, theme == current)
            list.addView(card)
            Motion.enter(card, (index * Motion.STAGGER).coerceAtMost(Motion.STAGGER_CAP))
        }
        ThemeEngine.apply(list)
    }

    private fun card(theme: AppTheme, selected: Boolean): View {
        val ctx = this
        val stroke = if (selected) ThemeEngine.primary(ctx) else ThemeEngine.line(ctx)
        val fill = if (selected) ThemeEngine.primarySoft(ctx) else ThemeEngine.panel(ctx)

        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 10f).toInt() }
            setPadding(
                Motion.dp(ctx, 14f).toInt(),
                Motion.dp(ctx, 12f).toInt(),
                Motion.dp(ctx, 14f).toInt(),
                Motion.dp(ctx, 12f).toInt()
            )
            background = ThemeEngine.shape(
                ctx, fill, stroke,
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.radius(ctx),
                chamfer = ThemeEngine.cut(ctx)
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { pick(theme) }
        }

        // 四色预览条
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Motion.dp(ctx, 26f).toInt()
            )
        }
        theme.swatch.forEach { c ->
            val cell = View(ctx).apply {
                background = GradientDrawable().apply {
                    setColor(c)
                    cornerRadius = Motion.dp(ctx, 3f)
                }
            }
            bar.addView(
                cell,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f)
                    .apply { marginEnd = Motion.dp(ctx, 4f).toInt() }
            )
        }
        root.addView(bar)

        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 10f).toInt() }
        }
        head.addView(TextView(ctx).apply {
            text = getString(theme.titleRes)
            textSize = 15f
            includeFontPadding = false
            typeface = ThemeEngine.displayTypeface(ctx)
            setTextColor(ThemeEngine.text(ctx))
            letterSpacing = 0.04f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (selected) {
            head.addView(TextView(ctx).apply {
                text = getString(R.string.theme_current)
                textSize = 10f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@ThemeActivity)
                setTextColor(ThemeEngine.onPrimary(ctx))
                letterSpacing = 0.1f
                setPadding(
                    Motion.dp(ctx, 8f).toInt(),
                    Motion.dp(ctx, 3f).toInt(),
                    Motion.dp(ctx, 8f).toInt(),
                    Motion.dp(ctx, 3f).toInt()
                )
                background = ThemeEngine.shape(
                    ctx, ThemeEngine.primary(ctx), Color.TRANSPARENT,
                    corner = ThemeEngine.chipRadius(ctx),
                    chamfer = ThemeEngine.chipCut(ctx)
                )
            })
        }
        root.addView(head)

        root.addView(TextView(ctx).apply {
            text = getString(theme.descRes)
            textSize = 12f
            includeFontPadding = false
            typeface = ThemeEngine.textTypeface(this@ThemeActivity)
            setTextColor(ThemeEngine.textDim(ctx))
            setLineSpacing(Motion.dp(ctx, 3f), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 6f).toInt() }
        })

        Motion.attachPress(root, 0.975f)
        return root
    }

    private fun pick(theme: AppTheme) {
        if (theme == AppTheme.current(this)) {
            finish()
            return
        }
        AppTheme.set(this, theme)
        setResult(RESULT_OK)
        recreate()
    }
}
