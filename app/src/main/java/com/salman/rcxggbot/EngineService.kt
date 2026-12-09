package com.salman.rcxggbot

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.os.BatteryManager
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
 *
 * v2 additions:
 *  - Glory target (feature 1): reaching the target stops the engine and
 *    posts a "Target reached" event notification.
 *  - Battery guard (11): low battery + not charging pauses all bots;
 *    charging / recovery resumes them.
 *  - Break mode (13): run interval -> timed pause -> resume, on a timer.
 *  - Auto-resume (12): the last start config + a should-run flag are
 *    persisted; a dead engine (crash / network loss) is restarted with
 *    that config, and a null-intent sticky restart does the same.
 *  - Emergency alerts (19): ban log lines, squad rotations (account-set
 *    changes) and sustained all-bots-offline raise high-importance alerts.
 *  - Widget (18): every stats tick pushes fresh values to the widget.
 */
class EngineService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val settings: SettingsStore by lazy { SettingsStore(this) }

    private val ticker = object : Runnable {
        override fun run() {
            scope.launch { tick() }
            workerHandler?.postDelayed(this, 5000)
        }
    }

    // ---- v2 guard state (service-lifetime) ----
    private var gloryTarget = 0
    private var targetFired = false
    private var batteryPaused = false
    private var breakPaused = false
    private var appliedPaused = false
    private var runSegmentStartMs = 0L
    private var breakEndsAtMs = 0L
    private var lastResumeAttemptMs = 0L
    private var resumeAttempts = 0
    @Volatile private var networkDown = false

    // ---- v2 alert dedupe state (feature 19) ----
    private val seenBanKeys = HashSet<String>()
    private var serviceStartEpochSec = 0.0
    private var lastUidSet: Set<String> = emptySet()
    private var offlineStreak = 0
    private var offlineAlerted = false

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            val wasDown = networkDown
            networkDown = false
            if (wasDown && settings.shouldRun && EngineState.serviceRunning) {
                scope.launch {
                    if (!PythonBridge.isRunning()) {
                        maybeAutoResume("Network returned — restarting the engine")
                    }
                }
            }
        }

        override fun onLost(network: Network) {
            networkDown = true
            if (settings.shouldRun && EngineState.serviceRunning) {
                postEvent(
                    "Network lost",
                    "Bots may disconnect. Auto-resume is armed — the engine restarts when the network returns."
                )
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createChannel(this)
        serviceStartEpochSec = System.currentTimeMillis() / 1000.0
        workerThread = HandlerThread("rcx-notif").apply { start() }
        workerHandler = Handler(workerThread!!.looper)
        try {
            val cm = getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(networkCallback)
        } catch (t: Throwable) {
            // Auto-resume still works via the ticker's dead-engine check.
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                // Explicit user stop: clear should-run so nothing resurrects it.
                settings.shouldRun = false
                scope.launch {
                    PythonBridge.stopEngine()
                    EngineState.serviceRunning = false
                    RcxWidgetProvider.updateAll(this@EngineService, EngineState.stats.copy(running = false))
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
                return START_NOT_STICKY
            }
            ACTION_START, null -> {
                // Null intent = Android restarted the service (START_STICKY).
                // Only resurrect when the user actually wanted it running.
                if (intent == null && !settings.shouldRun) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val mode = intent?.getStringExtra(EXTRA_MODE) ?: settings.lastMode.ifBlank { "load" }
                val region = intent?.getStringExtra(EXTRA_REGION) ?: settings.lastRegion
                val clanId = intent?.getStringExtra(EXTRA_CLAN_ID) ?: settings.lastGuildId
                val botName = intent?.getStringExtra(EXTRA_BOT_NAME) ?: settings.botName
                gloryTarget = intent?.getIntExtra(EXTRA_TARGET, -1)?.takeIf { it >= 0 }
                    ?: settings.lastGloryTarget
                settings.saveLastStart(mode, region, clanId, gloryTarget)
                settings.botName = botName
                resetGuardState()
                startForegroundCompat(buildNotification("Engine starting…", "RCX GG Bot is warming up"))
                EngineState.serviceRunning = true
                scope.launch {
                    val res = PythonBridge.startEngine(this@EngineService, mode, region, clanId, botName)
                    // v3: in pool mode the wizard's bridge calls may have
                    // already started the pool engine thread — that is the
                    // same engine this service wants, not an error.
                    val alreadyRunning = mode == "pool" &&
                        res.optString("error", "").contains("already running", ignoreCase = true)
                    if (!res.optBoolean("ok", false) && !alreadyRunning) {
                        val err = res.optString("error", "Engine failed to start")
                        getSystemService(NotificationManager::class.java)
                            ?.notify(NOTIF_ID, buildNotification("Engine error", err))
                        EngineState.serviceRunning = false
                        stopForeground(STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    } else {
                        workerHandler?.removeCallbacks(ticker)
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
        try {
            getSystemService(ConnectivityManager::class.java)
                ?.unregisterNetworkCallback(networkCallback)
        } catch (t: Throwable) { }
        EngineState.serviceRunning = false
        super.onDestroy()
    }

    private fun resetGuardState() {
        targetFired = false
        batteryPaused = false
        breakPaused = false
        appliedPaused = false
        runSegmentStartMs = System.currentTimeMillis()
        breakEndsAtMs = 0L
        resumeAttempts = 0
        offlineStreak = 0
        offlineAlerted = false
        lastUidSet = emptySet()
    }

    // ------------------------------------------------------------------
    // 5-second tick: stats, widget, target, guards, alerts
    // ------------------------------------------------------------------

    private suspend fun tick() {
        val stats = PythonBridge.getStats()
        if (stats.length() > 0 && !stats.has("error")) EngineState.refreshFrom(stats)
        val s = EngineState.stats
        RcxWidgetProvider.updateAll(this, s)

        if (!s.running) {
            if (EngineState.serviceRunning) {
                if (settings.shouldRun) {
                    // Engine died while it should be running (crash or a
                    // long network outage killed the workers): resurrect.
                    maybeAutoResume("Engine stopped unexpectedly — auto-resuming")
                } else {
                    getSystemService(NotificationManager::class.java)?.notify(
                        NOTIF_ID,
                        buildNotification("Engine stopped", s.error.ifBlank { "Tap to open the app" })
                    )
                    EngineState.serviceRunning = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
            publishGuardInfo(s)
            return
        }
        resumeAttempts = 0

        // Feature 1: glory target.
        if (gloryTarget > 0 && !targetFired && s.glory >= gloryTarget) {
            targetFired = true
            settings.shouldRun = false
            postEvent(
                "Target reached",
                "Glory target $gloryTarget reached (now ${s.glory}). Engine stopped automatically."
            )
            PythonBridge.stopEngine()
            EngineState.serviceRunning = false
            RcxWidgetProvider.updateAll(this, s.copy(running = false))
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }

        processBatteryGuard(s)
        processBreakMode()
        applyPauseState()
        processAlerts(s)
        publishGuardInfo(s)

        getSystemService(NotificationManager::class.java)?.notify(
            NOTIF_ID,
            buildNotification(
                "Bots online ${s.totalOnline}/${s.totalAccounts} · Matches ${s.totalMatches}",
                "Glory ${s.glory} · EXP +${s.gainedExp} · Uptime ${formatUptime(s.uptimeSec)}"
            )
        )
    }

    private fun publishGuardInfo(s: StatsSnapshot) {
        val now = System.currentTimeMillis()
        val (level, charging) = batteryInfo()
        val nextBreak = when {
            breakPaused -> -1
            settings.breakEnabled && s.running ->
                (((runSegmentStartMs + settings.breakRunMinutes * 60_000L - now) / 1000)
                    .coerceAtLeast(0)).toInt()
            else -> -1
        }
        val breakEnds = if (breakPaused)
            (((breakEndsAtMs - now) / 1000).coerceAtLeast(0)).toInt() else -1
        EngineState.updateGuard(
            GuardInfo(
                gloryTarget = gloryTarget,
                batteryGuardEnabled = settings.batteryGuardEnabled,
                batteryLevel = level,
                batteryCharging = charging,
                batteryPaused = batteryPaused,
                breakEnabled = settings.breakEnabled,
                breakPaused = breakPaused,
                nextBreakInSec = nextBreak,
                breakEndsInSec = breakEnds
            )
        )
    }

    // ------------------------------------------------------------------
    // Feature 11: battery guard
    // ------------------------------------------------------------------

    private fun batteryInfo(): Pair<Int, Boolean> {
        return try {
            val intent = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
            val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
            val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
            val charging = status == BatteryManager.BATTERY_STATUS_CHARGING ||
                status == BatteryManager.BATTERY_STATUS_FULL
            val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
            pct to charging
        } catch (t: Throwable) {
            -1 to false
        }
    }

    private fun processBatteryGuard(s: StatsSnapshot) {
        if (!settings.batteryGuardEnabled) {
            if (batteryPaused) {
                batteryPaused = false
                postEvent("Battery guard off", "Bots resumed — battery guard was disabled.")
            }
            return
        }
        val (level, charging) = batteryInfo()
        if (level < 0) return
        val threshold = settings.batteryThreshold
        if (!batteryPaused && !charging && level <= threshold) {
            batteryPaused = true
            postEvent(
                "Battery guard",
                "Battery at $level% (threshold $threshold%) and not charging — all bots paused."
            )
        } else if (batteryPaused && (charging || level > threshold + 5)) {
            batteryPaused = false
            runSegmentStartMs = System.currentTimeMillis()
            postEvent(
                "Battery guard",
                if (charging) "Charging again — bots resumed." else "Battery recovered to $level% — bots resumed."
            )
        }
    }

    // ------------------------------------------------------------------
    // Feature 13: break mode
    // ------------------------------------------------------------------

    private fun processBreakMode() {
        val now = System.currentTimeMillis()
        if (!settings.breakEnabled) {
            if (breakPaused) {
                breakPaused = false
                postEvent("Break cancelled", "Break mode was disabled — bots resumed.")
            }
            return
        }
        if (breakPaused) {
            if (now >= breakEndsAtMs) {
                breakPaused = false
                runSegmentStartMs = now
                postEvent("Break over", "Bots resumed after their break.")
            }
        } else if (now - runSegmentStartMs >= settings.breakRunMinutes * 60_000L) {
            breakPaused = true
            breakEndsAtMs = now + settings.breakLengthMinutes * 60_000L
            postEvent(
                "Break time",
                "Bots paused for ${settings.breakLengthMinutes} min after ${settings.breakRunMinutes} min of play."
            )
        }
    }

    /** Push the combined pause state (battery OR break) to the engine —
     *  only when it actually changed, so the bridge isn't spammed. */
    private suspend fun applyPauseState() {
        val desired = batteryPaused || breakPaused
        if (desired == appliedPaused) return
        val res = PythonBridge.setAllPaused(desired)
        if (res.optBoolean("ok", false)) {
            appliedPaused = desired
        }
    }

    // ------------------------------------------------------------------
    // Feature 19: emergency alerts (real signals from the stats payload)
    //  - BAN: BotState log lines containing "[BANNED]" (main.py logs them
    //    when a worker detects a banned account).
    //  - ROTATION: the engine's rotation prints to stdout only, so the app
    //    detects it from the stats payload: old account UIDs vanish and
    //    new ones appear while running = a squad was rotated.
    //  - ALL OFFLINE: running with accounts present but zero online for
    //    3 consecutive ticks (~15 s).
    // ------------------------------------------------------------------

    private fun processAlerts(s: StatsSnapshot) {
        // Ban lines (dedupe per unique log line, only from this session).
        for (row in s.logs) {
            if (!row.message.contains("[BANNED]")) continue
            if (row.epoch in 1.0..(serviceStartEpochSec - 5.0)) continue
            val key = "${row.epoch}|${row.message}"
            if (seenBanKeys.add(key)) {
                postAlert("Bot banned", row.message)
            }
        }
        // Rotation via account-set change.
        val currentSet = s.accounts.map { it.authUid.ifBlank { it.uid } }.toSet()
        if (lastUidSet.isNotEmpty() && currentSet.isNotEmpty()) {
            val vanished = lastUidSet - currentSet
            val appeared = currentSet - lastUidSet
            if (vanished.isNotEmpty() && appeared.isNotEmpty()) {
                postAlert(
                    "Squad rotated",
                    "${vanished.size} bot(s) replaced with fresh accounts by the supervisor."
                )
            }
        }
        if (currentSet.isNotEmpty()) lastUidSet = currentSet
        // All bots offline.
        if (s.totalAccounts > 0 && s.totalOnline == 0) {
            offlineStreak++
            if (offlineStreak >= 3 && !offlineAlerted) {
                offlineAlerted = true
                postAlert(
                    "All bots offline",
                    "The engine is running but no bot has been online for ~15 seconds."
                )
            }
        } else {
            offlineStreak = 0
            offlineAlerted = false
        }
    }

    // ------------------------------------------------------------------
    // Feature 12: auto-resume
    // ------------------------------------------------------------------

    private suspend fun maybeAutoResume(reason: String) {
        val now = System.currentTimeMillis()
        if (now - lastResumeAttemptMs < 45_000L) return
        if (resumeAttempts >= 3) {
            settings.shouldRun = false
            postAlert(
                "Engine stopped",
                "Auto-resume gave up after 3 attempts — open the app to start the engine again."
            )
            EngineState.serviceRunning = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        lastResumeAttemptMs = now
        resumeAttempts++
        val res = PythonBridge.startEngine(
            this,
            settings.lastMode.ifBlank { "load" },
            settings.lastRegion,
            settings.lastGuildId,
            settings.botName
        )
        if (res.optBoolean("ok", false)) {
            resetGuardTimersOnly()
            postEvent("Engine auto-resumed", reason)
        }
    }

    private fun resetGuardTimersOnly() {
        targetFired = false
        batteryPaused = false
        breakPaused = false
        appliedPaused = false
        runSegmentStartMs = System.currentTimeMillis()
        breakEndsAtMs = 0L
        offlineStreak = 0
        offlineAlerted = false
    }

    // ------------------------------------------------------------------
    // Notifications
    // ------------------------------------------------------------------

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0,
        Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun buildNotification(title: String, text: String): Notification {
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
            .setContentIntent(openAppIntent())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop engine", stopIntent)
            .build()
    }

    private fun postEvent(title: String, text: String) {
        val n = NotificationCompat.Builder(this, EVENTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rcx)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify((title + text).hashCode() and 0xFFFF or 0x5000, n)
    }

    private fun postAlert(title: String, text: String) {
        val n = NotificationCompat.Builder(this, ALERTS_CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_rcx)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent())
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()
        getSystemService(NotificationManager::class.java)
            ?.notify((title + text).hashCode() and 0xFFFF or 0x6000, n)
    }

    companion object {
        const val CHANNEL_ID = "rcx_engine"
        const val EVENTS_CHANNEL_ID = "rcx_events"
        const val ALERTS_CHANNEL_ID = "rcx_alerts"
        const val NOTIF_ID = 4201
        const val ACTION_START = "com.salman.rcxggbot.action.START"
        const val ACTION_STOP = "com.salman.rcxggbot.action.STOP"
        const val EXTRA_MODE = "mode"
        const val EXTRA_REGION = "region"
        const val EXTRA_CLAN_ID = "clan_id"
        const val EXTRA_TARGET = "glory_target"
        const val EXTRA_BOT_NAME = "bot_name"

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
            if (nm.getNotificationChannel(EVENTS_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        EVENTS_CHANNEL_ID,
                        context.getString(R.string.events_channel_name),
                        NotificationManager.IMPORTANCE_DEFAULT
                    ).apply { description = context.getString(R.string.events_channel_desc) }
                )
            }
            if (nm.getNotificationChannel(ALERTS_CHANNEL_ID) == null) {
                nm.createNotificationChannel(
                    NotificationChannel(
                        ALERTS_CHANNEL_ID,
                        context.getString(R.string.alerts_channel_name),
                        NotificationManager.IMPORTANCE_HIGH
                    ).apply { description = context.getString(R.string.alerts_channel_desc) }
                )
            }
        }

        fun start(
            context: Context, mode: String, region: String, clanId: String,
            target: Int = 0, botName: String = ""
        ) {
            val intent = Intent(context, EngineService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_MODE, mode)
                putExtra(EXTRA_REGION, region)
                putExtra(EXTRA_CLAN_ID, clanId)
                putExtra(EXTRA_TARGET, target)
                putExtra(EXTRA_BOT_NAME, botName)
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
