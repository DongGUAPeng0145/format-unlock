package com.formatunlock.app

import com.formatunlock.app.R

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.Widgets

/**
 * v7.0 开源许可页：列出 `assets/licenses/` 下随包分发的许可全文。
 *
 * GPL-3.0 要求「随二进制分发时必须附带许可全文」，所以这里不跳转网页，
 * 直接把全文内嵌展示，用户离线也能看。
 */
class LicensesActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.licenses_title)

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.licenses_intro)))

        val files = runCatching { assets.list("licenses") }.getOrNull()
            ?.filter { it.endsWith(".txt") || it.endsWith(".md") }
            ?.sorted()
            ?: emptyList()

        if (files.isEmpty()) {
            content.addView(
                Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.common_empty), 2),
            )
            return
        }

        files.forEachIndexed { index, name ->
            content.addView(buildEntry(name, index == 0))
        }
    }

    private fun buildEntry(name: String, expanded: Boolean): View {
        val panel = card(12f, Painter.PANEL)

        val head = Widgets.row(this)
        head.gravity = android.view.Gravity.CENTER_VERTICAL
        val title = Widgets.text(this, Painter.TEXT_MONO, 13f, name, 1)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(title)

        val toggle = Widgets.text(this, Painter.TEXT_BRAND, 12f, "", 1)
        toggle.setPadding(tk.dpInt(8f), tk.dpInt(4f), tk.dpInt(4f), tk.dpInt(4f))
        toggle.text = if (expanded) getString(R.string.licenses_hide) else getString(R.string.licenses_show)
        head.addView(toggle)

        val body = Widgets.text(
            this,
            Painter.TEXT_SUB,
            11.5f,
            readLicense(name),
            0,
        ).apply {
            setTextIsSelectable(true)
            setPadding(0, tk.dpInt(8f), 0, 0)
            visibility = if (expanded) View.VISIBLE else View.GONE
        }

        head.isClickable = true
        head.isFocusable = true
        Anim.attachPress(head)
        head.setOnClickListener {
            val show = body.visibility != View.VISIBLE
            body.visibility = if (show) View.VISIBLE else View.GONE
            toggle.text = if (show) getString(R.string.licenses_hide) else getString(R.string.licenses_show)
            Anim.bump(toggle, 1.2f, 160L)
        }

        panel.addView(head)
        panel.addView(body)
        return panel
    }

    private fun readLicense(name: String): String = runCatching {
        assets.open("licenses/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    }.getOrElse { getString(R.string.licenses_load_failed) }
}
