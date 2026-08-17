package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity

class TransferForegroundService : Service() {

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        try {
            createNotificationChannels()
            // Immediately start foreground with a placeholder notification to satisfy Android OS timing requirement
            val initialNotification = buildProgressNotification("Preparing transfer...", 0, "", true)
            safeStartForeground(initialNotification)
            acquireLocks()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val fileName = intent?.getStringExtra(EXTRA_FILE_NAME) ?: "Transferring data"
            val progress = intent?.getFloatExtra(EXTRA_PROGRESS, 0f) ?: 0f
            val speedText = intent?.getStringExtra(EXTRA_SPEED) ?: ""
            val isSending = intent?.getBooleanExtra(EXTRA_IS_SENDING, true) ?: true

            val notification = buildProgressNotification(fileName, (progress * 100).toInt(), speedText, isSending)
            safeStartForeground(notification)
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        return START_NOT_STICKY
    }

    private fun safeStartForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Throwable) {
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (e2: Throwable) {
                e2.printStackTrace()
            }
        }
    }

    override fun onDestroy() {
        releaseLocks()
        super.onDestroy()
    }

    private fun acquireLocks() {
        try {
            val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
            wakeLock = powerManager?.newWakeLock(
                PowerManager.PARTIAL_WAKE_LOCK,
                "LocalShare:TransferWakeLock"
            )?.apply {
                setReferenceCounted(false)
                acquire(30 * 60 * 1000L) // 30 minutes max lock safeguard
            }

            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            wifiLock = wifiManager?.createWifiLock(
                WifiManager.WIFI_MODE_FULL_HIGH_PERF,
                "LocalShare:TransferWifiLock"
            )?.apply {
                setReferenceCounted(false)
                acquire()
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (e: Throwable) {
            e.printStackTrace()
        }
    }

    private fun buildProgressNotification(fileName: String, progressPercent: Int, speedText: String, isSending: Boolean): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (isSending) "Sending: $fileName" else "Receiving: $fileName"
        val subtitle = if (speedText.isNotBlank()) "$progressPercent% • $speedText" else "$progressPercent% completed"

        return NotificationCompat.Builder(this, CHANNEL_TRANSFERS)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setSmallIcon(if (isSending) android.R.drawable.stat_sys_upload else android.R.drawable.stat_sys_download)
            .setProgress(100, progressPercent.coerceIn(0, 100), false)
            .setContentIntent(pendingIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

                // Live Transfers Channel
                val transferChannel = NotificationChannel(
                    CHANNEL_TRANSFERS,
                    "Live File Transfers",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Shows live progress for active Wi-Fi and Hotspot transfers"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(transferChannel)

                // Completed Transfers Channel
                val completedChannel = NotificationChannel(
                    CHANNEL_COMPLETED,
                    "Transfer Completed",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "Notifies when files, photos or text finish transferring in background"
                    setShowBadge(true)
                    enableVibration(true)
                }
                manager.createNotificationChannel(completedChannel)

                // Incoming Requests Channel
                val incomingChannel = NotificationChannel(
                    CHANNEL_INCOMING,
                    "Incoming Transfer Alerts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts for incoming file offers and pairing requests from nearby devices"
                    setShowBadge(true)
                    enableVibration(true)
                }
                manager.createNotificationChannel(incomingChannel)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    companion object {
        const val CHANNEL_TRANSFERS = "transfer_channel"
        const val CHANNEL_COMPLETED = "transfer_completed_channel"
        const val CHANNEL_INCOMING = "incoming_offer_channel"

        private const val NOTIFICATION_ID = 1001
        private const val EXTRA_FILE_NAME = "extra_file_name"
        private const val EXTRA_PROGRESS = "extra_progress"
        private const val EXTRA_SPEED = "extra_speed"
        private const val EXTRA_IS_SENDING = "extra_is_sending"

        fun startService(context: Context, fileName: String, progress: Float, isSending: Boolean, speedText: String = "") {
            try {
                val intent = Intent(context, TransferForegroundService::class.java).apply {
                    putExtra(EXTRA_FILE_NAME, fileName)
                    putExtra(EXTRA_PROGRESS, progress)
                    putExtra(EXTRA_SPEED, speedText)
                    putExtra(EXTRA_IS_SENDING, isSending)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Throwable) {
                // Log and ignore background start exceptions safely
                e.printStackTrace()
            }
        }

        fun stopService(context: Context) {
            try {
                context.stopService(Intent(context, TransferForegroundService::class.java))
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }

        fun notifyTransferCompleted(
            context: Context,
            title: String,
            message: String,
            isSuccess: Boolean = true
        ) {
            try {
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    System.currentTimeMillis().toInt(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val builder = NotificationCompat.Builder(context, CHANNEL_COMPLETED)
                    .setContentTitle(title)
                    .setContentText(message)
                    .setSmallIcon(if (isSuccess) android.R.drawable.stat_sys_download_done else android.R.drawable.stat_notify_error)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_DEFAULT)

                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.notify((System.currentTimeMillis() % 100000).toInt() + 2000, builder.build())
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }

        fun notifyIncomingOffer(
            context: Context,
            senderName: String,
            contentName: String
        ) {
            try {
                val intent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }
                val pendingIntent = PendingIntent.getActivity(
                    context,
                    System.currentTimeMillis().toInt(),
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )

                val builder = NotificationCompat.Builder(context, CHANNEL_INCOMING)
                    .setContentTitle("Incoming Share from $senderName")
                    .setContentText(contentName)
                    .setSmallIcon(android.R.drawable.stat_notify_chat)
                    .setAutoCancel(true)
                    .setContentIntent(pendingIntent)
                    .setPriority(NotificationCompat.PRIORITY_HIGH)

                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                manager?.notify(1002, builder.build())
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }
}
