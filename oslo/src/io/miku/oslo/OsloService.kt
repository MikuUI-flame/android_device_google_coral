//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.hardware.display.DisplayManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioPlaybackConfiguration
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.Display
import android.view.Surface
import io.miku.oslo.OsloConstants.TAG
import io.miku.oslo.actions.InterruptionHelper
import io.miku.oslo.actions.MediaControllerHelper
import io.miku.oslo.chre.OsloChreClient
import io.miku.oslo.chre.OsloChreListener
import io.miku.oslo.chre.OsloSoundTriggerController
import io.miku.oslo.glow.OsloGlowOverlay
import io.miku.oslo.proto.nano.OsloMessages

class OsloService : Service(), SharedPreferences.OnSharedPreferenceChangeListener, OsloChreListener {
    private lateinit var prefs: SharedPreferences
    private lateinit var powerManager: PowerManager
    private lateinit var audioManager: AudioManager
    private var displayManager: DisplayManager? = null
    private lateinit var vibrator: Vibrator
    private lateinit var chreClient: OsloChreClient
    private lateinit var soundTriggerController: OsloSoundTriggerController
    private lateinit var mediaHelper: MediaControllerHelper
    private lateinit var interruptionHelper: InterruptionHelper
    private lateinit var glowOverlay: OsloGlowOverlay

    private val handler = Handler(Looper.getMainLooper())

    private var screenInteractive = true
    private var airplaneModeOn = false
    private var batterySaverOn = false
    private var wirelessCharging = false
    private var localSpeakerPlaying = false
    private var lastScreenOffMs = 0L
    private var reachWakeArmPending = false
    private var presenceAwaySeen = false
    private var prevReachDetected = false
    private var lastGatingMode = -1

    private var flickActive = false
    private var tapActive = false
    private var swipeActive = false
    private var reachActive = false
    private var presenceActive = false
    private var lastAudioPlaybackParam = -1
    private var lastWirelessParam = -1
    private var activeGestureSensitivity = OsloProtocol.SENSITIVITY_MEDIUM
    private var activeReachSensitivity = OsloProtocol.SENSITIVITY_LOW
    private var activeWakeSensitivity = OsloProtocol.SENSITIVITY_LOW

    private var lastWakeUpMs = 0L

    private val armWakeReachRunnable = Runnable {
        if (!screenInteractive && reachWakeArmPending) {
            reachWakeArmPending = false
            syncGestures()
        }
    }

    private val audioPlaybackCallback = object : AudioManager.AudioPlaybackCallback() {
        override fun onPlaybackConfigChanged(configs: List<AudioPlaybackConfiguration>) {
            updateLocalSpeakerState(configs)
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            updateLocalSpeakerState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            updateLocalSpeakerState()
        }
    }

    private val airplaneObserver = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            updateAirplaneMode()
            syncGestures()
        }
    }

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    screenInteractive = true
                    handler.removeCallbacks(armWakeReachRunnable)
                    reachWakeArmPending = false
                    presenceAwaySeen = false
                    prevReachDetected = false
                    syncGestures()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    screenInteractive = false
                    lastScreenOffMs = SystemClock.elapsedRealtime()
                    presenceAwaySeen = false
                    prevReachDetected = false
                    reachWakeArmPending = true
                    handler.removeCallbacks(armWakeReachRunnable)
                    handler.postDelayed(armWakeReachRunnable, SCREEN_OFF_REACH_DELAY_MS)
                    syncGestures()
                }
                PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                    batterySaverOn = powerManager.isPowerSaveMode
                    syncGestures()
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
                    val wireless = (plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS) != 0
                    if (wirelessCharging != wireless) {
                        wirelessCharging = wireless
                        syncParams()
                    }
                }
                OsloConstants.ACTION_PREVIEW_GLOW -> {
                    if (prefs.isGlowFeedbackEnabled(this@OsloService) && screenInteractive) {
                        glowOverlay.setConfig(enabled = true, ambientActive = false)
                        glowOverlay.showFlick(leftToRight = true)
                        handler.postDelayed({ syncGestures() }, 600L)
                    }
                }
            }
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "Starting OsloService")

        prefs = getDePrefs()
        powerManager = getSystemService(PowerManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        displayManager = getSystemService(DisplayManager::class.java)
        val vibratorManager = getSystemService(VibratorManager::class.java)
        vibrator = vibratorManager.defaultVibrator

        screenInteractive = powerManager.isInteractive
        if (!screenInteractive) {
            lastScreenOffMs = SystemClock.elapsedRealtime()
            presenceAwaySeen = false
            prevReachDetected = false
            reachWakeArmPending = false
        }
        batterySaverOn = powerManager.isPowerSaveMode
        updateAirplaneMode()

        glowOverlay = OsloGlowOverlay(this)
        mediaHelper = MediaControllerHelper(this) { syncGestures() }
        interruptionHelper = InterruptionHelper(this) { syncGestures() }
        soundTriggerController = OsloSoundTriggerController(this)
        chreClient = OsloChreClient(this, this)

        val initialized = chreClient.init()
        Log.i(TAG, "Oslo CHRE init=$initialized")

        prefs.registerOnSharedPreferenceChangeListener(this)
        contentResolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.AIRPLANE_MODE_ON),
            false,
            airplaneObserver,
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        registerReceiver(systemReceiver, filter)
        registerReceiver(
            systemReceiver,
            IntentFilter(OsloConstants.ACTION_PREVIEW_GLOW),
            Context.RECEIVER_EXPORTED,
        )

        audioManager.registerAudioPlaybackCallback(audioPlaybackCallback, handler)
        audioManager.registerAudioDeviceCallback(audioDeviceCallback, handler)
        updateLocalSpeakerState()

        mediaHelper.start()
        interruptionHelper.start()
        pushInitialConfig()
        syncGestures(force = true)
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        try {
            audioManager.unregisterAudioPlaybackCallback(audioPlaybackCallback)
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback)
        } catch (_: Throwable) {
        }
        try {
            contentResolver.unregisterContentObserver(airplaneObserver)
        } catch (_: Throwable) {
        }
        try {
            unregisterReceiver(systemReceiver)
        } catch (_: Throwable) {
        }
        mediaHelper.stop()
        interruptionHelper.stop()
        chreClient.disableFlick()
        chreClient.disableTap()
        chreClient.disableSwipe()
        chreClient.disableReach()
        chreClient.disablePresence()
        soundTriggerController.release()
        chreClient.release()
        glowOverlay.destroy()
        super.onDestroy()
    }

    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        syncGestures()
    }

    override fun onNanoappLoaded() {
        pushInitialConfig()
        syncGestures(force = true)
    }

    override fun onHubReset() {
        soundTriggerController.onHubReset()
    }

    override fun onFlick(output: OsloMessages.FlickOutput) {
        if (!output.detected) return
        Log.i(TAG, "Flick detected: direction=${output.direction}, likelihood=${output.likelihood}, distance=${output.distance}")
        if (!prefs.isEnabled(this) || !prefs.isSkipSongsEnabled(this)) return

        val adjustedDirection = adjustDirectionForDisplayRotation(output.direction)
        val rightToLeftNext = !prefs.isReverseSkip(this)
        val wantNext: Boolean
        val leftToRightWave: Boolean

        when (adjustedDirection) {
            OsloProtocol.DIR_EAST,
            OsloProtocol.DIR_NORTH_EAST,
            OsloProtocol.DIR_SOUTH_EAST -> {
                // Hand moving left -> right (EAST)
                wantNext = !rightToLeftNext
                leftToRightWave = true
            }
            OsloProtocol.DIR_WEST,
            OsloProtocol.DIR_NORTH_WEST,
            OsloProtocol.DIR_SOUTH_WEST -> {
                // Hand moving right -> left (WEST)
                wantNext = rightToLeftNext
                leftToRightWave = false
            }
            else -> return
        }

        val handled = if (wantNext) {
            mediaHelper.skipNext()
        } else {
            mediaHelper.skipPrevious()
        }
        if (handled) {
            triggerHaptic(VIB_FLICK)
            if (screenInteractive && prefs.isGlowFeedbackEnabled(this)) {
                glowOverlay.showFlick(leftToRightWave)
            }
        }
    }

    override fun onTap(output: OsloMessages.TapOutput) {
        if (!output.detected) return
        Log.i(TAG, "Tap detected: likelihood=${output.likelihood}, distance=${output.distance}")
        if (!prefs.isEnabled(this) || !prefs.isTapMediaEnabled(this)) return

        if (mediaHelper.togglePlayPause()) {
            triggerHaptic(VIB_TAP)
            if (screenInteractive && prefs.isGlowFeedbackEnabled(this)) {
                glowOverlay.showTap()
            }
        }
    }

    override fun onSwipe(output: OsloMessages.SwipeOutput) {
        if (!output.detected) return
        Log.i(TAG, "Swipe detected: direction=${output.direction}, likelihood=${output.likelihood}, distance=${output.distance}")
        if (!prefs.isEnabled(this) || !prefs.isSilenceGesturesEnabled(this)) return

        if (interruptionHelper.silenceActiveInterruption()) {
            triggerHaptic(VIB_SWIPE)
            if (screenInteractive && prefs.isGlowFeedbackEnabled(this)) {
                glowOverlay.showSwipe()
            }
        }
    }

    override fun onReach(output: OsloMessages.ReachOutput) {
        val wasDetected = prevReachDetected
        prevReachDetected = output.detected
        if (!output.detected) return
        Log.i(TAG, "Reach detected: likelihood=${output.likelihood}, distance=${output.distance}")
        if (!prefs.isEnabled(this)) return

        if (interruptionHelper.hasActiveInterruption && prefs.isAttenuateVolumeEnabled(this)) {
            if (interruptionHelper.attenuateVolume() && screenInteractive &&
                prefs.isGlowFeedbackEnabled(this)
            ) {
                glowOverlay.showReach()
            }
            return
        }

        if (!screenInteractive &&
            prefs.isReachWakeEnabled(this) &&
            !wasDetected &&
            isPastScreenOffGrace()
        ) {
            wakeScreen("io.miku.oslo:REACH")
        }
    }

    override fun onPresence(output: OsloMessages.PresenceOutput) {
        if (!output.detected) {
            presenceAwaySeen = true
            Log.d(TAG, "Presence away confirmed, arming next-approach wake")
            return
        }
        Log.i(TAG, "Presence detected: distance=${output.distance}, armed=$presenceAwaySeen")
        if (!prefs.isEnabled(this)) return

        if (!screenInteractive &&
            prefs.isPresenceWakeEnabled(this) &&
            presenceAwaySeen &&
            isPastScreenOffGrace()
        ) {
            presenceAwaySeen = false
            wakeScreen("io.miku.oslo:PRESENCE")
        }
    }

    override fun onStatus(output: OsloMessages.StatusOutput) {
        Log.d(TAG, "Oslo gating status changed: gatingReason=${output.gatingReason}")
    }

    private fun pushInitialConfig() {
        chreClient.setParam(OsloProtocol.PARAM_MAX_TX_POWER, 0xff)
        chreClient.enableStatus()
        lastGatingMode = -1
        lastAudioPlaybackParam = -1
        lastWirelessParam = -1
        syncGatingMode()
        syncParams()
    }

    private fun syncGatingMode() {
        val desiredMode = if (screenInteractive) {
            OsloProtocol.GATING_DEFAULT
        } else {
            OsloProtocol.GATING_SCREEN_OFF
        }
        if (lastGatingMode != desiredMode) {
            lastGatingMode = desiredMode
            chreClient.setGatingMode(desiredMode)
        }
    }

    private fun updateLocalSpeakerState(
        configs: List<AudioPlaybackConfiguration> = audioManager.activePlaybackConfigurations,
    ) {
        val hasActiveAudio = configs.any { it.isActive }
        val externalOutputConnected = if (hasActiveAudio) {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                when (dev.type) {
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                    AudioDeviceInfo.TYPE_USB_HEADSET,
                    AudioDeviceInfo.TYPE_USB_DEVICE,
                    AudioDeviceInfo.TYPE_WIRED_HEADSET,
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> true
                    else -> false
                }
            }
        } else {
            false
        }
        val activeLocal = hasActiveAudio && !externalOutputConnected
        if (localSpeakerPlaying != activeLocal) {
            localSpeakerPlaying = activeLocal
            syncParams()
        }
    }

    private fun adjustDirectionForDisplayRotation(direction: Int): Int {
        val originalTheta = when (direction) {
            OsloProtocol.DIR_EAST -> 0
            OsloProtocol.DIR_NORTH_EAST -> 45
            OsloProtocol.DIR_NORTH -> 90
            OsloProtocol.DIR_NORTH_WEST -> 135
            OsloProtocol.DIR_WEST -> 180
            OsloProtocol.DIR_SOUTH_WEST -> 225
            OsloProtocol.DIR_SOUTH -> 270
            OsloProtocol.DIR_SOUTH_EAST -> 315
            else -> return direction
        }
        val deltaTheta = when (displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        return when ((originalTheta + deltaTheta) % 360) {
            0 -> OsloProtocol.DIR_EAST
            45 -> OsloProtocol.DIR_NORTH_EAST
            90 -> OsloProtocol.DIR_NORTH
            135 -> OsloProtocol.DIR_NORTH_WEST
            180 -> OsloProtocol.DIR_WEST
            225 -> OsloProtocol.DIR_SOUTH_WEST
            270 -> OsloProtocol.DIR_SOUTH
            315 -> OsloProtocol.DIR_SOUTH_EAST
            else -> direction
        }
    }

    private fun isPastScreenOffGrace(): Boolean {
        return SystemClock.elapsedRealtime() - lastScreenOffMs >= SCREEN_OFF_GRACE_MS
    }

    private fun syncParams() {
        val audioPlaying = if (localSpeakerPlaying) 1 else 0
        if (lastAudioPlaybackParam != audioPlaying) {
            lastAudioPlaybackParam = audioPlaying
            chreClient.setParam(OsloProtocol.PARAM_AUDIO_PLAYBACK, audioPlaying)
        }
        val wireless = if (wirelessCharging) 1 else 0
        if (lastWirelessParam != wireless) {
            lastWirelessParam = wireless
            chreClient.setParam(OsloProtocol.PARAM_WIRELESS_CHARGING, wireless)
        }
    }

    private fun syncGestures(force: Boolean = false) {
        syncGatingMode()
        syncParams()

        val masterEnabled = prefs.isEnabled(this) &&
            !airplaneModeOn &&
            !(batterySaverOn && prefs.isPauseBatterySaverEnabled(this))
        soundTriggerController.setEnabled(masterEnabled)

        val preset = prefs.getSensitivity(this)
        val wakeSensitivity = when (preset) {
            OsloProtocol.SENSITIVITY_HIGH -> OsloProtocol.SENSITIVITY_HIGH
            OsloProtocol.SENSITIVITY_MEDIUM -> OsloProtocol.SENSITIVITY_MEDIUM
            else -> OsloProtocol.SENSITIVITY_LOW
        }
        val gestureSensitivity = when (preset) {
            OsloProtocol.SENSITIVITY_LOW -> OsloProtocol.SENSITIVITY_MEDIUM
            else -> OsloProtocol.SENSITIVITY_HIGH
        }

        val gestureSensitivityChanged = force || (activeGestureSensitivity != gestureSensitivity)
        val wakeSensitivityChanged = force || (activeWakeSensitivity != wakeSensitivity)
        activeGestureSensitivity = gestureSensitivity
        activeWakeSensitivity = wakeSensitivity

        val canControlMedia = masterEnabled &&
            mediaHelper.hasControllableMedia &&
            (screenInteractive || prefs.isAllowScreenOff(this))

        val wantFlick = canControlMedia && prefs.isSkipSongsEnabled(this)
        val wantTap = canControlMedia && prefs.isTapMediaEnabled(this)

        val wantSwipe = masterEnabled &&
            interruptionHelper.hasActiveInterruption &&
            prefs.isSilenceGesturesEnabled(this)

        val wantAttenuateReach = masterEnabled &&
            interruptionHelper.hasActiveInterruption &&
            prefs.isAttenuateVolumeEnabled(this)

        val wantWakeReach = masterEnabled &&
            !screenInteractive &&
            !reachWakeArmPending &&
            prefs.isReachWakeEnabled(this)

        val wantReach = wantAttenuateReach || wantWakeReach
        val targetReachRadius = REACH_RADIUS_M
        val targetReachSensitivity = if (wantAttenuateReach) {
            OsloProtocol.SENSITIVITY_HIGH
        } else {
            wakeSensitivity
        }
        val reachSensitivityChanged = force || (activeReachSensitivity != targetReachSensitivity)
        activeReachSensitivity = targetReachSensitivity

        val wantPresence = masterEnabled &&
            !screenInteractive &&
            prefs.isPresenceWakeEnabled(this)

        if (force || wantFlick != flickActive || (wantFlick && gestureSensitivityChanged)) {
            flickActive = wantFlick
            if (wantFlick) {
                chreClient.enableFlick(
                    radius = 1.0f,
                    sensitivity = gestureSensitivity,
                    granularity = OsloProtocol.GRANULARITY_HIGH,
                )
            } else {
                chreClient.disableFlick()
            }
        }

        if (force || wantTap != tapActive || (wantTap && gestureSensitivityChanged)) {
            tapActive = wantTap
            if (wantTap) {
                chreClient.enableTap(
                    radius = 1.0f,
                    sensitivity = gestureSensitivity,
                    granularity = OsloProtocol.GRANULARITY_HIGH,
                )
            } else {
                chreClient.disableTap()
            }
        }

        if (force || wantSwipe != swipeActive || (wantSwipe && gestureSensitivityChanged)) {
            swipeActive = wantSwipe
            if (wantSwipe) {
                chreClient.enableSwipe(
                    radius = 1.0f,
                    sensitivity = gestureSensitivity,
                    granularity = OsloProtocol.GRANULARITY_HIGH,
                )
            } else {
                chreClient.disableSwipe()
            }
        }

        if (force || wantReach != reachActive || (wantReach && reachSensitivityChanged)) {
            reachActive = wantReach
            if (wantReach) {
                chreClient.enableReach(
                    radius = targetReachRadius,
                    sensitivity = targetReachSensitivity,
                    granularity = OsloProtocol.GRANULARITY_BINARY,
                )
            } else {
                chreClient.disableReach()
            }
        }

        if (force || wantPresence != presenceActive || (wantPresence && wakeSensitivityChanged)) {
            presenceActive = wantPresence
            if (wantPresence) {
                chreClient.enablePresence(
                    radius = 1.0f,
                    debounce = 3.0f,
                    sensitivity = wakeSensitivity,
                    granularity = OsloProtocol.GRANULARITY_BINARY,
                )
            } else {
                chreClient.disablePresence()
            }
        }

        val showGlow = prefs.isGlowFeedbackEnabled(this) && screenInteractive
        val showAmbient = showGlow &&
            prefs.isGlowAmbientEnabled(this) &&
            (wantFlick || wantTap || wantSwipe || wantAttenuateReach)
        glowOverlay.setConfig(enabled = showGlow, ambientActive = showAmbient)
    }

    private fun updateAirplaneMode() {
        airplaneModeOn = Settings.Global.getInt(
            contentResolver,
            Settings.Global.AIRPLANE_MODE_ON,
            0,
        ) != 0
    }

    private fun wakeScreen(details: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastWakeUpMs < WAKE_COOLDOWN_MS) return
        lastWakeUpMs = now
        try {
            powerManager.wakeUp(
                SystemClock.uptimeMillis(),
                PowerManager.WAKE_REASON_GESTURE,
                details,
            )
            Log.i(TAG, "Woke device via Oslo gesture ($details)")
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to wake device", t)
        }
    }

    private fun triggerHaptic(effect: VibrationEffect) {
        if (!prefs.isHapticFeedbackEnabled(this)) return
        try {
            vibrator.vibrate(effect)
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val WAKE_COOLDOWN_MS = 4000L
        private const val SCREEN_OFF_GRACE_MS = 3500L
        private const val SCREEN_OFF_REACH_DELAY_MS = 2000L
        private const val REACH_RADIUS_M = 0.2f
        private val VIB_FLICK = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        private val VIB_TAP = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        private val VIB_SWIPE = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    }
}
