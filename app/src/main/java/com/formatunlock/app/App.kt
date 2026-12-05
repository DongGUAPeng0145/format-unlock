package com.formatunlock.app

import android.app.Application
import com.formatunlock.app.task.TaskHub
import com.formatunlock.app.ui.AppPages
import com.formatunlock.app.util.HistoryStore
import com.formatunlock.app.util.OutputRegistry

/**
 * 应用入口：装崩溃自留证据 + 挂任务终态钩子。
 *
 * 钩子的作用：任务一旦落到终态（成功 / 失败 / 取消），立刻
 *  - 成功 → 登记到 [OutputRegistry]（输出管理页据此提供打开 / 分享 / 重命名 / 删除）；
 *  - 任何终态 → 写一条 [HistoryStore]（历史页按天分组查看）。
 *
 * 这样四个页面都不用各自改代码去记产出，逻辑只在一处。
 */
class App : Application() {

    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        TaskHub.setFinishedHook { task -> onTaskFinished(task) }
    }

    private fun onTaskFinished(task: TaskHub.Task) {
        val ctx = applicationContext
        val page = when (task.group) {
            TaskHub.GROUP_IMAGE -> AppPages.IMAGE
            TaskHub.GROUP_AUDIO -> AppPages.AUDIO
            TaskHub.GROUP_VIDEO -> AppPages.VIDEO
            TaskHub.GROUP_OCR -> AppPages.OCR
            else -> AppPages.UNLOCK
        }
        if (task.state == TaskHub.State.OK) {
            runCatching {
                OutputRegistry.record(ctx, task.outUri, task.outName.ifBlank { task.displayName }, page)
            }
        }
        runCatching {
            HistoryStore.record(
                context = ctx,
                name = task.displayName,
                ok = task.state == TaskHub.State.OK,
                outName = task.outName,
                page = page,
                message = when (task.state) {
                    TaskHub.State.OK -> ""
                    TaskHub.State.ERROR -> task.message
                    else -> "cancelled"
                }
            )
        }
    }
}
