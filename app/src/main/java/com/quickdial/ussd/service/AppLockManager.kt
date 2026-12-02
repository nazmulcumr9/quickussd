package com.quickdial.ussd.service

import android.content.Context
import com.quickdial.ussd.data.DialerRepository

object AppLockManager {
    private const val RELOCK_TIMEOUT_MS = 30_000L

    @Volatile
    private var unlocked: Boolean = false

    @Volatile
    private var backgroundedAt: Long = 0L

    fun isLockRequired(context: Context): Boolean {
        val repo = DialerRepository(context)
        if (!repo.isAppLockEnabled() || repo.getAppLockPin().length < 4) {
            return false
        }
        return !unlocked
    }

    fun markUnlocked() {
        unlocked = true
        backgroundedAt = 0L
    }

    fun onAppBackgrounded() {
        backgroundedAt = System.currentTimeMillis()
    }

    fun onAppForegrounded(context: Context) {
        if (DialerSessionManager.isSessionActive()) return
        if (backgroundedAt > 0L && (System.currentTimeMillis() - backgroundedAt) > RELOCK_TIMEOUT_MS) {
            unlocked = false
        }
        backgroundedAt = 0L
    }
}
