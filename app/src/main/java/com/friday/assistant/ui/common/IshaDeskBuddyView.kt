package com.friday.assistant.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import com.friday.assistant.core.ai.BuddyExpression
import kotlin.math.abs
import kotlin.math.sin

/**
 * Animated ISHA Desk Buddy face with expressive eyes, blink cycles, and voice mouth movement.
 */
class IshaDeskBuddyView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var expression = BuddyExpression.HAPPY
    private var animTick = 0f

    private val faceStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        color = Color.parseColor("#00E5FF")
    }
    private val faceFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#0C1633")
    }
    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#00E676")
    }
    private val mouthPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
        strokeCap = Paint.Cap.ROUND
        color = Color.parseColor("#00E5FF")
    }

    private val animator = ValueAnimator.ofFloat(0f, 6.283f).apply {
        duration = 2400L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            animTick = it.animatedValue as Float
            invalidate()
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animator.start()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    fun setExpression(newExpr: BuddyExpression) {
        expression = newExpr
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 16f
        val rect = RectF(pad, pad, w - pad, h - pad)

        faceStroke.color = when (expression) {
            BuddyExpression.HAPPY -> Color.parseColor("#00E676")
            BuddyExpression.THINKING -> Color.parseColor("#8C52FF")
            BuddyExpression.SPEAKING -> Color.parseColor("#00E5FF")
            BuddyExpression.SURPRISED -> Color.parseColor("#FFB300")
            BuddyExpression.SLEEPY -> Color.parseColor("#64799E")
            else -> Color.parseColor("#00E5FF")
        }
        eyePaint.color = faceStroke.color
        mouthPaint.color = faceStroke.color

        canvas.drawRoundRect(rect, 38f, 38f, faceFill)
        canvas.drawRoundRect(rect, 38f, 38f, faceStroke)

        val eyeY = h * 0.40f
        val leftX = w * 0.34f
        val rightX = w * 0.66f
        val blink = abs(sin(animTick * 0.5f)) < 0.08f
        val eyeHeight = when {
            expression == BuddyExpression.SLEEPY || blink -> 4f
            expression == BuddyExpression.SURPRISED -> 24f
            else -> 18f
        }

        canvas.drawRoundRect(leftX - 16f, eyeY - eyeHeight, leftX + 16f, eyeY + eyeHeight, 12f, 12f, eyePaint)
        canvas.drawRoundRect(rightX - 16f, eyeY - eyeHeight, rightX + 16f, eyeY + eyeHeight, 12f, 12f, eyePaint)

        val mouthY = h * 0.68f
        when (expression) {
            BuddyExpression.SPEAKING -> {
                val amp = 10f + abs(sin(animTick * 4f)) * 16f
                canvas.drawOval(w * 0.40f, mouthY - amp, w * 0.60f, mouthY + amp, mouthPaint)
            }
            BuddyExpression.THINKING -> {
                canvas.drawLine(w * 0.40f, mouthY, w * 0.60f, mouthY - 6f, mouthPaint)
            }
            BuddyExpression.SURPRISED -> {
                canvas.drawCircle(w * 0.50f, mouthY, 14f, mouthPaint)
            }
            BuddyExpression.SLEEPY -> {
                canvas.drawLine(w * 0.43f, mouthY, w * 0.57f, mouthY, mouthPaint)
            }
            else -> {
                val smileRect = RectF(w * 0.36f, mouthY - 18f, w * 0.64f, mouthY + 18f)
                canvas.drawArc(smileRect, 15f, 150f, false, mouthPaint)
            }
        }
    }
}
