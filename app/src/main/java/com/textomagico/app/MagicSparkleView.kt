package com.textomagico.app

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.view.View
import android.view.animation.DecelerateInterpolator
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

class MagicSparkleView(context: Context, private val onFinished: () -> Unit) : View(context) {

    private data class Particle(
        var x: Float,
        var y: Float,
        val vx: Float,
        val vy: Float,
        val size: Float,
        val color: Int,
        val isStar: Boolean,
        val phase: Float
    )

    private val particles = mutableListOf<Particle>()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val starPath = Path()
    private var progress = 0f
    private var initialized = false
    private val density = context.resources.displayMetrics.density

    private val colors = intArrayOf(
        Color.parseColor("#F59E0B"), // Ouro intenso (destaca no fundo branco)
        Color.parseColor("#FBBF24"), // Ambar dourado
        Color.parseColor("#10B981"), // Verde esmeralda
        Color.parseColor("#059669"), // Esmeralda vibrante
        Color.parseColor("#FDE047")  // Amarelo brilho
    )

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized && w > 0 && h > 0) {
            initialized = true
            spawnParticles(w.toFloat(), h.toFloat())
            startAnimation()
        }
    }

    private fun spawnParticles(w: Float, h: Float) {
        val centerX = w * 0.5f
        val centerY = h * 0.42f // Foca na area visivel acima do teclado
        for (i in 0 until 120) {
            val angle = Random.nextDouble(0.0, Math.PI * 2)
            val speed = (Random.nextFloat() * 7.5f + 2.0f) * density
            val startX = centerX + (Random.nextFloat() - 0.5f) * (w * 0.85f)
            val startY = centerY + (Random.nextFloat() - 0.5f) * (h * 0.32f)
            particles.add(
                Particle(
                    x = startX,
                    y = startY,
                    vx = (cos(angle) * speed).toFloat(),
                    vy = (sin(angle) * speed).toFloat() - (2.5f * density),
                    size = (Random.nextFloat() * 9f + 6f) * density,
                    color = colors[Random.nextInt(colors.size)],
                    isStar = i % 3 != 0,
                    phase = Random.nextFloat() * 6.28f
                )
            )
        }
    }

    private fun startAnimation() {
        val animator = ValueAnimator.ofFloat(0f, 1f)
        animator.duration = 1800L
        animator.interpolator = DecelerateInterpolator()
        animator.addUpdateListener { anim ->
            progress = anim.animatedValue as Float
            for (p in particles) {
                p.x += p.vx * (1f - progress * 0.55f)
                p.y += p.vy * (1f - progress * 0.55f) + (0.28f * density)
            }
            invalidate()
            if (progress >= 1f) {
                onFinished()
            }
        }
        animator.start()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val fade = when {
            progress < 0.7f -> 1f
            else -> ((1f - progress) / 0.3f).coerceIn(0f, 1f)
        }

        for (p in particles) {
            val twinkle = (0.6f + 0.4f * sin(progress * 22f + p.phase)).coerceIn(0f, 1f)
            val alphaVal = (255 * fade * twinkle).toInt().coerceIn(0, 255)
            val currentSize = p.size * (1f - progress * 0.25f)

            // Halo luminoso suave atras da particula
            glowPaint.color = p.color
            glowPaint.alpha = (alphaVal * 0.32f).toInt()
            canvas.drawCircle(p.x, p.y, currentSize * 1.15f, glowPaint)

            paint.color = p.color
            paint.alpha = alphaVal

            if (p.isStar) {
                drawFourPointStar(canvas, p.x, p.y, currentSize)
            } else {
                canvas.drawCircle(p.x, p.y, currentSize * 0.48f, paint)
            }
        }
    }

    private fun drawFourPointStar(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        val inner = r * 0.26f
        starPath.reset()
        starPath.moveTo(cx, cy - r)
        starPath.lineTo(cx + inner, cy - inner)
        starPath.lineTo(cx + r, cy)
        starPath.lineTo(cx + inner, cy + inner)
        starPath.lineTo(cx, cy + r)
        starPath.lineTo(cx - inner, cy + inner)
        starPath.lineTo(cx - r, cy)
        starPath.lineTo(cx - inner, cy - inner)
        starPath.close()
        canvas.drawPath(starPath, paint)
    }
}
