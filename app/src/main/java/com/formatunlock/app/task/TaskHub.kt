package com.formatunlock.app.task

import android.content.Context
import com.formatunlock.app.util.Prefs
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * 全局任务引擎：解密 / 图片 / 音频 / 视频四个页面共用同一个可调线程池。
 *
 * 设计要点：
 *  - 池大小 1..CPU 数，取自设置，改完立即生效（旧池 shutdown，新任务进新池）；
 *  - 任务先 create（排队中）再 start（真正投递），用户可以选完文件再统一开始；
 *  - 每个任务带进度、状态、错误信息，UI 通过监听器增量刷新；
 *  - 支持取消单个任务（AbortSignal + 外部 cancel hook）与按组取消。
 */
object TaskHub {

    const val GROUP_UNLOCK = "unlock"
    const val GROUP_IMAGE = "image"
    const val GROUP_AUDIO = "audio"
    const val GROUP_VIDEO = "video"
    const val GROUP_OCR = "ocr"

    enum class State { WAITING, RUNNING, OK, ERROR, CANCELED }

    enum class Kind { UNLOCK, IMAGE, AUDIO, VIDEO, OCR }

    /** 任务内可轮询的取消信号（不依赖 Thread.interrupted，避免吃掉标志位）。 */
    class AbortSignal {
        @Volatile private var aborted = false
        fun abort() { aborted = true }
        fun isAborted(): Boolean = aborted
        fun throwIfAborted() { if (aborted) throw CanceledException() }
    }

    class CanceledException : RuntimeException("已取消")

    class Outcome(
        val ok: Boolean,
        val message: String = "",
        val detail: String = "",
        val outName: String = "",
        val outUri: android.net.Uri? = null
    )

    class Task(
        val id: Long,
        val group: String,
        val displayName: String,
        val kind: Kind,
        internal val runner: (Task, AbortSignal) -> Outcome
    ) {
        @Volatile var state: State = State.WAITING
        @Volatile var progress: Int = 0
        @Volatile var message: String = ""
        @Volatile var detail: String = ""
        @Volatile var outName: String = ""
        /** 成功产出的最终 Uri（拿不到时为 null），供输出管理页登记。 */
        @Volatile var outUri: android.net.Uri? = null
        @Volatile internal var dispatched: Boolean = false
        val signal = AbortSignal()

        val isFinished: Boolean
            get() = state == State.OK || state == State.ERROR || state == State.CANCELED
    }

    interface Listener {
        fun onTaskChanged(task: Task)
        fun onQueueChanged(group: String)
    }

    private val nextId = AtomicInteger(1)
    private val allTasks = ConcurrentHashMap<Long, Task>()
    private val listeners: MutableList<Listener> = Collections.synchronizedList(mutableListOf())
    private val cancelHooks = ConcurrentHashMap<Long, () -> Unit>()

    @Volatile private var pool: ThreadPoolExecutor? = null
    @Volatile private var poolSize = 0
    private val threadSeq = AtomicInteger(1)

    /** 任务落到终态时回调（写输出登记 / 历史），由 Application 启动时注入。 */
    @Volatile private var onFinished: ((Task) -> Unit)? = null

    fun setFinishedHook(hook: (Task) -> Unit) { onFinished = hook }

    private fun fireFinished(task: Task) {
        val h = onFinished ?: return
        runCatching { h(task) }
    }

    fun init(context: Context) = ensurePool(Prefs.concurrency(context))

    fun refreshPool(context: Context) = ensurePool(Prefs.concurrency(context))

    private fun ensurePool(size: Int) {
        val n = size.coerceIn(1, 8)
        if (pool?.isShutdown == false && poolSize == n) return
        synchronized(this) {
            if (pool?.isShutdown == false && poolSize == n) return
            val old = pool
            pool = ThreadPoolExecutor(
                n, n, 20L, TimeUnit.SECONDS,
                LinkedBlockingQueue(),
                { r -> Thread(r, "task-hub-${threadSeq.getAndIncrement()}").apply { isDaemon = true } }
            ).apply { allowCoreThreadTimeOut(true) }
            poolSize = n
            old?.shutdown()
        }
    }

    // ------------------------------------------------------------- 监听

    fun addListener(l: Listener) { if (!listeners.contains(l)) listeners.add(l) }

    fun removeListener(l: Listener) { listeners.remove(l) }

    private inline fun forEachListener(block: (Listener) -> Unit) {
        val snapshot = synchronized(listeners) { listeners.toList() }
        snapshot.forEach { runCatching { block(it) } }
    }

    private fun notifyTask(t: Task) = forEachListener { it.onTaskChanged(t) }

    private fun notifyQueue(group: String) = forEachListener { it.onQueueChanged(group) }

    // ------------------------------------------------------------- 入队

    /** 只建任务，不投递（状态=排队中）。 */
    fun create(
        group: String,
        displayName: String,
        kind: Kind,
        runner: (Task, AbortSignal) -> Outcome
    ): Task {
        val task = Task(nextId.getAndIncrement().toLong(), group, displayName, kind, runner)
        allTasks[task.id] = task
        notifyTask(task)
        notifyQueue(group)
        return task
    }

    /** 投递一个已创建的任务。 */
    fun start(context: Context, task: Task) {
        if (task.dispatched) return
        if (task.state == State.CANCELED) return
        task.dispatched = true
        ensurePool(Prefs.concurrency(context))
        val p = pool
        if (p == null || p.isShutdown) {
            runTask(task)
            return
        }
        runCatching { p.execute { runTask(task) } }
            .onFailure {
                task.state = State.ERROR
                task.message = it.message ?: "无法启动任务"
                notifyTask(task)
                notifyQueue(task.group)
            }
    }

    /** 投递某组所有还没投递的任务。 */
    fun startGroup(context: Context, group: String) {
        tasks(group).filter { !it.dispatched && !it.isFinished }.forEach { start(context, it) }
    }

    /** 建任务 + 立刻投递。 */
    fun submit(
        context: Context,
        group: String,
        displayName: String,
        kind: Kind,
        runner: (Task, AbortSignal) -> Outcome
    ): Task {
        val t = create(group, displayName, kind, runner)
        start(context, t)
        return t
    }

    private fun runTask(task: Task) {
        if (task.signal.isAborted()) {
            task.state = State.CANCELED
            notifyTask(task)
            notifyQueue(task.group)
            return
        }
        task.state = State.RUNNING
        task.progress = 0
        task.message = ""
        notifyTask(task)
        notifyQueue(task.group)
        try {
            val outcome = task.runner(task, task.signal)
            when {
                task.signal.isAborted() -> task.state = State.CANCELED
                outcome.ok -> {
                    task.state = State.OK
                    task.progress = 100
                    task.outName = outcome.outName
                    task.outUri = outcome.outUri
                    if (outcome.message.isNotEmpty()) task.message = outcome.message
                }
                else -> {
                    task.state = State.ERROR
                    task.message = outcome.message.ifBlank { "处理失败" }
                    task.detail = outcome.detail
                }
            }
        } catch (ce: CanceledException) {
            task.state = State.CANCELED
        } catch (ie: InterruptedException) {
            task.state = State.CANCELED
            Thread.currentThread().interrupt()
        } catch (e: Throwable) {
            if (task.signal.isAborted()) {
                task.state = State.CANCELED
            } else {
                task.state = State.ERROR
                task.message = e.message ?: e.javaClass.simpleName
            }
        } finally {
            cancelHooks.remove(task.id)
            if (task.isFinished) fireFinished(task)
            notifyTask(task)
            notifyQueue(task.group)
        }
    }

    // ------------------------------------------------------------- 进度

    fun progress(task: Task, percent: Int, message: String? = null) {
        val p = percent.coerceIn(0, 100)
        // 百分比没变且没有新文案时不打扰 UI（ffmpeg 回调很密集）
        if (p == task.progress && (message == null || message == task.message)) return
        task.progress = p
        if (message != null) task.message = message
        notifyTask(task)
    }

    // ------------------------------------------------------------- 取消

    fun cancel(task: Task) {
        if (task.state == State.WAITING) {
            task.signal.abort()
            task.dispatched = true
            task.state = State.CANCELED
            notifyTask(task)
            notifyQueue(task.group)
            return
        }
        if (task.state == State.RUNNING) {
            task.signal.abort()
            cancelHooks.remove(task.id)?.let { runCatching { it() } }
        }
    }

    fun cancelGroup(group: String) {
        tasks(group).forEach { if (!it.isFinished) cancel(it) }
    }

    fun remove(task: Task) {
        cancel(task)
        allTasks.remove(task.id)
        cancelHooks.remove(task.id)
        notifyQueue(task.group)
    }

    fun clearGroup(group: String) {
        tasks(group).forEach { t ->
            cancel(t)
            allTasks.remove(t.id)
            cancelHooks.remove(t.id)
        }
        notifyQueue(group)
    }

    fun registerCancelHook(task: Task, hook: () -> Unit) {
        cancelHooks[task.id] = hook
        if (task.signal.isAborted()) runCatching { hook() }
    }

    // ------------------------------------------------------------- 查询

    fun tasks(group: String): List<Task> =
        allTasks.values.filter { it.group == group }.sortedBy { it.id }

    fun isBusy(group: String): Boolean = allTasks.values.any {
        it.group == group && (it.state == State.WAITING || it.state == State.RUNNING)
    }

    fun stats(group: String): Stats = statsOf { it.group == group }

    fun globalStats(): Stats = statsOf { true }

    private inline fun statsOf(filter: (Task) -> Boolean): Stats {
        var w = 0; var r = 0; var o = 0; var e = 0; var c = 0
        allTasks.values.filter { filter(it) }.forEach {
            when (it.state) {
                State.WAITING -> w++
                State.RUNNING -> r++
                State.OK -> o++
                State.ERROR -> e++
                State.CANCELED -> c++
            }
        }
        return Stats(w, r, o, e, c)
    }

    class Stats(
        val waiting: Int, val running: Int, val ok: Int, val error: Int, val canceled: Int
    ) {
        val total: Int get() = waiting + running + ok + error + canceled
        val finished: Int get() = ok + error + canceled
    }
}
