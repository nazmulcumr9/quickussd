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

    @Volatile
    var userDismissedCurtainManually: Boolean = false

    fun startSession(profile: DialerProfile) {
        activeProfile = profile
        currentStepIndex = 0
        isWaitingForManualInput = false
        userDismissedCurtainManually = false
        sessionStartedAt = System.currentTimeMillis()
        lastHandledText = ""
    }

    fun clearSession() {
        activeProfile = null
        currentStepIndex = 0
        isWaitingForManualInput = false
        userDismissedCurtainManually = false
        lastHandledText = ""
    }

    fun isSessionActive(): Boolean {
        if (activeProfile == null) return false
        if (System.currentTimeMillis() - sessionStartedAt > 40_000L) {
            clearSession()
            return false
        }
        return true
    }
}
