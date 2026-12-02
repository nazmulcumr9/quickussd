package com.quickdial.ussd.util

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.telephony.SubscriptionManager
import androidx.core.content.ContextCompat
import com.quickdial.ussd.model.DialerProfile

object UssdDialHelper {

    fun getSimCarrierLabels(context: Context): Pair<String, String> {
        var sim1Label = "SIM 1"
        var sim2Label = "SIM 2"
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return Pair(sim1Label, sim2Label)
        }
        try {
            val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            @SuppressLint("MissingPermission")
            val subs = subMgr.activeSubscriptionInfoList ?: emptyList()
            for (info in subs) {
                val name = info.carrierName?.toString()?.trim()?.take(10)
                if (info.simSlotIndex == 0 && !name.isNullOrBlank()) {
                    sim1Label = "SIM 1 ($name)"
                } else if (info.simSlotIndex == 1 && !name.isNullOrBlank()) {
                    sim2Label = "SIM 2 ($name)"
                }
            }
        } catch (_: Exception) {
        }
        return Pair(sim1Label, sim2Label)
    }

    fun launchDial(context: Context, profile: DialerProfile, fromService: Boolean = false): Boolean {
        val rawCode = profile.code.trim()
        if (rawCode.isEmpty()) return false

        val encoded = Uri.encode(rawCode)
        val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$encoded"))
        if (fromService) {
            callIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        if (profile.simSlot in 1..2) {
            val slotIndex = profile.simSlot - 1
            // Attach standard Android PhoneAccountHandle if permission is available
            val handle = resolvePhoneAccountHandle(context, slotIndex)
            if (handle != null) {
                callIntent.putExtra(TelecomManager.EXTRA_PHONE_ACCOUNT_HANDLE, handle)
            }
            // Attach OEM slot extras for broad Samsung / Xiaomi / Realme / Oppo / Vivo support
            callIntent.putExtra("com.android.phone.extra.slot", slotIndex)
            callIntent.putExtra("com.android.phone.force.slot", true)
            callIntent.putExtra("simSlot", slotIndex)
            callIntent.putExtra("slot", slotIndex)
            callIntent.putExtra("simnum", profile.simSlot)
        }

        return try {
            context.startActivity(callIntent)
            true
        } catch (_: Exception) {
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun resolvePhoneAccountHandle(context: Context, slotIndex: Int): PhoneAccountHandle? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return null
        }
        return try {
            val telecomMgr = context.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
            val handles = telecomMgr.callCapablePhoneAccounts
            if (handles.isNullOrEmpty()) return null

            val subMgr = context.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as SubscriptionManager
            val subInfo = subMgr.activeSubscriptionInfoList?.firstOrNull { it.simSlotIndex == slotIndex }
            if (subInfo != null) {
                val subIdStr = subInfo.subscriptionId.toString()
                val iccId = subInfo.iccId ?: ""
                val matched = handles.firstOrNull { h ->
                    val id = h.id ?: ""
                    id == subIdStr ||
                        (iccId.isNotEmpty() && id.contains(iccId, ignoreCase = true)) ||
                        id.endsWith(subIdStr)
                }
                if (matched != null) return matched
            }
            handles.getOrNull(slotIndex)
        } catch (_: Exception) {
            null
        }
    }
}
