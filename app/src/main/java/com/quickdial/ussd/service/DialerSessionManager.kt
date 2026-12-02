package com.quickdial.ussd.service

import com.quickdial.ussd.model.DialerProfile

object DialerSessionManager {
    const val ACTION_RESULT_UPDATED = "com.quickdial.ussd.RESULT_UPDATED"

    @Volatile
    var activeProfile: DialerProfile? = null

    @Volatile
    var currentStepIndex: Int = 0

    @Volatile
    var isWaitingForManualInput: Boolean = false

    @Volatile
    var sessionStartedAt: Long = 0L

    @Volatile
    var lastHandledText: String = ""

    fun startSession(profile: DialerProfile) {
        activeProfile = profile
        currentStepIndex = 0
        isWaitingForManualInput = false
        sessionStartedAt = System.currentTimeMillis()
        lastHandledText = ""
    }

    fun clearSession() {
        activeProfile = null
        currentStepIndex = 0
        isWaitingForManualInput = false
        lastHandledText = ""
    }

    fun isSessionActive(): Boolean {
        val profile = activeProfile ?: return false
        // Auto-expire session after 45 seconds to avoid hijacking unrelated USSD dialogs
        if (System.currentTimeMillis() - sessionStartedAt > 45_000L) {
            clearSession()
            return false
        }
        return true
    }
}
