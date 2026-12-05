package com.formatunlock.app.ui

import com.formatunlock.app.R
import com.formatunlock.app.task.TaskHub

/**
 * 五个页面的元信息（标题、副标题、底部指示器短名、任务分组）。
 * 集中定义，保证 ViewPager2 的页序与底部指示器完全一致。
 *
 * 注意：v2.1 起页面切换**只允许左右滑动**，这里不再有菜单 id 映射。
 */
object AppPages {

    const val COUNT = 5

    const val UNLOCK = 0
    const val IMAGE = 1
    const val AUDIO = 2
    const val VIDEO = 3
    const val OCR = 4

    fun titleRes(index: Int): Int = when (index) {
        IMAGE -> R.string.hero_image_title
        AUDIO -> R.string.hero_audio_title
        VIDEO -> R.string.hero_video_title
        OCR -> R.string.hero_ocr_title
        else -> R.string.hero_unlock_title
    }

    fun subRes(index: Int): Int = when (index) {
        IMAGE -> R.string.hero_image_sub
        AUDIO -> R.string.hero_audio_sub
        VIDEO -> R.string.hero_video_sub
        OCR -> R.string.hero_ocr_sub
        else -> R.string.hero_unlock_sub
    }

    /** 底部指示器上的短名。 */
    fun tabRes(index: Int): Int = when (index) {
        IMAGE -> R.string.tab_image
        AUDIO -> R.string.tab_audio
        VIDEO -> R.string.tab_video
        OCR -> R.string.tab_ocr
        else -> R.string.tab_unlock
    }

    /** 页内任务卡图标。 */
    fun iconRes(index: Int): Int = when (index) {
        IMAGE -> R.drawable.ic_image
        AUDIO -> R.drawable.ic_audio
        VIDEO -> R.drawable.ic_video
        OCR -> R.drawable.ic_scan_doc
        else -> R.drawable.ic_music
    }

    fun groupOf(index: Int): String = when (index) {
        IMAGE -> TaskHub.GROUP_IMAGE
        AUDIO -> TaskHub.GROUP_AUDIO
        VIDEO -> TaskHub.GROUP_VIDEO
        OCR -> TaskHub.GROUP_OCR
        else -> TaskHub.GROUP_UNLOCK
    }
}
