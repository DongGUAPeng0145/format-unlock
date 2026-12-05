package com.formatunlock.app.util

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import com.formatunlock.app.unlock.KgmDecryptor
import com.formatunlock.app.unlock.NcmDecryptor
import java.io.FileInputStream
import java.util.concurrent.atomic.AtomicBoolean

/**
 * v7.0 加密歌曲自动扫描引擎。
 *
 * ## 为什么不能只查 MediaStore.Audio
 * `.ncm` / `.qmc*` / `.mflac` / `.kgm` 这些扩展名**没有对应的 MIME 类型**，
 * 系统 MediaScanner 不会把它们登记成 `MEDIA_TYPE_AUDIO`，
 * 所以 `MediaStore.Audio.Media.EXTERNAL_CONTENT_URI` 里基本查不到它们。
 * 必须查 [MediaStore.Files] 全表再按扩展名过滤。
 *
 * ## 三级筛选（先便宜后贵）
 *  1. 扩展名白名单 —— 纯字符串比较，过滤掉 99% 的文件；
 *  2. 最小体积（[Prefs.scanMinSizeKb]）—— 排除缓存碎片与空文件；
 *  3. 魔数校验 —— 读文件头 16 字节确认真的是加密容器，
 *     把「扩展名对但内容不是」的假阳性剔掉，并给出准确的格式标签。
 *
 * QMC 系列是唯一例外：它是**直接加密音频数据**、没有容器头，
 * 魔数校验无法判定（密文头看起来像随机字节），因此只凭扩展名认定。
 *
 * ## 线程模型
 * [scan] 是**阻塞**方法，必须在后台线程调用；内部不创建线程池，
 * 由调用方决定并发（首页启动时用一个 daemon 线程即可）。
 * [cancel] 可从任意线程调用，扫描会在下一行立即退出。
 */
object LockedScanner {

    // ── 数据模型 ────────────────────────────────────────────

    /** 加密方案。 [exts] 是该方案的所有已知扩展名（小写，不含点）。 */
    enum class Scheme(val label: String, val vendor: String, val exts: Set<String>) {
        NCM("NCM", "网易云音乐", setOf("ncm")),
        KGM("KGM", "酷狗音乐", setOf("kgm", "kgma")),
        VPR("VPR", "酷狗音乐", setOf("vpr")),
        QMC("QMC", "QQ音乐", setOf(
            "qmc", "qmc0", "qmc1", "qmc2", "qmc3", "qmc4", "qmc5", "qmc6", "qmc7", "qmc8",
            "qmcogg", "qmcflac", "mflac", "mflac0", "mgg", "mgg0", "mgg1", "mggl",
            "tkm", "bkcmp3",
        )),
        UNKNOWN("未知", "未知来源", emptySet()),
        ;

        companion object {
            // `buildMap` 的 lambda 接收者是 MutableMap，这里的 `entries` 会被解析成 map 的
            // entries 而不是枚举的 entries —— 必须写全 `Scheme.entries`。
            private val byExt: Map<String, Scheme> = buildMap {
                Scheme.entries.forEach { s -> s.exts.forEach { put(it, s) } }
            }

            fun ofExtension(ext: String): Scheme = byExt[ext.lowercase()] ?: UNKNOWN
        }
    }

    data class Item(
        val uri: Uri,
        val name: String,
        val size: Long,
        /** 最后修改时间（毫秒）。 */
        val modified: Long,
        val scheme: Scheme,
        /** 所在目录的显示名（截断过的），便于用户辨认来源。 */
        val folder: String,
        /** 相对上次扫描是否是新增的。 */
        val isNew: Boolean = false,
    ) {
        val ext: String get() = name.substringAfterLast('.', "").lowercase()
    }

    data class Result(
        val items: List<Item>,
        /** 扫描到的总行数（用于展示「已检查 N 个文件」）。 */
        val scanned: Int,
        val elapsedMs: Long,
        val canceled: Boolean,
        val error: String? = null,
    ) {
        val count: Int get() = items.size
        val totalBytes: Long get() = items.sumOf { it.size }
        val byScheme: Map<Scheme, List<Item>> get() = items.groupBy { it.scheme }
    }

    // ── 取消 ────────────────────────────────────────────────

    private val canceled = AtomicBoolean(false)

    fun cancel() = canceled.set(true)

    fun resetCancel() = canceled.set(false)

    private fun isCanceled(): Boolean = canceled.get()

    // ── 缓存（首页直接读，避免每次 onResume 重扫）────────────

    @Volatile
    var cache: Result? = null
        private set

    fun invalidate() {
        cache = null
    }

    // ── 扫描 ────────────────────────────────────────────────

    /**
     * 扫描全部外部存储里的加密歌曲。
     *
     * @param onProgress (已检查行数, 当前文件名) —— 在扫描线程同步回调
     * @return 按修改时间倒序（最新在前）的结果
     */
    fun scan(
        context: Context,
        onProgress: ((Int, String) -> Unit)? = null,
    ): Result {
        val t0 = System.currentTimeMillis()
        canceled.set(false)
        val since = Prefs.lastLockedScanAt(context)
        val minBytes = Prefs.scanMinSizeKb(context).toLong() * 1024L
        val found = LinkedHashMap<String, Item>()
        var scanned = 0
        var error: String? = null

        try {
            val filesUri = MediaStore.Files.getContentUri("external")
            val proj = arrayOf(
                MediaStore.Files.FileColumns._ID,
                MediaStore.Files.FileColumns.DISPLAY_NAME,
                MediaStore.Files.FileColumns.SIZE,
                MediaStore.Files.FileColumns.DATE_MODIFIED,
                MediaStore.Files.FileColumns.MEDIA_TYPE,
            )
            // 只取「音频」与「未分类」两类：加密文件落在后者，
            // 顺带也能覆盖被系统误判成音频的少数情况。
            val sel = "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ? OR " +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE} = ?"
            val args = arrayOf(
                MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO.toString(),
                MediaStore.Files.FileColumns.MEDIA_TYPE_NONE.toString(),
            )
            val order = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"

            context.contentResolver.query(filesUri, proj, sel, args, order)?.use { c ->
                val idIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
                val nameIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
                val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
                val dateIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_MODIFIED)
                val relIdx = c.getColumnIndex(MediaStore.Files.FileColumns.RELATIVE_PATH)

                while (c.moveToNext()) {
                    if (isCanceled()) break
                    scanned++
                    val name = c.getString(nameIdx) ?: continue
                    if (scanned % 64 == 0) onProgress?.invoke(scanned, name)

                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (ext.isEmpty()) continue
                    val scheme = Scheme.ofExtension(ext)
                    if (scheme == Scheme.UNKNOWN) continue

                    val size = c.getLong(sizeIdx)
                    if (size < minBytes) continue

                    val id = c.getLong(idIdx)
                    val uri = ContentUris.withAppendedId(filesUri, id)
                    if (found.containsKey(uri.toString())) continue

                    val modified = c.getLong(dateIdx) * 1000L
                    val folder = if (relIdx >= 0) {
                        c.getString(relIdx)?.trimEnd('/')?.substringAfterLast('/').orEmpty()
                    } else ""

                    // 第 3 级：魔数校验。QMC 没有容器头，跳过。
                    if (scheme != Scheme.QMC) {
                        val head = readHead(context, uri, 16)
                        val verified = when (scheme) {
                            Scheme.NCM -> head.size >= 8 &&
                                String(head, 0, 8, Charsets.US_ASCII) == "CTENFDAM"
                            Scheme.KGM -> head.size >= 16 &&
                                head.copyOfRange(0, 16).contentEquals(KgmDecryptor.KGM_HEADER)
                            Scheme.VPR -> head.size >= 16 &&
                                head.copyOfRange(0, 16).contentEquals(KgmDecryptor.VPR_HEADER)
                            else -> true
                        }
                        if (!verified) continue
                    }

                    found[uri.toString()] = Item(
                        uri = uri,
                        name = name,
                        size = size,
                        modified = modified,
                        scheme = scheme,
                        folder = folder,
                        isNew = modified > since,
                    )
                }
            }
        } catch (t: Throwable) {
            error = t.message ?: t.javaClass.simpleName
        }

        val items = found.values.sortedByDescending { it.modified }
        val result = Result(
            items = items,
            scanned = scanned,
            elapsedMs = System.currentTimeMillis() - t0,
            canceled = isCanceled(),
            error = error,
        )
        if (!result.canceled && error == null) {
            cache = result
            Prefs.setLastLockedScanAt(context, System.currentTimeMillis())
        }
        return result
    }

    /** 读文件头 [len] 字节；打不开返回空数组（调用方按「校验不通过」处理）。 */
    private fun readHead(context: Context, uri: Uri, len: Int): ByteArray = runCatching {
        val pfd = context.contentResolver.openFileDescriptor(uri, "r") ?: return@runCatching ByteArray(0)
        pfd.use {
            val buf = ByteArray(len)
            var off = 0
            FileInputStream(it.fileDescriptor).use { fis ->
                while (off < len) {
                    val n = fis.read(buf, off, len - off)
                    if (n <= 0) break
                    off += n
                }
            }
            if (off == len) buf else buf.copyOf(off)
        }
    }.getOrDefault(ByteArray(0))

    // ── 统计 ────────────────────────────────────────────────

    fun humanSize(bytes: Long): String = OutputRegistry.humanSize(bytes)
}
