package com.salman.rcxggbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Foreground service that owns the bot engine's lifetime.
 * Starts Chaquopy Python, calls rcx_runner.start_engine, and keeps a
 * persistent notification updated with live stats (bots online / matches /
 * glory) with a Stop action — the app's Ctrl+C replacement.
 */
class EngineService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val ticker = object : Runnable {
        override fun run() {
            refreshNotification()
            workerHandler?.postDelayed(this, 5000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        workerThread = HandlerThread("rcx-notif").apply { start() }
        workerHandler = Handler(workerThread!!.looper)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                scope.launch {
                    PythonBridge.stopEngine()
                    EngineState.serviceRunning = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                val mode = intent?.getStringExtra(EXTRA_MODE) ?: "load"
                val region = intent?.getStringExtra(EXTRA_REGION) ?: "BD"
                val clanId = intent?.getStringExtra(EXTRA_CLAN_ID) ?: ""
                startForegroundCompat(buildNotification("Engine starting…", "RCX GG Bot is warming up"))
                EngineState.serviceRunning = true
                scope.launch {
                    val res = PythonBridge.startEngine(this@EngineService, mode, region, clanId)
                    if (!res.optBoolean("ok", false)) {
                        val err = res.optString("error", "Engine failed to start")
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIF_ID, buildNotification("Engine error", err))
                        EngineState.serviceRunning = false
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        workerHandler?.post(ticker)
                    }
                }
                return START_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        workerHandler?.removeCallbacks(ticker)
        workerThread?.quitSafely()
        EngineState.serviceRunning = false
        super.onDestroy()
    }

    private fun refreshNotification() {
        scope.launch {
            val stats = PythonBridge.getStats()
            EngineState.refreshFrom(stats)
            val s = EngineState.stats
            if (!s.running && EngineState.serviceRunning) {
                // Engine thread ended on its own (crash) — surface it.
                getSystemService(NotificationManager::class.java)?.notify(
                    NOTIF_ID,
                    buildNotification("Engine stopped", s.error.ifBlank { "Tap to open the app" })
                )
                EngineState.serviceRunning = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return@launch
            }
            getSystemService(NotificationManager::class.java)?.notify(
                NOTIF_ID,
                buildNotification(
                    "Bots online ${s.totalOnline}/${s.totalAccounts} · Matches ${s.totalMatches}",
                    "Glory ${s.glory} · EXP +${s.gainedExp} · Uptime ${formatUptime(s.uptimeSec)}"
                )
            )
        }
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun buildNotification(title: String, text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, EngineService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rcx)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop engine", stopIntent)
            .build()
    }

    companion object {
        const val CHANNEL_ID = "rcx_engine"
        const val NOTIF_ID = 4201
        const val ACTION_START = "com.salman.rcxggbot.action.START"
        const val ACTION_STOP = "com.salman.rcxggbot.action.STOP"
        const val EXTRA_MODE = "mode"
        const val EXTRA_REGION = "region"
        const val EXTRA_CLAN_ID = "clan_id"

        fun createChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CHANNEL_ID,
                        context.getString(R.string.engine_channel_name),
                        NotificationManager.IMPORTANCE_LOW
                    ).apply { description = context.getString(R.string.engine_channel_desc) }
                )
            }
        }

        fun start(context: Context, mode: String, region: String, clanId: String) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode)
                putExtra(EXTRA_REGION, region)
                putExtra(EXTRA_CLAN_ID, clanId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, EngineService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }

        fun formatUptime(sec: Int): String {
            val h = sec / 3600
            val m = (sec % 3600) / 60
            val s = sec % 60
            return if (h > 0) "%dh %02dm".format(h, m) else "%dm %02ds".format(m, s)
        }
    }
}
