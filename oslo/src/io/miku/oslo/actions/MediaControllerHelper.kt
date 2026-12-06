//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.actions

import android.content.Context
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.os.UserHandle
import android.util.Log
import io.miku.oslo.OsloConstants.TAG

class MediaControllerHelper(
    private val context: Context,
    private val onStateChanged: () -> Unit,
) {
    private val mediaSessionManager = context.getSystemService(MediaSessionManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private val trackedControllers = mutableListOf<MediaController>()
    private var registered = false
    private var wasMediaPlaying = false
    private var lastPlaybackTimestampMs = 0L
    private var lastCommandTimestampMs = 0L

    private val expireRunnable = Runnable {
        onStateChanged()
    }

    val isMediaPlaying: Boolean
        get() = trackedControllers.any {
            isPlaybackActive(it.playbackState?.state)
        }

    val hasControllableMedia: Boolean
        get() {
            if (isMediaPlaying) return true
            if (trackedControllers.isEmpty()) return false
            val elapsed = SystemClock.elapsedRealtime() - lastPlaybackTimestampMs
            return lastPlaybackTimestampMs > 0L && elapsed <= RECENT_MEDIA_WINDOW_MS
        }

    private val controllerCallback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) {
            refreshState()
        }
    }

    private val sessionsChangedListener =
        MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            updateControllers(controllers ?: emptyList())
        }

    fun start() {
        if (registered) return
        registered = true
        try {
            val mgr = mediaSessionManager ?: return
            mgr.addOnActiveSessionsChangedListener(
                null,
                UserHandle.ALL,
                context.mainExecutor,
                sessionsChangedListener,
            )
            updateControllers(mgr.getActiveSessionsForUser(null, UserHandle.ALL))
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register MediaSession listener", t)
        }
    }

    fun stop() {
        if (!registered) return
        registered = false
        handler.removeCallbacks(expireRunnable)
        try {
            mediaSessionManager?.removeOnActiveSessionsChangedListener(sessionsChangedListener)
        } catch (_: Throwable) {
        }
        trackedControllers.forEach { controller ->
            try {
                controller.unregisterCallback(controllerCallback)
            } catch (_: Throwable) {
            }
        }
        trackedControllers.clear()
    }

    fun skipNext(): Boolean = dispatchTransportCommand("skipNext") { ctrl ->
        ctrl.transportControls.skipToNext()
    }

    fun skipPrevious(): Boolean = dispatchTransportCommand("skipPrevious") { ctrl ->
        ctrl.transportControls.skipToPrevious()
    }

    fun togglePlayPause(): Boolean = dispatchTransportCommand("togglePlayPause") { ctrl ->
        val state = ctrl.playbackState?.state
        if (state == PlaybackState.STATE_PLAYING) {
            ctrl.transportControls.pause()
        } else {
            ctrl.transportControls.play()
        }
    }

    private fun dispatchTransportCommand(
        label: String,
        action: (MediaController) -> Unit,
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastCommandTimestampMs < COMMAND_DEBOUNCE_MS) {
            return false
        }
        val target = selectTargetController() ?: return false
        return try {
            action(target)
            lastCommandTimestampMs = now
            Log.i(TAG, "Dispatched $label to ${target.packageName}")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed $label on ${target.packageName}", t)
            false
        }
    }

    private fun isPlaybackActive(state: Int?): Boolean = when (state) {
        PlaybackState.STATE_PLAYING,
        PlaybackState.STATE_BUFFERING,
        PlaybackState.STATE_CONNECTING,
        PlaybackState.STATE_FAST_FORWARDING,
        PlaybackState.STATE_REWINDING,
        PlaybackState.STATE_SKIPPING_TO_NEXT,
        PlaybackState.STATE_SKIPPING_TO_PREVIOUS -> true
        else -> false
    }

    private fun selectTargetController(): MediaController? {
        return trackedControllers.firstOrNull {
            isPlaybackActive(it.playbackState?.state)
        } ?: trackedControllers.firstOrNull()
    }

    private fun updateControllers(controllers: List<MediaController>) {
        trackedControllers.forEach { old ->
            try {
                old.unregisterCallback(controllerCallback)
            } catch (_: Throwable) {
            }
        }
        trackedControllers.clear()
        trackedControllers.addAll(controllers)
        trackedControllers.forEach { ctrl ->
            try {
                ctrl.registerCallback(controllerCallback, handler)
            } catch (_: Throwable) {
            }
        }
        refreshState()
    }

    private fun refreshState() {
        handler.removeCallbacks(expireRunnable)
        val now = SystemClock.elapsedRealtime()
        val playing = isMediaPlaying
        // Keep the control window alive when playback briefly stops during a track skip.
        if (playing || wasMediaPlaying) {
            lastPlaybackTimestampMs = now
        }
        wasMediaPlaying = playing
        if (!playing && hasControllableMedia) {
            val remaining = RECENT_MEDIA_WINDOW_MS - (now - lastPlaybackTimestampMs)
            if (remaining > 0L) {
                handler.postDelayed(expireRunnable, remaining + 50L)
            }
        }
        onStateChanged()
    }

    companion object {
        private const val RECENT_MEDIA_WINDOW_MS = 30_000L
        private const val COMMAND_DEBOUNCE_MS = 350L
    }
}
