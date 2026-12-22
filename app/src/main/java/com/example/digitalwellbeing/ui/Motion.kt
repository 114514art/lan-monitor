package com.example.digitalwellbeing.ui

import android.animation.ArgbEvaluator
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.view.MotionEvent
import android.view.View
import android.view.animation.PathInterpolator
import android.widget.TextView
import com.example.digitalwellbeing.R

/**
 * 统一动效工具。
 *
 * - 使用克制的 ease-out-expo 曲线（参考 iOS/Linear），拒绝夸张弹跳
 * - 所有动画都尊重系统「关闭/减少动画」设置（ValueAnimator.areAnimatorsEnabled）
 * - 同一个属性始终只保留一个在跑的 animator，避免反复刷新时抢占跳变
 */
object Motion {

    /** 标志性丝滑减速曲线 */
    val easeOutExpo = PathInterpolator(0.19f, 1f, 0.22f, 1f)

    /** 柔和进出曲线 */
    val easeInOut = PathInterpolator(0.4f, 0f, 0.2f, 1f)

    /** 微弹性回弹（仅用于按压释放与小角标弹出） */
    val subtleSpring = PathInterpolator(0.34f, 1.32f, 0.64f, 1f)

    fun isEnabled(): Boolean = ValueAnimator.areAnimatorsEnabled()

    /** 给卡片或按钮附加跟手的微缩按压反馈，不拦截原本的点击与水波纹 */
    @SuppressLint("ClickableViewAccessibility")
    fun attachPressSpring(view: View, pressedScale: Float = 0.968f) {
        view.setOnTouchListener { v, event ->
            if (!v.isEnabled || !v.isClickable) return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().cancel()
                    if (isEnabled()) {
                        v.animate()
                            .scaleX(pressedScale)
                            .scaleY(pressedScale)
                            .alpha(0.92f)
                            .setDuration(110L)
                            .setInterpolator(easeOutExpo)
                            .start()
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().cancel()
                    if (isEnabled()) {
                        v.animate()
                            .scaleX(1f)
                            .scaleY(1f)
                            .alpha(1f)
                            .setDuration(260L)
                            .setInterpolator(subtleSpring)
                            .start()
                    } else {
                        v.scaleX = 1f
                        v.scaleY = 1f
                        v.alpha = 1f
                    }
                }
            }
            false
        }
    }

    /** 页面入场交错上浮淡入 */
    fun entrance(
        views: List<View>,
        offsetDp: Float = 16f,
        staggerMs: Long = 55L,
        durationMs: Long = 460L
    ) {
        if (!isEnabled()) {
            views.forEach {
                it.alpha = 1f
                it.translationY = 0f
            }
            return
        }
        views.forEachIndexed { index, view ->
            val offsetPx = offsetDp * view.resources.displayMetrics.density
            view.animate().cancel()
            view.alpha = 0f
            view.translationY = offsetPx
            view.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(index * staggerMs)
                .setDuration(durationMs)
                .setInterpolator(easeOutExpo)
                .start()
        }
    }

    /** 列表项首次绑定时的轻量入场 */
    fun itemEnter(view: View, position: Int) {
        view.animate().cancel()
        if (!isEnabled()) {
            view.alpha = 1f
            view.translationY = 0f
            return
        }
        val offsetPx = 12f * view.resources.displayMetrics.density
        val delay = (position.coerceAtMost(8)) * 32L
        view.alpha = 0f
        view.translationY = offsetPx
        view.animate()
            .alpha(1f)
            .translationY(0f)
            .setStartDelay(delay)
            .setDuration(380L)
            .setInterpolator(easeOutExpo)
            .start()
    }

    /** 英雄卡总时长数字平滑滚动递增/递减 */
    fun animateDurationText(
        textView: TextView,
        targetMillis: Long,
        formatter: (Long) -> String,
        durationMs: Long = 640L
    ) {
        val prevAnimator = textView.getTag(R.id.tag_value_animator) as? ValueAnimator
        prevAnimator?.cancel()

        val lastMillis = (textView.getTag(R.id.tag_last_millis) as? Long) ?: 0L
        textView.setTag(R.id.tag_last_millis, targetMillis)

        if (!isEnabled() || lastMillis == targetMillis) {
            textView.text = formatter(targetMillis)
            return
        }

        val animator = ValueAnimator.ofFloat(lastMillis.toFloat(), targetMillis.toFloat()).apply {
            duration = durationMs
            interpolator = easeOutExpo
            addUpdateListener { anim ->
                val current = (anim.animatedValue as Float).toLong()
                textView.text = formatter(current)
            }
        }
        textView.setTag(R.id.tag_value_animator, animator)
        animator.start()
    }

    /** 显隐弹出过渡（适用于清空按钮、已限制角标等） */
    fun popVisibility(view: View, visible: Boolean, durationMs: Long = 220L) {
        view.animate().cancel()
        if (!isEnabled()) {
            view.visibility = if (visible) View.VISIBLE else View.GONE
            view.alpha = if (visible) 1f else 0f
            view.scaleX = 1f
            view.scaleY = 1f
            return
        }
        if (visible) {
            if (view.visibility != View.VISIBLE) {
                view.alpha = 0f
                view.scaleX = 0.84f
                view.scaleY = 0.84f
                view.visibility = View.VISIBLE
            }
            view.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(durationMs)
                .setInterpolator(subtleSpring)
                .start()
        } else if (view.visibility == View.VISIBLE) {
            view.animate()
                .alpha(0f)
                .scaleX(0.84f)
                .scaleY(0.84f)
                .setDuration(150L)
                .setInterpolator(easeInOut)
                .withEndAction {
                    view.visibility = View.GONE
                }
                .start()
        }
    }

    /** 颜色平滑过渡 */
    fun animateColor(
        from: Int,
        to: Int,
        durationMs: Long = 260L,
        onUpdate: (Int) -> Unit
    ): ValueAnimator? {
        if (!isEnabled() || from == to) {
            onUpdate(to)
            return null
        }
        return ValueAnimator.ofObject(ArgbEvaluator(), from, to).apply {
            duration = durationMs
            interpolator = easeInOut
            addUpdateListener { onUpdate(it.animatedValue as Int) }
            start()
        }
    }

    /** 轻量旋转一次（例如点击刷新或状态切换） */
    fun spinOnce(view: View, durationMs: Long = 520L) {
        if (!isEnabled()) return
        view.animate().cancel()
        view.rotation = 0f
        view.animate()
            .rotation(360f)
            .setDuration(durationMs)
            .setInterpolator(easeOutExpo)
            .withEndAction { view.rotation = 0f }
            .start()
    }
}
