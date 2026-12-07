package com.friday.assistant.ui.common

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.cos
import kotlin.math.sin

class AnimatedAiOrbView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class OrbMode { IDLE, LISTENING, THINKING, SPEAKING, EXECUTING }

    private var mode: OrbMode = OrbMode.IDLE
    private var phase = 0f
    private var voiceAmplitude = 0f

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f
    }
    private val corePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val nodePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#00E5FF")
    }

    private val animator = ValueAnimator.ofFloat(0f, (Math.PI * 2).toFloat()).apply {
        duration = 3200L
        repeatCount = ValueAnimator.INFINITE
        interpolator = LinearInterpolator()
        addUpdateListener {
            phase = it.animatedValue as Float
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

    fun setMode(newMode: OrbMode) {
        mode = newMode
        invalidate()
    }

    fun setVoiceAmplitude(rms: Float) {
        voiceAmplitude = rms.coerceIn(0f, 1f)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = (minOf(width, height) * 0.32f).coerceAtLeast(24f)
        val pulse = sin(phase.toDouble()).toFloat() * 0.08f + voiceAmplitude * 0.22f
        val radius = baseRadius * (1f + pulse)

        val primaryColor = when (mode) {
            OrbMode.IDLE -> Color.parseColor("#00E5FF")
            OrbMode.LISTENING -> Color.parseColor("#00E676")
            OrbMode.THINKING -> Color.parseColor("#8C52FF")
            OrbMode.SPEAKING -> Color.parseColor("#2979FF")
            OrbMode.EXECUTING -> Color.parseColor("#FFB300")
        }

        glowPaint.shader = RadialGradient(
            cx, cy, radius * 1.85f,
            intArrayOf(Color.argb(120, Color.red(primaryColor), Color.green(primaryColor), Color.blue(primaryColor)), Color.TRANSPARENT),
            floatArrayOf(0.2f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 1.85f, glowPaint)

        ringPaint.color = primaryColor
        ringPaint.alpha = 210
        canvas.drawCircle(cx, cy, radius * 1.25f, ringPaint)

        ringPaint.color = Color.parseColor("#8C52FF")
        ringPaint.alpha = 150
        canvas.drawCircle(cx, cy, radius * 0.92f, ringPaint)

        corePaint.shader = RadialGradient(
            cx, cy, radius * 0.65f,
            intArrayOf(Color.WHITE, primaryColor, Color.parseColor("#0A1124")),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius * 0.65f, corePaint)

        // Orbiting telemetry nodes
        nodePaint.color = primaryColor
        for (i in 0 until 3) {
            val angle = phase + i * (Math.PI.toFloat() * 2f / 3f)
            val nx = cx + cos(angle) * radius * 1.25f
            val ny = cy + sin(angle) * radius * 1.25f
            canvas.drawCircle(nx, ny, 5.5f, nodePaint)
        }
    }
}
