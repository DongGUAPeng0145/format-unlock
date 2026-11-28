package com.formatunlock.app.util

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.formatunlock.app.R
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

/**
 * 统一的结果落盘入口：
 *  - 用户选了自定义目录（SAF tree）→ 在该目录下建文件；
 *  - 否则走系统下载目录（API 29+ MediaStore，26-28 公共目录 + 媒体扫描）。
 *
 * 用法：`OutputSink.open(...)` 拿到 Target，写 [Target.stream]，
 * 成功调 [Target.commit]（返回可打开/分享的 Uri），失败调 [Target.abort] 清理半成品。
 */
object OutputSink {

    class Target(
        val displayName: String,
        val stream: OutputStream,
        private val onCommit: () -> Uri?,
        private val onAbort: () -> Unit
    ) {
        private var finished = false

        /** 刷盘并收尾，返回最终 Uri。 */
        fun commit(): Uri? {
            if (finished) return null
            finished = true
            stream.flush()
            runCatching { stream.close() }
            return onCommit()
        }

        /** 出错时丢弃半成品文件。 */
        fun abort() {
            if (finished) return
            finished = true
            runCatching { stream.close() }
            runCatching { onAbort() }
        }
    }

    fun safeName(displayName: String): String =
        displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "output" }

    /**
     * 打开输出目标。treeUri 为空时落下载目录；否则落用户选择的目录。
     * 创建失败抛异常（权限失效 / 空间不足等），由调用方转成界面提示。
     */
    fun open(context: Context, displayName: String, mime: String, treeUri: Uri?): Target {
        val name = safeName(displayName)
        val type = mime.ifBlank { "application/octet-stream" }
        return if (treeUri != null) openTree(context, name, type, treeUri)
        else if (Build.VERSION.SDK_INT >= 29) openMediaStore(context, name, type)
        else openLegacyFile(context, name)
    }

    // ------------------------------------------------------- 自定义目录（SAF）

    private fun openTree(context: Context, name: String, mime: String, treeUri: Uri): Target {
        val resolver = context.contentResolver
        val dir = DocumentFile.fromTreeUri(context, treeUri)
            ?: throw IllegalStateException("目录授权失效")
        val unique = uniqueName(dir, name)
        val doc = dir.createFile(mime, unique)
            ?: throw IllegalStateException("无法在所选目录创建文件")
        val os = resolver.openOutputStream(doc.uri)
            ?: throw IllegalStateException("无法写入所选目录")
        return Target(
            displayName = unique,
            stream = os,
            onCommit = { doc.uri },
            onAbort = { runCatching { doc.delete() } }
        )
    }

    /** 目录里同名文件自动加 (1)(2) 后缀，避免覆盖用户已有文件。 */
    private fun uniqueName(dir: DocumentFile, name: String): String {
        if (dir.findFile(name) == null) return name
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var n = 1
        while (n < 1000) {
            val candidate = if (ext.isEmpty()) "$base($n)" else "$base($n).$ext"
            if (dir.findFile(candidate) == null) return candidate
            n++
        }
        return name
    }

    // --------------------------------------------------------- 默认下载目录

    private fun openMediaStore(context: Context, name: String, mime: String): Target {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("无法创建输出文件")
        val os = resolver.openOutputStream(uri)
            ?: throw IllegalStateException("无法写入下载目录")
        return Target(
            displayName = name,
            stream = os,
            onCommit = {
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                resolver.update(uri, done, null, null)
                uri
            },
            onAbort = { runCatching { resolver.delete(uri, null, null) } }
        )
    }

    private fun openLegacyFile(context: Context, name: String): Target {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, name)
        val os = FileOutputStream(file)
        return Target(
            displayName = name,
            stream = os,
            onCommit = {
                MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), null, null)
                Uri.fromFile(file)
            },
            onAbort = { runCatching { file.delete() } }
        )
    }

    /** 输出目录的展示名（设置面板 / 结果提示用）。 */
    fun dirLabel(context: Context): String {
        val uri = Prefs.outputDir(context) ?: return context.getString(R.string.output_dir_default)
        if (!Prefs.hasWritePermission(context, uri)) return context.getString(R.string.output_dir_default)
        val saved = Prefs.outputDirLabel(context)
        if (!saved.isNullOrBlank()) return saved
        val id = android.provider.DocumentsContract.getTreeDocumentId(uri)
        val tail = id?.substringAfterLast(':')
        return if (tail.isNullOrBlank()) context.getString(R.string.output_dir_default) else tail
    }
}
