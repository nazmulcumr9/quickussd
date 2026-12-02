package com.quickdial.ussd

import android.Manifest
import android.annotation.SuppressLint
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
import android.telephony.TelephonyManager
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
import com.quickdial.ussd.model.DialerType
import com.quickdial.ussd.service.DialerSessionManager
import com.quickdial.ussd.service.UssdAccessibilityService
import com.quickdial.ussd.ui.DialerAdapter
import com.quickdial.ussd.util.WordExtractor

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
            pendingDialProfile?.let { routeDialExecution(it) }
        } else {
            Toast.makeText(this, "Phone call permission is required", Toast.LENGTH_SHORT).show()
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
            onCheckClick = { profile -> checkPermissionAndDial(profile) },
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
        adapter.updateList(dialers)
        val countText = if (dialers.size == 1) "1 Dialer" else "${dialers.size} Dialers"
        binding.tvDialerCount.text = countText
        binding.emptyState.visibility = if (dialers.isEmpty()) View.VISIBLE else View.GONE
        binding.rvDialers.visibility = if (dialers.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun updateServiceBadge() {
        val enabled = isAccessibilityServiceEnabled()
        if (enabled) {
            binding.tvServiceStatus.text = "Multi-Step Engine ON"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_emerald)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_emerald))
        } else {
            binding.tvServiceStatus.text = "Direct Ready • Multi-Step OFF"
            binding.tvServiceStatus.setBackgroundResource(R.drawable.bg_pill_amber)
            binding.tvServiceStatus.setTextColor(ContextCompat.getColor(this, R.color.accent_amber))
        }
    }

    private fun checkPermissionAndDial(profile: DialerProfile) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CALL_PHONE)
            == PackageManager.PERMISSION_GRANTED
        ) {
            routeDialExecution(profile)
        } else {
            pendingDialProfile = profile
            callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
        }
    }

    private fun routeDialExecution(profile: DialerProfile) {
        val code = profile.code.trim()
        if (code.isEmpty()) {
            Toast.makeText(this, "Invalid USSD code", Toast.LENGTH_SHORT).show()
            return
        }

        val hidePopup = repository.isHideDialingPopupEnabled()

        // DIRECT DIALER + HIDE POPUP ON -> 100% silent TelephonyManager.sendUssdRequest (No Accessibility needed!)
        if (profile.type == DialerType.DIRECT && hidePopup) {
            executeSilentDirectUssd(profile)
            return
        }

        // Otherwise, use standard dial + Accessibility engine
        if (profile.type == DialerType.MULTI_STEP && !isAccessibilityServiceEnabled()) {
            AlertDialog.Builder(this)
                .setTitle("Enable Multi-Step Engine")
                .setMessage("Multi-step reply dialers need 'QuickDial USSD Engine' turned ON in Accessibility Settings.")
                .setPositiveButton("Open Settings") { _, _ ->
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                }
                .setNegativeButton("Dial Anyway") { _, _ ->
                    launchStandardIntentDial(profile, showCurtain = false)
                }
                .show()
            return
        }

        launchStandardIntentDial(profile, showCurtain = hidePopup && isAccessibilityServiceEnabled())
    }

    @SuppressLint("MissingPermission")
    private fun executeSilentDirectUssd(profile: DialerProfile) {
        val tm = getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        if (tm == null) {
            launchStandardIntentDial(profile, showCurtain = false)
            return
        }

        Toast.makeText(this, "Checking ${profile.name} silently...", Toast.LENGTH_SHORT).show()

        tm.sendUssdRequest(
            profile.code.trim(),
            object : TelephonyManager.UssdResponseCallback() {
                override fun onReceiveUssdResponse(
                    telephonyManager: TelephonyManager,
                    request: String,
                    response: CharSequence
                ) {
                    val extracted = WordExtractor.extract(response.toString(), profile)
                    repository.updateLastResult(profile.id, extracted)
                    refreshList()
                    Toast.makeText(
                        this@MainActivity,
                        "${profile.name}: $extracted",
                        Toast.LENGTH_SHORT
                    ).show()
                }

                override fun onReceiveUssdResponseFailed(
                    telephonyManager: TelephonyManager,
                    request: String,
                    failureCode: Int
                ) {
                    // Fallback to standard intent dial if carrier rejects silent request
                    Toast.makeText(
                        this@MainActivity,
                        "Silent USSD blocked by carrier (code $failureCode), opening dialer...",
                        Toast.LENGTH_SHORT
                    ).show()
                    launchStandardIntentDial(profile, showCurtain = false)
                }
            },
            mainHandler
        )
    }

    private fun launchStandardIntentDial(profile: DialerProfile, showCurtain: Boolean) {
        DialerSessionManager.startSession(profile)
        if (showCurtain) {
            val curtainIntent = Intent(DialerSessionManager.ACTION_SHOW_CURTAIN)
                .setPackage(packageName)
                .putExtra("label", "Running ${profile.name}...")
            sendBroadcast(curtainIntent)
        }

        val encoded = Uri.encode(profile.code.trim())
        val callIntent = Intent(Intent.ACTION_CALL, Uri.parse("tel:$encoded"))
        try {
            startActivity(callIntent)
        } catch (e: Exception) {
            DialerSessionManager.clearSession()
            sendBroadcast(Intent(DialerSessionManager.ACTION_HIDE_CURTAIN).setPackage(packageName))
            Toast.makeText(this, "Could not launch dialer: ${e.message}", Toast.LENGTH_SHORT).show()
        }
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
