package com.quickdial.ussd

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import com.quickdial.ussd.data.DialerRepository
import com.quickdial.ussd.databinding.ActivityMainBinding
import com.quickdial.ussd.model.DialerProfile
import com.quickdial.ussd.service.DialerSessionManager
import com.quickdial.ussd.service.UssdAccessibilityService
import com.quickdial.ussd.ui.DialerAdapter

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: DialerRepository
    private lateinit var adapter: DialerAdapter
    private var pendingDialProfile: DialerProfile? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val callPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            pendingDialProfile?.let { executeDial(it) }
        } else {
            Toast.makeText(this, "Phone call permission is required to dial USSD", Toast.LENGTH_SHORT).show()
        }
        pendingDialProfile = null
    }

    private val resultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshList()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repository = DialerRepository(this)

        adapter = DialerAdapter(
            items = emptyList(),
            hideDialerCodes = repository.isHideDialerCodesEnabled(),
            onCheckClick = { profile -> triggerDial(profile) },
            onEditClick = { profile ->
                val intent = Intent(this, AddEditDialerActivity::class.java)
                intent.putExtra(AddEditDialerActivity.EXTRA_DIALER_ID, profile.id)
                startActivity(intent)
            },
            onDeleteClick = { profile -> confirmDelete(profile) }
        )

        binding.rvDialers.layoutManager = LinearLayoutManager(this)
        binding.rvDialers.adapter = adapter

        binding.fabAdd.setOnClickListener {
            startActivity(Intent(this, AddEditDialerActivity::class.java))
        }

        binding.btnSettings.setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }

        binding.tvServiceStatus.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()
        refreshList()
        updateServiceBadge()
        val filter = IntentFilter(DialerSessionManager.ACTION_RESULT_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(resultReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(resultReceiver, filter)
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(resultReceiver)
        } catch (_: Exception) {
        }
    }

    private fun refreshList() {
        val dialers = repository.getDialers()
        val hideCodes = repository.isHideDialerCodesEnabled()
        adapter.updateList(dialers, hideCodes)
        val countText = if (dialers.size == 1) "1 Dialer" else "${dialers.size} Dialers"
        binding.tvDialerCount.text = countText
        binding.emptyState.visibility = if (dialers.isEmpty()) View.VISIBLE else View.GONE
        binding.rvDialers.visibility = if (dialers.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateServiceBadge() {
        val enabled = isAccessibilityServiceEnabled()
        if (enabled) {
            binding.tvServiceStatus.text = "Engine ON"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_emerald)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
        } else {
            binding.tvServiceStatus.text = "Engine OFF • Tap to Enable"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_rose)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
        }
    }

    private fun triggerDial(profile: DialerProfile) {
        if (!isAccessibilityServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Enable USSD Engine")
                .setMessage("To hide the USSD loading screen, read responses, and send replies automatically, turn on 'QuickDial USSD Engine' in Accessibility Settings.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Dial Anyway") { _, _ ->
                    checkPermissionAndDial(profile)
                }
                .show()
            return
        }
        checkPermissionAndDial(profile)
    }

    private fun checkPermissionAndDial(profile: DialerProfile) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            executeDial(profile)
        } else {
            pendingDialProfile = profile
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    private fun executeDial(profile: DialerProfile) {
        val rawCode = profile.code.trim()
        if (rawCode.isEmpty()) {
            Toast.makeText(this, "Invalid USSD code", Toast.LENGTH_SHORT).show()
            return
        }

        DialerSessionManager.startSession(profile)

        // Put up the dark curtain BEFORE firing ACTION_CALL so system USSD loading never flashes
        if (repository.isHideDialingPopupEnabled()) {
            UssdAccessibilityService.instance?.showCurtain(
                dialerName = profile.name.ifBlank { "QuickDial" },
                status = "Connecting to network..."
            )
        }

        val encoded = Uri.encode(rawCode)
        val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$encoded"))

        mainHandler.postDelayed({
            try {
                startActivity(callIntent)
            } catch (e: Exception) {
                UssdAccessibilityService.instance?.removeCurtain()
                DialerSessionManager.clearSession()
                Toast.makeText(this, "Could not launch dialer: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }, 90L)
    }

    private fun confirmDelete(profile: DialerProfile) {
        AlertDialog.Builder(this)
            .setTitle("Delete Dialer?")
            .setMessage("Remove '${profile.name}' from your list?")
            .setPositiveButton("Delete") { _, _ ->
                repository.deleteDialer(profile.id)
                refreshList()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        val expected = ComponentName(this, UssdAccessibilityService::class.java).flattenToString()
        val enabledServices = Settings.Secure.getString(
            contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.equals(expected, ignoreCase = true)) return true
        }
        return false
    }
}
