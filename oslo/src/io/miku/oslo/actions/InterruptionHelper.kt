//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.actions

import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import io.miku.oslo.OsloConstants.TAG
import kotlin.math.max
import kotlin.math.roundToInt

class InterruptionHelper(
    private val context: Context,
    private val onStateChanged: () -> Unit,
) {
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private val telecomManager = context.getSystemService(TelecomManager::class.java)
    private val telephonyManager = context.getSystemService(TelephonyManager::class.java)
    private val handler = Handler(Looper.getMainLooper())

    private var registered = false
    private var callRinging = false
    private var alarmAlertBroadcast = false
    private var timerAlertBroadcast = false
    private var alarmAudioPlaying = false

    private var attenuatedByProxy = false
    private var attenuatedStream: Int? = null
    private var savedVolume: Int = -1

    val isCallRinging: Boolean
        get() = callRinging

    val isAlarmOrTimerFiring: Boolean
        get() = alarmAlertBroadcast || timerAlertBroadcast || alarmAudioPlaying

    val hasActiveInterruption: Boolean
        get() = isCallRinging || isAlarmOrTimerFiring

    private val callStateListener =
        object : TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                val ringing = state == TelephonyManager.CALL_STATE_RINGING
                if (callRinging != ringing) {
                    callRinging = ringing
                    if (!ringing && attenuatedStream == AudioManager.STREAM_RING) {
                        restoreVolume()
                    }
                    onStateChanged()
                }
            }
        }

    private val audioPlaybackCallback =
        object : AudioManager.AudioPlaybackCallback() {
            override fun onPlaybackConfigChanged(configs: MutableList<AudioPlaybackConfiguration>) {
                val playingAlarm = configs.any { cfg ->
                    cfg.audioAttributes.usage == AudioAttributes.USAGE_ALARM
                }
                if (alarmAudioPlaying != playingAlarm) {
                    alarmAudioPlaying = playingAlarm
                    if (!hasActiveInterruption) {
                        restoreVolume()
                    }
                    onStateChanged()
                }
            }
        }

    private val alertReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                ACTION_AOSP_ALARM_ALERT, ACTION_GOOGLE_ALARM_ALERT -> {
                    alarmAlertBroadcast = true
                    onStateChanged()
                }
                ACTION_AOSP_ALARM_DONE, ACTION_GOOGLE_ALARM_DONE -> {
                    alarmAlertBroadcast = false
                    if (!hasActiveInterruption) restoreVolume()
                    onStateChanged()
                }
                ACTION_AOSP_TIMER_ALERT, ACTION_GOOGLE_TIMER_ALERT -> {
                    timerAlertBroadcast = true
                    onStateChanged()
                }
                ACTION_AOSP_TIMER_DONE, ACTION_GOOGLE_TIMER_DONE -> {
                    timerAlertBroadcast = false
                    if (!hasActiveInterruption) restoreVolume()
                    onStateChanged()
                }
            }
        }
    }

    fun start() {
        if (registered) return
        registered = true

        try {
            telephonyManager?.registerTelephonyCallback(context.mainExecutor, callStateListener)
            callRinging = telephonyManager?.callState == TelephonyManager.CALL_STATE_RINGING
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register TelephonyCallback", t)
        }

        try {
            audioManager?.registerAudioPlaybackCallback(audioPlaybackCallback, handler)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register AudioPlaybackCallback", t)
        }

        val filter = IntentFilter().apply {
            addAction(ACTION_AOSP_ALARM_ALERT)
            addAction(ACTION_AOSP_ALARM_DONE)
            addAction(ACTION_AOSP_TIMER_ALERT)
            addAction(ACTION_AOSP_TIMER_DONE)
            addAction(ACTION_GOOGLE_ALARM_ALERT)
            addAction(ACTION_GOOGLE_ALARM_DONE)
            addAction(ACTION_GOOGLE_TIMER_ALERT)
            addAction(ACTION_GOOGLE_TIMER_DONE)
        }
        context.registerReceiver(alertReceiver, filter, Context.RECEIVER_EXPORTED)
    }

    fun stop() {
        if (!registered) return
        registered = false
        restoreVolume()
        try {
            telephonyManager?.unregisterTelephonyCallback(callStateListener)
        } catch (_: Throwable) {
        }
        try {
            audioManager?.unregisterAudioPlaybackCallback(audioPlaybackCallback)
        } catch (_: Throwable) {
        }
        try {
            context.unregisterReceiver(alertReceiver)
        } catch (_: Throwable) {
        }
    }

    fun silenceActiveInterruption(): Boolean {
        var handled = false
        if (callRinging) {
            try {
                telecomManager?.silenceRinger()
                handled = true
                Log.i(TAG, "Silenced incoming call ringer via Oslo swipe")
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to silence ringer", t)
            }
        }

        if (alarmAlertBroadcast || alarmAudioPlaying) {
            if (!launchDeskClockAction("android.intent.action.SNOOZE_ALARM")) {
                sendDeskClockBroadcast(ACTION_AOSP_ALARM_SNOOZE)
            }
            alarmAlertBroadcast = false
            alarmAudioPlaying = false
            handled = true
            Log.i(TAG, "Snoozed alarm via Oslo swipe")
        }

        if (timerAlertBroadcast) {
            if (!launchDeskClockAction("android.intent.action.DISMISS_TIMER")) {
                sendDeskClockBroadcast(ACTION_AOSP_TIMER_DONE)
            }
            timerAlertBroadcast = false
            handled = true
            Log.i(TAG, "Dismissed timer via Oslo swipe")
        }

        if (handled) {
            restoreVolume()
            onStateChanged()
        }
        return handled
    }

    fun attenuateVolume(): Boolean {
        val am = audioManager ?: return false
        if (!hasActiveInterruption) return false
        if (attenuatedByProxy || attenuatedStream != null) return false

        var scaledCount = 0
        for (cfg in am.activePlaybackConfigurations) {
            val usage = cfg.audioAttributes.usage
            if (usage == AudioAttributes.USAGE_ALARM ||
                usage == AudioAttributes.USAGE_NOTIFICATION_RINGTONE
            ) {
                try {
                    cfg.playerProxy?.setVolume(VOLUME_SCALE_FACTOR)
                    scaledCount++
                } catch (t: Throwable) {
                    Log.w(TAG, "Failed playerProxy volume attenuation for usage=$usage", t)
                }
            }
        }
        if (scaledCount > 0) {
            attenuatedByProxy = true
            Log.i(TAG, "Attenuated $scaledCount active interruption player(s)")
            return true
        }

        val stream = if (callRinging) AudioManager.STREAM_RING else AudioManager.STREAM_ALARM
        val current = am.getStreamVolume(stream)
        val minVol = am.getStreamMinVolume(stream)
        val reduced = max(max(minVol, 1), (current * 0.35f).roundToInt())
        if (current <= reduced) {
            return false
        }

        savedVolume = current
        attenuatedStream = stream
        am.setStreamVolume(stream, reduced, 0)
        Log.i(TAG, "Attenuated stream=$stream volume from $current to $reduced")
        return true
    }

    fun restoreVolume() {
        attenuatedByProxy = false
        val stream = attenuatedStream ?: return
        val prev = savedVolume
        attenuatedStream = null
        savedVolume = -1
        if (prev >= 0) {
            try {
                audioManager?.setStreamVolume(stream, prev, 0)
                Log.i(TAG, "Restored stream=$stream volume to $prev")
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to restore volume", t)
            }
        }
    }

    private fun launchDeskClockAction(action: String): Boolean {
        return try {
            val intent = Intent(action).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                putExtra(
                    Intent.EXTRA_REFERRER,
                    Uri.parse("android-app://${context.packageName}"),
                )
            }
            val options = ActivityOptions.makeBasic().apply {
                setDisallowEnterPictureInPictureWhileLaunching(true)
            }
            context.startActivityAsUser(intent, options.toBundle(), UserHandle.CURRENT)
            true
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "No activity handles $action", e)
            false
        } catch (t: Throwable) {
            Log.w(TAG, "Failed starting $action", t)
            false
        }
    }

    private fun sendDeskClockBroadcast(action: String) {
        try {
            context.sendBroadcast(Intent(action))
        } catch (t: Throwable) {
            Log.w(TAG, "Failed sending broadcast $action", t)
        }
    }

    companion object {
        private const val VOLUME_SCALE_FACTOR = 0.125f
        private const val ACTION_AOSP_ALARM_ALERT = "com.android.deskclock.ALARM_ALERT"
        private const val ACTION_AOSP_ALARM_DONE = "com.android.deskclock.ALARM_DONE"
        private const val ACTION_AOSP_ALARM_SNOOZE = "com.android.deskclock.ALARM_SNOOZE"
        private const val ACTION_AOSP_TIMER_ALERT = "com.android.deskclock.TIMER_ALERT"
        private const val ACTION_AOSP_TIMER_DONE = "com.android.deskclock.TIMER_DONE"

        private const val ACTION_GOOGLE_ALARM_ALERT = "com.google.android.deskclock.action.ALARM_ALERT"
        private const val ACTION_GOOGLE_ALARM_DONE = "com.google.android.deskclock.action.ALARM_DONE"
        private const val ACTION_GOOGLE_TIMER_ALERT = "com.google.android.deskclock.action.TIMER_ALERT"
        private const val ACTION_GOOGLE_TIMER_DONE = "com.google.android.deskclock.action.TIMER_DONE"
    }
}
