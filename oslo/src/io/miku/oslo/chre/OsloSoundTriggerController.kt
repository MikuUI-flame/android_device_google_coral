//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.chre

import android.content.Context
import android.media.soundtrigger.SoundTriggerDetector
import android.media.soundtrigger.SoundTriggerManager
import android.os.Handler
import android.os.Looper
import android.util.Log
import io.miku.oslo.OsloConstants.TAG
import java.util.Random
import java.util.UUID

/**
 * Controls the Knowles IAxxx SoundTrigger sensor model (`SENSOR_MANAGER_MODEL`)
 * required to load `OsloSensorPackage.bin` and bring up the Soli radar path
 * before CHRE gesture events can fire.
 */
class OsloSoundTriggerController(
    private val context: Context,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val random = Random()

    private var soundTriggerManager: SoundTriggerManager? = null
    private var detector: SoundTriggerDetector? = null
    private var model: SoundTriggerManager.Model? = null
    private var desiredEnabled = false
    private var pluginLoaded = false

    private val reloadRunnable = Runnable {
        if (desiredEnabled) {
            unloadPlugin()
            loadPlugin()
        }
    }

    private val detectorCallback = object : SoundTriggerDetector.Callback() {
        override fun onAvailabilityChanged(status: Int) {
            Log.d(TAG, "SoundTrigger availability changed: status=$status")
        }

        override fun onDetected(eventPayload: SoundTriggerDetector.EventPayload) {
            Log.d(TAG, "SoundTrigger onDetected")
        }

        override fun onError() {
            Log.w(TAG, "SoundTrigger sensor model error, scheduling reload")
            pluginLoaded = false
            scheduleReload()
        }

        override fun onRecognitionPaused() {
            Log.d(TAG, "SoundTrigger recognition paused")
        }

        override fun onRecognitionResumed() {
            Log.d(TAG, "SoundTrigger recognition resumed")
        }
    }

    fun setEnabled(enabled: Boolean) {
        desiredEnabled = enabled
        handler.removeCallbacks(reloadRunnable)
        if (enabled) {
            loadPlugin()
        } else {
            unloadPlugin()
        }
    }

    fun onHubReset() {
        if (desiredEnabled || pluginLoaded) {
            handler.removeCallbacks(reloadRunnable)
            handler.postDelayed({
                unloadPlugin()
                if (desiredEnabled) {
                    loadPlugin()
                }
            }, RELOAD_DELAY_MS)
        }
    }

    fun release() {
        desiredEnabled = false
        handler.removeCallbacksAndMessages(null)
        unloadPlugin()
        detector = null
        soundTriggerManager = null
    }

    private fun ensureInitialized(): Boolean {
        if (soundTriggerManager != null && model != null) {
            return true
        }
        return try {
            val mgr = soundTriggerManager ?: context.getSystemService(SoundTriggerManager::class.java)
            if (mgr == null) {
                Log.w(TAG, "SoundTriggerManager service unavailable")
                return false
            }
            val mdl = model ?: run {
                val data = ByteArray(MODEL_DATA_SIZE)
                random.nextBytes(data)
                SoundTriggerManager.Model.create(SENSOR_MODEL_UUID, SENSOR_MODEL_UUID, data)
            }
            soundTriggerManager = mgr
            model = mdl
            true
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to initialize SoundTrigger for Oslo", t)
            soundTriggerManager = null
            detector = null
            false
        }
    }

    private fun loadPlugin() {
        if (pluginLoaded) return
        if (!ensureInitialized()) {
            scheduleReload()
            return
        }
        val mgr = soundTriggerManager ?: return
        val mdl = model ?: return

        try {
            mgr.updateModel(mdl)
            val det = mgr.createSoundTriggerDetector(
                SENSOR_MODEL_UUID,
                detectorCallback,
                handler,
            )
            if (det == null) {
                Log.w(TAG, "Failed to create SoundTriggerDetector for Oslo sensor model")
                runCatching { mgr.deleteModel(SENSOR_MODEL_UUID) }
                scheduleReload()
                return
            }
            detector = det
            val started = det.startRecognition(
                SoundTriggerDetector.RECOGNITION_FLAG_ALLOW_MULTIPLE_TRIGGERS,
            )
            if (started) {
                pluginLoaded = true
                Log.i(TAG, "Loaded Oslo SoundTrigger sensor plugin")
            } else {
                Log.e(TAG, "SoundTriggerDetector.startRecognition returned false")
                detector = null
                runCatching { mgr.deleteModel(SENSOR_MODEL_UUID) }
                scheduleReload()
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to load Oslo SoundTrigger sensor plugin", t)
            detector = null
            runCatching { mgr.deleteModel(SENSOR_MODEL_UUID) }
            soundTriggerManager = null
            scheduleReload()
        }
    }

    private fun unloadPlugin() {
        handler.removeCallbacks(reloadRunnable)
        if (!pluginLoaded) return
        runCatching { detector?.stopRecognition() }
            .onFailure { Log.w(TAG, "Failed stopping Oslo SoundTrigger recognition", it) }
        detector = null
        runCatching { soundTriggerManager?.deleteModel(SENSOR_MODEL_UUID) }
            .onFailure { Log.w(TAG, "Failed deleting Oslo SoundTrigger model", it) }
        pluginLoaded = false
        Log.i(TAG, "Unloaded Oslo SoundTrigger sensor plugin")
    }

    private fun scheduleReload() {
        if (!desiredEnabled) return
        handler.removeCallbacks(reloadRunnable)
        handler.postDelayed(reloadRunnable, RELOAD_DELAY_MS)
    }

    companion object {
        private val SENSOR_MODEL_UUID = UUID.fromString("5c0c296d-204c-4c2b-9f85-e50746caf914")
        private const val MODEL_DATA_SIZE = 1024
        private const val RELOAD_DELAY_MS = 5000L
    }
}
