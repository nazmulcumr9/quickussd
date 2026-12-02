package com.quickdial.ussd

import android.os.Bundle
import android.view.View
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.quickdial.ussd.data.DialerRepository
import com.quickdial.ussd.databinding.ActivityPinLockBinding
import com.quickdial.ussd.service.AppLockManager

class PinLockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPinLockBinding
    private lateinit var repository: DialerRepository
    private var expectedPin: String = ""
    private val entered = StringBuilder()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPinLockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DialerRepository(this)
        expectedPin = repository.getAppLockPin()

        if (expectedPin.length < 4) {
            AppLockManager.markUnlocked()
            finish()
            return
        }

        // Prevent bypassing PIN lock via back button
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                moveTaskToBack(true)
            }
        })

        setupKeypad()
        updateDots()

        val canBio = repository.isBiometricEnabled() && isBiometricAvailable()
        binding.keyBio.visibility = if (canBio) View.VISIBLE else View.INVISIBLE
        if (canBio) {
            binding.keyBio.setOnClickListener { showBiometricPrompt() }
            binding.root.postDelayed({ showBiometricPrompt() }, 250L)
        }
    }

    private fun setupKeypad() {
        val digitButtons = listOf(
            binding.key0 to "0",
            binding.key1 to "1",
            binding.key2 to "2",
            binding.key3 to "3",
            binding.key4 to "4",
            binding.key5 to "5",
            binding.key6 to "6",
            binding.key7 to "7",
            binding.key8 to "8",
            binding.key9 to "9"
        )

        digitButtons.forEach { (btn, digit) ->
            btn.setOnClickListener {
                if (entered.length < expectedPin.length) {
                    binding.tvPinError.text = ""
                    entered.append(digit)
                    updateDots()
                    if (entered.length == expectedPin.length) {
                        verifyPin()
                    }
                }
            }
        }

        binding.keyBack.setOnClickListener {
            if (entered.isNotEmpty()) {
                entered.deleteCharAt(entered.length - 1)
                binding.tvPinError.text = ""
                updateDots()
            }
        }
    }

    private fun updateDots() {
        val len = expectedPin.length.coerceAtLeast(4)
        val sb = StringBuilder()
        for (i in 0 until len) {
            if (i > 0) sb.append(" ")
            sb.append(if (i < entered.length) "●" else "○")
        }
        binding.tvPinDots.text = sb.toString()
    }

    private fun verifyPin() {
        if (entered.toString() == expectedPin) {
            AppLockManager.markUnlocked()
            finish()
        } else {
            binding.tvPinError.text = "Incorrect PIN"
            entered.clear()
            updateDots()
        }
    }

    private fun isBiometricAvailable(): Boolean {
        val bm = BiometricManager.from(this)
        return bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricPrompt() {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    super.onAuthenticationSucceeded(result)
                    AppLockManager.markUnlocked()
                    finish()
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock QuickDial USSD")
            .setSubtitle("Use fingerprint to enter balance screen")
            .setNegativeButtonText("Use PIN")
            .build()

        try {
            prompt.authenticate(info)
        } catch (_: Exception) {
        }
    }
}
