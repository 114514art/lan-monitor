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
 * 极简圆角占比进度条（3dp 细条），用于应用排行列表里直观展示每个应用的相对时长占比。
 */
class UsageBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ui_bar_track)
    }

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = ContextCompat.getColor(context, R.color.ui_bar_fill)
    }

    private val rect = RectF()
    private var currentRatio = 0f
    private var animator: ValueAnimator? = null

    fun setProgress(ratio: Float, blocked: Boolean, animate: Boolean = true) {
        val target = ratio.coerceIn(0f, 1f)
        fillPaint.color = ContextCompat.getColor(
            context,
            if (blocked) R.color.ui_bar_fill_blocked else R.color.ui_bar_fill
        )

        animator?.cancel()
        if (!animate || !Motion.isEnabled()) {
            currentRatio = target
            invalidate()
            return
        }

        val start = if (currentRatio > 0f) currentRatio else 0f
        animator = ValueAnimator.ofFloat(start, target).apply {
            duration = 560L
            interpolator = Motion.easeOutExpo
            addUpdateListener {
                currentRatio = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val r = h / 2f

        rect.set(0f, 0f, w, h)
        canvas.drawRoundRect(rect, r, r, trackPaint)

        if (currentRatio > 0f) {
            val fillW = (w * currentRatio).coerceAtLeast(h)
            rect.set(0f, 0f, fillW, h)
            canvas.drawRoundRect(rect, r, r, fillPaint)
        }
    }

    override fun onDetachedFromWindow() {
        animator?.cancel()
        animator = null
        super.onDetachedFromWindow()
    }
}
