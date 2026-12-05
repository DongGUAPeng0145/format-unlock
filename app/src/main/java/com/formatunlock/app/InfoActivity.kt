package com.formatunlock.app

import com.formatunlock.app.R

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.MediaInformation
import com.antonkarpenko.ffmpegkit.StreamInformation
import com.formatunlock.app.ui.Anim
import com.formatunlock.app.ui.BaseActivity
import com.formatunlock.app.ui.Painter
import com.formatunlock.app.ui.RowAdapter
import com.formatunlock.app.ui.Widgets
import com.formatunlock.app.util.OutputRegistry
import java.util.Locale

/**
 * v7.0 媒体信息：用 FFprobe 探测音频 / 视频 / 图片的容器、编码、分辨率、码率与标签。
 *
 * ## 为什么不拷文件
 * FFprobe 需要一个可 seek 的路径，直接把 SAF uri 交给它会失败。
 * 这里用 [FFmpegKitConfig.getSafParameterForRead] 让 ffmpeg-kit 自己把 uri 映射成
 * 内部路径 —— 不落盘、不复制大文件。
 */
class InfoActivity : BaseActivity() {

    override val titleText: CharSequence get() = getString(R.string.info_title)

    override val scrollable: Boolean = false

    private lateinit var status: TextView
    private lateinit var btnCopy: TextView
    private lateinit var emptyBox: View
    private lateinit var listView: RecyclerView
    private lateinit var adapter: InfoAdapter

    private var reportText: String = ""

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@registerForActivityResult
        runCatching {
            contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        probe(uri)
    }

    override fun onCreateContent(savedInstanceState: Bundle?) {
        content.addView(hintText(getString(R.string.info_desc)))

        val actions = Widgets.row(this)
        val pick = Widgets.button(this, Painter.BTN_PRIMARY, getString(R.string.info_pick), 14f, 44f) {
            picker.launch(arrayOf("*/*"))
        }
        pick.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(44f), 1f)
        actions.addView(pick)
        actions.addView(Widgets.gapH(this, 8f))

        btnCopy = Widgets.button(this, Painter.BTN_GHOST, getString(R.string.info_copy), 14f, 44f) {
            copyReport()
        }
        btnCopy.layoutParams = LinearLayout.LayoutParams(0, tk.dpInt(44f), 1f)
        btnCopy.isEnabled = false
        btnCopy.alpha = 0.5f
        actions.addView(btnCopy)
        Widgets.marginVerticalDp(actions, 0f, 10f)
        content.addView(actions)

        status = Widgets.text(this, Painter.TEXT_MONO, 12f, getString(R.string.info_empty), 2)
        Widgets.marginVerticalDp(status, 0f, 10f)
        content.addView(status)

        emptyBox = Widgets.text(this, Painter.TEXT_MUTE, 13f, getString(R.string.info_empty), 2).apply {
            gravity = Gravity.CENTER
            setPadding(0, tk.dpInt(48f), 0, tk.dpInt(48f))
        }
        content.addView(emptyBox)

        listView = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@InfoActivity)
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        adapter = InfoAdapter()
        listView.adapter = adapter
        listView.visibility = View.GONE
        content.addView(listView)
    }

    // ── 探测 ────────────────────────────────────────────────

    private fun probe(uri: Uri) {
        status.text = getString(R.string.info_probing)
        adapter.replaceAll(emptyList())
        emptyBox.visibility = View.GONE
        listView.visibility = View.GONE
        btnCopy.isEnabled = false
        btnCopy.alpha = 0.5f
        reportText = ""

        Thread({
            val outcome = runCatching { collect(uri) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                outcome.fold(
                    onSuccess = { (name, info) -> render(name, info) },
                    onFailure = { err ->
                        reportText = ""
                        status.text = getString(R.string.info_failed, err.message.orEmpty())
                        emptyBox.visibility = View.VISIBLE
                        listView.visibility = View.GONE
                    },
                )
            }
        }, "probe").apply { isDaemon = true }.start()
    }

    private fun collect(uri: Uri): Pair<String, MediaInformation> {
        val path = FFmpegKitConfig.getSafParameterForRead(applicationContext, uri)
        if (path.isNullOrBlank()) {
            throw IllegalStateException(getString(R.string.info_not_supported))
        }
        val session = FFprobeKit.getMediaInformation(path)
        val info = session.mediaInformation ?: throw IllegalStateException(
            session.failStackTrace?.lineSequence()?.firstOrNull()
                ?: getString(R.string.info_not_media),
        )
        val name = runCatching {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull() ?: uri.lastPathSegment ?: getString(R.string.unknown)
        return name to info
    }

    // ── 渲染 ────────────────────────────────────────────────

    private fun render(name: String, info: MediaInformation) {
        val sections = ArrayList<Section>()

        // 容器
        val container = ArrayList<Pair<String, String>>()
        container.add(getString(R.string.info_file) to name)
        info.format?.takeIf { it.isNotBlank() }?.let {
            container.add(getString(R.string.info_format) to it.uppercase(Locale.US))
        }
        info.longFormat?.takeIf { it.isNotBlank() && it != info.format }?.let {
            container.add(getString(R.string.info_format_long) to it)
        }
        info.duration?.takeIf { it.isNotBlank() }?.let {
            container.add(getString(R.string.info_duration) to humanDuration(it))
        }
        info.size?.takeIf { it.isNotBlank() }?.let {
            container.add(getString(R.string.info_size) to humanSizeStr(it))
        }
        info.bitrate?.takeIf { it.isNotBlank() }?.let {
            container.add(getString(R.string.info_bitrate) to humanBitrate(it))
        }
        info.startTime?.takeIf { it.isNotBlank() && it != "0.000000" }?.let {
            container.add(getString(R.string.info_start_time) to it)
        }
        sections.add(Section(getString(R.string.info_section_container), container))

        // 流
        val streams = info.streams.orEmpty()
        streams.forEachIndexed { idx, s ->
            val rows = ArrayList<Pair<String, String>>()
            rows.add(getString(R.string.info_stream_index) to "#${s.index ?: idx}")
            rows.add(getString(R.string.info_stream_type) to typeLabel(s.type.orEmpty()))
            s.codecLong?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_codec) to it)
            }
            s.codec?.takeIf { it.isNotBlank() && it != s.codecLong }?.let {
                rows.add(getString(R.string.info_codec_short) to it)
            }
            s.format?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_pixel_format) to it)
            }
            val w = s.width ?: 0
            val h = s.height ?: 0
            if (w > 0 && h > 0) rows.add(getString(R.string.info_resolution) to "$w×$h")
            s.sampleAspectRatio?.takeIf { it.isNotBlank() && it != "0:1" }?.let {
                rows.add(getString(R.string.info_sar) to it)
            }
            s.displayAspectRatio?.takeIf { it.isNotBlank() && it != "0:1" }?.let {
                rows.add(getString(R.string.info_dar) to it)
            }
            s.averageFrameRate?.takeIf { it.isNotBlank() && it != "0/0" }?.let {
                rows.add(getString(R.string.info_fps) to humanFps(it))
            }
            s.bitrate?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_bitrate) to humanBitrate(it))
            }
            s.sampleRate?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_sample_rate) to "$it Hz")
            }
            s.channelLayout?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_channels) to it)
            }
            s.sampleFormat?.takeIf { it.isNotBlank() }?.let {
                rows.add(getString(R.string.info_sample_format) to it)
            }
            s.tags?.let { tags ->
                tags.optString("language").takeIf { it.isNotBlank() }?.let {
                    rows.add(getString(R.string.info_language) to it)
                }
                tags.optString("title").takeIf { it.isNotBlank() }?.let {
                    rows.add(getString(R.string.info_tag_title) to it)
                }
                tags.optString("artist").takeIf { it.isNotBlank() }?.let {
                    rows.add(getString(R.string.info_tag_artist) to it)
                }
                tags.optString("album").takeIf { it.isNotBlank() }?.let {
                    rows.add(getString(R.string.info_tag_album) to it)
                }
            }
            val title = if (streams.size > 1) {
                "${getString(R.string.info_section_stream)} ${idx + 1}"
            } else {
                getString(R.string.info_section_stream)
            }
            sections.add(Section(title, rows))
        }

        // 容器标签
        info.tags?.let { tags ->
            val rows = ArrayList<Pair<String, String>>()
            tags.optString("title").takeIf { it.isNotBlank() }
                ?.let { rows.add(getString(R.string.info_tag_title) to it) }
            tags.optString("artist").takeIf { it.isNotBlank() }
                ?.let { rows.add(getString(R.string.info_tag_artist) to it) }
            tags.optString("album").takeIf { it.isNotBlank() }
                ?.let { rows.add(getString(R.string.info_tag_album) to it) }
            tags.optString("encoder").takeIf { it.isNotBlank() }
                ?.let { rows.add(getString(R.string.info_tag_encoder) to it) }
            tags.optString("comment").takeIf { it.isNotBlank() }
                ?.let { rows.add(getString(R.string.info_tag_comment) to it) }
            if (rows.isNotEmpty()) sections.add(Section(getString(R.string.info_section_tags), rows))
        }

        val sb = StringBuilder()
        sb.append(name).append('\n')
        sections.forEach { sec ->
            sb.append('\n').append('[').append(sec.title).append(']').append('\n')
            sec.rows.forEach { (k, v) -> sb.append(k).append(": ").append(v).append('\n') }
        }
        reportText = sb.toString()

        val rows = ArrayList<Row>()
        sections.forEach { sec ->
            rows.add(Row.Header(sec.title))
            sec.rows.forEach { rows.add(Row.Item(it.first, it.second)) }
        }
        adapter.replaceAll(rows)

        status.text = getString(R.string.info_done, sections.size)
        emptyBox.visibility = View.GONE
        listView.visibility = View.VISIBLE
        btnCopy.isEnabled = true
        btnCopy.alpha = 1f
        Anim.bump(status, 1.06f, 180L)
    }

    private fun copyReport() {
        if (reportText.isBlank()) {
            toast(getString(R.string.info_nothing_to_copy))
            return
        }
        val cm = getSystemService(CLIPBOARD_SERVICE) as? ClipboardManager
        if (cm == null) {
            toast(getString(R.string.info_copy_failed))
            return
        }
        runCatching {
            cm.setPrimaryClip(ClipData.newPlainText("media-info", reportText))
            toast(getString(R.string.info_copied))
        }.onFailure {
            toast(getString(R.string.info_copy_failed))
        }
    }

    // ── 格式化 ──────────────────────────────────────────────

    private fun typeLabel(type: String): String = when (type) {
        "video" -> getString(R.string.info_type_video)
        "audio" -> getString(R.string.info_type_audio)
        "subtitle" -> getString(R.string.info_type_subtitle)
        else -> type.ifBlank { getString(R.string.unknown) }
    }

    /** 秒 → `1:02:03` 或 `2:05`。 */
    private fun humanDuration(raw: String): String {
        val sec = raw.toDoubleOrNull() ?: return raw
        if (sec <= 0.0) return raw
        val total = sec.toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    private fun humanSizeStr(raw: String): String {
        val bytes = raw.toLongOrNull() ?: return raw
        return OutputRegistry.humanSize(bytes)
    }

    /** bits/s → Mbps / kbps / bps。 */
    private fun humanBitrate(raw: String): String {
        val bps = raw.toLongOrNull() ?: return raw
        return when {
            bps >= 1_000_000L -> String.format(Locale.US, "%.2f Mbps", bps / 1_000_000.0)
            bps >= 1_000L -> String.format(Locale.US, "%d kbps", bps / 1000L)
            else -> "$bps bps"
        }
    }

    /** `30000/1001` → `29.97 fps`。 */
    private fun humanFps(raw: String): String {
        val parts = raw.split('/')
        if (parts.size != 2) return raw
        val num = parts[0].toDoubleOrNull() ?: return raw
        val den = parts[1].toDoubleOrNull() ?: return raw
        if (den == 0.0) return raw
        return String.format(Locale.US, "%.2f fps", num / den)
    }

    // ── 列表 ────────────────────────────────────────────────

    private data class Section(val title: String, val rows: List<Pair<String, String>>)

    private sealed class Row {
        data class Header(val title: String) : Row()
        data class Item(val key: String, val value: String) : Row()
    }

    private inner class InfoAdapter : RowAdapter<Row, InfoAdapter.Holder>() {

        inner class Holder(root: View, val key: TextView, val value: TextView?) :
            RowAdapter.RowHolder(root)

        override fun getItemViewType(position: Int): Int =
            if (items()[position] is Row.Header) 0 else 1

        override fun createRow(parent: ViewGroup, viewType: Int): Holder {
            if (viewType == 0) {
                val head = Widgets.text(this@InfoActivity, Painter.TEXT_BRAND, 12f, "", 1)
                Widgets.marginVerticalDp(head, 12f, 6f)
                return Holder(head, head, null)
            }
            val panel = Widgets.panel(this@InfoActivity, Painter.PANEL, 10f)
            panel.orientation = LinearLayout.HORIZONTAL
            Widgets.marginVerticalDp(panel, 0f, 6f)
            val key = Widgets.text(this@InfoActivity, Painter.TEXT_MUTE, 12f, "", 1)
            key.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f)
            val value = Widgets.text(this@InfoActivity, Painter.TEXT_MONO, 12f, "", 0)
            value.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f)
            panel.addView(key)
            panel.addView(value)
            return Holder(panel, key, value)
        }

        override fun bindRow(holder: Holder, item: Row, position: Int) {
            when (item) {
                is Row.Header -> holder.key.text = item.title
                is Row.Item -> {
                    holder.key.text = item.key
                    holder.value?.text = item.value
                }
            }
        }
    }
}
