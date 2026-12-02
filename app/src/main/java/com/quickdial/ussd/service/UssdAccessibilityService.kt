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
    private var overlayView: View? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        repository = DialerRepository(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || !DialerSessionManager.isSessionActive()) return
        if (DialerSessionManager.isWaitingForManualInput) return

        val pkg = event.packageName?.toString() ?: return
        val isPhoneDialog = pkg.contains("phone") ||
                pkg.contains("telecom") ||
                pkg.contains("dialer") ||
                event.className?.toString()?.contains("AlertDialog") == true

        if (!isPhoneDialog) return

        val root = rootInActiveWindow ?: return
        val dialogText = extractDialogText(root)
        if (dialogText.isBlank()) return

        // Ignore transient "USSD code running..." progress dialogs
        val lower = dialogText.lowercase()
        if (lower.contains("ussd code running") || lower.contains("running") && dialogText.length < 30) {
            return
        }

        // Prevent duplicate processing of the exact same dialog text
        if (dialogText == DialerSessionManager.lastHandledText) return

        val profile = DialerSessionManager.activeProfile ?: return
        val editTextNode = findFirstEditText(root)

        val hasMoreSteps = profile.type == DialerType.MULTI_STEP &&
                DialerSessionManager.currentStepIndex < profile.steps.size

        if (editTextNode != null && hasMoreSteps) {
            DialerSessionManager.lastHandledText = dialogText
            val step = profile.steps[DialerSessionManager.currentStepIndex]
            val delay = repository.getStepDelayMs()

            when (step.mode) {
                StepMode.AUTO_TEXT -> {
                    handler.postDelayed({
                        sendReplyToCurrentDialog(step.value)
                    }, delay)
                }
                StepMode.AUTO_SAVED_PIN -> {
                    val savedPin = repository.getSavedPin()
                    if (savedPin.isBlank()) {
                        showManualReplyPopup(dialogText, "No saved PIN found. Enter manually:")
                    } else {
                        handler.postDelayed({
                            sendReplyToCurrentDialog(savedPin)
                        }, delay)
                    }
                }
                StepMode.MANUAL_POPUP -> {
                    showManualReplyPopup(dialogText, "Enter PIN or Reply:")
                }
            }
        } else {
            // Final message received (either direct dialer or all reply steps finished)
            DialerSessionManager.lastHandledText = dialogText
            val extracted = WordExtractor.extract(dialogText, profile)
            repository.updateLastResult(profile.id, extracted)

            sendBroadcast(Intent(DialerSessionManager.ACTION_RESULT_UPDATED).setPackage(packageName))
            DialerSessionManager.clearSession()

            if (repository.isAutoDismissEnabled()) {
                handler.postDelayed({
                    clickDismissButton(rootInActiveWindow)
                }, 400L)
            }
        }
    }

    private fun sendReplyToCurrentDialog(replyText: String) {
        val root = rootInActiveWindow ?: return
        val inputNode = findFirstEditText(root) ?: return

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, replyText)
        }
        inputNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        DialerSessionManager.currentStepIndex += 1
        DialerSessionManager.sessionStartedAt = System.currentTimeMillis()

        handler.postDelayed({
            clickSendButton(rootInActiveWindow ?: root)
        }, 200L)
    }

    private fun showManualReplyPopup(ussdMessage: String, title: String) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(
                this,
                "Please enable 'Popup Over Apps' in QuickDial Settings for manual PIN prompt.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        DialerSessionManager.isWaitingForManualInput = true
        removeOverlay()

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
            removeOverlay()
            DialerSessionManager.isWaitingForManualInput = false
            if (typed.isNotEmpty()) {
                handler.postDelayed({
                    sendReplyToCurrentDialog(typed)
                }, 250L)
            }
        }

        btnCancel.setOnClickListener {
            removeOverlay()
            DialerSessionManager.clearSession()
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = 140
            dimAmount = 0.45f
        }

        overlayView = view
        try {
            wm.addView(view, params)
            etInput.requestFocus()
        } catch (e: Exception) {
            DialerSessionManager.isWaitingForManualInput = false
        }
    }

    private fun removeOverlay() {
        val view = overlayView ?: return
        try {
            val wm = getSystemService(WINDOW_SERVICE) as WindowManager
            wm.removeView(view)
        } catch (_: Exception) {
        }
        overlayView = null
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

    override fun onInterrupt() {
        removeOverlay()
    }

    override fun onDestroy() {
        super.onDestroy()
        removeOverlay()
    }
}
