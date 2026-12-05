package com.formatunlock.app

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Chips
import com.formatunlock.app.ui.ThemeEngine

/**
 * 开源许可页。
 *
 * 聚合展示 `assets/licenses/` 下随 APK 一起分发的许可全文与第三方清单。
 * 这样做是为了满足 GPL-3.0「随分发物提供许可文本」与 Apache-2.0「保留 NOTICE」的
 * 要求——用户不依赖网络也能查到本 APP 用到的全部开源组件与其条款。
 */
class LicensesActivity : AppCompatActivity() {

    /** assets/licenses 下的文件，按展示顺序排列；不存在的会被自动跳过。 */
    private val documents = listOf(
        "THIRD-PARTY.md" to "第三方清单",
        "NOTICE.txt" to "NOTICE",
        "GPL-3.0.txt" to "GPL-3.0",
        "LGPL-3.0.txt" to "LGPL-3.0",
        "LGPL-2.1.txt" to "LGPL-2.1",
        "GPL-2.0.txt" to "GPL-2.0",
        "Apache-2.0.txt" to "Apache-2.0",
        "unlock-music-MIT.txt" to "unlock-music",
        "Barlow-OFL.txt" to "Barlow",
        "ChakraPetch-OFL.txt" to "Chakra Petch",
        "FFMPEG-KIT-NOTICE.txt" to "FFmpegKit"
    )

    private lateinit var docContainer: LinearLayout
    private lateinit var body: TextView
    private lateinit var scroll: ScrollView

    /** 实际存在的文件，避免点开空白页。 */
    private val available = ArrayList<Pair<String, String>>()

    override fun onCreate(savedInstanceState: Bundle?) {
        // ⚠️ 必须在 super.onCreate 之前切主题：activity_licenses.xml 的根节点用的是
        // ?attr/thBg，而 Manifest 里 application 的主题是骨架 Theme.FormatUnlock
        // （一个 thXxx 属性都没定义），不切就会在 inflate 时抛 InflateException。
        // 其余 5 个新 Activity 都有这一行，这里是 v6.0 漏掉的。
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_licenses)

        docContainer = findViewById(R.id.doc_container)
        body = findViewById(R.id.tv_licenses_body)
        scroll = findViewById(R.id.body_scroll)
        findViewById<View>(R.id.btn_licenses_close).setOnClickListener { finish() }

        applyStatusBarInset()
        // 背景/描边/字体统一由 ThemeEngine 按 tag 递归绘制（其它 Activity 也都调这一行）。
        // 传整棵树的根，header / doc_container / body_scroll / 关闭按钮全部覆盖到。
        ThemeEngine.apply(findViewById(R.id.licenses_root))

        documents.forEach { (file, label) ->
            if (read(file) != null) available += file to label
        }

        if (available.isEmpty()) {
            body.text = getString(R.string.licenses_intro)
            return
        }

        Chips.build(this, docContainer, available.map { it.second }, 0) { show(it) }
        show(0)
    }

    /** 状态栏占位：与主界面一致，避免标题被状态栏压住。 */
    private fun applyStatusBarInset() {
        val space = findViewById<View>(R.id.status_bar_space)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.licenses_header)) { _, insets ->
            val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            space.layoutParams = space.layoutParams.apply { height = top }
            insets
        }
        ViewCompat.requestApplyInsets(findViewById(R.id.licenses_header))
    }

    private fun show(index: Int) {
        val entry = available.getOrNull(index) ?: return
        scroll.scrollTo(0, 0)
        body.text = read(entry.first) ?: ""
    }

    /** 读取 assets/licenses 下的文本，读不到返回 null。 */
    private fun read(name: String): String? = runCatching {
        assets.open("licenses/$name").use { it.readBytes().toString(Charsets.UTF_8) }
    }.getOrNull()
}
