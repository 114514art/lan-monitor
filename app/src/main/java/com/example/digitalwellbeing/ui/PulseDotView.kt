package com.example.digitalwellbeing.ui

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.example.digitalwellbeing.R

/**
 * 实时状态呼吸灯：
 * - active = true 时核心呈祖母绿并持续向外扩散极轻的同心波纹
 * - active = false 时静止为低对比中性灰点
 */
class PulseDotView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private var active = false
    private var customColor: Int? = null
    private var pulseFraction = 0f
    private var pulseAnimator: ValueAnimator? = null

    private val activeColor: Int
        get() = ContextCompat.getColor(context, R.color.ui_live)

    private val inactiveColor: Int
        get() = ContextCompat.getColor(context, R.color.ui_text_tertiary)

    fun setActive(isActive: Boolean) {
        if (active == isActive && customColor == null && (isActive == (pulseAnimator != null))) return
        customColor = null
        active = isActive
        updatePulse()
        invalidate()
    }

    fun setCustomColor(color: Int, pulse: Boolean) {
        customColor = color
        active = pulse
        updatePulse()
        invalidate()
    }

    private fun updatePulse() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        pulseFraction = 0f
        if (!active || !Motion.isEnabled() || !isAttachedToWindow) return

        pulseAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 1800L
            repeatCount = ValueAnimator.INFINITE
            interpolator = Motion.easeOutExpo
            addUpdateListener {
                pulseFraction = it.animatedValue as Float
                invalidate()
            }
            start()
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val maxR = minOf(width, height) / 2f
        val coreR = maxR * 0.42f

        val baseColor = customColor ?: if (active) activeColor else inactiveColor
        corePaint.color = baseColor

        if (active && pulseFraction > 0f) {
            ringPaint.color = baseColor
            val ringAlpha = ((1f - pulseFraction) * 115f).toInt().coerceIn(0, 255)
            ringPaint.alpha = ringAlpha
            val ringR = coreR + (maxR - coreR) * pulseFraction
            canvas.drawCircle(cx, cy, ringR, ringPaint)
        }

        corePaint.alpha = 255
        canvas.drawCircle(cx, cy, coreR, corePaint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (active) updatePulse()
    }

    override fun onDetachedFromWindow() {
        pulseAnimator?.cancel()
        pulseAnimator = null
        super.onDetachedFromWindow()
    }
}
