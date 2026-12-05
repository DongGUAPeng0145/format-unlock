package com.formatunlock.app.ui

import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView

/**
 * 列表适配器基类：把「ViewHolder 创建 / 绑定」与「皮肤 + 动画」收在一处。
 *
 * v7.0 全新界面里所有列表（任务队列、扫描结果、输出文件、历史、查重）
 * 都走这一个基类，避免每个列表各写一套 ViewHolder 样板。
 *
 * ## ViewHolder 持有子 View 引用，而不是 findViewById
 * 行 View 全部用 [Widgets] 代码创建，子 View 的引用直接存在 ViewHolder 字段里，
 * 既省掉 `ids.xml` 的一堆 `type="id"`，又避免 id 撞车导致的静默错绑。
 *
 * ## 为什么不在 onBindViewHolder 里调 [Painter.applyTo]
 * 行 View 在 `onCreateViewHolder` 里用 [Widgets] 建（已带角色 tag 并上色），
 * 所以绑定时只需要改文字 / 进度 / 选中态，不需要重新上色。
 * 换肤时 Activity 整体 recreate，列表重建，自然带上新皮肤。
 *
 * ## 行进出动画
 * 只在「刚创建」的 ViewHolder 上播一次入场（[Anim.enter]），
 * 滚动回来的行不重播 —— 否则快速滚动会满屏闪。
 */
abstract class RowAdapter<T, VH : RowAdapter.RowHolder>(
    private val rows: MutableList<T> = ArrayList(),
) : RecyclerView.Adapter<VH>() {

    /** ViewHolder 基类：`root` 是整行，`entered` 记录是否播过入场动画。 */
    abstract class RowHolder(val root: View) : RecyclerView.ViewHolder(root) {
        internal var entered: Boolean = false
    }

    /** 由子类决定这一行怎么建（通常用 [Widgets] 组合），返回的 VH 要持有子 View 引用。 */
    protected abstract fun createRow(parent: ViewGroup, viewType: Int): VH

    /** 把数据填进 VH。 */
    protected abstract fun bindRow(holder: VH, item: T, position: Int)

    override fun getItemCount(): Int = rows.size

    final override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH = createRow(parent, viewType)

    final override fun onBindViewHolder(holder: VH, position: Int) {
        if (position !in rows.indices) return
        bindRow(holder, rows[position], position)
        if (!holder.entered) {
            holder.entered = true
            Anim.enter(
                holder.root,
                delayMs = (position % Anim.STAGGER_CAP) * Anim.STAGGER / 2,
                rise = 10f,
            )
        }
    }

    // ── 数据操作 ────────────────────────────────────────────

    fun items(): List<T> = rows

    fun itemAt(position: Int): T? = rows.getOrNull(position)

    /** 整体替换（扫描结果、统计刷新）。 */
    fun replaceAll(newItems: List<T>) {
        rows.clear()
        rows.addAll(newItems)
        notifyDataSetChanged()
    }

    fun add(item: T) {
        rows.add(item)
        notifyItemInserted(rows.size - 1)
    }

    fun addAll(newItems: List<T>) {
        if (newItems.isEmpty()) return
        val start = rows.size
        rows.addAll(newItems)
        notifyItemRangeInserted(start, newItems.size)
    }

    fun removeAt(position: Int) {
        if (position !in rows.indices) return
        rows.removeAt(position)
        notifyItemRemoved(position)
    }

    fun clear() {
        val n = rows.size
        rows.clear()
        if (n > 0) notifyItemRangeRemoved(0, n)
    }

    /** 同步外部已改动的数据（任务状态变化时用：对象同一份，只是字段变了）。 */
    fun refresh() = notifyDataSetChanged()
}
