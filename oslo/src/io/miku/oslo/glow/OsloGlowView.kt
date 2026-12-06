//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.glow

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.view.animation.PathInterpolator

class OsloGlowView(
    context: Context,
    private val onIdleChanged: (isAnimating: Boolean) -> Unit,
) : View(context) {

    private enum class EffectType {
        NONE,
        FLICK,
        TAP,
        SWIPE,
        REACH,
    }

    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ambientPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val cometPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private var ambientVisible = false
    private var ambientAlpha = 0f
    private var ambientAnimator: ValueAnimator? = null

    private var activeEffect = EffectType.NONE
    private var effectProgress = 0f
    private var flickLeftToRight = true
    private var effectAnimator: ValueAnimator? = null

    val isEffectRunning: Boolean
        get() = activeEffect != EffectType.NONE

    fun setAmbientActive(active: Boolean) {
        if (ambientVisible == active && ambientAnimator == null) {
            return
        }
        ambientVisible = active
        val target = if (active) 1f else 0f
        if (ambientAlpha == target) {
            ambientAnimator?.cancel()
            ambientAnimator = null
            invalidate()
            notifyIdleIfNeeded()
            return
        }

        ambientAnimator?.cancel()
        ambientAnimator = ValueAnimator.ofFloat(ambientAlpha, target).apply {
            duration = if (active) 260L else 200L
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                ambientAlpha = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    ambientAnimator = null
                    notifyIdleIfNeeded()
                }
            })
            start()
        }
    }

    fun playFlick(leftToRight: Boolean) {
        flickLeftToRight = leftToRight
        startEffect(EffectType.FLICK, 420L)
    }

    fun playTap() {
        startEffect(EffectType.TAP, 380L)
    }

    fun playSwipe() {
        startEffect(EffectType.SWIPE, 480L)
    }

    fun playReach() {
        startEffect(EffectType.REACH, 480L)
    }

    fun cancelAll() {
        ambientAnimator?.cancel()
        ambientAnimator = null
        ambientVisible = false
        ambientAlpha = 0f
        effectAnimator?.cancel()
        effectAnimator = null
        activeEffect = EffectType.NONE
        effectProgress = 0f
        invalidate()
    }

    private fun startEffect(type: EffectType, durationMs: Long) {
        effectAnimator?.cancel()
        activeEffect = type
        effectProgress = 0f
        onIdleChanged(true)

        effectAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = durationMs
            interpolator = when (type) {
                EffectType.FLICK -> PathInterpolator(0.22f, 0.85f, 0.25f, 1.0f)
                else -> PathInterpolator(0.4f, 0f, 0.2f, 1f)
            }
            addUpdateListener { anim ->
                effectProgress = anim.animatedValue as Float
                invalidate()
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    activeEffect = EffectType.NONE
                    effectProgress = 0f
                    effectAnimator = null
                    invalidate()
                    notifyIdleIfNeeded()
                }
            })
            start()
        }
    }

    private fun notifyIdleIfNeeded() {
        onIdleChanged(activeEffect != EffectType.NONE || ambientAlpha > 0f || ambientVisible)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        // Ambient ready hairline glow along top edge
        if (ambientAlpha > 0.005f) {
            drawAmbientGlow(canvas, w, h, ambientAlpha)
        }

        when (activeEffect) {
            EffectType.FLICK -> drawFlickWave(canvas, w, h, effectProgress, flickLeftToRight)
            EffectType.TAP -> drawTapPulse(canvas, w, h, effectProgress)
            EffectType.SWIPE -> drawSwipeWash(canvas, w, h, effectProgress)
            EffectType.REACH -> drawReachGlow(canvas, w, h, effectProgress)
            EffectType.NONE -> Unit
        }
    }

    private fun drawAmbientGlow(canvas: Canvas, w: Float, h: Float, alphaFraction: Float) {
        val density = resources.displayMetrics.density
        val bandHeight = (10f * density).coerceAtMost(h)
        val centerAlpha = (82 * alphaFraction).toInt().coerceIn(0, 255)
        ambientPaint.shader = LinearGradient(
            0f, 0f, 0f, bandHeight,
            intArrayOf(
                Color.argb(centerAlpha, 128, 224, 255),
                Color.argb((centerAlpha * 0.4f).toInt(), 160, 232, 255),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.45f, 1f),
            Shader.TileMode.CLAMP,
        )
        // Fade horizontally at left and right edges by drawing soft core in middle 72%
        val inset = w * 0.08f
        canvas.drawRect(inset, 0f, w - inset, bandHeight, ambientPaint)
    }

    private fun smoothEnvelope(t: Float, riseEnd: Float = 0.2f, fallStart: Float = 0.65f): Float {
        val clamped = t.coerceIn(0f, 1f)
        val raw = when {
            clamped <= 0f || clamped >= 1f -> 0f
            clamped < riseEnd -> clamped / riseEnd
            clamped > fallStart -> (1f - clamped) / (1f - fallStart)
            else -> 1f
        }.coerceIn(0f, 1f)
        // Smoothstep cubic ease-in/ease-out so edges start and end cleanly at zero
        return raw * raw * (3f - 2f * raw)
    }

    private fun drawFlickWave(
        canvas: Canvas,
        w: Float,
        h: Float,
        t: Float,
        leftToRight: Boolean,
    ) {
        val fade = smoothEnvelope(t, riseEnd = 0.16f, fallStart = 0.68f)
        if (fade <= 0.001f) return

        val travelSpan = w * 1.12f
        val startX = if (leftToRight) -w * 0.06f else w * 1.06f
        val endX = if (leftToRight) startX + travelSpan else startX - travelSpan
        val cx = startX + (endX - startX) * t
        val radiusX = w * 0.34f
        val radiusY = h * 0.92f

        canvas.save()
        canvas.scale(1f, radiusY / radiusX, cx, 0f)
        cometPaint.shader = RadialGradient(
            cx, 0f, radiusX,
            intArrayOf(
                Color.argb((232 * fade).toInt(), 224, 248, 255),
                Color.argb((165 * fade).toInt(), 110, 214, 248),
                Color.argb((52 * fade).toInt(), 120, 185, 255),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.32f, 0.70f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, 0f, radiusX, cometPaint)
        canvas.restore()
    }

    private fun drawTapPulse(canvas: Canvas, w: Float, h: Float, t: Float) {
        val fade = smoothEnvelope(t, riseEnd = 0.22f, fallStart = 0.50f)
        if (fade <= 0.001f) return
        val cx = w * 0.5f
        val radius = (w * 0.14f) + (w * 0.30f * t)
        val scaleY = (h / radius).coerceIn(0.18f, 0.55f)

        canvas.save()
        canvas.scale(1f, scaleY, cx, 0f)
        edgePaint.shader = RadialGradient(
            cx, 0f, radius,
            intArrayOf(
                Color.argb((235 * fade).toInt(), 232, 251, 255),
                Color.argb((155 * fade).toInt(), 108, 216, 255),
                Color.argb((45 * fade).toInt(), 120, 185, 255),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.42f, 0.74f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, 0f, radius, edgePaint)
        canvas.restore()
    }

    private fun drawSwipeWash(canvas: Canvas, w: Float, h: Float, t: Float) {
        val fade = smoothEnvelope(t, riseEnd = 0.20f, fallStart = 0.58f)
        if (fade <= 0.001f) return
        val depth = h * (0.45f + 0.55f * (1f - (1f - t) * (1f - t)))
        val peakAlpha = (205 * fade).toInt()

        edgePaint.shader = LinearGradient(
            0f, 0f, 0f, depth,
            intArrayOf(
                Color.argb(peakAlpha, 200, 244, 255),
                Color.argb((peakAlpha * 0.48f).toInt(), 108, 208, 255),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, depth, edgePaint)
    }

    private fun drawReachGlow(canvas: Canvas, w: Float, h: Float, t: Float) {
        val fade = smoothEnvelope(t, riseEnd = 0.32f, fallStart = 0.62f)
        if (fade <= 0.001f) return
        val cx = w * 0.5f
        val radius = w * (0.28f + 0.24f * t)
        val scaleY = (h * 0.85f) / radius

        canvas.save()
        canvas.scale(1f, scaleY, cx, 0f)
        edgePaint.shader = RadialGradient(
            cx, 0f, radius,
            intArrayOf(
                Color.argb((170 * fade).toInt(), 210, 246, 255),
                Color.argb((90 * fade).toInt(), 116, 216, 255),
                Color.argb((32 * fade).toInt(), 125, 190, 255),
                Color.TRANSPARENT,
            ),
            floatArrayOf(0f, 0.45f, 0.76f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, 0f, radius, edgePaint)
        canvas.restore()
    }
}
