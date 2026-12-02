package com.quickdial.ussd

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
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
import com.quickdial.ussd.service.AppLockManager
import com.quickdial.ussd.service.DialerSessionManager
import com.quickdial.ussd.service.UssdAccessibilityService
import com.quickdial.ussd.ui.DialerAdapter
import com.quickdial.ussd.util.UssdDialHelper

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repository: DialerRepository
    private lateinit var adapter: DialerAdapter
    private var pendingSingleProfile: DialerProfile? = null
    private var pendingQueueProfiles: List<DialerProfile>? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val permissionsLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val callGranted = results[Manifest.permission.CALL_PHONE] == true ||
                ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED

        if (callGranted) {
            pendingSingleProfile?.let { executeSingleDial(it) }
            pendingQueueProfiles?.let { executeQueueDial(it) }
        } else {
            Toast.makeText(this, "Phone call permission is required to dial USSD", Toast.LENGTH_SHORT).show()
        }
        pendingSingleProfile = null
        pendingQueueProfiles = null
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
            onCheckClick = { profile -> triggerSingleDial(profile) },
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

        binding.btnCheckAll.setOnClickListener {
            triggerCheckAll()
        }

        binding.tvServiceStatus.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
    }

    override fun onResume() {
        super.onResume()

        // Guard balance screen with PIN lock if enabled
        if (AppLockManager.isLockRequired(this)) {
            binding.mainContentRoot.visibility = View.INVISIBLE
            binding.fabAdd.visibility = View.INVISIBLE
            startActivity(Intent(this, PinLockActivity::class.java))
            return
        }

        binding.mainContentRoot.visibility = View.VISIBLE
        binding.fabAdd.visibility = View.VISIBLE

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
        binding.btnCheckAll.isEnabled = dialers.any { it.includeInAutoAll }
        binding.btnCheckAll.alpha = if (binding.btnCheckAll.isEnabled) 1f else 0.45f
    }

    private fun updateServiceBadge() {
        val enabled = isAccessibilityServiceEnabled()
        if (enabled) {
            binding.tvServiceStatus.text = "Engine ON"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_emerald)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
        } else {
            binding.tvServiceStatus.text = "Engine OFF"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_rose)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_rose))
        }
    }

    private fun triggerSingleDial(profile: DialerProfile) {
        if (!isAccessibilityServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Enable USSD Engine")
                .setMessage("To cover USSD popups, read responses, and send replies automatically, turn on 'QuickDial USSD Engine' in Accessibility Settings.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Dial Anyway") { _, _ ->
                    checkPermissionsAndRun(single = profile)
                }
                .show()
            return
        }
        checkPermissionsAndRun(single = profile)
    }

    private fun triggerCheckAll() {
        val activeDialers = repository.getDialers().filter { it.includeInAutoAll && it.code.isNotBlank() }
        if (activeDialers.isEmpty()) {
            Toast.makeText(this, "No dialers enabled for Check All", Toast.LENGTH_SHORT).show()
            return
        }
        if (!isAccessibilityServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Accessibility Required")
                .setMessage("One-click Check All requires 'QuickDial USSD Engine' to be turned ON in Accessibility Settings.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Cancel", null)
                .show()
            return
        }
        checkPermissionsAndRun(queue = activeDialers)
    }

    private fun checkPermissionsAndRun(
        single: DialerProfile? = null,
        queue: List<DialerProfile>? = null
    ) {
        val hasCall = ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE) ==
                PackageManager.PERMISSION_GRANTED
        val hasPhoneState = ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) ==
                PackageManager.PERMISSION_GRANTED

        val needsSim = (single != null && single.simSlot > 0) ||
                (queue != null && queue.any { it.simSlot > 0 })

        if (hasCall && (!needsSim || hasPhoneState)) {
            if (single != null) executeSingleDial(single)
            if (queue != null) executeQueueDial(queue)
        } else {
            pendingSingleProfile = single
            pendingQueueProfiles = queue
            val toRequest = mutableListOf<String>()
            if (!hasCall) toRequest.add(Manifest.permission.CALL_PHONE)
            if (!hasPhoneState) toRequest.add(Manifest.permission.READ_PHONE_STATE)
            permissionsLauncher.launch(toRequest.toTypedArray())
        }
    }

    private fun executeSingleDial(profile: DialerProfile) {
        if (profile.code.trim().isEmpty()) {
            Toast.makeText(this, "Invalid USSD code", Toast.LENGTH_SHORT).show()
            return
        }

        DialerSessionManager.startSingleSession(profile)
        if (repository.isHideDialingPopupEnabled()) {
            UssdAccessibilityService.instance?.showHud(
                dialerName = profile.name.ifBlank { "QuickDial" },
                status = "Connecting to network..."
            )
        }

        mainHandler.postDelayed({
            val ok = UssdDialHelper.launchDial(this, profile, fromService = false)
            if (!ok) {
                UssdAccessibilityService.instance?.removeCurtain()
                DialerSessionManager.clearAll()
                Toast.makeText(this, "Could not launch dialer", Toast.LENGTH_SHORT).show()
            }
        }, 80L)
    }

    private fun executeQueueDial(profiles: List<DialerProfile>) {
        val first = DialerSessionManager.startQueue(profiles) ?: return
        if (repository.isHideDialingPopupEnabled()) {
            UssdAccessibilityService.instance?.showHud(
                dialerName = first.name.ifBlank { "QuickDial" },
                status = "Starting auto-check (${profiles.size} dialers)..."
            )
        }

        mainHandler.postDelayed({
            val ok = UssdDialHelper.launchDial(this, first, fromService = false)
            if (!ok) {
                UssdAccessibilityService.instance?.removeCurtain()
                DialerSessionManager.clearAll()
                Toast.makeText(this, "Could not start Check All", Toast.LENGTH_SHORT).show()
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
            if (splitter.next().equals(expected, ignoreCase = true)) return true
        }
        return false
    }
}
