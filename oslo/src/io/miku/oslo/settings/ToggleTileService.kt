//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.settings

import android.content.SharedPreferences
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.miku.oslo.R
import io.miku.oslo.getDePrefs
import io.miku.oslo.isEnabled

class ToggleTileService : TileService(), SharedPreferences.OnSharedPreferenceChangeListener {
    private lateinit var prefs: SharedPreferences

    override fun onStartListening() {
        prefs = getDePrefs()
        prefs.registerOnSharedPreferenceChangeListener(this)
        update()
    }

    override fun onStopListening() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
    }

    private fun update(state: Boolean? = null) {
        val tile = qsTile ?: return
        tile.state = if (state ?: prefs.isEnabled(this)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }

    override fun onClick() {
        val newState = !prefs.isEnabled(this)
        prefs.edit().putBoolean(getString(R.string.pref_key_enabled), newState).commit()
        update(newState)
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == getString(R.string.pref_key_enabled)) {
            update()
        }
    }
}
