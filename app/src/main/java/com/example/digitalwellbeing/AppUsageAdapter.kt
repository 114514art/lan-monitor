package com.example.digitalwellbeing

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemAppUsageBinding
import com.example.digitalwellbeing.ui.Motion
import com.example.digitalwellbeing.ui.Tiles

/**
 * 极简应用排行列表适配器。
 *
 * - 每个条目展示圆角图标框、名称、等宽时长以及按榜单最高值计算的相对占比细条
 * - 受控方仅展示，不可点击；监控方可点击切换限制状态，并带微缩按压反馈与角标弹入动画
 */
class AppUsageAdapter(
    private val onItemClick: ((UsageDisplayItem) -> Unit)? = null
) : RecyclerView.Adapter<AppUsageAdapter.ViewHolder>() {

    private var items: List<UsageDisplayItem> = emptyList()
    private var maxUsageMillis: Long = 1L
    private var lastAnimatedPosition = -1

    inner class ViewHolder(val binding: ItemAppUsageBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemAppUsageBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)
        val click = onItemClick
        if (click != null) {
            Motion.attachPressSpring(binding.root, 0.974f)
            binding.root.setOnClickListener {
                val position = holder.bindingAdapterPosition
                if (position != RecyclerView.NO_POSITION) click(items[position])
            }
        } else {
            binding.root.isClickable = false
            binding.root.isFocusable = false
        }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        val context = b.root.context

        b.tvAppLabel.text = item.appLabel
        b.tvUsageTime.text = Tiles.formatDuration(item.usageMillis)

        when {
            item.iconBitmap != null -> b.ivAppIcon.setImageBitmap(item.iconBitmap)
            item.iconDrawable != null -> b.ivAppIcon.setImageDrawable(item.iconDrawable)
            else -> b.ivAppIcon.setImageResource(R.mipmap.ic_launcher)
        }

        // 限制状态：微红描边 + 弹出角标 + 进度条变绯红
        val strokeRes = if (item.isBlocked) R.color.ui_danger_border else R.color.ui_border
        b.cardApp.strokeColor = Tiles.color(context, strokeRes)
        Motion.popVisibility(b.tvTileBadge, item.isBlocked)

        val ratio = if (maxUsageMillis > 0L) {
            (item.usageMillis.toFloat() / maxUsageMillis.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        b.usageBar.setProgress(ratio, blocked = item.isBlocked, animate = true)

        // 仅在首次往下滚动展示时做轻量上浮淡入，避免切换限制时反复闪烁
        if (position > lastAnimatedPosition) {
            lastAnimatedPosition = position
            Motion.itemEnter(b.root, position)
        }
    }

    override fun getItemCount(): Int = items.size

    fun submit(newItems: List<UsageDisplayItem>) {
        val newMax = newItems.maxOfOrNull { it.usageMillis }?.coerceAtLeast(1L) ?: 1L
        val maxChanged = newMax != maxUsageMillis
        val wasEmpty = items.isEmpty()

        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = items.size
            override fun getNewListSize(): Int = newItems.size
            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                items[oldPos].packageName == newItems[newPos].packageName

            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean =
                !maxChanged && items[oldPos] == newItems[newPos]
        })

        if (wasEmpty && newItems.isNotEmpty()) {
            lastAnimatedPosition = -1
        }
        maxUsageMillis = newMax
        items = newItems
        diff.dispatchUpdatesTo(this)
    }
}
