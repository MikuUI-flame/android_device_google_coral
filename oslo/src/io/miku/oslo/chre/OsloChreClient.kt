//
// Copyright (C) 2026 Miku UI
//
// SPDX-License-Identifier: Apache-2.0
//

package io.miku.oslo.chre

import android.content.Context
import android.hardware.location.ContextHubClient
import android.hardware.location.ContextHubClientCallback
import android.hardware.location.ContextHubInfo
import android.hardware.location.ContextHubManager
import android.hardware.location.NanoAppMessage
import android.util.Log
import com.google.protobuf.nano.InvalidProtocolBufferNanoException
import com.google.protobuf.nano.MessageNano
import io.miku.oslo.OsloConstants.TAG
import io.miku.oslo.OsloProtocol
import io.miku.oslo.proto.nano.OsloMessages

interface OsloChreListener {
    fun onNanoappLoaded()
    fun onHubReset() {}
    fun onFlick(output: OsloMessages.FlickOutput)
    fun onTap(output: OsloMessages.TapOutput)
    fun onSwipe(output: OsloMessages.SwipeOutput)
    fun onReach(output: OsloMessages.ReachOutput)
    fun onPresence(output: OsloMessages.PresenceOutput)
    fun onStatus(output: OsloMessages.StatusOutput)
}

class OsloChreClient(
    private val context: Context,
    private val listener: OsloChreListener,
) {
    private val manager = context.getSystemService(Context.CONTEXTHUB_SERVICE) as? ContextHubManager
    private var hubInfo: ContextHubInfo? = null
    private var client: ContextHubClient? = null

    @Volatile
    var nanoappAvailable: Boolean = false
        private set

    @Volatile
    var nanoappVersion: Long = 0L
        private set

    fun init(): Boolean {
        val mgr = manager
        if (mgr == null) {
            Log.e(TAG, "ContextHubManager unavailable")
            return false
        }
        val hubs = mgr.contextHubs
        if (hubs.isEmpty()) {
            Log.e(TAG, "No ContextHub available")
            return false
        }
        val hub = hubs[0]
        hubInfo = hub
        client = mgr.createClient(hub, callback)
        queryNanoapp(mgr, hub)
        return client != null
    }

    fun release() {
        try {
            client?.close()
        } catch (_: Throwable) {
        }
        client = null
    }

    private fun queryNanoapp(mgr: ContextHubManager, hub: ContextHubInfo) {
        try {
            mgr.queryNanoApps(hub).setOnCompleteListener({ _, response ->
                if (response.result == 0) {
                    val found = response.contents?.firstOrNull {
                        it.nanoAppId == OsloProtocol.NANOAPP_ID
                    }
                    if (found != null) {
                        nanoappAvailable = true
                        nanoappVersion = found.nanoAppVersion
                        Log.i(TAG, "Found Oslo nanoapp v0x${found.nanoAppVersion.toString(16)}")
                    } else {
                        Log.w(TAG, "Oslo nanoapp not found on ContextHub")
                    }
                }
            }, context.mainExecutor)
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to query nanoapps", t)
        }
    }

    fun setGatingMode(mode: Int) {
        val msg = OsloMessages.GatingConfig().apply {
            this.mode = mode
        }
        send(OsloProtocol.MSG_GATING_CONFIG, MessageNano.toByteArray(msg))
    }

    fun setParam(param: Int, value: Int) {
        val msg = OsloMessages.SetParam().apply {
            this.param = param
            this.value = value
        }
        send(OsloProtocol.MSG_SET_PARAM, MessageNano.toByteArray(msg))
    }

    fun enableFlick(radius: Float, sensitivity: Int, granularity: Int) {
        val msg = OsloMessages.FlickEnable().apply {
            this.radius = radius
            this.sensitivity = sensitivity
            this.granularity = granularity
        }
        send(OsloProtocol.MSG_FLICK_ENABLE, MessageNano.toByteArray(msg))
    }

    fun disableFlick() {
        send(OsloProtocol.MSG_FLICK_DISABLE, ByteArray(0))
    }

    fun enableTap(radius: Float, sensitivity: Int, granularity: Int) {
        val msg = OsloMessages.TapEnable().apply {
            this.radius = radius
            this.sensitivity = sensitivity
            this.granularity = granularity
        }
        send(OsloProtocol.MSG_TAP_ENABLE, MessageNano.toByteArray(msg))
    }

    fun disableTap() {
        send(OsloProtocol.MSG_TAP_DISABLE, ByteArray(0))
    }

    fun enableSwipe(radius: Float, sensitivity: Int, granularity: Int) {
        val msg = OsloMessages.SwipeEnable().apply {
            this.radius = radius
            this.sensitivity = sensitivity
            this.granularity = granularity
        }
        send(OsloProtocol.MSG_SWIPE_ENABLE, MessageNano.toByteArray(msg))
    }

    fun disableSwipe() {
        send(OsloProtocol.MSG_SWIPE_DISABLE, ByteArray(0))
    }

    fun enableReach(radius: Float, sensitivity: Int, granularity: Int) {
        val msg = OsloMessages.ReachEnable().apply {
            this.radius = radius
            this.sensitivity = sensitivity
            this.granularity = granularity
        }
        send(OsloProtocol.MSG_REACH_ENABLE, MessageNano.toByteArray(msg))
    }

    fun disableReach() {
        send(OsloProtocol.MSG_REACH_DISABLE, ByteArray(0))
    }

    fun enablePresence(radius: Float, debounce: Float, sensitivity: Int, granularity: Int) {
        val msg = OsloMessages.PresenceEnable().apply {
            this.radius = radius
            this.debounce = debounce
            this.sensitivity = sensitivity
            this.granularity = granularity
        }
        send(OsloProtocol.MSG_PRESENCE_ENABLE, MessageNano.toByteArray(msg))
    }

    fun disablePresence() {
        send(OsloProtocol.MSG_PRESENCE_DISABLE, ByteArray(0))
    }

    fun enableStatus() {
        send(OsloProtocol.MSG_STATUS_ENABLE, ByteArray(0))
    }

    fun disableStatus() {
        send(OsloProtocol.MSG_STATUS_DISABLE, ByteArray(0))
    }

    private fun send(msgType: Int, payload: ByteArray) {
        val c = client ?: return
        val message = NanoAppMessage.createMessageToNanoApp(
            OsloProtocol.NANOAPP_ID,
            msgType,
            payload
        )
        val ret = c.sendMessageToNanoApp(message)
        if (ret != 0) {
            Log.e(TAG, "Failed to send msgType=$msgType to Oslo nanoapp: $ret")
        }
    }

    private val callback = object : ContextHubClientCallback() {
        override fun onMessageFromNanoApp(client: ContextHubClient, msg: NanoAppMessage) {
            if (msg.nanoAppId != OsloProtocol.NANOAPP_ID) {
                return
            }
            val body = msg.messageBody ?: ByteArray(0)
            try {
                when (msg.messageType) {
                    OsloProtocol.MSG_NANOAPP_LOADED -> {
                        nanoappAvailable = true
                        listener.onNanoappLoaded()
                    }
                    OsloProtocol.MSG_FLICK_OUTPUT -> {
                        listener.onFlick(OsloMessages.FlickOutput.parseFrom(body))
                    }
                    OsloProtocol.MSG_TAP_OUTPUT -> {
                        listener.onTap(OsloMessages.TapOutput.parseFrom(body))
                    }
                    OsloProtocol.MSG_SWIPE_OUTPUT -> {
                        listener.onSwipe(OsloMessages.SwipeOutput.parseFrom(body))
                    }
                    OsloProtocol.MSG_REACH_OUTPUT -> {
                        listener.onReach(OsloMessages.ReachOutput.parseFrom(body))
                    }
                    OsloProtocol.MSG_PRESENCE_OUTPUT -> {
                        listener.onPresence(OsloMessages.PresenceOutput.parseFrom(body))
                    }
                    OsloProtocol.MSG_STATUS_OUTPUT -> {
                        listener.onStatus(OsloMessages.StatusOutput.parseFrom(body))
                    }
                    else -> {
                        Log.d(TAG, "Unhandled Oslo messageType=${msg.messageType}")
                    }
                }
            } catch (e: InvalidProtocolBufferNanoException) {
                Log.e(TAG, "Failed to parse Oslo msgType=${msg.messageType}", e)
            }
        }

        override fun onHubReset(client: ContextHubClient) {
            Log.w(TAG, "ContextHub reset, re-syncing Oslo configs")
            val mgr = manager
            val hub = hubInfo
            if (mgr != null && hub != null) {
                queryNanoapp(mgr, hub)
            }
            listener.onHubReset()
            listener.onNanoappLoaded()
        }

        override fun onNanoAppAborted(client: ContextHubClient, nanoappId: Long, error: Int) {
            if (nanoappId == OsloProtocol.NANOAPP_ID) {
                Log.e(TAG, "Oslo CHRE nanoapp aborted: error=$error")
            }
        }
    }
}
