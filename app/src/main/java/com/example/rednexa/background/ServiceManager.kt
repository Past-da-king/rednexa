package com.example.rednexa.background

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log

class ServiceManager(private val context: Context) {

    fun startBackgroundService() {
        val intent = Intent(context, NexaBackgroundService::class.java)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.startForegroundService(intent)
        } else {
            context.startService(intent)
        }
        Log.d("ServiceManager", "NexaBackgroundService started.")
    }

    fun stopBackgroundService() {
        val intent = Intent(context, NexaBackgroundService::class.java)
        context.stopService(intent)
        Log.d("ServiceManager", "NexaBackgroundService stopped.")
    }

    // Auto-start service on boot
    class BootReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                Log.d("BootReceiver", "Boot completed or package replaced. Starting NexaBackgroundService.")
                ServiceManager(context).startBackgroundService()
            }
        }
    }
}