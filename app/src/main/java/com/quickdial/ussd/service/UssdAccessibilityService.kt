package com.quickdial.ussd.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import com.quickdial.ussd.R
import com.quickdial.ussd.data.DialerRepository
import com.quickdial.ussd.model.DialerType
import com.quickdial.ussd.model.StepMode
import com.quickdial.ussd.util.UssdDialHelper
import com.quickdial.ussd.util.WordExtractor

class UssdAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var repository: DialerRepository

    private var curtainView: View? = null
    private var manualPopupView: View? = null

    private val stepTimeoutRunnable = Runnable {
        if (!DialerSessionManager.isSessionActive() || DialerSessionManager.isWaitingForManualInput) {
            return@Runnable
        }
        clickDismissButton(findUssdRootNode())
        if (DialerSessionManager.hasMoreInQueue()) {
            updateHud(
                title = DialerSessionManager.activeProfile?.name ?: "QuickDial",
                status = "Timed out — moving to next..."
            )
            scheduleNextInQueue(1000L)
        } else {
            removeCurtain()
            removeManualPopup()
            DialerSessionManager.clearAll()
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = DialerRepository(this)
        instance = this
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        removeCurtain()
        removeManualPopup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
        handler.removeCallbacksAndMessages(null)
        removeCurtain()
        removeManualPopup()
    }

    override fun onInterrupt() {
        removeCurtain()
        removeManualPopup()
    }

    fun showHud(dialerName: String, status: String = "Connecting to network...") {
        if (!::repository.isInitialized) repository = DialerRepository(this)
        if (!repository.isHideDialingPopupEnabled()) return
        if (DialerSessionManager.userDismissedCurtainManually) return

        handler.post {
            resetWatchdog()

            if (curtainView != null) {
                refreshHudContent(dialerName, status)
                return@post
            }

            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = LayoutInflater.from(this).inflate(R.layout.overlay_loading_curtain, null)

            view.findViewById<Button>(R.id.btnCurtainSkip).setOnClickListener {
                handler.removeCallbacks(stepTimeoutRunnable)
                clickDismissButton(findUssdRootNode())
                if (DialerSessionManager.hasMoreInQueue()) {
                    updateHud(dialerName, "Skipping to next...")
                    scheduleNextInQueue(900L)
                } else {
                    removeCurtain()
                    DialerSessionManager.clearAll()
                }
            }

            view.findViewById<Button>(R.id.btnCurtainShow).setOnClickListener {
                DialerSessionManager.userDismissedCurtainManually = true
                removeCurtain()
            }

            view.findViewById<Button>(R.id.btnCurtainCancel).setOnClickListener {
                handler.removeCallbacksAndMessages(null)
                removeCurtain()
                removeManualPopup()
                clickDismissButton(findUssdRootNode())
                DialerSessionManager.clearAll()
            }

            // Compact floating center HUD card: covers the system USSD dialog box
            // while keeping the balance list visible above and below it.
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER
            }

            try {
                wm.addView(view, params)
                curtainView = view
                refreshHudContent(dialerName, status)
            } catch (_: Exception) {
                if (Settings.canDrawOverlays(this)) {
                    params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    try {
                        wm.addView(view, params)
                        curtainView = view
                        refreshHudContent(dialerName, status)
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    private fun refreshHudContent(title: String, status: String) {
        val view = curtainView ?: return
        view.findViewById<TextView>(R.id.tvCurtainTitle).text = title
        view.findViewById<TextView>(R.id.tvCurtainStatus).text = status

        val badge = view.findViewById<TextView>(R.id.tvHudBadge)
        val counter = view.findViewById<TextView>(R.id.tvHudCounter)
        val btnSkip = view.findViewById<Button>(R.id.btnCurtainSkip)
        val tvLast = view.findViewById<TextView>(R.id.tvHudLastResult)

        if (DialerSessionManager.isQueueMode) {
            badge.text = "AUTO ALL"
            counter.text = "${DialerSessionManager.queueCurrentNumber} / ${DialerSessionManager.queueTotal}"
            btnSkip.visibility = if (DialerSessionManager.hasMoreInQueue()) View.VISIBLE else View.GONE
        } else {
            badge.text = "LIVE CHECK"
            counter.text = "1 / 1"
            btnSkip.visibility = View.GONE
        }

        val summary = DialerSessionManager.lastGrabbedSummary
        if (summary.isNotBlank()) {
            tvLast.visibility = View.VISIBLE
            tvLast.text = summary
        } else {
            tvLast.visibility = View.GONE
        }
    }

    fun updateHud(title: String, status: String) {
        handler.post {
            refreshHudContent(title, status)
        }
    }

    fun removeCurtain() {
        handler.post {
            handler.removeCallbacks(stepTimeoutRunnable)
            val view = curtainView ?: return@post
            try {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                wm.removeView(view)
            } catch (_: Exception) {
            }
            curtainView = null
        }
    }

    private fun resetWatchdog() {
        handler.removeCallbacks(stepTimeoutRunnable)
        val timeout = if (DialerSessionManager.isQueueMode) 22_000L else 35_000L
        handler.postDelayed(stepTimeoutRunnable, timeout)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !DialerSessionManager.isSessionActive()) return
        if (DialerSessionManager.isWaitingForManualInput) return

        val pkg = event.packageName?.toString() ?: ""
        if (pkg == packageName) return

        val ussdRoot = findUssdRootNode() ?: return
        val dialogText = extractDialogText(ussdRoot)
        if (dialogText.isBlank()) return

        val lower = dialogText.lowercase()
        val profile = DialerSessionManager.activeProfile ?: return

        // If Dual-SIM asks which SIM to use, drop HUD temporarily so user can tap SIM
        if ((lower.contains("choose sim") || lower.contains("select sim") ||
                    (lower.contains("sim 1") && lower.contains("sim 2"))) &&
            findFirstEditText(ussdRoot) == null
        ) {
            removeCurtain()
            return
        }

        // Ignore transient "USSD code running..." spinner
        if (lower.contains("ussd code running") ||
            (lower.contains("running") && dialogText.length < 35 && findFirstEditText(ussdRoot) == null)
        ) {
            if (curtainView == null && repository.isHideDialingPopupEnabled() &&
                !DialerSessionManager.userDismissedCurtainManually
            ) {
                showHud(profile.name, "Waiting for carrier response...")
            }
            return
        }

        if (dialogText == DialerSessionManager.lastHandledText) return

        resetWatchdog()
        val editTextNode = findFirstEditText(ussdRoot)
        val hasMoreSteps = profile.type == DialerType.MULTI_STEP &&
                DialerSessionManager.currentStepIndex < profile.steps.size

        if (editTextNode != null && hasMoreSteps) {
            DialerSessionManager.lastHandledText = dialogText
            val stepNum = DialerSessionManager.currentStepIndex + 1
            val totalSteps = profile.steps.size
            val step = profile.steps[DialerSessionManager.currentStepIndex]
            val delay = repository.getStepDelayMs()

            when (step.mode) {
                StepMode.AUTO_TEXT -> {
                    updateHud(profile.name, "Sending reply $stepNum of $totalSteps...")
                    handler.postDelayed({
                        sendReplyToCurrentDialog(step.value)
                    }, delay)
                }
                StepMode.AUTO_SAVED_PIN -> {
                    val savedPin = repository.getSavedPin()
                    if (savedPin.isBlank()) {
                        showManualReplyPopup(dialogText, "No saved PIN found. Enter manually:")
                    } else {
                        updateHud(profile.name, "Sending saved PIN (step $stepNum/$totalSteps)...")
                        handler.postDelayed({
                            sendReplyToCurrentDialog(savedPin)
                        }, delay)
                    }
                }
                StepMode.MANUAL_POPUP -> {
                    showManualReplyPopup(dialogText, "Enter PIN / Reply (${profile.name} • Step $stepNum):")
                }
            }
        } else {
            // Final USSD message received
            DialerSessionManager.lastHandledText = dialogText
            handler.removeCallbacks(stepTimeoutRunnable)

            val extracted = WordExtractor.extract(dialogText, profile)
            repository.updateLastResult(profile.id, extracted)
            DialerSessionManager.lastGrabbedSummary = "✓ ${profile.name}: $extracted"

            // Immediately refresh the balance list behind the floating HUD
            sendBroadcast(Intent(DialerSessionManager.ACTION_RESULT_UPDATED).setPackage(packageName))

            val hasNext = DialerSessionManager.hasMoreInQueue()
            if (hasNext) {
                val nextName = DialerSessionManager.peekNextName() ?: "Next dialer"
                val gapMs = repository.getQueueGapMs()
                updateHud(profile.name, "Saved! Next: $nextName...")
                // Always dismiss previous USSD box before dialing next in queue
                handler.postDelayed({
                    clickDismissButton(findUssdRootNode() ?: ussdRoot)
                    scheduleNextInQueue(gapMs)
                }, 250L)
            } else {
                updateHud(profile.name, "Done! Balance updated.")
                DialerSessionManager.clearAll()
                if (repository.isAutoDismissEnabled()) {
                    handler.postDelayed({
                        clickDismissButton(findUssdRootNode() ?: ussdRoot)
                        handler.postDelayed({
                            removeCurtain()
                        }, 350L)
                    }, 250L)
                } else {
                    removeCurtain()
                }
            }
        }
    }

    private fun scheduleNextInQueue(delayMs: Long) {
        handler.postDelayed({
            val nextProfile = DialerSessionManager.advanceQueue()
            if (nextProfile == null) {
                removeCurtain()
                return@postDelayed
            }
            if (repository.isHideDialingPopupEnabled()) {
                showHud(
                    dialerName = nextProfile.name.ifBlank { "QuickDial" },
                    status = "Dialing ${if (nextProfile.simSlot > 0) "SIM ${nextProfile.simSlot}" else "default SIM"}..."
                )
            }
            resetWatchdog()
            val ok = UssdDialHelper.launchDial(this, nextProfile, fromService = true)
            if (!ok) {
                Toast.makeText(this, "Failed to dial ${nextProfile.name}", Toast.LENGTH_SHORT).show()
                if (DialerSessionManager.hasMoreInQueue()) {
                    scheduleNextInQueue(800L)
                } else {
                    removeCurtain()
                    DialerSessionManager.clearAll()
                }
            }
        }, delayMs)
    }

    private fun findUssdRootNode(): AccessibilityNodeInfo? {
        try {
            val allWindows = windows
            if (allWindows != null) {
                for (win in allWindows) {
                    val root = win.root ?: continue
                    val pkg = root.packageName?.toString() ?: ""
                    if (pkg == packageName) continue
                    val isPhone = pkg.contains("phone") ||
                            pkg.contains("telecom") ||
                            pkg.contains("dialer") ||
                            pkg == "android"
                    if (isPhone && extractDialogText(root).isNotBlank()) {
                        return root
                    }
                }
            }
        } catch (_: Exception) {
        }

        val active = rootInActiveWindow ?: return null
        val pkg = active.packageName?.toString() ?: ""
        if (pkg == packageName) return null
        return if (pkg.contains("phone") || pkg.contains("telecom") || pkg.contains("dialer") || pkg == "android") {
            active
        } else {
            null
        }
    }

    private fun sendReplyToCurrentDialog(replyText: String) {
        val root = findUssdRootNode() ?: return
        val inputNode = findFirstEditText(root) ?: return

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, replyText)
        }
        inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        DialerSessionManager.currentStepIndex += 1
        DialerSessionManager.sessionStartedAt = System.currentTimeMillis()
        resetWatchdog()

        handler.postDelayed({
            clickSendButton(findUssdRootNode() ?: root)
        }, 180L)
    }

    private fun showManualReplyPopup(ussdMessage: String, title: String) {
        handler.removeCallbacks(stepTimeoutRunnable)
        DialerSessionManager.isWaitingForManualInput = true
        removeCurtain()
        removeManualPopup()

        handler.post {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = LayoutInflater.from(this).inflate(R.layout.overlay_manual_reply, null)

            val tvTitle = view.findViewById<TextView>(R.id.tvPopupTitle)
            val tvPrompt = view.findViewById<TextView>(R.id.tvPopupPrompt)
            val etInput = view.findViewById<EditText>(R.id.etPopupInput)
            val btnSend = view.findViewById<Button>(R.id.btnPopupSend)
            val btnCancel = view.findViewById<Button>(R.id.btnPopupCancel)

            tvTitle.text = title
            tvPrompt.text = ussdMessage

            btnSend.setOnClickListener {
                val typed = etInput.text.toString().trim()
                removeManualPopup()
                DialerSessionManager.isWaitingForManualInput = false
                if (typed.isNotEmpty()) {
                    val profile = DialerSessionManager.activeProfile
                    if (profile != null && repository.isHideDialingPopupEnabled()) {
                        showHud(profile.name, "Sending your reply...")
                    }
                    handler.postDelayed({
                        sendReplyToCurrentDialog(typed)
                    }, 220L)
                }
            }

            btnCancel.setOnClickListener {
                removeManualPopup()
                clickDismissButton(findUssdRootNode())
                DialerSessionManager.clearAll()
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_DIM_BEHIND,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = 140
                dimAmount = 0.45f
            }

            try {
                wm.addView(view, params)
                manualPopupView = view
                etInput.requestFocus()
            } catch (_: Exception) {
                if (Settings.canDrawOverlays(this)) {
                    params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    try {
                        wm.addView(view, params)
                        manualPopupView = view
                        etInput.requestFocus()
                    } catch (_: Exception) {
                        DialerSessionManager.isWaitingForManualInput = false
                    }
                } else {
                    Toast.makeText(
                        this,
                        "Enable 'Display Over Other Apps' in Settings for manual PIN prompt.",
                        Toast.LENGTH_LONG
                    ).show()
                    DialerSessionManager.isWaitingForManualInput = false
                }
            }
        }
    }

    private fun removeManualPopup() {
        handler.post {
            val view = manualPopupView ?: return@post
            try {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                wm.removeView(view)
            } catch (_: Exception) {
            }
            manualPopupView = null
        }
    }

    private fun extractDialogText(root: AccessibilityNodeInfo): String {
        val sb = StringBuilder()
        fun traverse(node: AccessibilityNodeInfo?) {
            if (node == null) return
            val cls = node.className?.toString() ?: ""
            if (cls.contains("TextView") && !cls.contains("Button") && !cls.contains("EditText")) {
                val txt = node.text?.toString()?.trim()
                if (!txt.isNullOrEmpty()) {
                    if (sb.isNotEmpty()) sb.append("\n")
                    sb.append(txt)
                }
            }
            for (i in 0 until node.childCount) {
                traverse(node.getChild(i))
            }
        }
        traverse(root)
        return sb.toString().trim()
    }

    private fun findFirstEditText(root: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (root == null) return null
        if (root.className?.toString()?.contains("EditText") == true) return root
        for (i in 0 until root.childCount) {
            val found = findFirstEditText(root.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private fun clickSendButton(root: AccessibilityNodeInfo?) {
        if (root == null) return
        val keywords = listOf("send", "reply", "ok", "yes", "submit")
        val button = findButtonByKeywords(root, keywords)
            ?: root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull()
        button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun clickDismissButton(root: AccessibilityNodeInfo?) {
        if (root == null) return
        val keywords = listOf("ok", "cancel", "dismiss", "close")
        val button = findButtonByKeywords(root, keywords)
            ?: root.findAccessibilityNodeInfosByViewId("android:id/button1").firstOrNull()
            ?: root.findAccessibilityNodeInfosByViewId("android:id/button2").firstOrNull()
        button?.performAction(AccessibilityNodeInfo.ACTION_CLICK)
    }

    private fun findButtonByKeywords(
        node: AccessibilityNodeInfo?,
        keywords: List<String>
    ): AccessibilityNodeInfo? {
        if (node == null) return null
        val cls = node.className?.toString() ?: ""
        val txt = node.text?.toString()?.trim()?.lowercase() ?: ""
        if (cls.contains("Button") && keywords.any { txt == it }) {
            return node
        }
        for (i in 0 until node.childCount) {
            val found = findButtonByKeywords(node.getChild(i), keywords)
            if (found != null) return found
        }
        return null
    }

    companion object {
        @Volatile
        var instance: UssdAccessibilityService? = null
    }
}
