package com.example.digitalwellbeing.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.digitalwellbeing.R

/**
 * 极简精密圆环进度仪表。
 *
 * 用于主视觉曜石卡右侧：以极细圆弧直观呈现今日使用占比（有上限时按上限比例，否则按 8 小时参考比例），
 * 并用丝滑 ease-out-expo 曲线完成弧度扫入动画。
 */
class UsageRingView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.ui_hero_ring_track)
    }

    private val progressPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = ContextCompat.getColor(context, R.color.ui_hero_ring_fill)
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.ui_hero_text)
        fontFeatureSettings = "tnum"
        isFakeBoldText = true
    }

    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = ContextCompat.getColor(context, R.color.ui_hero_text_muted)
        letterSpacing = 0.08f
    }

    private val rect = RectF()
    private var displayedProgress = 0f
    private var targetProgress = 0f
    private var centerText = "0%"
    private var subText = "今日"
    private var isWarning = false
    private var animator: ValueAnimator? = null

    fun setProgress(
        progress: Float,
        centerLabel: String,
        subLabel: String = "今日",
        warning: Boolean = false
    ) {
        val clamped = progress.coerceIn(0f, 1f)
        centerText = centerLabel
        subText = subLabel
        isWarning = warning

        progressPaint.color = ContextCompat.getColor(
            context,
            if (warning) R.color.ui_danger else R.color.ui_hero_ring_fill
        )

        if (clamped == targetProgress && animator == null) {
            invalidate()
            return
        }
        targetProgress = clamped
        animator?.cancel()

        if (!Motion.isEnabled()) {
            displayedProgress = clamped
            invalidate()
            return
        }

        animator = ValueAnimator.ofFloat(displayedProgress, clamped).apply {
            duration = 780L
            interpolator = Motion.easeOutExpo
            addUpdateListener {
                displayedProgress = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val strokeW = 5.5f * density
        trackPaint.strokeWidth = strokeW
        progressPaint.strokeWidth = strokeW

        val half = strokeW / 2f + 1.5f * density
        val size = minOf(width, height).toFloat()
        val left = (width - size) / 2f + half
        val top = (height - size) / 2f + half
        rect.set(left, top, left + size - half * 2f, top + size - half * 2f)

        // 完整暗色轨道
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        // 动态扫入前景弧
        val sweep = (displayedProgress * 360f).coerceAtLeast(if (displayedProgress > 0f) 6f else 0f)
        if (sweep > 0f) {
            canvas.drawArc(rect, -90f, sweep, false, progressPaint)
        }

        val cx = width / 2f
        val cy = height / 2f

        labelPaint.textSize = size * 0.20f
        subLabelPaint.textSize = size * 0.115f

        val labelOffset = labelPaint.textSize * 0.18f
        canvas.drawText(centerText, cx, cy + labelOffset, labelPaint)
        canvas.drawText(subText, cx, cy + labelOffset + subLabelPaint.textSize * 1.35f, subLabelPaint)
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }
}
