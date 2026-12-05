package com.formatunlock.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.OutputRegistry
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * 输出文件管理：把本次运行生成的文件列出来，提供打开 / 分享 / 重命名 / 删除。
 *
 * 数据来自 [OutputRegistry]（App.kt 在任务成功时登记），Uri 是 SAF 的 document uri，
 * 所以打开 / 分享 / 重命名 / 删除全部走 DocumentsContract 或 contentResolver，
 * 不需要任何存储权限。
 */
class OutputsActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var summary: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_outputs)
        listBox = findViewById(R.id.outputs_list)
        summary = findViewById(R.id.outputs_summary)
        applyStatusBarInset()

        findViewById<View>(R.id.btn_outputs_refresh).setOnClickListener { render() }
        Motion.attachPress(findViewById(R.id.btn_outputs_refresh), 0.95f)

        ThemeEngine.apply(findViewById(R.id.outputs_header))
        ThemeEngine.apply(findViewById(R.id.outputs_footer))
        render()
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.outputs_header)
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
        val all = OutputRegistry.list(ctx)
        listBox.removeAllViews()

        if (all.isEmpty()) {
            summary.text = getString(R.string.outputs_empty)
            listBox.addView(TextView(ctx).apply {
                text = getString(R.string.outputs_empty)
                textSize = 13f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@OutputsActivity)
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

        // ⚠️ 体积**必须**读 Entry.size（登记时已存）。旧版这里对全部条目（上限 500）
        // 各调一次 OutputRegistry.sizeOf（openFileDescriptor 是跨进程 IPC），
        // row() 里每行又调一次，onResume 还会再 render() 一遍 —— 首次进页最多
        // 2000 次主线程 IPC，SAF provider 稍慢就直接 ANR。
        val total = all.sumOf { it.size }
        summary.text = getString(R.string.outputs_count, all.size, OutputRegistry.humanSize(total))

        all.forEachIndexed { i, e ->
            val row = row(e)
            listBox.addView(row)
            Motion.attachPress(row, 0.985f)
            if (i < 40) Motion.enter(row, (i * 14L).coerceAtMost(240L), Motion.dp(ctx, 6f))
        }
        ThemeEngine.apply(listBox)
    }

    private fun row(e: OutputRegistry.Entry): View {
        val ctx = this
        val uri = runCatching { Uri.parse(e.uri) }.getOrNull()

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
            setTag(R.id.tag_out_uri, e.uri)
        }

        root.addView(TextView(ctx).apply {
            text = e.name
            textSize = 13f
            includeFontPadding = false
            typeface = ThemeEngine.textTypeface(this@OutputsActivity)
            setTextColor(ThemeEngine.text(ctx))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.MIDDLE
        })

        val size = e.size
        root.addView(TextView(ctx).apply {
            text = "${OutputRegistry.humanSize(size)} · ${pageName(e.page)}"
            textSize = 11f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@OutputsActivity)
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
        actions.addView(action(R.string.outputs_open) { open(uri) }, weighted(1f))
        actions.addView(action(R.string.outputs_share) { share(uri, e.name) }, weighted(1f))
        actions.addView(action(R.string.outputs_rename) { rename(uri, e) }, weighted(1f))
        actions.addView(action(R.string.outputs_delete) { confirmDelete(uri, e) }, weighted(1f))
        root.addView(actions)
        return root
    }

    private fun weighted(w: Float) = LinearLayout.LayoutParams(0, Motion.dp(this, 34f).toInt(), w)
        .apply { marginEnd = Motion.dp(this@OutputsActivity, 6f).toInt() }

    private fun action(res: Int, block: () -> Unit): View {
        val ctx = this
        return TextView(ctx).apply {
            text = getString(res)
            textSize = 12f
            includeFontPadding = false
            gravity = Gravity.CENTER
            typeface = ThemeEngine.monoTypeface(this@OutputsActivity)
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

    private fun pageName(page: Int): String = getString(
        when (page) {
            1 -> R.string.tab_image
            2 -> R.string.tab_audio
            3 -> R.string.tab_video
            else -> R.string.tab_unlock
        }
    )

    // ------------------------------------------------------------------ 操作

    private fun open(uri: Uri?) {
        if (uri == null) return
        val mime = contentResolver.getType(uri) ?: "*/*"
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (runCatching { startActivity(intent) }.isFailure) {
            toast(getString(R.string.outputs_open_failed))
        }
    }

    private fun share(uri: Uri?, name: String) {
        if (uri == null) return
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = contentResolver.getType(uri) ?: "*/*"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (runCatching {
                startActivity(Intent.createChooser(intent, name))
            }.isFailure
        ) {
            toast(getString(R.string.outputs_open_failed))
        }
    }

    private fun rename(uri: Uri?, e: OutputRegistry.Entry) {
        if (uri == null) return
        val input = EditText(this).apply {
            setText(e.name)
            setSelection(e.name.length)
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.outputs_rename_title)
            .setView(input)
            .setPositiveButton(R.string.dialog_yes) { _, _ ->
                val want = input.text?.toString()?.trim().orEmpty()
                if (want.isEmpty() || want == e.name) return@setPositiveButton
                // SAF 重命名后旧 document uri 失效，必须用返回的新 uri 换掉登记表里的旧 uri，
                // 否则这一行之后的打开 / 分享 / 删除全部失败。
                val newUri = runCatching {
                    DocumentsContract.renameDocument(contentResolver, uri, want)
                }.getOrNull()
                if (newUri == null) {
                    toast(getString(R.string.outputs_open_failed))
                } else {
                    val target = newUri.toString()
                    if (target == e.uri) {
                        // provider 没换 uri（少数实现）：只改显示名
                        OutputRegistry.rename(this, e.uri, want)
                    } else {
                        OutputRegistry.replaceUri(this, e.uri, target, want)
                    }
                    toast(getString(R.string.outputs_renamed, want))
                    render()
                }
            }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    private fun confirmDelete(uri: Uri?, e: OutputRegistry.Entry) {
        if (uri == null) return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.outputs_delete_confirm)
            .setMessage(getString(R.string.outputs_delete_msg, e.name))
            .setPositiveButton(R.string.dialog_yes) { _, _ ->
                val ok = runCatching {
                    if (DocumentsContract.isDocumentUri(this, uri)) {
                        DocumentsContract.deleteDocument(contentResolver, uri)
                    } else {
                        contentResolver.delete(uri, null, null) > 0
                    }
                }.getOrDefault(false)
                if (ok) {
                    OutputRegistry.remove(this, e.uri)
                    toast(getString(R.string.outputs_deleted))
                } else {
                    toast(getString(R.string.outputs_open_failed))
                }
                render()
            }
            .setNegativeButton(R.string.dialog_no, null)
            .show()
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
