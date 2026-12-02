package com.quickdial.ussd.data

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.quickdial.ussd.model.DialerProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DialerRepository(context: Context) {

    private val appContext = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences("quickdial_prefs", Context.MODE_PRIVATE)
    private val securePrefs: SharedPreferences = createSecurePrefs(appContext)
    private val gson = Gson()

    private fun createSecurePrefs(ctx: Context): SharedPreferences {
        return try {
            val masterKey = MasterKey.Builder(ctx)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            EncryptedSharedPreferences.create(
                ctx,
                "quickdial_secure_prefs",
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        } catch (e: Exception) {
            ctx.getSharedPreferences("quickdial_secure_fallback", Context.MODE_PRIVATE)
        }
    }

    fun getDialers(): MutableList<DialerProfile> {
        val json = prefs.getString(KEY_DIALERS, null) ?: return mutableListOf()
        return try {
            val type = object : TypeToken<MutableList<DialerProfile>>() {}.type
            gson.fromJson(json, type) ?: mutableListOf()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun saveDialers(list: List<DialerProfile>) {
        prefs.edit().putString(KEY_DIALERS, gson.toJson(list)).apply()
    }

    fun upsertDialer(profile: DialerProfile) {
        val list = getDialers()
        val idx = list.indexOfFirst { it.id == profile.id }
        if (idx >= 0) {
            list[idx] = profile
        } else {
            list.add(profile)
        }
        saveDialers(list)
    }

    fun deleteDialer(id: String) {
        val list = getDialers()
        list.removeAll { it.id == id }
        saveDialers(list)
    }

    fun getDialerById(id: String): DialerProfile? {
        return getDialers().firstOrNull { it.id == id }
    }

    fun updateLastResult(id: String, message: String) {
        val list = getDialers()
        val item = list.firstOrNull { it.id == id } ?: return
        item.lastMessage = message
        val sdf = SimpleDateFormat("dd MMM, hh:mm a", Locale.getDefault())
        item.lastCheckedAt = sdf.format(Date())
        saveDialers(list)
    }

    // USSD / MFS Saved PIN
    fun getSavedPin(): String = securePrefs.getString(KEY_PIN, "") ?: ""
    fun savePin(pin: String) {
        securePrefs.edit().putString(KEY_PIN, pin).apply()
    }

    // App Entry PIN Lock
    fun isAppLockEnabled(): Boolean = prefs.getBoolean(KEY_APP_LOCK_ENABLED, false)
    fun setAppLockEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_ENABLED, enabled).apply()
    }

    fun getAppLockPin(): String = securePrefs.getString(KEY_APP_LOCK_PIN, "") ?: ""
    fun saveAppLockPin(pin: String) {
        securePrefs.edit().putString(KEY_APP_LOCK_PIN, pin).apply()
    }

    fun isBiometricEnabled(): Boolean = prefs.getBoolean(KEY_APP_LOCK_BIOMETRIC, true)
    fun setBiometricEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_APP_LOCK_BIOMETRIC, enabled).apply()
    }

    // Timings
    fun getStepDelayMs(): Long = prefs.getLong(KEY_DELAY_MS, 700L)
    fun saveStepDelayMs(delay: Long) {
        prefs.edit().putLong(KEY_DELAY_MS, delay.coerceIn(150L, 5000L)).apply()
    }

    fun getQueueGapMs(): Long = prefs.getLong(KEY_QUEUE_GAP_MS, 1800L)
    fun saveQueueGapMs(gap: Long) {
        prefs.edit().putLong(KEY_QUEUE_GAP_MS, gap.coerceIn(500L, 8000L)).apply()
    }

    // Display & Behavior
    fun isAutoDismissEnabled(): Boolean = prefs.getBoolean(KEY_AUTO_DISMISS, true)
    fun setAutoDismissEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_DISMISS, enabled).apply()
    }

    fun isHideDialingPopupEnabled(): Boolean = prefs.getBoolean(KEY_HIDE_DIALING_POPUP, true)
    fun setHideDialingPopupEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_DIALING_POPUP, enabled).apply()
    }

    fun isHideDialerCodesEnabled(): Boolean = prefs.getBoolean(KEY_HIDE_DIALER_CODES, false)
    fun setHideDialerCodesEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_HIDE_DIALER_CODES, enabled).apply()
    }

    companion object {
        private const val KEY_DIALERS = "dialers_json"
        private const val KEY_PIN = "master_pin"
        private const val KEY_APP_LOCK_ENABLED = "app_lock_enabled"
        private const val KEY_APP_LOCK_PIN = "app_lock_pin"
        private const val KEY_APP_LOCK_BIOMETRIC = "app_lock_biometric"
        private const val KEY_DELAY_MS = "step_delay_ms"
        private const val KEY_QUEUE_GAP_MS = "queue_gap_ms"
        private const val KEY_AUTO_DISMISS = "auto_dismiss"
        private const val KEY_HIDE_DIALING_POPUP = "hide_dialing_popup"
        private const val KEY_HIDE_DIALER_CODES = "hide_dialer_codes"
    }
}
