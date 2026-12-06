//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo

import android.content.Context
import android.content.SharedPreferences

fun Context.getDePrefs(): SharedPreferences {
    return createDeviceProtectedStorageContext()
        .getSharedPreferences(OsloConstants.PREFS_NAME, Context.MODE_PRIVATE)
}

fun SharedPreferences.isEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_enabled),
        context.resources.getBoolean(R.bool.default_enabled)
    )

fun SharedPreferences.isSkipSongsEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_skip_songs),
        context.resources.getBoolean(R.bool.default_skip_songs)
    )

fun SharedPreferences.isTapMediaEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_tap_media),
        context.resources.getBoolean(R.bool.default_tap_media)
    )

fun SharedPreferences.isReverseSkip(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_reverse_skip),
        context.resources.getBoolean(R.bool.default_reverse_skip)
    )

fun SharedPreferences.isAllowScreenOff(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_allow_screen_off),
        context.resources.getBoolean(R.bool.default_allow_screen_off)
    )

fun SharedPreferences.isSilenceGesturesEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_silence_gestures),
        context.resources.getBoolean(R.bool.default_silence_gestures)
    )

fun SharedPreferences.isAttenuateVolumeEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_attenuate_volume),
        context.resources.getBoolean(R.bool.default_attenuate_volume)
    )

fun SharedPreferences.isReachWakeEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_reach_wake),
        context.resources.getBoolean(R.bool.default_reach_wake)
    )

fun SharedPreferences.isPresenceWakeEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_presence_wake),
        context.resources.getBoolean(R.bool.default_presence_wake)
    )

fun SharedPreferences.isGlowFeedbackEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_glow_feedback),
        context.resources.getBoolean(R.bool.default_glow_feedback)
    )

fun SharedPreferences.isGlowAmbientEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_glow_ambient),
        context.resources.getBoolean(R.bool.default_glow_ambient)
    )

fun SharedPreferences.isHapticFeedbackEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_haptic_feedback),
        context.resources.getBoolean(R.bool.default_haptic_feedback)
    )

fun SharedPreferences.isPauseBatterySaverEnabled(context: Context): Boolean =
    getBoolean(
        context.getString(R.string.pref_key_pause_battery_saver),
        context.resources.getBoolean(R.bool.default_pause_battery_saver)
    )

fun SharedPreferences.getSensitivity(context: Context): Int {
    val raw = getString(
        context.getString(R.string.pref_key_sensitivity),
        context.getString(R.string.default_sensitivity)
    ) ?: context.getString(R.string.default_sensitivity)
    return raw.toIntOrNull()?.coerceIn(OsloProtocol.SENSITIVITY_LOW, OsloProtocol.SENSITIVITY_HIGH)
        ?: OsloProtocol.SENSITIVITY_MEDIUM
}
