//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.settings

import android.content.Intent
import android.content.SharedPreferences
import android.os.Bundle
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragment
import androidx.preference.SwitchPreferenceCompat
import com.android.settingslib.widget.MainSwitchPreference
import io.miku.oslo.OsloConstants
import io.miku.oslo.R
import io.miku.oslo.getDePrefs
import io.miku.oslo.getSensitivity
import io.miku.oslo.isAllowScreenOff
import io.miku.oslo.isAttenuateVolumeEnabled
import io.miku.oslo.isEnabled
import io.miku.oslo.isGlowAmbientEnabled
import io.miku.oslo.isGlowFeedbackEnabled
import io.miku.oslo.isHapticFeedbackEnabled
import io.miku.oslo.isPauseBatterySaverEnabled
import io.miku.oslo.isPresenceWakeEnabled
import io.miku.oslo.isReachWakeEnabled
import io.miku.oslo.isReverseSkip
import io.miku.oslo.isSilenceGesturesEnabled
import io.miku.oslo.isSkipSongsEnabled
import io.miku.oslo.isTapMediaEnabled

class SettingsFragment : PreferenceFragment(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var prefs: SharedPreferences

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        addPreferencesFromResource(R.xml.settings)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferenceManager.setStorageDeviceProtected()
        preferenceManager.sharedPreferencesName = OsloConstants.PREFS_NAME

        prefs = context!!.getDePrefs()
        prefs.registerOnSharedPreferenceChangeListener(this)

        findPreference<Preference>(getString(R.string.pref_key_preview_glow))?.setOnPreferenceClickListener {
            context?.sendBroadcast(Intent(OsloConstants.ACTION_PREVIEW_GLOW))
            true
        }

        updateUi()
    }

    override fun onDestroy() {
        super.onDestroy()
        prefs.unregisterOnSharedPreferenceChangeListener(this)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        updateUi()
    }

    private fun updateUi() {
        val ctx = context ?: return
        val masterEnabled = prefs.isEnabled(ctx)

        findPreference<MainSwitchPreference>(getString(R.string.pref_key_enabled))?.apply {
            isChecked = masterEnabled
        }

        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_skip_songs))?.apply {
            isChecked = prefs.isSkipSongsEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_tap_media))?.apply {
            isChecked = prefs.isTapMediaEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_reverse_skip))?.apply {
            isChecked = prefs.isReverseSkip(ctx)
            isEnabled = masterEnabled && prefs.isSkipSongsEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_allow_screen_off))?.apply {
            isChecked = prefs.isAllowScreenOff(ctx)
            isEnabled = masterEnabled && (prefs.isSkipSongsEnabled(ctx) || prefs.isTapMediaEnabled(ctx))
        }

        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_silence_gestures))?.apply {
            isChecked = prefs.isSilenceGesturesEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_attenuate_volume))?.apply {
            isChecked = prefs.isAttenuateVolumeEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_reach_wake))?.apply {
            isChecked = prefs.isReachWakeEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_presence_wake))?.apply {
            isChecked = prefs.isPresenceWakeEnabled(ctx)
        }

        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_glow_feedback))?.apply {
            isChecked = prefs.isGlowFeedbackEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_glow_ambient))?.apply {
            isChecked = prefs.isGlowAmbientEnabled(ctx)
            isEnabled = masterEnabled && prefs.isGlowFeedbackEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_haptic_feedback))?.apply {
            isChecked = prefs.isHapticFeedbackEnabled(ctx)
        }
        findPreference<SwitchPreferenceCompat>(getString(R.string.pref_key_pause_battery_saver))?.apply {
            isChecked = prefs.isPauseBatterySaverEnabled(ctx)
        }

        findPreference<ListPreference>(getString(R.string.pref_key_sensitivity))?.apply {
            val sens = prefs.getSensitivity(ctx).toString()
            value = sens
            summary = entry
        }
    }
}
