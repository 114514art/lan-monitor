package com.example.digitalwellbeing

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.digitalwellbeing.databinding.ItemMainHeaderBinding
import com.example.digitalwellbeing.ui.Motion
import com.example.digitalwellbeing.ui.PulseDotView
import com.example.digitalwellbeing.ui.Tiles
import com.google.android.material.card.MaterialCardView
import java.util.concurrent.TimeUnit

/**
 * 受控方主页头部适配器：
 * 曜石黑主视觉卡片（总时长滚动数字 + 精密圆环 + 可复制共享地址）+ 2×2 控制中心网格 + 限制状态条 + 排行分组标题。
 */
class MainHeaderAdapter(
    private val onGrantPermission: () -> Unit,
    private val onTileClick: (Tile) -> Unit,
    private val onCopyAddress: () -> Unit
) : RecyclerView.Adapter<MainHeaderAdapter.ViewHolder>() {

    enum class Tile { SHARE, PASSWORD, ACCESSIBILITY, BATTERY }

    data class State(
        val totalMillis: Long = 0L,
        val dailyLimitMinutes: Int = 0,
        val permissionGranted: Boolean = false,
        val shareOn: Boolean = false,
        val shareAddress: String = "",
        val passwordSet: Boolean = false,
        val accessibilityOn: Boolean = false,
        val accessibilityNeedsReconnect: Boolean = false,
        val batteryOk: Boolean = false,
        val shareStatus: String = "局域网共享：未开启",
        val blockStatus: String = "应用限制：暂无限制",
        val appCount: Int = 0,
        val empty: Boolean = false
    )

    private var state = State()
    private var bound = false
    private var hasAnimatedEntrance = false

    inner class ViewHolder(val binding: ItemMainHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemMainHeaderBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        val holder = ViewHolder(binding)

        Motion.attachPressSpring(binding.tileShare)
        Motion.attachPressSpring(binding.tilePassword)
        Motion.attachPressSpring(binding.tileAccessibility)
        Motion.attachPressSpring(binding.tileBattery)
        Motion.attachPressSpring(binding.btnGrantPermission, 0.96f)

        binding.btnGrantPermission.setOnClickListener { onGrantPermission() }
        binding.tileShare.setOnClickListener { onTileClick(Tile.SHARE) }
        binding.tilePassword.setOnClickListener { onTileClick(Tile.PASSWORD) }
        binding.tileAccessibility.setOnClickListener { onTileClick(Tile.ACCESSIBILITY) }
        binding.tileBattery.setOnClickListener { onTileClick(Tile.BATTERY) }
        binding.rowShareAddress.setOnClickListener {
            if (state.shareOn && state.shareAddress.isNotEmpty()) {
                onCopyAddress()
            } else {
                onTileClick(Tile.SHARE)
            }
        }
        return holder
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        render(holder.binding)
        if (!hasAnimatedEntrance) {
            hasAnimatedEntrance = true
            Motion.entrance(
                listOf(
                    holder.binding.tileTotal,
                    holder.binding.tileShare,
                    holder.binding.tilePassword,
                    holder.binding.tileAccessibility,
                    holder.binding.tileBattery
                ),
                offsetDp = 12f,
                staggerMs = 38L,
                durationMs = 420L
            )
        }
    }

    override fun getItemCount(): Int = 1

    fun submit(newState: State) {
        if (bound && newState == state) return
        state = newState
        bound = true
        notifyItemChanged(0)
    }

    private fun render(b: ItemMainHeaderBinding) {
        val ctx = b.root.context

        b.layoutPermissionHint.visibility =
            if (state.permissionGranted) View.GONE else View.VISIBLE

        // 总时长滚动数字动画
        Motion.animateDurationText(
            b.tvTotalUsage,
            state.totalMillis,
            Tiles::formatTotal
        )

        // 英雄卡副文案 & 精密圆环进度
        val totalMinutes = TimeUnit.MILLISECONDS.toMinutes(state.totalMillis).toFloat()
        if (state.dailyLimitMinutes > 0) {
            val ratio = (totalMinutes / state.dailyLimitMinutes.toFloat()).coerceAtLeast(0f)
            val pct = (ratio * 100f).toInt()
            b.tvHeroSub.text = "每日上限 ${state.dailyLimitMinutes} 分钟 · ${state.appCount} 项"
            b.usageRing.setProgress(
                progress = ratio.coerceIn(0f, 1f),
                centerLabel = "${pct}%",
                subLabel = if (ratio >= 1f) "已超限" else "上限",
                warning = ratio >= 1f
            )
        } else {
            val refRatio = (totalMinutes / 480f).coerceIn(0f, 1f)
            b.tvHeroSub.text = if (state.permissionGranted) "今日活跃 ${state.appCount} 个应用" else "授权后开始统计"
            b.usageRing.setProgress(
                progress = refRatio,
                centerLabel = "${state.appCount}",
                subLabel = "应用",
                warning = false
            )
        }

        // 英雄卡底部共享地址与呼吸灯
        b.dotShareLive.setActive(state.shareOn)
        b.tvShareStatus.text = state.shareStatus
        b.tvShareStatus.setTextColor(
            Tiles.color(ctx, if (state.shareOn) R.color.ui_hero_text else R.color.ui_hero_text_muted)
        )
        b.ivCopyAddress.visibility = if (state.shareOn && state.shareAddress.isNotEmpty()) {
            View.VISIBLE
        } else {
            View.GONE
        }

        // 2×2 控制中心网格
        applyTile(
            b.tileShare, b.badgeShare, b.ivShareTile, b.dotShareTile,
            b.tvShareTile, b.tvShareSub,
            active = state.shareOn,
            pulse = state.shareOn,
            warning = false,
            title = "局域网共享",
            subtitle = if (state.shareOn) "运行中 · 点击关闭" else "点击开启"
        )
        applyTile(
            b.tilePassword, b.badgePassword, b.ivPasswordTile, b.dotPasswordTile,
            b.tvPasswordTile, b.tvPasswordSub,
            active = state.passwordSet,
            pulse = false,
            warning = false,
            title = "访问密码",
            subtitle = if (state.passwordSet) "已保护 · 可修改" else "未设置"
        )
        applyTile(
            b.tileAccessibility, b.badgeAccessibility, b.ivAccessibilityTile, b.dotAccessibilityTile,
            b.tvAccessibilityTile, b.tvAccessibilitySub,
            active = state.accessibilityOn,
            pulse = false,
            warning = state.accessibilityNeedsReconnect,
            title = "无障碍服务",
            subtitle = when {
                state.accessibilityOn -> "已连接"
                state.accessibilityNeedsReconnect -> "待重连"
                else -> "未开启"
            }
        )
        applyTile(
            b.tileBattery, b.badgeBattery, b.ivBatteryTile, b.dotBatteryTile,
            b.tvBatteryTile, b.tvBatterySub,
            active = state.batteryOk,
            pulse = false,
            warning = false,
            title = "电池白名单",
            subtitle = if (state.batteryOk) "已豁免" else "建议开启"
        )

        b.tvBlockStatus.text = state.blockStatus
        b.tvAppCount.text = "${state.appCount} 项"
        b.layoutEmpty.visibility = if (state.empty) View.VISIBLE else View.GONE
    }

    private fun applyTile(
        container: MaterialCardView,
        badge: MaterialCardView,
        icon: ImageView,
        dot: PulseDotView,
        titleView: TextView,
        subView: TextView,
        active: Boolean,
        pulse: Boolean,
        warning: Boolean,
        title: String,
        subtitle: String
    ) {
        val ctx = container.context
        when {
            active -> {
                container.strokeColor = Tiles.color(ctx, R.color.ui_live_border)
                badge.setCardBackgroundColor(Tiles.color(ctx, R.color.ui_live_soft))
                icon.imageTintList = ColorStateList.valueOf(Tiles.color(ctx, R.color.ui_live))
                dot.setCustomColor(Tiles.color(ctx, R.color.ui_live), pulse = pulse)
                subView.setTextColor(Tiles.color(ctx, R.color.ui_on_live_soft))
            }
            warning -> {
                container.strokeColor = Tiles.color(ctx, R.color.ui_border)
                badge.setCardBackgroundColor(Tiles.color(ctx, R.color.ui_warning_soft))
                icon.imageTintList = ColorStateList.valueOf(Tiles.color(ctx, R.color.ui_warning))
                dot.setCustomColor(Tiles.color(ctx, R.color.ui_warning), pulse = false)
                subView.setTextColor(Tiles.color(ctx, R.color.ui_warning))
            }
            else -> {
                container.strokeColor = Tiles.color(ctx, R.color.ui_border)
                badge.setCardBackgroundColor(Tiles.color(ctx, R.color.ui_surface_subtle))
                icon.imageTintList = ColorStateList.valueOf(Tiles.color(ctx, R.color.ui_text_secondary))
                dot.setActive(false)
                subView.setTextColor(Tiles.color(ctx, R.color.ui_text_tertiary))
            }
        }
        titleView.text = title
        subView.text = subtitle
    }
}
