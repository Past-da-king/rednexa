package com.example.rednexa.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.rednexa.model.User

class SettingsManager(private val context: Context) {

    private val prefs: SharedPreferences = context.getSharedPreferences("nexa_settings", Context.MODE_PRIVATE)

    var username: String
        get() = prefs.getString("username", "") ?: ""
        set(value) = prefs.edit().putString("username", value).apply()

    var profilePicture: String?
        get() = prefs.getString("profile_picture", null)
        set(value) = prefs.edit().putString("profile_picture", value).apply()

    var enableBluetooth: Boolean
        get() = prefs.getBoolean("enable_bluetooth", true)
        set(value) = prefs.edit().putBoolean("enable_bluetooth", value).apply()

    var enableWiFiDirect: Boolean
        get() = prefs.getBoolean("enable_wifi_direct", true)
        set(value) = prefs.edit().putBoolean("enable_wifi_direct", value).apply()

    var maxHops: Int
        get() = prefs.getInt("max_hops", 10)
        set(value) = prefs.edit().putInt("max_hops", value).apply()

    var requirePinLock: Boolean
        get() = prefs.getBoolean("require_pin", false)
        set(value) = prefs.edit().putBoolean("require_pin", value).apply()

    var autoDeleteOldMessages: Boolean
        get() = prefs.getBoolean("auto_delete_old", true)
        set(value) = prefs.edit().putBoolean("auto_delete_old", value).apply()

    var messageRetentionDays: Int
        get() = prefs.getInt("retention_days", 30)
        set(value) = prefs.edit().putInt("retention_days", value).apply()

    var enableNotifications: Boolean
        get() = prefs.getBoolean("enable_notifications", true)
        set(value) = prefs.edit().putBoolean("enable_notifications", value).apply()

    var notificationSound: Boolean
        get() = prefs.getBoolean("notification_sound", true)
        set(value) = prefs.edit().putBoolean("notification_sound", value).apply()

    // Function to request battery optimization exemption
    fun requestBatteryOptimizationExemption() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val packageName = context.packageName
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).apply {
                data = Uri.parse("package:$packageName")
            }
            context.startActivity(intent)
        }
    }

    // Function to check if battery optimization is ignored
    fun isIgnoringBatteryOptimizations(): Boolean {
        val powerManager = ContextCompat.getSystemService(context, android.os.PowerManager::class.java)
        return powerManager?.isIgnoringBatteryOptimizations(context.packageName) ?: false
    }
}