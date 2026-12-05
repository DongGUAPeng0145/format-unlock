package com.formatunlock.app

import com.formatunlock.app.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.HashUtil
import com.formatunlock.app.util.OutputRegistry
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v7.0 哈希校验：流式算 MD5 / SHA-1 / SHA-256，可粘贴官方值比对。
 *
 * ## 为什么是流式
 * 哈希不该把整个文件读进内存 —— 一个 4 GB 的视频就够 OOM 了。
 * [HashUtil.digest] 用 64 KiB 缓冲边读边算，这里只负责把进度回显出来。
 */
class HashActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.hash_title)

    private lateinit var status: TextView
    private lateinit var btnStart: TextView
    private lateinit var btnVerify: TextView
    private lateinit var bar: ProgressBar
    private lateinit var resultBox: LinearLayout
    private lateinit var expectInput: EditText
    private lateinit var verdict: TextView
    private lateinit var emptyBox: View

    private val results = LinkedHashMap<HashUtil.Algo, String>()
    private val running = AtomicBoolean(false)

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startHash(uri)
    }

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.hash_desc)))

        val actions = Widgets.row(this)
        btnStart = Widgets.button(this, Painter.BTN_PRIMARY, getString(R.string.hash_pick), 14f, 44f) {
            toggle()
        }
        btnStart.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(44f), 1f)
        actions.addView(btnStart)
        actions.addView(Widgets.gapH(this, 8f))
        btnVerify = Widgets.button(this, Painter.BTN_SOFT, getString(R.string.hash_verify), 14f, 44f) {
            verify()
        }
        btnVerify.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(44f), 1f)
        actions.addView(btnVerify)
        Widgets.marginVerticalDp(actions, 0f, 10f)
        content.addView(actions)

        status = Widgets.text(this, Painter.TEXT_MONO, 12f, getString(R.string.hash_empty), 2)
        content.addView(status)

        bar = Widgets.progress(this, thin = true)
        Widgets.marginVerticalDp(bar, 6f, 10f)
        bar.visibility = View.GONE
        content.addView(bar)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.hash_empty), 2).apply {
            gravity = Gravity.CENTER
            setPadding(0, tk.dpInt(40f), 0, tk.dpInt(40f))
        }
        content.addView(emptyBox)

        resultBox = Widgets.column(this)
        content.addView(resultBox)

        // 比对
        val compare = card(12f)
        compare.addView(sectionTitle(getString(R.string.hash_compare_label)))
        expectInput = EditText(this).apply {
            setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 13f)
            hint = getString(R.string.hash_compare_hint)
            setSingleLine(true)
            setTextColor(tk.text)
            setHintTextColor(tk.textDim)
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        compare.addView(expectInput)

        verdict = Widgets.text(this, Painter.TEXT_BODY, 13f, "", 2)
        Widgets.marginVerticalDp(verdict, 8f, 0f)
        verdict.visibility = View.GONE
        compare.addView(verdict)
        content.addView(compare)
    }

    override fun onDestroy() {
        running.set(false)
        super.onDestroy()
    }

    // ── 计算 ────────────────────────────────────────────────

    private fun toggle() {
        if (running.get()) {
            stopHash()
            return
        }
        picker.launch(arrayOf("*/*"))
    }

    private fun stopHash() {
        running.set(false)
        btnStart.text = getString(R.string.hash_pick)
        bar.visibility = View.GONE
        status.text = getString(R.string.hash_stopped)
    }

    private fun startHash(uri: Uri) {
        if (running.get()) {
            toast(getString(R.string.hash_busy))
            return
        }
        val name = displayName(uri)
        val size = HashUtil.sizeOf(this, uri)

        results.clear()
        resultBox.removeAllViews()
        verdict.visibility = View.GONE
        emptyBox.visibility = View.GONE
        bar.visibility = View.VISIBLE
        bar.isIndeterminate = false
        bar.progress = 0

        running.set(true)
        btnStart.text = getString(R.string.hash_stop)
        status.text = getString(R.string.hash_running, name)

        Thread({
            var failed: String? = null
            try {
                for (algo in HashUtil.Algo.entries) {
                    if (!running.get()) break
                    val hex = HashUtil.digest(applicationContext, uri, algo) { pct, _ ->
                        if (!running.get()) return@digest
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            bar.progress = pct
                            status.text = getString(R.string.hash_progress, name, algo.label, pct)
                        }
                    }
                    if (!running.get()) break
                    results[algo] = hex
                    val algoLabel = algo.label
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        appendRow(algoLabel, hex)
                    }
                }
            } catch (t: Throwable) {
                failed = t.message ?: t.javaClass.simpleName
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                btnStart.text = getString(R.string.hash_pick)
                bar.visibility = View.GONE
                when {
                    failed != null -> {
                        status.text = getString(R.string.hash_failed, failed)
                        toast(getString(R.string.hash_failed, failed))
                    }
                    results.isEmpty() -> {
                        status.text = getString(R.string.hash_stopped)
                        emptyBox.visibility = View.VISIBLE
                    }
                    else -> {
                        status.text = getString(
                            R.string.hash_done,
                            name,
                            OutputRegistry.humanSize(size.coerceAtLeast(0L)),
                        )
                        verify()
                    }
                }
            }
        }, "hash").apply { isDaemon = true }.start()
    }

    private fun displayName(uri: Uri): String = runCatching {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment ?: getString(R.string.unknown)

    // ── 结果行 ──────────────────────────────────────────────

    private fun appendRow(algo: String, hex: String) {
        if (resultBox.childCount == 0) emptyBox.visibility = View.GONE
        val panel = Widgets.panel(this, Painter.PANEL, 12f)
        Widgets.marginVerticalDp(panel, 0f, 8f)

        val head = Widgets.row(this)
        val title = Widgets.text(this, Painter.TEXT_BRAND, 12f, algo, 1)
        title.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        head.addView(title)

        val copy = Widgets.button(this, Painter.BTN_GHOST, getString(R.string.hash_copy), 12f, 30f) {
            copy(algo, hex)
        }
        copy.layoutParams = LinearLayout.LayoutParams(tk.dpInt(72f), tk.dpInt(30f))
        head.addView(copy)
        panel.addView(head)

        val value = Widgets.text(this, Painter.TEXT_MONO, 12f, hex, 0)
        Widgets.marginVerticalDp(value, 6f, 0f)
        value.setTextIsSelectable(true)
        panel.addView(value)

        resultBox.addView(panel)
        Anim.enter(panel, rise = 8f)
    }

    private fun copy(label: String, hex: String) {
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            toast(getString(R.string.info_copy_failed))
            return
        }
        runCatching {
            cm.setPrimaryClip(ClipData.newPlainText(label, hex))
            toast(getString(R.string.hash_copied, label))
        }.onFailure {
            toast(getString(R.string.info_copy_failed))
        }
    }

    // ── 比对 ────────────────────────────────────────────────

    private fun verify() {
        val want = expectInput.text?.toString()?.trim().orEmpty()
        if (want.isEmpty()) {
            verdict.visibility = View.GONE
            return
        }
        verdict.visibility = View.VISIBLE
        when {
            results.isEmpty() -> {
                verdict.text = getString(R.string.hash_verify_no_result)
                verdict.setTextColor(tk.warning)
            }
            else -> {
                val hit = results.entries.firstOrNull { HashUtil.sameHex(it.value, want) }
                if (hit != null) {
                    verdict.text = getString(R.string.hash_verify_ok, hit.key.label)
                    verdict.setTextColor(tk.success)
                } else {
                    verdict.text = getString(R.string.hash_verify_bad)
                    verdict.setTextColor(tk.error)
                }
            }
        }
        Anim.bump(verdict, 1.06f, 180L)
    }
}
