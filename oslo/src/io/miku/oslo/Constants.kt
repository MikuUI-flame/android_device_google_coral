//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo

object OsloProtocol {
    const val NANOAPP_ID = 0x476f6f676c001014L

    // CHRE message types (matching Google Oslo nanoapp proto)
    const val MSG_FLICK_ENABLE = 1
    const val MSG_FLICK_DISABLE = 2
    const val MSG_FLICK_OUTPUT = 3
    const val MSG_PRESENCE_ENABLE = 4
    const val MSG_PRESENCE_DISABLE = 5
    const val MSG_PRESENCE_OUTPUT = 6
    const val MSG_REACH_ENABLE = 7
    const val MSG_REACH_DISABLE = 8
    const val MSG_REACH_OUTPUT = 9
    const val MSG_STATUS_ENABLE = 10
    const val MSG_STATUS_DISABLE = 11
    const val MSG_STATUS_OUTPUT = 12
    const val MSG_SWIPE_ENABLE = 13
    const val MSG_SWIPE_DISABLE = 14
    const val MSG_SWIPE_OUTPUT = 15
    const val MSG_GATING_CONFIG = 16
    const val MSG_SET_PARAM = 17
    const val MSG_NANOAPP_LOADED = 18
    const val MSG_TAP_ENABLE = 19
    const val MSG_TAP_DISABLE = 20
    const val MSG_TAP_OUTPUT = 21

    // Sensitivity levels
    const val SENSITIVITY_LOW = 1
    const val SENSITIVITY_MEDIUM = 2
    const val SENSITIVITY_HIGH = 3

    // Granularity levels
    const val GRANULARITY_BINARY = 1
    const val GRANULARITY_LOW_POWER = 2
    const val GRANULARITY_HIGH = 3
    const val GRANULARITY_DEFAULT = 4

    // Gating modes
    const val GATING_PASS_THROUGH = 1
    const val GATING_SCREEN_OFF = 2
    const val GATING_PROX_ONLY = 3
    const val GATING_DEFAULT = 4

    // Nanoapp parameters
    const val PARAM_AUDIO_PLAYBACK = 1
    const val PARAM_WIRELESS_CHARGING = 2
    const val PARAM_MAX_TX_POWER = 3

    // Flick / swipe direction values
    const val DIR_EAST = 1
    const val DIR_NORTH_EAST = 2
    const val DIR_NORTH = 3
    const val DIR_NORTH_WEST = 4
    const val DIR_WEST = 5
    const val DIR_SOUTH_WEST = 6
    const val DIR_SOUTH = 7
    const val DIR_SOUTH_EAST = 8
}

object OsloConstants {
    const val TAG = "Oslo/Service"
    const val PREFS_NAME = "oslo_preferences"
    const val ACTION_PREVIEW_GLOW = "io.miku.oslo.ACTION_PREVIEW_GLOW"
    const val ACTION_QUERY_STATUS = "io.miku.oslo.ACTION_QUERY_STATUS"
    const val EXTRA_STATUS_DETECTED = "nanoapp_detected"
    const val EXTRA_STATUS_VERSION = "nanoapp_version"
}
