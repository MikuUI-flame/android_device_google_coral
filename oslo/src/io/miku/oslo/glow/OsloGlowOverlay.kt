//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.glow

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager

class OsloGlowOverlay(private val context: Context) {
    private val windowManager = context.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var glowView: OsloGlowView? = null
    private var attached = false
    private var shouldAmbientBeActive = false
    private var enabled = true

    private val detachRunnable = Runnable {
        if (!shouldAmbientBeActive && glowView?.isEffectRunning != true) {
            detachInternal()
        }
    }

    fun setConfig(enabled: Boolean, ambientActive: Boolean) {
        handler.post {
            this.enabled = enabled
            this.shouldAmbientBeActive = enabled && ambientActive

            if (!enabled) {
                glowView?.cancelAll()
                detachInternal()
                return@post
            }

            if (shouldAmbientBeActive) {
                handler.removeCallbacks(detachRunnable)
                val view = ensureAttached() ?: return@post
                view.setAmbientActive(true)
            } else {
                glowView?.setAmbientActive(false)
                scheduleDetachIfIdle()
            }
        }
    }

    fun showFlick(leftToRight: Boolean) {
        handler.post {
            if (!enabled) return@post
            handler.removeCallbacks(detachRunnable)
            ensureAttached()?.playFlick(leftToRight)
        }
    }

    fun showTap() {
        handler.post {
            if (!enabled) return@post
            handler.removeCallbacks(detachRunnable)
            ensureAttached()?.playTap()
        }
    }

    fun showSwipe() {
        handler.post {
            if (!enabled) return@post
            handler.removeCallbacks(detachRunnable)
            ensureAttached()?.playSwipe()
        }
    }

    fun showReach() {
        handler.post {
            if (!enabled) return@post
            handler.removeCallbacks(detachRunnable)
            ensureAttached()?.playReach()
        }
    }

    fun destroy() {
        handler.post {
            handler.removeCallbacksAndMessages(null)
            glowView?.cancelAll()
            detachInternal()
            glowView = null
        }
    }

    private fun ensureAttached(): OsloGlowView? {
        val wm = windowManager ?: return null
        val view = glowView ?: OsloGlowView(context) { active ->
            if (!active && !shouldAmbientBeActive) {
                scheduleDetachIfIdle()
            }
        }.also { glowView = it }

        if (!attached) {
            val heightPx = (44f * context.resources.displayMetrics.density).toInt()
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                heightPx,
                WindowManager.LayoutParams.TYPE_SECURE_SYSTEM_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.TOP or Gravity.FILL_HORIZONTAL
                title = "OsloGlow"
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null)
            wm.addView(view, params)
            attached = true
        }
        return view
    }

    private fun scheduleDetachIfIdle() {
        handler.removeCallbacks(detachRunnable)
        handler.postDelayed(detachRunnable, 80L)
    }

    private fun detachInternal() {
        val wm = windowManager ?: return
        val view = glowView ?: return
        if (attached) {
            view.cancelAll()
            try {
                wm.removeViewImmediate(view)
            } catch (_: Throwable) {
            }
            attached = false
        }
    }
}
