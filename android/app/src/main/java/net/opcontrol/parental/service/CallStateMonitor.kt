// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.service

import android.content.Context
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import net.opcontrol.parental.core.CallStatus

/**
 * Reads the real call state using TelephonyManager / TelephonyCallback and
 * degrades to IDLE when READ_PHONE_STATE is not granted.
 */
class CallStateMonitor(
    private val context: Context,
    private val onState: (CallStatus) -> Unit
) {
    private val telephony = context.getSystemService(TelephonyManager::class.java)
    private var callback: Any? = null

    fun start() {
        if (callback != null || !DevicePermissions.hasPhoneStatePermission(context)) return
        val manager = telephony ?: return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val listener = object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                    override fun onCallStateChanged(state: Int) {
                        onState(mapState(state))
                    }
                }
                manager.registerTelephonyCallback(context.mainExecutor, listener)
                callback = listener
            } else {
                @Suppress("DEPRECATION")
                val listener = object : PhoneStateListener() {
                    @Deprecated("Deprecated in Java")
                    override fun onCallStateChanged(state: Int, phoneNumber: String?) {
                        onState(mapState(state))
                    }
                }
                @Suppress("DEPRECATION")
                manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
                callback = listener
            }
        } catch (_: Exception) {
            callback = null
        }
    }

    fun stop() {
        val manager = telephony ?: return
        val current = callback ?: return
        callback = null
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && current is TelephonyCallback) {
                manager.unregisterTelephonyCallback(current)
            } else if (current is PhoneStateListener) {
                @Suppress("DEPRECATION")
                manager.listen(current, PhoneStateListener.LISTEN_NONE)
            }
        } catch (_: Exception) {
        }
    }

    fun currentStatus(): CallStatus {
        if (!DevicePermissions.hasPhoneStatePermission(context)) return CallStatus.IDLE
        val manager = telephony ?: return CallStatus.IDLE
        return try {
            mapState(manager.callState)
        } catch (_: Exception) {
            CallStatus.IDLE
        }
    }

    private fun mapState(state: Int): CallStatus = when (state) {
        TelephonyManager.CALL_STATE_RINGING -> CallStatus.RINGING
        TelephonyManager.CALL_STATE_OFFHOOK -> CallStatus.OFFHOOK
        else -> CallStatus.IDLE
    }
}
