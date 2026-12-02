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
import com.quickdial.ussd.util.WordExtractor

class UssdAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private lateinit var repository: DialerRepository

    private var curtainView: View? = null
    private var manualPopupView: View? = null

    private val timeoutRunnable = Runnable {
        if (DialerSessionManager.isSessionActive()) {
            removeCurtain()
            removeManualPopup()
            DialerSessionManager.clearSession()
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

    /**
     * Called directly by MainActivity BEFORE launching ACTION_CALL so the
     * system USSD loading popup is covered from frame 1.
     */
    fun showCurtain(dialerName: String, status: String = "Dialing in background...") {
        if (!::repository.isInitialized) repository = DialerRepository(this)
        if (!repository.isHideDialingPopupEnabled()) return
        if (DialerSessionManager.userDismissedCurtainManually) return

        handler.post {
            handler.removeCallbacks(timeoutRunnable)
            handler.postDelayed(timeoutRunnable, 35_000L)

            if (curtainView != null) {
                curtainView?.findViewById<TextView>(R.id.tvCurtainTitle)?.text = dialerName
                curtainView?.findViewById<TextView>(R.id.tvCurtainStatus)?.text = status
                return@post
            }

            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val view = LayoutInflater.from(this).inflate(R.layout.overlay_loading_curtain, null)

            view.findViewById<TextView>(R.id.tvCurtainTitle).text = dialerName
            view.findViewById<TextView>(R.id.tvCurtainStatus).text = status

            view.findViewById<Button>(R.id.btnCurtainShow).setOnClickListener {
                DialerSessionManager.userDismissedCurtainManually = true
                removeCurtain()
            }

            view.findViewById<Button>(R.id.btnCurtainCancel).setOnClickListener {
                removeCurtain()
                removeManualPopup()
                clickDismissButton(findUssdRootNode())
                DialerSessionManager.clearSession()
            }

            // TYPE_ACCESSIBILITY_OVERLAY sits ABOVE system USSD dialogs cleanly.
            // FLAG_NOT_FOCUSABLE keeps the USSD dialog underneath active for text injection.
            val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                flags,
                PixelFormat.TRANSLUCENT
            )

            try {
                wm.addView(view, params)
                curtainView = view
            } catch (_: Exception) {
                if (Settings.canDrawOverlays(this)) {
                    params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    try {
                        wm.addView(view, params)
                        curtainView = view
                    } catch (_: Exception) {
                    }
                }
            }
        }
    }

    fun updateCurtainStatus(status: String) {
        handler.post {
            curtainView?.findViewById<TextView>(R.id.tvCurtainStatus)?.text = status
        }
    }

    fun removeCurtain() {
        handler.post {
            handler.removeCallbacks(timeoutRunnable)
            val view = curtainView ?: return@post
            try {
                val wm = getSystemService(WINDOW_SERVICE) as WindowManager
                wm.removeView(view)
            } catch (_: Exception) {
            }
            curtainView = null
        }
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

        // If Dual-SIM asks which SIM to use, temporarily drop curtain so user can pick SIM
        if ((lower.contains("choose sim") || lower.contains("select sim") ||
                    (lower.contains("sim 1") && lower.contains("sim 2"))) &&
            findFirstEditText(ussdRoot) == null
        ) {
            removeCurtain()
            return
        }

        // Ignore transient "USSD code running..." progress spinner
        if (lower.contains("ussd code running") ||
            (lower.contains("running") && dialogText.length < 35 && findFirstEditText(ussdRoot) == null)
        ) {
            val profile = DialerSessionManager.activeProfile
            if (profile != null && curtainView == null && repository.isHideDialingPopupEnabled() &&
                !DialerSessionManager.userDismissedCurtainManually
            ) {
                showCurtain(profile.name, "Waiting for carrier response...")
            }
            return
        }

        if (dialogText == DialerSessionManager.lastHandledText) return

        val profile = DialerSessionManager.activeProfile ?: return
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
                    updateCurtainStatus("Sending reply $stepNum of $totalSteps...")
                    handler.postDelayed({
                        sendReplyToCurrentDialog(step.value)
                    }, delay)
                }
                StepMode.AUTO_SAVED_PIN -> {
                    val savedPin = repository.getSavedPin()
                    if (savedPin.isBlank()) {
                        showManualReplyPopup(dialogText, "No saved PIN found. Enter manually:")
                    } else {
                        updateCurtainStatus("Sending saved PIN (step $stepNum/$totalSteps)...")
                        handler.postDelayed({
                            sendReplyToCurrentDialog(savedPin)
                        }, delay)
                    }
                }
                StepMode.MANUAL_POPUP -> {
                    showManualReplyPopup(dialogText, "Enter PIN or Reply (Step $stepNum):")
                }
            }
        } else {
            // Final USSD message received
            DialerSessionManager.lastHandledText = dialogText
            val extracted = WordExtractor.extract(dialogText, profile)
            repository.updateLastResult(profile.id, extracted)
            updateCurtainStatus("Saved! Closing...")

            sendBroadcast(Intent(DialerSessionManager.ACTION_RESULT_UPDATED).setPackage(packageName))
            DialerSessionManager.clearSession()

            if (repository.isAutoDismissEnabled()) {
                handler.postDelayed({
                    clickDismissButton(findUssdRootNode() ?: ussdRoot)
                    handler.postDelayed({
                        removeCurtain()
                    }, 300L)
                }, 250L)
            } else {
                removeCurtain()
            }
        }
    }

    /**
     * Scans all interactive windows (excluding our own overlay) to locate the
     * system USSD dialog even while our full-screen curtain covers it.
     */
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

        handler.postDelayed({
            clickSendButton(findUssdRootNode() ?: root)
        }, 180L)
    }

    private fun showManualReplyPopup(ussdMessage: String, title: String) {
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
                        showCurtain(profile.name, "Sending your reply...")
                    }
                    handler.postDelayed({
                        sendReplyToCurrentDialog(typed)
                    }, 250L)
                }
            }

            btnCancel.setOnClickListener {
                removeManualPopup()
                clickDismissButton(findUssdRootNode())
                DialerSessionManager.clearSession()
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
                dimAmount = 0.5f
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
