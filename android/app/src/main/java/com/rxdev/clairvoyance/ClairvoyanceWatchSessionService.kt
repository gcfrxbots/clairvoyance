package com.rxdev.clairvoyance

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Lightweight foreground bridge that keeps Clairvoyance responsive to Pebble
 * watchapp requests even when the Android UI is closed. Runs START_STICKY in
 * Always-On mode (default) or falls back to on-demand keep-alive when toggled off.
 */
class ClairvoyanceWatchSessionService : Service() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var stopJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        isRunning.set(true)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        isRunning.set(true)
        ensureChannel()
        val alwaysOn = isAlwaysOnEnabled()
        val action = intent?.action ?: if (alwaysOn) ACTION_START_ALWAYS_ON else ACTION_KEEP_ALIVE
        val durationMs = intent?.getLongExtra(EXTRA_DURATION_MS, DEFAULT_KEEP_ALIVE_MS)
            ?: DEFAULT_KEEP_ALIVE_MS

        try {
            val notif = buildNotification(alwaysOn = alwaysOn || action == ACTION_START_ALWAYS_ON)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIF_ID, notif)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to promote watch session FGS ($action)", t)
            isRunning.set(false)
            stopSelf()
            return START_NOT_STICKY
        }

        when (action) {
            ACTION_STOP -> {
                stopJob?.cancel()
                isRunning.set(false)
                ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START_ALWAYS_ON -> {
                stopJob?.cancel()
            }
            ACTION_STOP_SOON -> {
                if (!alwaysOn) {
                    scheduleStopInternal(CLOSE_GRACE_MS)
                } else {
                    stopJob?.cancel()
                }
            }
            else -> {
                if (alwaysOn) {
                    stopJob?.cancel()
                } else {
                    scheduleStopInternal(durationMs.coerceIn(5_000L, 60_000L))
                }
            }
        }
        return if (alwaysOn) START_STICKY else START_NOT_STICKY
    }

    private fun isAlwaysOnEnabled(): Boolean =
        (application as? ClairvoyanceApp)?.store?.load()?.backgroundWatchSyncEnabled == true

    private fun scheduleStopInternal(delayMs: Long) {
        stopJob?.cancel()
        stopJob = serviceScope.launch {
            delay(delayMs)
            if (!isAlwaysOnEnabled()) {
                isRunning.set(false)
                ServiceCompat.stopForeground(this@ClairvoyanceWatchSessionService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        isRunning.set(false)
        stopJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "Watch Bridge", NotificationManager.IMPORTANCE_MIN).apply {
                        description = "Keeps Clairvoyance synced with your Pebble watch in the background"
                        setShowBadge(false)
                        setSound(null, null)
                        enableLights(false)
                        enableVibration(false)
                    },
                )
            }
        }
    }

    private fun buildNotification(alwaysOn: Boolean): Notification {
        val openIntent = Intent(this, ClairvoyanceMainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pi = PendingIntent.getActivity(
            this,
            NOTIF_ID,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentTitle("Clairvoyance Watch Bridge")
            .setContentText(if (alwaysOn) "Ready for Pebble sync" else "Handling watch request…")
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setOngoing(true)
            .build()
    }

    companion object {
        private const val TAG = "CvWatchSessionSvc"
        private const val CHANNEL_ID = "clairvoyance_watch_bridge"
        private const val NOTIF_ID = 4209
        const val ACTION_START_ALWAYS_ON = "com.rxdev.clairvoyance.WATCH_START_ALWAYS_ON"
        const val ACTION_STOP = "com.rxdev.clairvoyance.WATCH_STOP"
        private const val ACTION_KEEP_ALIVE = "com.rxdev.clairvoyance.WATCH_KEEP_ALIVE"
        private const val ACTION_STOP_SOON = "com.rxdev.clairvoyance.WATCH_STOP_SOON"
        private const val EXTRA_DURATION_MS = "duration_ms"
        const val DEFAULT_KEEP_ALIVE_MS = 45_000L
        private const val CLOSE_GRACE_MS = 5_000L
        private val isRunning = AtomicBoolean(false)

        fun startAlwaysOn(context: Context) {
            startSafe(context, ACTION_START_ALWAYS_ON)
        }

        fun stop(context: Context) {
            isRunning.set(false)
            runCatching {
                context.stopService(Intent(context, ClairvoyanceWatchSessionService::class.java))
            }
        }

        fun startWatchActivity(context: Context, durationMs: Long = DEFAULT_KEEP_ALIVE_MS) {
            val alwaysOn = (context.applicationContext as? ClairvoyanceApp)
                ?.store?.load()?.backgroundWatchSyncEnabled == true
            val intent = Intent(context, ClairvoyanceWatchSessionService::class.java).apply {
                action = if (alwaysOn) ACTION_START_ALWAYS_ON else ACTION_KEEP_ALIVE
                putExtra(EXTRA_DURATION_MS, durationMs)
            }
            runCatching {
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                Log.w(TAG, "Failed to start watch session service", err)
            }
        }

        fun scheduleStop(context: Context) {
            if (!isRunning.get()) return
            val alwaysOn = (context.applicationContext as? ClairvoyanceApp)
                ?.store?.load()?.backgroundWatchSyncEnabled == true
            if (alwaysOn) return
            startSafe(context, ACTION_STOP_SOON)
        }

        private fun startSafe(context: Context, action: String) {
            runCatching {
                val intent = Intent(context, ClairvoyanceWatchSessionService::class.java).apply {
                    this.action = action
                }
                ContextCompat.startForegroundService(context, intent)
            }.onFailure { err ->
                Log.w(TAG, "Failed to start watch session service ($action)", err)
            }
        }
    }
}
