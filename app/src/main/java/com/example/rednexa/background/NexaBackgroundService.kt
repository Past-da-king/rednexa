package com.example.rednexa.background

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.example.rednexa.R
import com.example.rednexa.NexaApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

class NexaBackgroundService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(Dispatchers.IO + serviceJob)

    private val connectionManager = NexaApplication.getConnectionManager()
    private val messageRouter = NexaApplication.getMessageRouter()
    private val cryptoManager = NexaApplication.getCryptoManager()
    private val memoryManager = NexaApplication.getMemoryManager()

    private val serviceHandler = Handler(Looper.getMainLooper())
    private var isRunning = false

    private val NOTIFICATION_CHANNEL_ID = "nexa_service_channel"
    private val NOTIFICATION_ID = 2001

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Log.d("NexaBackgroundService", "Service onCreate")

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, createNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Log.d("NexaBackgroundService", "Service onStartCommand")
        if (!isRunning) {
            isRunning = true
            startBackgroundOperations()
        }
        return START_STICKY // Restart if killed
    }

    private fun startBackgroundOperations() {
        serviceScope.launch {
            Log.d("NexaBackgroundService", "Starting background operations...")
            cryptoManager.ensureKeysExist()

            connectionManager.startAdvertising()
            connectionManager.startScanning()

            startPeriodicTasks()
        }
    }

    private fun startPeriodicTasks() {
        val messageCheckTask = object : Runnable {
            override fun run() {
                if (isRunning) {
                    serviceScope.launch { NexaApplication.getMessageRouter().retryPendingMessages() }
                    serviceHandler.postDelayed(this, 30000)
                }
            }
        }
        serviceHandler.post(messageCheckTask)

        val cleanupTask = object : Runnable {
            override fun run() {
                if (isRunning) {
                    memoryManager.performCleanup()
                    serviceHandler.postDelayed(this, TimeUnit.HOURS.toMillis(1))
                }
            }
        }
        serviceHandler.post(cleanupTask)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val serviceChannel = NotificationChannel(
                NOTIFICATION_CHANNEL_ID,
                "Nexa Service Channel",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(serviceChannel)
        }
    }

    private fun createNotification(): Notification {
        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Nexa Network")
            .setContentText("Running in background")
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    override fun onDestroy() {
        Log.d("NexaBackgroundService", "Service onDestroy")
        isRunning = false
        connectionManager.stopAdvertising()
        connectionManager.stopScanning()
        serviceJob.cancel() // Cancel all coroutines launched by serviceScope
        super.onDestroy()
    }

}