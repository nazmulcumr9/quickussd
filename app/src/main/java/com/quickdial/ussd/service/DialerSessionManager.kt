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

    // Queue state for one-click "Check All"
    private val queue: MutableList<DialerProfile> = mutableListOf()

    @Volatile
    var isQueueMode: Boolean = false

    @Volatile
    var queueTotal: Int = 1

    @Volatile
    var queueCurrentNumber: Int = 1

    @Volatile
    var lastGrabbedSummary: String = ""

    @Synchronized
    fun startSingleSession(profile: DialerProfile) {
        queue.clear()
        isQueueMode = false
        queueTotal = 1
        queueCurrentNumber = 1
        lastGrabbedSummary = ""
        prepareProfile(profile)
    }

    @Synchronized
    fun startQueue(profiles: List<DialerProfile>): DialerProfile? {
        queue.clear()
        if (profiles.isEmpty()) return null
        isQueueMode = profiles.size > 1
        queueTotal = profiles.size
        queueCurrentNumber = 1
        lastGrabbedSummary = ""
        val first = profiles[0]
        if (profiles.size > 1) {
            queue.addAll(profiles.subList(1, profiles.size))
        }
        prepareProfile(first)
        return first
    }

    @Synchronized
    fun advanceQueue(): DialerProfile? {
        if (queue.isEmpty()) {
            clearAll()
            return null
        }
        val next = queue.removeAt(0)
        queueCurrentNumber += 1
        prepareProfile(next)
        return next
    }

    @Synchronized
    fun hasMoreInQueue(): Boolean = queue.isNotEmpty()

    @Synchronized
    fun peekNextName(): String? = queue.firstOrNull()?.name

    private fun prepareProfile(profile: DialerProfile) {
        activeProfile = profile
        currentStepIndex = 0
        isWaitingForManualInput = false
        userDismissedCurtainManually = false
        sessionStartedAt = System.currentTimeMillis()
        lastHandledText = ""
    }

    @Synchronized
    fun clearAll() {
        queue.clear()
        isQueueMode = false
        queueTotal = 1
        queueCurrentNumber = 1
        activeProfile = null
        currentStepIndex = 0
        isWaitingForManualInput = false
        userDismissedCurtainManually = false
        lastHandledText = ""
    }

    fun isSessionActive(): Boolean {
        if (activeProfile == null) return false
        if (!isWaitingForManualInput && System.currentTimeMillis() - sessionStartedAt > 45_000L) {
            clearAll()
            return false
        }
        return true
    }
}
