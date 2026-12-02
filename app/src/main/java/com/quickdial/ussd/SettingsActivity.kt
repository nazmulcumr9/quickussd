package com.quickdial.ussd

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.quickdial.ussd.data.DialerRepository
import com.quickdial.ussd.databinding.ActivitySettingsBinding
import com.quickdial.ussd.service.UssdAccessibilityService

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private lateinit var repository: DialerRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DialerRepository(this)

        binding.switchHideDialingPopup.isChecked = repository.isHideDialingPopupEnabled()
        binding.switchHideDialerCodes.isChecked = repository.isHideDialerCodesEnabled()
        binding.switchAutoDismiss.isChecked = repository.isAutoDismissEnabled()
        binding.etSavedPin.setText(repository.getSavedPin())
        binding.etDelayMs.setText(repository.getStepDelayMs().toString())

        binding.btnAddNewFromSettings.setOnClickListener {
            startActivity(Intent(this, AddEditDialerActivity::class.java))
        }

        binding.btnOpenAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        binding.btnOpenOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        binding.btnSaveSettings.setOnClickListener {
            val pin = binding.etSavedPin.text.toString().trim()
            val delay = binding.etDelayMs.text.toString().toLongOrNull() ?: 700L
            repository.setHideDialingPopupEnabled(binding.switchHideDialingPopup.isChecked)
            repository.setHideDialerCodesEnabled(binding.switchHideDialerCodes.isChecked)
            repository.setAutoDismissEnabled(binding.switchAutoDismiss.isChecked)
            repository.savePin(pin)
            repository.saveStepDelayMs(delay)
            Toast.makeText(this, "Settings Saved!", Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        val accOn = isAccessibilityEnabled()
        val ovlOn = Settings.canDrawOverlays(this)
        binding.tvAccessibilityInfo.text =
            "1. Accessibility Service: ${if (accOn) "ACTIVE ✓" else "OFF (Required)"}"
        binding.tvOverlayInfo.text =
            "2. Display Over Other Apps: ${if (ovlOn) "ALLOWED ✓" else "OFF"}"
    }

    private fun isAccessibilityEnabled(): Boolean {
        val expected = ComponentName(this, UssdAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }
}
