package com.formatunlock.app.util

import com.formatunlock.app.R

/**
 * 功能页标识（纯常量，无任何 UI 依赖）。
 *
 * 三个 Store（[OutputRegistry] / [HistoryStore] / [PresetStore]）都用 **Int** 当 page，
 * 所以这里给每个功能一个稳定的小整数，持久化数据里存的就是它 —— 以后加新功能
 * 只要在末尾追加，绝不复用旧值（否则老记录会串页）。
 */
object Pages {

    const val UNLOCK = 0
    const val IMAGE = 1
    const val AUDIO = 2
    const val VIDEO = 3
    const val OCR = 4

    /** 把 [com.formatunlock.app.task.TaskHub] 的 group 名映射成 page。 */
    fun ofGroup(group: String): Int = when (group) {
        "image" -> IMAGE
        "audio" -> AUDIO
        "video" -> VIDEO
        "ocr" -> OCR
        else -> UNLOCK
    }

    /** 反向：page → group（预设回填时用）。 */
    fun toGroup(page: Int): String = when (page) {
        IMAGE -> "image"
        AUDIO -> "audio"
        VIDEO -> "video"
        OCR -> "ocr"
        else -> "unlock"
    }

    fun titleRes(page: Int): Int = when (page) {
        IMAGE -> R.string.tab_image
        AUDIO -> R.string.tab_audio
        VIDEO -> R.string.tab_video
        OCR -> R.string.tab_ocr
        else -> R.string.tab_unlock
    }

    fun iconRes(page: Int): Int = when (page) {
        IMAGE -> R.drawable.ic_image
        AUDIO -> R.drawable.ic_audio
        VIDEO -> R.drawable.ic_video
        OCR -> R.drawable.ic_scan_doc
        else -> R.drawable.ic_music
    }
}
