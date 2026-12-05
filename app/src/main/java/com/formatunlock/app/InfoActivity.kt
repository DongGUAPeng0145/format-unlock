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
import android.widget.LinearLayout
import android.widget.Space
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.MediaInformation
import com.antonkarpenko.ffmpegkit.StreamInformation
import com.formatunlock.app.ui.AppTheme
import com.formatunlock.app.ui.Motion
import com.formatunlock.app.ui.ThemeEngine
import com.formatunlock.app.util.OutputRegistry

/**
 * 媒体信息查看：选一个文件，用 FFprobe 把容器 / 流 / 编码 / 分辨率 / 码率全列出来。
 *
 * 探测方式：`FFmpegKitConfig.getSafParameterForRead()` 把 SAF uri 转成 ffmpeg 能读的
 * `saf:<id>.<ext>` 路径，再 `FFprobeKit.getMediaInformation()`。ffmpeg-kit 内部用
 * `openFileDescriptor` 打开，**不把文件拷进 cacheDir**，大文件（几 GB 的视频）也是秒回。
 *
 * 探测跑在后台线程（FFprobe 是同步阻塞调用），回主线程前检查 Activity 是否还在。
 */
class InfoActivity : AppCompatActivity() {

    private lateinit var listBox: LinearLayout
    private lateinit var status: TextView

    /** 复制按钮要用：当前这份报告的纯文本。 */
    private var reportText: String = ""

    private val picker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        probe(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(AppTheme.current(this).styleRes)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_info)
        listBox = findViewById(R.id.info_list)
        status = findViewById(R.id.info_status)
        applyStatusBarInset()

        findViewById<View>(R.id.btn_info_pick).setOnClickListener {
            // audio/video/* + image/* 都探测不了类型时退到通配
            picker.launch(arrayOf("*/*"))
        }
        findViewById<View>(R.id.btn_info_copy).setOnClickListener { copyReport() }
        Motion.attachPress(findViewById(R.id.btn_info_pick), 0.96f)
        Motion.attachPress(findViewById(R.id.btn_info_copy), 0.95f)

        ThemeEngine.apply(findViewById(R.id.info_header))
        ThemeEngine.apply(findViewById(R.id.info_footer))
        renderEmpty()
    }

    private fun applyStatusBarInset() {
        val header = findViewById<View>(R.id.info_header)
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

    // ------------------------------------------------------------------ 探测

    private fun probe(uri: Uri) {
        status.text = getString(R.string.info_probing)
        listBox.removeAllViews()
        val name = displayName(uri)
        Thread {
            val result = runCatching { collect(uri) }
            runOnUiThread {
                // 探测线程回来时 Activity 可能已经销毁（用户按返回）
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { info ->
                    render(name, info)
                }.onFailure { t ->
                    reportText = ""
                    status.text = getString(R.string.info_failed, t.message ?: "unknown")
                    renderEmpty()
                }
            }
        }.apply { isDaemon = true; this.name = "probe" }.start()
    }

    private fun collect(uri: Uri): MediaInformation {
        val path = FFmpegKitConfig.getSafParameterForRead(applicationContext, uri)
        if (path.isNullOrBlank()) throw IllegalStateException(getString(R.string.info_not_supported))
        val session = FFprobeKit.getMediaInformation(path)
        return session.mediaInformation
            ?: throw IllegalStateException(
                session.failStackTrace?.lineSequence()?.firstOrNull()
                    ?: getString(R.string.info_not_media)
            )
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
            text = getString(R.string.info_empty)
            textSize = 13f
            includeFontPadding = false
            typeface = ThemeEngine.textTypeface(this@InfoActivity)
            setTextColor(ThemeEngine.textMute(ctx))
            gravity = Gravity.CENTER
            setPadding(0, Motion.dp(ctx, 40f).toInt(), 0, Motion.dp(ctx, 40f).toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        })
        ThemeEngine.apply(listBox)
    }

    private fun render(name: String, info: MediaInformation) {
        val ctx = this
        listBox.removeAllViews()

        val sections = ArrayList<Pair<String, List<Pair<String, String>>>>()

        // 容器
        val container = ArrayList<Pair<String, String>>()
        container += getString(R.string.info_file) to name
        info.format?.takeIf { it.isNotBlank() }
            ?.let { container += getString(R.string.info_format) to it.uppercase() }
        info.longFormat?.takeIf { it.isNotBlank() && it != info.format }
            ?.let { container += getString(R.string.info_format_long) to it }
        info.duration?.takeIf { it.isNotBlank() }
            ?.let { container += getString(R.string.info_duration) to humanDuration(it) }
        info.size?.takeIf { it.isNotBlank() }
            ?.let { container += getString(R.string.info_size) to humanSizeStr(it) }
        info.bitrate?.takeIf { it.isNotBlank() }
            ?.let { container += getString(R.string.info_bitrate) to humanBitrate(it) }
        info.startTime?.takeIf { it.isNotBlank() && it != "0.000000" }
            ?.let { container += getString(R.string.info_start_time) to it }
        sections += getString(R.string.info_section_container) to container

        // 流
        val streams = info.streams.orEmpty()
        streams.forEachIndexed { idx, s ->
            val rows = ArrayList<Pair<String, String>>()
            val type = s.type.orEmpty()
            rows += getString(R.string.info_stream_index) to "#${s.index ?: idx}"
            rows += getString(R.string.info_stream_type) to typeLabel(type)
            s.codecLong?.takeIf { it.isNotBlank() }?.let { rows += getString(R.string.info_codec) to it }
            s.codec?.takeIf { it.isNotBlank() && it != s.codecLong }
                ?.let { rows += getString(R.string.info_codec_short) to it }
            s.format?.takeIf { it.isNotBlank() }?.let { rows += getString(R.string.info_pixel_format) to it }
            val w = s.width
            val h = s.height
            if (w != null && h != null && w > 0 && h > 0) {
                rows += getString(R.string.info_resolution) to "${w}×${h}"
            }
            s.sampleAspectRatio?.takeIf { it.isNotBlank() && it != "0:1" }
                ?.let { rows += getString(R.string.info_sar) to it }
            s.displayAspectRatio?.takeIf { it.isNotBlank() && it != "0:1" }
                ?.let { rows += getString(R.string.info_dar) to it }
            s.averageFrameRate?.takeIf { it.isNotBlank() && it != "0/0" }
                ?.let { rows += getString(R.string.info_fps) to humanFps(it) }
            s.bitrate?.takeIf { it.isNotBlank() }?.let { rows += getString(R.string.info_bitrate) to humanBitrate(it) }
            s.sampleRate?.takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_sample_rate) to "$it Hz" }
            s.channelLayout?.takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_channels) to it }
            s.sampleFormat?.takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_sample_format) to it }
            // 常见标签：语言 / 标题 / 艺术家
            s.tags?.let { tags ->
                tags.optString("language").takeIf { it.isNotBlank() }
                    ?.let { rows += getString(R.string.info_language) to it }
                tags.optString("title").takeIf { it.isNotBlank() }
                    ?.let { rows += getString(R.string.info_tag_title) to it }
                tags.optString("artist").takeIf { it.isNotBlank() }
                    ?.let { rows += getString(R.string.info_tag_artist) to it }
                tags.optString("album").takeIf { it.isNotBlank() }
                    ?.let { rows += getString(R.string.info_tag_album) to it }
            }
            val title = if (streams.size > 1) {
                "${getString(R.string.info_section_stream)} ${idx + 1}"
            } else {
                getString(R.string.info_section_stream)
            }
            sections += title to rows
        }

        // 容器标签（标题 / 艺术家 / 专辑 / 编码器）
        val tags = info.tags
        if (tags != null) {
            val rows = ArrayList<Pair<String, String>>()
            tags.optString("title").takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_tag_title) to it }
            tags.optString("artist").takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_tag_artist) to it }
            tags.optString("album").takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_tag_album) to it }
            tags.optString("encoder").takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_tag_encoder) to it }
            tags.optString("comment").takeIf { it.isNotBlank() }
                ?.let { rows += getString(R.string.info_tag_comment) to it }
            if (rows.isNotEmpty()) sections += getString(R.string.info_section_tags) to rows
        }

        // 纯文本报告（复制按钮用）
        val sb = StringBuilder()
        sb.append(name).append('\n')
        sections.forEach { (title, rows) ->
            sb.append('\n').append("[").append(title).append("]\n")
            rows.forEach { (k, v) -> sb.append(k).append(": ").append(v).append('\n') }
        }
        reportText = sb.toString()

        status.text = getString(R.string.info_done, sections.size)

        var index = 0
        sections.forEach { (title, rows) ->
            val card = section(title, rows)
            listBox.addView(card)
            Motion.attachPress(card, 0.99f)
            Motion.enter(card, (index * Motion.STAGGER).coerceAtMost(Motion.STAGGER_CAP), Motion.dp(ctx, 8f))
            index++
        }
        ThemeEngine.apply(listBox)
    }

    private fun section(title: String, rows: List<Pair<String, String>>): View {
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
        }

        root.addView(TextView(ctx).apply {
            text = title
            textSize = 12f
            includeFontPadding = false
            typeface = ThemeEngine.monoTypeface(this@InfoActivity)
            letterSpacing = 0.08f
            setTextColor(ThemeEngine.primary(ctx))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Motion.dp(ctx, 7f).toInt() }
        })

        rows.forEach { (k, v) ->
            val line = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Motion.dp(ctx, 4f).toInt() }
            }
            line.addView(TextView(ctx).apply {
                text = k
                textSize = 12f
                includeFontPadding = false
                typeface = ThemeEngine.textTypeface(this@InfoActivity)
                setTextColor(ThemeEngine.textDim(ctx))
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f
                )
            })
            line.addView(TextView(ctx).apply {
                text = v
                textSize = 12f
                includeFontPadding = false
                typeface = ThemeEngine.monoTypeface(this@InfoActivity)
                setTextColor(ThemeEngine.text(ctx))
                layoutParams = LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f
                )
            })
            root.addView(line)
        }
        return root
    }

    // ------------------------------------------------------------------ 工具

    private fun copyReport() {
        if (reportText.isBlank()) {
            toast(getString(R.string.info_nothing_to_copy))
            return
        }
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            toast(getString(R.string.info_copy_failed))
            return
        }
        runCatching { cm.setPrimaryClip(ClipData.newPlainText("media-info", reportText)) }
            .onSuccess { toast(getString(R.string.info_copied)) }
            .onFailure { toast(getString(R.string.info_copy_failed)) }
    }

    private fun typeLabel(type: String): String = when (type) {
        "video" -> getString(R.string.info_type_video)
        "audio" -> getString(R.string.info_type_audio)
        "subtitle" -> getString(R.string.info_type_subtitle)
        else -> type.ifBlank { getString(R.string.unknown) }
    }

    /** ffprobe 的 duration 是秒（字符串）。转成 `1:02:03` 或 `2:05`。 */
    private fun humanDuration(raw: String): String {
        val sec = raw.toDoubleOrNull() ?: return raw
        if (sec <= 0.0) return raw
        val total = sec.toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(java.util.Locale.US, "%d:%02d", m, s)
        }
    }

    private fun humanSizeStr(raw: String): String {
        val bytes = raw.toLongOrNull() ?: return raw
        return OutputRegistry.humanSize(bytes)
    }

    /** ffprobe 的 bit_rate 是 bits/s。 */
    private fun humanBitrate(raw: String): String {
        val bps = raw.toLongOrNull() ?: return raw
        return when {
            bps >= 1_000_000L -> String.format(
                java.util.Locale.US, "%.2f Mbps", bps / 1_000_000.0
            )
            bps >= 1_000L -> String.format(java.util.Locale.US, "%d kbps", bps / 1000L)
            else -> "$bps bps"
        }
    }

    /** ffprobe 的帧率是 `30000/1001` 这种分数。 */
    private fun humanFps(raw: String): String {
        val parts = raw.split('/')
        if (parts.size != 2) return raw
        val num = parts[0].toDoubleOrNull() ?: return raw
        val den = parts[1].toDoubleOrNull() ?: return raw
        if (den == 0.0) return raw
        return String.format(java.util.Locale.US, "%.2f fps", num / den)
    }

    private fun toast(msg: String) {
        android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show()
    }
}
