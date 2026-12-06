//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.settings

import android.os.Bundle
import com.android.settingslib.collapsingtoolbar.CollapsingToolbarBaseActivity
import io.miku.oslo.OsloConstants.TAG

class SettingsActivity : CollapsingToolbarBaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        fragmentManager
            .beginTransaction()
            .replace(
                com.android.settingslib.collapsingtoolbar.R.id.content_frame,
                SettingsFragment(),
                TAG
            )
            .commit()
    }
}
