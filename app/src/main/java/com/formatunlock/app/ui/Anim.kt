package com.formatunlock.app.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.view.View
import android.view.ViewGroup
import android.view.ViewPropertyAnimator
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.interpolator.view.animation.FastOutSlowInInterpolator
import androidx.viewpager2.widget.ViewPager2
import com.formatunlock.app.R

/**
 * v7.0 动画引擎（全部重写）。
 *
 * ## 与 v6 的差别（为什么要重写）
 * v6 的 Motion 有三个「静默失败」缺陷，都不会崩、也不会报错，只是动画看起来
 * 永远不动或元素永远消失 —— 没有模拟器的情况下极难定位：
 *
 *  1. **crossFade 假定两个不同 View**。实际 4 个调用点全部是 `out === in`
 *     （同一控件换文字），旧实现「先淡出 out、再淡入 in」导致第二次启动时
 *     把第一次的动画 cancel 掉，文字永久停在 alpha=0.02 + 上移 8dp。
 *     → 新实现 [crossFadeText] 专门处理「同控件换内容」：单条链、cancel 也保证内容写上。
 *  2. **breathe 无限循环会叠加**。每次调用都 new 一个 Runnable，旧链不停，
 *     多个循环同时改 alpha 会互相打架。→ 新实现用 [R.id.tag_breathe_task] 存唯一任务，
 *     重入时先停旧的。
 *  3. **动画「入链」和「取消」耦合**。v6 的 track() 一律先 cancel 旧动画，
 *     链式动画（淡出 → 换字 → 淡入）第二段会杀掉第一段的收尾回调。
 *     → 新实现明确区分 [adopt]（只记录）与 [cancel]（取消并清理）。
 *
 * ## 铁律（违反会让元素永久不可见）
 *  - 任何入场动画的 alpha 起点**不能是 0f**：若动画在第一帧前被 cancel
 *    （页面快速滑动、Activity 重建），控件会永久停在 alpha=0。起点一律用 [ALPHA_MIN]，
 *    且 onCancel / onEnd **都**调用 [ensureVisible]。
 *  - 动画不改变尺寸、不参与测量：只用 alpha / translationX / translationY / scale，
 *    绝不用 LayoutParams 动画（那会触发 requestLayout，滚动时卡顿）。
 *  - 每个 View 同时最多一个「入场」动画 + 一个「按压」动画，互不干扰
 *    （分别存在 tag_anim / tag_pressed_anim）。
 */
object Anim {

    /** 入场 alpha 起点：故意不是 0，防止动画被取消后控件永久消失。 */
    const val ALPHA_MIN = 0.02f

    private const val DUR_FAST = 140L
    private const val DUR_BASE = 220L
    private const val DUR_SLOW = 320L
    private const val DUR_SWAP = 420L

    /** 列表错峰间隔（毫秒）。 */
    const val STAGGER = 45L
    /** 错峰上限：超过这个数量的项不再递增延迟，避免长列表末尾等太久。 */
    const val STAGGER_CAP = 8

    private val ease = FastOutSlowInInterpolator()
    private val easeOut = DecelerateInterpolator(1.6f)
    private val spring = OvershootInterpolator(1.9f)

    private val breathing = HashMap<View, BreatheTask>()

    // ═══════════════════ 生命周期安全 ═══════════════════

    /**
     * 保证控件可见：把入场动画可能留下的残留全部归位。
     *
     * 任何入场动画的 onEnd / onCancel 都必须调它。少了这一步，
     * 一次「动画被取消」就能让元素永久消失（v6 的 hero 标题就是这么没的）。
     */
    fun ensureVisible(view: View) {
        view.animate().cancel()
        view.alpha = 1f
        view.translationX = 0f
        view.translationY = 0f
        view.scaleX = 1f
        view.scaleY = 1f
        view.visibility = View.VISIBLE
        view.setTag(R.id.tag_entered, true)
    }

    /** 立即把整棵子树归位（页面重新进入、Activity 重建时用）。 */
    fun settleAll(root: View) {
        ensureVisible(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) settleAll(root.getChildAt(i))
        }
    }

    /** 只给「已播过入场动画」的子项归位，避免把还没入场的项提前显示。 */
    fun settleEntered(root: View) {
        if (root.getTag(R.id.tag_entered) == true) ensureVisible(root)
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) settleEntered(root.getChildAt(i))
        }
    }

    // ═══════════════════ 动画登记 ═══════════════════

    /** 接管一个动画：**不取消**同控件上的其他动画（链式动画的第二段必须用它）。 */
    private fun adopt(view: View, anim: Animator) {
        anim.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                if (view.getTag(R.id.tag_anim) === animation) view.setTag(R.id.tag_anim, null)
            }
        })
        view.setTag(R.id.tag_anim, anim)
        anim.start()
    }

    /** 启动入场动画前先取消旧的（防止两条入场动画抢同一控件）。 */
    private fun cancel(view: View) {
        (view.getTag(R.id.tag_anim) as? Animator)?.cancel()
        view.setTag(R.id.tag_anim, null)
    }

    /** 取消控件上全部动画（含按压与呼吸灯），并归位。 */
    fun cancelAll(view: View) {
        cancel(view)
        (view.getTag(R.id.tag_pressed_anim) as? ViewPropertyAnimator)?.cancel()
        view.setTag(R.id.tag_pressed_anim, null)
        view.animate().cancel()
        stopBreathe(view)
        ensureVisible(view)
    }

    // ═══════════════════ 入场 ═══════════════════

    /**
     * 入场：淡入 + 上移。
     *
     * @param delayMs 错峰延迟
     * @param rise 上移距离（dp）；0 表示只淡入
     */
    fun enter(view: View, delayMs: Long = 0L, rise: Float = 12f, duration: Long = DUR_BASE) {
        cancel(view)
        val risePx = dp(view, rise)
        view.alpha = ALPHA_MIN
        view.translationY = risePx
        view.visibility = View.VISIBLE
        val set = AnimatorSet()
        set.playTogether(
            ObjectAnimator.ofFloat(view, View.ALPHA, ALPHA_MIN, 1f),
            ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, risePx, 0f),
        )
        set.duration = duration
        set.startDelay = delayMs
        set.interpolator = easeOut
        set.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = ensureVisible(view)
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
        })
        adopt(view, set)
    }

    /** 入场：淡入 + 轻微缩放（给卡片 / 弹层用）。 */
    fun popIn(view: View, delayMs: Long = 0L, duration: Long = DUR_BASE) {
        cancel(view)
        view.alpha = ALPHA_MIN
        view.scaleX = 0.94f
        view.scaleY = 0.94f
        view.visibility = View.VISIBLE
        val set = AnimatorSet()
        set.playTogether(
            ObjectAnimator.ofFloat(view, View.ALPHA, ALPHA_MIN, 1f),
            ObjectAnimator.ofFloat(view, View.SCALE_X, 0.94f, 1f),
            ObjectAnimator.ofFloat(view, View.SCALE_Y, 0.94f, 1f),
        )
        set.duration = duration
        set.startDelay = delayMs
        set.interpolator = spring
        set.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = ensureVisible(view)
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
        })
        adopt(view, set)
    }

    /**
     * 批量错峰入场：按索引递增延迟，超过 [STAGGER_CAP] 后不再递增。
     *
     * @param startIndex 起始索引（RecyclerView 里传 adapter position，避免每屏都从 0 开始）
     */
    fun enterGroup(views: List<View>, startIndex: Int = 0, rise: Float = 12f) {
        views.forEachIndexed { i, v ->
            val idx = (startIndex + i).coerceAtMost(STAGGER_CAP)
            enter(v, delayMs = idx * STAGGER, rise = rise)
        }
    }

    // ═══════════════════ 内容切换 ═══════════════════

    /**
     * 同一控件换内容：淡出 → 写新内容 → 淡入。
     *
     * 这是 v6 最致命的 bug 的正解：旧实现假定 out / in 是两个控件，
     * 而实际 4 个调用点全是同一个控件，导致「淡入」把「淡出」取消，
     * 文字永久停在 alpha=0.02。本实现是**单条链**，且 onCancel 也保证内容写上。
     *
     * @param onSwap 在最暗的瞬间调用，用来换文字 / 图标 / 颜色
     */
    fun crossFadeText(view: View, onSwap: () -> Unit, duration: Long = DUR_SWAP) {
        cancel(view)
        val dy = dp(view, 5f)
        val out = AnimatorSet()
        out.playTogether(
            ObjectAnimator.ofFloat(view, View.ALPHA, view.alpha, 0.04f),
            ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, view.translationY, dy),
        )
        out.duration = duration / 2
        out.interpolator = ease

        var swapped = false
        fun swap() {
            if (swapped) return
            swapped = true
            onSwap()
        }

        out.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                swap()
                val inSet = AnimatorSet()
                inSet.playTogether(
                    ObjectAnimator.ofFloat(view, View.ALPHA, 0.04f, 1f),
                    ObjectAnimator.ofFloat(view, View.TRANSLATION_Y, dy, 0f),
                )
                inSet.duration = duration / 2
                inSet.interpolator = easeOut
                inSet.addListener(object : AnimatorListenerAdapter() {
                    override fun onAnimationEnd(a: Animator) = ensureVisible(view)
                    override fun onAnimationCancel(a: Animator) = ensureVisible(view)
                })
                adopt(view, inSet)
            }

            override fun onAnimationCancel(animation: Animator) {
                swap()
                ensureVisible(view)
            }
        })
        adopt(view, out)
    }

    /** 两个不同控件之间的交叉淡化（先出后入）。 */
    fun crossFade(out: View, `in`: View, duration: Long = DUR_BASE, onSwap: (() -> Unit)? = null) {
        if (out === `in`) {
            crossFadeText(out, { onSwap?.invoke() }, duration)
            return
        }
        cancel(out)
        cancel(`in`)
        val fadeOut = ObjectAnimator.ofFloat(out, View.ALPHA, out.alpha, 0f)
        fadeOut.duration = duration / 2
        fadeOut.interpolator = ease
        fadeOut.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) {
                out.visibility = View.GONE
                out.alpha = 1f
                onSwap?.invoke()
                `in`.visibility = View.VISIBLE
                enter(`in`, duration = duration / 2)
            }

            override fun onAnimationCancel(animation: Animator) {
                out.alpha = 1f
            }
        })
        adopt(out, fadeOut)
    }

    /** 退场后执行回调（删除条目、关闭面板）。cancel 时也执行，保证状态一致。 */
    fun exitThen(view: View, duration: Long = DUR_FAST, then: () -> Unit) {
        cancel(view)
        var done = false
        fun once() {
            if (done) return
            done = true
            then()
        }
        view.animate()
            .alpha(0f)
            .scaleX(0.92f)
            .scaleY(0.92f)
            .setDuration(duration)
            .setInterpolator(ease)
            .withEndAction { once() }
            .start()
        view.postDelayed({ once() }, duration + 80L)
    }

    // ═══════════════════ 强调 ═══════════════════

    /** 数字 / 徽标变化时的一次回弹。 */
    fun bump(view: View, scale: Float = 1.18f, duration: Long = DUR_BASE) {
        cancel(view)
        val set = AnimatorSet()
        set.playSequentially(
            ObjectAnimator.ofFloat(view, View.SCALE_X, 1f, scale).apply { this.duration = duration / 2 },
            ObjectAnimator.ofFloat(view, View.SCALE_X, scale, 1f).apply { this.duration = duration / 2 },
        )
        val y = AnimatorSet()
        y.playSequentially(
            ObjectAnimator.ofFloat(view, View.SCALE_Y, 1f, scale).apply { this.duration = duration / 2 },
            ObjectAnimator.ofFloat(view, View.SCALE_Y, scale, 1f).apply { this.duration = duration / 2 },
        )
        set.playTogether(y)
        set.interpolator = spring
        set.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = ensureVisible(view)
            override fun onAnimationCancel(animation: Animator) = ensureVisible(view)
        })
        adopt(view, set)
    }

    /** 进度条平滑追到目标值（不跳变）。 */
    fun progress(bar: android.widget.ProgressBar, to: Int, duration: Long = DUR_SLOW) {
        val from = bar.progress
        if (from == to) return
        ValueAnimator.ofInt(from, to).apply {
            this.duration = duration
            interpolator = ease
            addUpdateListener { bar.progress = it.animatedValue as Int }
            start()
        }
    }

    /** 状态点 / 图标的显隐切换。 */
    fun toggle(view: View, visible: Boolean, duration: Long = DUR_BASE) {
        if (visible && view.visibility == View.VISIBLE && view.alpha >= 1f) return
        if (!visible && view.visibility != View.VISIBLE) return
        if (visible) {
            view.visibility = View.VISIBLE
            view.alpha = ALPHA_MIN
            view.animate().alpha(1f).setDuration(duration).setInterpolator(easeOut)
                .withEndAction { ensureVisible(view) }.start()
        } else {
            view.animate().alpha(0f).setDuration(duration).setInterpolator(ease)
                .withEndAction { view.visibility = View.GONE; view.alpha = 1f }.start()
        }
    }

    // ═══════════════════ 呼吸灯 ═══════════════════

    /**
     * 无限呼吸（运行中状态点）。
     *
     * 重入时先停旧链，**并清掉停止标记** —— v6 的 breathe 不清标记，
     * 调用方漏写 setTag(false) 时新链第一帧就 return，永远不呼吸。
     */
    fun breathe(view: View, lowAlpha: Float = 0.35f, periodMs: Long = 900L) {
        breathing.remove(view)?.stop()
        view.setTag(R.id.tag_breathe_task, null)
        val task = BreatheTask(view, lowAlpha, periodMs)
        breathing[view] = task
        task.run()
    }

    fun stopBreathe(view: View) {
        breathing.remove(view)?.stop()
        view.setTag(R.id.tag_breathe_task, null)
        view.animate().cancel()
        view.alpha = 1f
    }

    /** 具名内部类：避免匿名 Runnable 里 `this` 指代歧义（v6 编译错误的来源）。 */
    private class BreatheTask(
        private val view: View,
        private val lowAlpha: Float,
        private val periodMs: Long,
    ) : Runnable {
        @Volatile private var dead = false

        fun stop() {
            dead = true
            view.removeCallbacks(this)
            view.animate().cancel()
        }

        override fun run() {
            if (dead || view.visibility != View.VISIBLE || !view.isAttachedToWindow) return
            view.animate()
                .alpha(lowAlpha)
                .setDuration(periodMs)
                .setInterpolator(ease)
                .withEndAction {
                    if (dead) return@withEndAction
                    view.animate()
                        .alpha(1f)
                        .setDuration(periodMs)
                        .setInterpolator(ease)
                        .withEndAction {
                            if (!dead) view.postDelayed(this@BreatheTask, 60L)
                        }
                        .start()
                }
                .start()
        }
    }

    // ═══════════════════ 按压反馈 ═══════════════════

    /**
     * 统一的按压缩放反馈。给可点击控件装一次即可。
     *
     * 每次先取消上一个按压动画，避免快速连点时 scale 叠加
     * （v6 用 v.animate() 与 AnimatorSet 抢 scale，连点会越按越大）。
     */
    fun attachPress(view: View, pressedScale: Float = 0.96f) {
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    v.isPressed = true
                    (v.getTag(R.id.tag_pressed_anim) as? ViewPropertyAnimator)?.cancel()
                    val a = v.animate()
                        .scaleX(pressedScale).scaleY(pressedScale)
                        .setDuration(DUR_FAST).setInterpolator(ease)
                    v.setTag(R.id.tag_pressed_anim, a)
                    a.start()
                }
                android.view.MotionEvent.ACTION_UP,
                android.view.MotionEvent.ACTION_CANCEL,
                -> {
                    v.isPressed = false
                    (v.getTag(R.id.tag_pressed_anim) as? ViewPropertyAnimator)?.cancel()
                    val a = v.animate()
                        .scaleX(1f).scaleY(1f)
                        .setDuration(DUR_BASE).setInterpolator(spring)
                    v.setTag(R.id.tag_pressed_anim, a)
                    a.start()
                }
            }
            false
        }
    }

    /** 批量装按压反馈。 */
    fun attachPress(views: List<View>, pressedScale: Float = 0.96f) {
        views.forEach { attachPress(it, pressedScale) }
    }

    // ═══════════════════ ViewPager2 ═══════════════════

    /**
     * 页面切换变换：缩放 + 淡入 + 轻微视差。
     *
     * |position| < 0.001 时恒定不透明 —— 静止页永远不能是半透明的
     * （v6 的实现让当前页也吃到 alpha 衰减，观感像蒙了一层雾）。
     */
    fun pageTransformer(): ViewPager2.PageTransformer = ViewPager2.PageTransformer { page, position ->
        val abs = kotlin.math.abs(position)
        if (abs < 0.001f) {
            page.alpha = 1f
            page.scaleX = 1f
            page.scaleY = 1f
            page.translationX = 0f
            return@PageTransformer
        }
        val t = abs.coerceAtMost(1f)
        page.alpha = 1f - 0.45f * t
        page.scaleY = 1f - 0.06f * t
        page.scaleX = 1f - 0.04f * t
        page.translationX = page.width * -0.08f * position
    }

    /** 页面被选中时，把该页整树归位（防御：动画残留）。 */
    fun settlePage(pager: ViewPager2, position: Int) {
        val rv = pager.getChildAt(0) as? androidx.recyclerview.widget.RecyclerView ?: return
        val vh = rv.findViewHolderForAdapterPosition(position) ?: return
        settleAll(vh.itemView)
    }

    /** 布局完成后归位（首帧、屏幕旋转后）。 */
    fun settleOnLayout(view: View) {
        if (view.width > 0 && view.height > 0) {
            settleAll(view)
        } else {
            view.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
                override fun onLayoutChange(
                    v: View, l: Int, t: Int, r: Int, b: Int,
                    ol: Int, ot: Int, or: Int, ob: Int,
                ) {
                    if (r - l > 0 && b - t > 0) {
                        v.removeOnLayoutChangeListener(this)
                        settleAll(v)
                    }
                }
            })
        }
    }

    private fun dp(view: View, value: Float): Float =
        value * view.resources.displayMetrics.density
}
