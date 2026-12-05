package com.formatunlock.app

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.HashUtil
import com.formatunlock.app.util.OutputRegistry
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 文件哈希校验：选一个文件，算 MD5 / SHA-1 / SHA-256，可复制、可粘贴官方值比对。
 *
 * 三个算法顺序算（每个都是全量读一遍文件），所以大文件会慢；进度按「当前算法 + 已读字节」
 * 实时刷新，随时可停。全部走 [HashUtil] 的 64 KiB 流式摘要，内存占用是常数。
 */
class HashActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var status: TextView
    private lateinit var expectInput: EditText
    private lateinit var verdict: TextView

    private val running = AtomicBoolean(false)
    private val worker = AtomicBoolean(false)

    /** 当前已算出的结果：算法 → 十六进制串。 */
    private val results = LinkedHashMap<HashUtil.Algo, String>()

    private var currentName: String = ""

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        startHash(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hash)
        listBox = findViewById(R.id.hash_list)
        status = findViewById(R.id.hash_status)
        expectInput = findViewById(R.id.hash_expect)
        verdict = findViewById(R.id.hash_verdict)
        applyStatusBarInset()

        findViewById<View>(R.id.btn_hash_pick).setOnClickListener {
            if (running.get()) {
                toast(getString(R.string.hash_busy))
            } else {
                picker.launch(arrayOf("*/*"))
            }
        }
        findViewById<View>(R.id.btn_hash_stop).setOnClickListener { stopHash() }
        findViewById<View>(R.id.btn_hash_verify).setOnClickListener { verify() }

        Motion.attachPress(findViewById(R.id.btn_hash_pick), 0.96f)
        Motion.attachPress(findViewById(R.id.btn_hash_stop), 0.95f)
        Motion.attachPress(findViewById(R.id.btn_hash_verify), 0.94f)

        ThemeEngine.apply(findViewById(R.id.hash_header))
        ThemeEngine.apply(findViewById(R.id.hash_compare))
        ThemeEngine.apply(findViewById(R.id.hash_footer))
        renderEmpty()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.hash_header)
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

    // ------------------------------------------------------------------ 计算

    private fun startHash(uri: Uri) {
        if (running.get()) return
        val name = displayName(uri)
        val size = HashUtil.sizeOf(this, uri)
        currentName = name
        results.clear()
        verdict.visibility = View.GONE
        running.set(true)
        worker.set(true)
        listBox.removeAllViews()
        status.text = getString(R.string.hash_running, name)

        Thread {
            var failed: Throwable? = null
            for (algo in HashUtil.Algo.values()) {
                if (!running.get()) break
                val hex = try {
                    HashUtil.digest(applicationContext, uri, algo) { pct, _ ->
                        if (!running.get()) return@digest
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            status.text = getString(
                                R.string.hash_progress, name, algo.label, pct
                            )
                        }
                    }
                } catch (t: Throwable) {
                    failed = t
                    break
                }
                if (!running.get()) break
                results[algo] = hex
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    appendRow(algo, hex)
                }
            }
            runOnUiThread {
                // 线程回来时 Activity 可能已经销毁
                if (isFinishing || isDestroyed) return@runOnUiThread
                running.set(false)
                worker.set(false)
                val f = failed
                when {
                    f != null -> {
                        status.text = getString(R.string.hash_failed, f.message ?: "unknown")
                        toast(getString(R.string.hash_failed, f.message ?: "unknown"))
                    }
                    results.isEmpty() -> status.text = getString(R.string.hash_stopped)
                    else -> {
                        status.text = getString(
                            R.string.hash_done, name, OutputRegistry.humanSize(size.coerceAtLeast(0L))
                        )
                        verify()
                    }
                }
            }
        }.apply { isDaemon = true; this.name = "hash" }.start()
    }

    private fun stopHash() {
        if (!running.get()) return
        running.set(false)
        status.text = getString(R.string.hash_stopped)
    }

    private fun displayName(uri: Uri): String {
        val fromCursor = runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c ->
                    if (c.moveToFirst()) {
                        val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (i >= 0) c.getString(i) else null
                    } else null
                }
        }.getOrNull()
        return fromCursor ?: uri.lastPathSegment ?: getString(R.string.unknown)
    }

    // ------------------------------------------------------------------ 渲染

    private fun renderEmpty() {
        val ctx = this
        listBox.removeAllViews()
        listBox.addView(TextView(ctx).apply {
            text = getString(R.string.hash_empty)
            textSize = 13f
            includeFontPadding = false
            typeface = ThemeEngine.textTypeface(this@HashActivity)
            setTextColor(ThemeEngine.textMute(ctx))
            gravity = Gravity.CENTER
            setPadding(0, Motion.dp(ctx, 32f).toInt(), 0, Motion.dp(ctx, 32f).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        ThemeEngine.apply(listBox)
    }

    private fun appendRow(algo: HashUtil.Algo, hex: String) {
        val ctx = this
        // 第一次有结果时把空态占位清掉
        if (results.size == 1) listBox.removeAllViews()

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
        }

        val head = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        head.addView(TextView(ctx).apply {
            text = algo.label
            textSize = 12f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@HashActivity)
            letterSpacing = 0.08f
            setTextColor(ThemeEngine.primary(ctx))
            layoutParams = LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f
            )
        })
        head.addView(TextView(ctx).apply {
            text = getString(R.string.hash_copy)
            textSize = 12f
            includeFontPadding = false
            gravity = Gravity.CENTER
            typeface = ThemeEngine.monoTypeface(this@HashActivity)
            letterSpacing = 0.05f
            setTextColor(ThemeEngine.text(ctx))
            background = ThemeEngine.shape(
                ctx, ThemeEngine.surface(ctx), ThemeEngine.line(ctx),
                stroke = ThemeEngine.strokeWidth(ctx),
                corner = ThemeEngine.chipRadius(ctx), chamfer = ThemeEngine.chipCut(ctx)
            )
            setPadding(
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 6f).toInt(),
                Motion.dp(ctx, 12f).toInt(), Motion.dp(ctx, 6f).toInt()
            )
            isClickable = true
            isFocusable = true
            setOnClickListener { copy(algo.label, hex) }
            Motion.attachPress(this, 0.94f)
        })
        root.addView(head)

        root.addView(TextView(ctx).apply {
            text = hex
            textSize = 12f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@HashActivity)
            setTextColor(ThemeEngine.text(ctx))
            setTextIsSelectable(true)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Motion.dp(ctx, 8f).toInt() }
        })

        listBox.addView(root)
        Motion.enter(root, 0L, Motion.dp(ctx, 8f))
        ThemeEngine.apply(listBox)
    }

    // ------------------------------------------------------------------ 比对

    private fun verify() {
        val want = expectInput.text?.toString()?.trim().orEmpty()
        if (want.isEmpty()) {
            verdict.visibility = View.GONE
            return
        }
        if (results.isEmpty()) {
            verdict.visibility = View.VISIBLE
            verdict.setTextColor(ThemeEngine.warning(this))
            verdict.text = getString(R.string.hash_verify_no_result)
            return
        }
        val hit = results.entries.firstOrNull { HashUtil.sameHex(it.value, want) }
        verdict.visibility = View.VISIBLE
        if (hit != null) {
            verdict.setTextColor(ThemeEngine.success(this))
            verdict.text = getString(R.string.hash_verify_ok, hit.key.label)
        } else {
            verdict.setTextColor(ThemeEngine.error(this))
            verdict.text = getString(R.string.hash_verify_bad)
        }
        Motion.bump(verdict, 1.06f, Motion.D_FAST)
    }

    private fun copy(label: String, hex: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            toast(getString(R.string.info_copy_failed))
            return
        }
        runCatching { cm.setPrimaryClip(ClipData.newPlainText(label, hex)) }
            .onSuccess { toast(getString(R.string.hash_copied, label)) }
            .onFailure { toast(getString(R.string.info_copy_failed)) }
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        running.set(false)
    }
}
