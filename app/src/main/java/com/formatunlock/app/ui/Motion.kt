package com.formatunlock.app.ui

import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.TimeInterpolator
import android.animation.ValueAnimator
import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.interpolator.view.animation.LinearOutSlowInInterpolator
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import com.formatunlock.app.R
import kotlin.math.abs
import kotlin.math.min

/**
 * v6.0 动画引擎 —— 布局动画相关代码全部重写，统一收在这里。
 *
 * v5 的问题（为什么必须重写）：
 *  1. 动画分散在 MainActivity / TaskRow / Chips / BaseTaskFragment 里，四套写法并存；
 *  2. 大量直接 `view.animate()`，没有统一时长/插值，没有取消保护，
 *     多个动画叠加在同一 view 上会互相打架（scale 被 alpha 的 animate 覆盖）；
 *  3. 入场动画靠 `alpha = 0f` 起步再 animate，一旦动画被打断（ViewPager2 预创建、
 *     Fragment 重建、主题切换 recreate）视图就永久停在 alpha=0 —— 这是 v4「界面不可用」
 *     的最大嫌疑点；
 *  4. PageTransformer 的 alpha 衰减没有兜底，首帧可能停在半透明。
 *
 * 这里的硬规则：
 *  - **任何入场动画都不从 alpha=0 起步**。先 alpha=0.01（不可见但已布局），
 *    并且在动画的每个关键节点用 [ensureVisible] 兜底；
 *  - 所有动画都走 [AnimatorSet]，统一时长与插值，统一 cancel；
 *  - PageTransformer 只做「相邻页」的衰减，当前页恒定不透明；
 *  - 每个 View 只记一个「当前动画」，新的先 cancel 旧的。
 */
object Motion {

    // ------------------------------------------------------------ 曲线

    val EASE_OUT: TimeInterpolator = LinearOutSlowInInterpolator()
    val EASE_IN_OUT: TimeInterpolator = FastOutSlowInInterpolator()
    val EASE_DECEL: TimeInterpolator = DecelerateInterpolator()
    val EASE_OVERSHOOT: TimeInterpolator = OvershootInterpolator(1.6f)

    const val D_FAST = 140L
    const val D_BASE = 240L
    const val D_SLOW = 380L
    const val D_SLOWER = 560L

    /** 列表入场时每一项的间隔（ms），超过上限后不再递增。 */
    const val STAGGER = 28L
    const val STAGGER_CAP = 260L

    // ------------------------------------------------------------ 基础工具

    private val running = HashMap<View, Animator>()

    /** 正在呼吸的 View → 它自己的循环任务。保证同一 View 只有一条呼吸链。 */
    private val breathing = HashMap<View, BreatheTask>()

    /** 记在 View 上的当前动画，保证同一 View 不会叠加两套动画。 */
    private fun track(view: View, anim: Animator) {
        running.remove(view)?.cancel()
        adopt(view, anim)
    }

    /**
     * 只接管、不 cancel 上一个动画。
     * 用在「上一个动画的 onAnimationEnd 里启动下一个动画」的链式场景 ——
     * 这时如果走 [track]，它开头的 `running.remove(view)?.cancel()` 会把刚启动的
     * 新动画（或者正在收尾的旧动画）cancel 掉，链就断了。
     */
    private fun adopt(view: View, anim: Animator) {
        running[view] = anim
        anim.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(a: Animator) = Unit
            override fun onAnimationCancel(a: Animator) = Unit
            override fun onAnimationRepeat(a: Animator) = Unit
            override fun onAnimationEnd(a: Animator) {
                if (running[view] === a) running.remove(view)
            }
        })
    }

    fun cancel(view: View) {
        running.remove(view)?.cancel()
        view.animate().cancel()
    }

    /** 动画被打断后的兜底：把 view 拉回「完全可见、无位移、无缩放」。 */
    fun ensureVisible(view: View) {
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.rotation = 0f
    }

    /** View 是否已经播过入场动画（避免 recreate / 主题切换时重播）。 */
    private fun entered(view: View): Boolean = view.getTag(R.id.tag_entered) as? Boolean ?: false

    private fun markEntered(view: View) {
        view.setTag(R.id.tag_entered, true)
    }

    fun dp(ctx: android.content.Context, v: Float): Float = ctx.resources.displayMetrics.density * v

    // ------------------------------------------------------------ 入场

    /**
     * 淡入 + 上浮。**不从 alpha=0 起步**：用 0.02 起步，动画被打断也基本可读，
     * 并在 onEnd / onCancel 里都调用 [ensureVisible]。
     */
    fun enter(view: View, delay: Long = 0L, dy: Float = dp(view.context, 12f)) {
        cancel(view)
        if (entered(view)) {
            ensureVisible(view)
            return
        }
        view.alpha = 0.02f
        view.translationY = dy
        val a = ObjectAnimator.ofFloat(view, View.ALPHA, 0.02f, 1f)
        val t = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, dy, 0f)
        val set = AnimatorSet().apply {
            playTogether(a, t)
            duration = D_BASE
            startDelay = delay
            interpolator = EASE_OUT
        }
        set.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
            override fun onAnimationEnd(animation: Animator) {
                ensureVisible(view)
                markEntered(view)
            }
        })
        track(view, set)
        set.start()
    }

    /** 缩放入场（主题卡片、图标盒）。 */
    fun popIn(view: View, delay: Long = 0L, from: Float = 0.86f) {
        cancel(view)
        if (entered(view)) {
            ensureVisible(view)
            return
        }
        view.alpha = 0.02f
        view.scaleX = from
        view.scaleY = from
        val a = ObjectAnimator.ofFloat(view, View.ALPHA, 0.02f, 1f)
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, from, 1f)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, from, 1f)
        val set = AnimatorSet().apply {
            playTogether(a, sx, sy)
            duration = D_SLOW
            startDelay = delay
            interpolator = EASE_OVERSHOOT
        }
        set.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
            override fun onAnimationEnd(animation: Animator) {
                ensureVisible(view)
                markEntered(view)
            }
        })
        track(view, set)
        set.start()
    }

    /** 整组入场：逐个错峰，最后一个不超过 [STAGGER_CAP]。 */
    fun enterGroup(views: List<View>, dy: Float = 12f) {
        views.forEachIndexed { i, v ->
            enter(v, (i * STAGGER).coerceAtMost(STAGGER_CAP), dp(v.context, dy))
        }
    }

    /**
     * 深度遍历一棵树，把带 `android:tag` 的直接子 View 逐个错峰入场。
     * 只处理「整页首次显示」，已入场过的子树跳过。
     */
    fun enterTree(root: View?, maxItems: Int = 40) {
        if (root == null) return
        val targets = ArrayList<View>()
        fun walk(v: View) {
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            } else if (!entered(v)) {
                targets.add(v)
            }
        }
        walk(root)
        targets.take(maxItems).forEachIndexed { i, v ->
            if (v.visibility == View.VISIBLE) enter(v, (i * STAGGER).coerceAtMost(STAGGER_CAP))
        }
    }

    // ------------------------------------------------------------ 状态反馈

    /** 数字/状态变化时的回弹。 */
    fun bump(view: View, peak: Float = 1.14f, duration: Long = D_BASE) {
        // 旧实现没有挂任何 listener：开头 cancel(view) 只取消不复位，前一条 bump 被
        // 打断时 scale 就冻结在中间值（setStat 在任务高频完成时会连续 bump）→ 数字
        // 永久偏大/偏小。现在 cancel + end 双保险都复位。
        cancel(view)
        ensureVisible(view)
        val up = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, peak).apply {
            this.duration = duration / 2
        }
        val upY = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, peak).apply {
            this.duration = duration / 2
        }
        val down = ObjectAnimator.ofFloat(view, View.SCALE_X, peak, 1f).apply {
            this.duration = duration / 2
        }
        val downY = ObjectAnimator.ofFloat(view, View.SCALE_Y, peak, 1f).apply {
            this.duration = duration / 2
        }
        val set = AnimatorSet().apply {
            play(up).with(upY)
            play(down).with(downY).after(up)
            interpolator = EASE_DECEL
        }
        set.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
            override fun onAnimationEnd(animation: Animator) = ensureVisible(view)
        })
        track(view, set)
        set.start()
    }

    /**
     * 交叉淡入淡出（文字换字、状态切换）。
     *
     * **必须支持 `out === in`（同一个 View 自己换字）** —— 所有 4 个调用点都是这种用法
     * （heroTitle / heroSub / hudStatus / TaskRow.status）。早期版本假定是两个 View，
     * 结果 `track(out, first)` 把 `first` 记到 out 上，`first` 结束时又 `track(in, second)`，
     * `track` 开头的 `running.remove(view)?.cancel()` 把 second 自己 cancel 掉 → 文字永久停在
     * alpha=0.02 且位移 8dp，界面上就是"标题不见了"。
     * 现在同一个 View 时走 [swapText] 单条 Animator 链：淡出 → onSwap → 淡入。
     */
    fun crossFade(
        out: View,
        `in`: View,
        duration: Long = D_BASE,
        onSwap: () -> Unit
    ) {
        if (out === `in`) {
            swapText(out, duration, onSwap)
            return
        }
        cancel(out)
        cancel(`in`)
        val fadeOut = ObjectAnimator.ofFloat(out, View.ALPHA, out.alpha, 0f).apply {
            this.duration = duration / 2
        }
        val rise = ObjectAnimator.ofFloat(out, View.TRANSLATION_Y, out.translationY, -dp(out.context, 6f)).apply {
            this.duration = duration / 2
        }
        val first = AnimatorSet().apply {
            playTogether(fadeOut, rise)
            interpolator = EASE_IN_OUT
        }
        first.addListener(object : Animator.AnimatorListener {
            // cancel() 会先 cancel 再 end，两条回调都会进来；用这个标志保证
            // onSwap 只跑一次、second 只启动一次（否则会留下一条没人跟踪的链）。
            private var swapped = false

            private fun swapOnce() {
                if (swapped) return
                swapped = true
                onSwap()
            }

            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            override fun onAnimationCancel(animation: Animator) {
                swapOnce()
                ensureVisible(out)
                ensureVisible(`in`)
            }

            override fun onAnimationEnd(animation: Animator) {
                swapOnce()
                `in`.alpha = 0.02f
                `in`.translationY = dp(`in`.context, 8f)
                val fadeIn = ObjectAnimator.ofFloat(`in`, View.ALPHA, 0.02f, 1f).apply {
                    this.duration = duration / 2
                }
                val settle = ObjectAnimator.ofFloat(`in`, View.TRANSLATION_Y, dp(`in`.context, 8f), 0f).apply {
                    this.duration = duration / 2 + 30L
                }
                val second = AnimatorSet().apply {
                    playTogether(fadeIn, settle)
                    interpolator = EASE_OUT
                }
                second.addListener(object : Animator.AnimatorListener {
                    override fun onAnimationStart(a: Animator) = Unit
                    override fun onAnimationRepeat(a: Animator) = Unit
                    override fun onAnimationCancel(a: Animator) = ensureVisible(`in`)
                    override fun onAnimationEnd(a: Animator) = ensureVisible(`in`)
                })
                adopt(`in`, second)
                second.start()
            }
        })
        track(out, first)
        first.start()
    }

    /**
     * 同一个 View 自己换字：淡出 + 上移 → 回调改文字 → 淡入 + 回落。
     * 全程只有一条动画链，不会被 [track] 自相 cancel。
     */
    private fun swapText(view: View, duration: Long, onSwap: () -> Unit) {
        cancel(view)
        val rise = dp(view.context, 5f)
        val fadeOut = ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0.04f).apply {
            this.duration = duration / 2
        }
        val up = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, view.translationY, -rise).apply {
            this.duration = duration / 2
        }
        val first = AnimatorSet().apply {
            playTogether(fadeOut, up)
            interpolator = EASE_IN_OUT
        }
        first.addListener(object : Animator.AnimatorListener {
            // ⚠️ Animator.cancel() 会「先 cancel 再 end」，两条回调都会进。
            // 必须用标志位保证 onSwap 只跑一次，否则切页被打断时文字会被写两遍。
            private var swapped = false
            private var cancelled = false
            private fun swapOnce() {
                if (swapped) return
                swapped = true
                onSwap()
            }

            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            override fun onAnimationCancel(animation: Animator) {
                // 被打断也要把文字换好并复位，绝不能停在半透明
                cancelled = true
                swapOnce()
                ensureVisible(view)
            }

            override fun onAnimationEnd(animation: Animator) {
                swapOnce()
                // cancel 路径已经 ensureVisible 过了，不要再把它拉回半透明重播
                if (cancelled) return
                view.alpha = 0.04f
                view.translationY = rise
                val fadeIn = ObjectAnimator.ofFloat(view, View.ALPHA, 0.04f, 1f).apply {
                    this.duration = duration / 2
                }
                val settle = ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, rise, 0f).apply {
                    this.duration = duration / 2 + 30L
                }
                val second = AnimatorSet().apply {
                    playTogether(fadeIn, settle)
                    interpolator = EASE_OUT
                }
                second.addListener(object : Animator.AnimatorListener {
                    override fun onAnimationStart(a: Animator) = Unit
                    override fun onAnimationRepeat(a: Animator) = Unit
                    override fun onAnimationCancel(a: Animator) = ensureVisible(view)
                    override fun onAnimationEnd(a: Animator) = ensureVisible(view)
                })
                // 关键：second 是在 first 的 onAnimationEnd 里启动的。必须用 adopt
                // （不 cancel 前一个），否则 track 开头的 cancel 会把 first 的收尾误伤。
                adopt(view, second)
                second.start()
            }
        })
        track(view, first)
        first.start()
    }

    /** 呼吸：无限循环，直到 [stopBreathe]。同一 View 重复调用会先停掉旧链。 */
    fun breathe(view: View, lo: Float = 0.28f, period: Long = 1240L): Runnable {
        breathing.remove(view)?.stop()
        // 自带复位：上一次 stopBreathe 把标记置成了 true，这里必须自己清掉，
        // 否则调用方漏写 setTag(false) 的话新链第一帧就直接 return（永远不呼吸）。
        view.setTag(R.id.tag_pressed, false)
        val task = BreatheTask(view, lo, period)
        breathing[view] = task
        task.run()
        return task
    }

    private class BreatheTask(
        private val view: View,
        private val lo: Float,
        private val period: Long
    ) : Runnable {

        @Volatile
        private var dead = false

        fun stop() {
            dead = true
            view.removeCallbacks(this)
        }

        override fun run() {
            if (dead || view.getTag(R.id.tag_pressed) == true) return
            val down = ObjectAnimator.ofFloat(view, View.ALPHA, 1f, lo).apply { duration = period / 2 }
            val up = ObjectAnimator.ofFloat(view, View.ALPHA, lo, 1f).apply { duration = period / 2 }
            val set = AnimatorSet().apply {
                play(down).before(up)
                interpolator = EASE_IN_OUT
            }
            set.addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(a: Animator) = Unit
                override fun onAnimationRepeat(a: Animator) = Unit
                override fun onAnimationCancel(a: Animator) = Unit
                override fun onAnimationEnd(a: Animator) {
                    if (dead || view.getTag(R.id.tag_pressed) == true) return
                    view.postDelayed(this@BreatheTask, 60L)
                }
            })
            // 链式：这一条结束才排下一条，所以用 adopt 不 cancel
            adopt(view, set)
            set.start()
        }
    }

    fun stopBreathe(view: View) {
        view.setTag(R.id.tag_pressed, true)
        breathing.remove(view)?.stop()
        cancel(view)
        view.alpha = 1f
    }

    /** 按压反馈：加到任何可点 View 上。 */
    fun attachPress(view: View, depth: Float = 0.955f) {
        view.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    pressAnim(v)?.cancel()
                    v.animate().cancel()
                    v.animate().scaleX(depth).scaleY(depth).setDuration(D_FAST)
                        .setInterpolator(EASE_DECEL).start()
                    trackPress(v, v.animate())
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL -> {
                    pressAnim(v)?.cancel()
                    v.animate().cancel()
                    v.animate().scaleX(1f).scaleY(1f).setDuration(D_BASE)
                        .setInterpolator(EASE_OVERSHOOT).start()
                    trackPress(v, v.animate())
                }
            }
            false
        }
    }

    private fun pressAnim(v: View): ViewPropertyAnimator? = v.getTag(R.id.tag_pressed_anim) as? ViewPropertyAnimator

    private fun trackPress(v: View, anim: ViewPropertyAnimator) {
        v.setTag(R.id.tag_pressed_anim, anim)
    }

    /** 取消一个 View 上所有动画（含按压用的 ViewPropertyAnimator），并复位。 */
    fun cancelAll(view: View) {
        pressAnim(view)?.cancel()
        view.setTag(R.id.tag_pressed_anim, null)
        cancel(view)
    }

    // ------------------------------------------------------------ 列表增删

    /** 移除一行：先收窄淡出，再回调。 */
    fun exitThen(view: View, onDone: () -> Unit) {
        cancel(view)
        val a = ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0f)
        val sx = ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, 0.94f)
        val sy = ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, 0.94f)
        val set = AnimatorSet().apply {
            playTogether(a, sx, sy)
            duration = D_FAST
            interpolator = EASE_IN_OUT
        }
        set.addListener(object : Animator.AnimatorListener {
            override fun onAnimationStart(animation: Animator) = Unit
            override fun onAnimationRepeat(animation: Animator) = Unit
            // ⚠️ 只在 onAnimationEnd 里调 onDone。旧实现 cancel 和 end 都调，而
            // Animator.cancel() 会「先 cancel 再 end」，回调必然跑两遍
            // （BaseTaskFragment 里会重复 refreshActions）。
            override fun onAnimationCancel(animation: Animator) = Unit
            override fun onAnimationEnd(animation: Animator) = onDone()
        })
        track(view, set)
        set.start()
    }

    /** 可见性切换（带淡入/淡出）。 */
    fun toggle(view: View?, visible: Boolean, fade: Boolean = true) {
        if (view == null) return
        if (!fade) {
            view.visibility = if (visible) View.VISIBLE else View.GONE
            return
        }
        if (visible) {
            if (view.visibility == View.VISIBLE && view.alpha >= 0.99f) return
            view.visibility = View.VISIBLE
            cancel(view)
            view.alpha = 0.02f
            val a = ObjectAnimator.ofFloat(view, View.ALPHA, 0.02f, 1f).apply { duration = D_FAST }
            a.addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) = Unit
                override fun onAnimationRepeat(animation: Animator) = Unit
                override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
                override fun onAnimationEnd(animation: Animator) = ensureVisible(view)
            })
            track(view, a)
            a.start()
        } else {
            if (view.visibility != View.VISIBLE) return
            cancel(view)
            val a = ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0f).apply { duration = D_FAST }
            a.addListener(object : Animator.AnimatorListener {
                override fun onAnimationStart(animation: Animator) = Unit
                override fun onAnimationRepeat(animation: Animator) = Unit
                override fun onAnimationCancel(animation: Animator) {
                    view.visibility = View.GONE
                    view.alpha = 1f
                }

                override fun onAnimationEnd(animation: Animator) {
                    view.visibility = View.GONE
                    view.alpha = 1f
                }
            })
            track(view, a)
            a.start()
        }
    }

    // ------------------------------------------------------------ 进度

    /** 进度条平滑推进（不会倒退，除非新值更小）。 */
    fun progress(bar: android.widget.ProgressBar, to: Int, duration: Long = D_BASE) {
        val from = bar.progress
        if (from == to) return
        val v = ValueAnimator.ofInt(from, to).apply {
            this.duration = duration
            interpolator = EASE_OUT
        }
        v.addUpdateListener { bar.progress = it.animatedValue as Int }
        track(bar, v)
        v.start()
    }

    // ------------------------------------------------------------ ViewPager2

    /**
     * 切页变换。
     *  - 当前页（|position| < 0.001）恒定 alpha=1 / scale=1，不做任何衰减；
     *  - 相邻页只衰减到 0.55（保留可读性），并做轻微视差；
     *  - 不再使用 translationX 参与缩放的耦合，避免首帧算错。
     */
    fun pageTransformer(): ViewPager2.PageTransformer = ViewPager2.PageTransformer { page, position ->
        val a = abs(position)
        if (a < 0.001f) {
            page.alpha = 1f
            page.scaleX = 1f
            page.scaleY = 1f
            page.translationX = 0f
            return@PageTransformer
        }
        val k = min(1f, a)
        page.alpha = 1f - 0.45f * k
        page.scaleY = 1f - 0.08f * k
        page.scaleX = 1f - 0.05f * k
        page.translationX = page.width * -0.06f * position
    }

    /**
     * 当前页归位兜底：把 pager 里第 position 个子 View 拉回标准状态。
     *
     * ⚠️ 不能用 `host.getChildAt(position)` —— ViewPager2 的宿主是 RecyclerView，
     * 子 View 下标是「当前可见的哪几个」而不是 adapter position。
     * offscreenPageLimit=1 时最多同时存在 3 个子 View，第 4、5 页取到的是 null，
     * 归位会被静默跳过。改为遍历所有子 View 找「绑定了该 position」的那个。
     */
    fun settlePage(pager: ViewPager2, position: Int) {
        val host = pager.getChildAt(0) as? RecyclerView ?: return
        for (i in 0 until host.childCount) {
            val page = host.getChildAt(i) ?: continue
            if (host.getChildAdapterPosition(page) != position) continue
            cancel(page)
            ensureVisible(page)
            return
        }
    }

    /** 整个 pager 复位（主题切换 / 重建后调用）。 */
    fun settleAll(pager: ViewPager2) {
        val host = pager.getChildAt(0) as? ViewGroup ?: return
        for (i in 0 until host.childCount) {
            val page = host.getChildAt(i) ?: continue
            cancel(page)
            ensureVisible(page)
        }
    }

    /** 首次布局后把「当前页」拉回标准状态，避免首帧停在半透明。 */
    fun settleOnLayout(pager: ViewPager2, position: Int) {
        // ⚠️ 旧实现挂的是一个常驻 OnLayoutChangeListener：pager 每次 layout 都会
        // settleAll → 对每页 cancel() + ensureVisible()，把正在播的 enter/bump 全部掐掉。
        // 改成一次性：跑完立刻把自己摘掉。
        pager.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            private var done = false
            override fun onLayoutChange(
                v: View, l: Int, t: Int, r: Int, b: Int,
                ol: Int, ot: Int, or: Int, ob: Int
            ) {
                if (done) return
                done = true
                v.removeOnLayoutChangeListener(this)
                settleAll(pager)
            }
        })
        settlePage(pager, position)
    }

    /**
     * 清空全部静态引用。Activity.onDestroy 里必须调：
     * [running] 与 [breathing] 是 object 级 HashMap，强引用 View；主题切换 recreate()
     * 之后旧 Activity 的整棵 View 树会被这两个 Map 钉住不回收。
     */
    fun clearAll() {
        breathing.values.toList().forEach { it.stop() }
        breathing.clear()
        running.values.toList().forEach { runCatching { it.cancel() } }
        running.clear()
    }

    /** 可见区域判断（用于「滚到可见处再播入场」）。 */
    fun isVisibleIn(parent: View, child: View): Boolean {
        val p = Rect()
        val c = Rect()
        parent.getGlobalVisibleRect(p)
        child.getGlobalVisibleRect(c)
        return Rect.intersects(p, c)
    }
}
