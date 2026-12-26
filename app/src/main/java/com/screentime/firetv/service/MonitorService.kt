package com.screentime.firetv.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.screentime.firetv.R
import com.screentime.firetv.ScreenTimeApp
import com.screentime.firetv.data.AppDetector
import com.screentime.firetv.data.InstalledAppInfo
import com.screentime.firetv.data.KnownApps
import com.screentime.firetv.data.MonitorSnapshot
import com.screentime.firetv.data.PrefsStore
import com.screentime.firetv.ui.MainActivity
import com.screentime.firetv.util.NetworkUtils
import com.screentime.firetv.web.LocalWebServer
import java.util.Calendar
import java.util.Locale

class MonitorService : Service() {

    private lateinit var store: PrefsStore
    private lateinit var detector: AppDetector
    private lateinit var powerManager: PowerManager
    private lateinit var overlayManager: LockOverlayManager
    private var webServer: LocalWebServer? = null

    private val handler = Handler(Looper.getMainLooper())
    private var tickCount = 0

    @Volatile
    private var sessionWatchedSeconds = 0

    @Volatile
    private var todayTotalSeconds = 0

    @Volatile
    private var currentForegroundPkg = ""

    @Volatile
    private var currentForegroundLabel = "Home Screen"

    @Volatile
    private var isWatchingMonitored = false

    @Volatile
    private var suppressOverlayUntilMs = 0L

    private var warningShownForBudget = -1
    private var oneMinWarningShownForBudget = -1
    private var lastServerIp = ""

    private val tickRunnable = object : Runnable {
        override fun run() {
            try {
                onTick()
            } catch (_: Exception) {
            }
            handler.postDelayed(this, TICK_INTERVAL_MS)
        }
    }

    override fun onCreate() {
        super.onCreate()
        val app = application as ScreenTimeApp
        store = app.store
        detector = app.detector
        powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager

        sessionWatchedSeconds = store.getSessionWatchedSeconds()
        todayTotalSeconds = store.getTodayTotalSeconds()

        overlayManager = LockOverlayManager(
            context = this,
            onRequestMoreTime = {
                val appLabel = if (isWatchingMonitored) currentForegroundLabel else "YouTube"
                store.setPendingRequest(appLabel)
                refreshOverlayIfNeeded()
                notifyStateChanged()
            },
            onGoHome = {
                // Brief grace period while Fire TV transitions to launcher so overlay doesn't flicker
                suppressOverlayUntilMs = System.currentTimeMillis() + 2_000L
            }
        )

        createNotificationChannel()
        startForeground(NOTIFICATION_ID, buildNotification("ScreenTime Guard active"))

        startWebServer()
        instance = this
        handler.post(tickRunnable)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Make sure web server stays up even if restarted
        if (webServer == null || webServer?.isRunning != true) {
            startWebServer()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tickRunnable)
        store.saveCounters(sessionWatchedSeconds, todayTotalSeconds)
        overlayManager.hideAll()
        webServer?.stop()
        webServer = null
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startWebServer() {
        webServer?.stop()
        webServer = LocalWebServer(
            store = store,
            snapshotProvider = { buildSnapshot() },
            appsProvider = { getInstalledApps() },
            onAction = { action, actorName -> handleParentAction(action, actorName) }
        ).also { it.start() }
    }

    private fun onTick() {
        tickCount++

        // 1. Check midnight rollover
        val today = PrefsStore.todayString()
        if (today != store.getCurrentDate()) {
            store.resetForNewDay(today)
            sessionWatchedSeconds = 0
            todayTotalSeconds = 0
            warningShownForBudget = -1
            oneMinWarningShownForBudget = -1
        }

        val interactive = powerManager.isInteractive
        val hasUsage = detector.hasUsageStatsPermission()
        val hasOverlay = detector.hasOverlayPermission()

        // 2. Refresh Wi-Fi IP periodically
        if (tickCount % 5 == 1 || lastServerIp.isBlank()) {
            lastServerIp = NetworkUtils.getLocalIpAddress()
        }

        // 3. Detect foreground app
        if (interactive && hasUsage) {
            val fg = detector.getForegroundPackage()
            // Keep underlying app when our own lock overlay/dialog is up unless user intentionally opened MainActivity
            if (fg.isNotBlank() && fg != packageName) {
                currentForegroundPkg = fg
                currentForegroundLabel = detector.getAppLabel(fg)
            } else if (fg == packageName) {
                currentForegroundPkg = fg
                currentForegroundLabel = getString(R.string.app_name)
            }
        }

        val monitored = store.getMonitoredPackages()
        isWatchingMonitored = interactive && currentForegroundPkg in monitored
        val isInSettings = interactive && currentForegroundPkg in KnownApps.SETTINGS_PACKAGES

        val unlockedToday = store.isUnlockedForToday()
        val inBedtime = isCurrentlyBedtime()
        val dailyCapExceeded = store.isDailyCapEnabled() &&
            todayTotalSeconds >= store.getDailyCapMinutes() * 60
        val budgetSec = store.getSessionBudgetSeconds()

        // 4. Advance watched timers only when screen is ON, watching a monitored app, and NOT locked
        val currentlyLocked = store.isLocked()
        val shouldLockForBedtime = inBedtime && !unlockedToday
        val shouldLockForDailyCap = dailyCapExceeded && !unlockedToday

        if (isWatchingMonitored && !currentlyLocked && !shouldLockForBedtime && !shouldLockForDailyCap) {
            if (!unlockedToday) {
                sessionWatchedSeconds += 1
            }
            todayTotalSeconds += 1

            // Persist every 15 seconds so unplugging the Fire TV Stick can't bypass the timer
            if (tickCount % 15 == 0) {
                store.saveCounters(sessionWatchedSeconds, todayTotalSeconds)
            }

            // Check warning pill
            if (!unlockedToday) {
                val remainingSec = budgetSec - sessionWatchedSeconds
                val warnSec = store.getWarningMinutes() * 60
                if (warnSec > 0 && remainingSec in 1..warnSec && warningShownForBudget != budgetSec && remainingSec > 60) {
                    warningShownForBudget = budgetSec
                    val mins = ((remainingSec + 59) / 60)
                    overlayManager.showWarningBanner("⏳ $mins min left on $currentForegroundLabel")
                    store.addLog("warning", "$mins-minute warning shown ($currentForegroundLabel)")
                } else if (remainingSec in 1..60 && oneMinWarningShownForBudget != budgetSec) {
                    oneMinWarningShownForBudget = budgetSec
                    overlayManager.showWarningBanner("⏳ 1 minute left! Ask a parent for more time")
                }

                // Trigger session lock!
                if (sessionWatchedSeconds >= budgetSec) {
                    store.saveCounters(sessionWatchedSeconds, todayTotalSeconds)
                    store.setLocked(true, "session_limit")
                    store.addLog("lock", "Time's up after watching $currentForegroundLabel")
                }
            }
        }

        // 5. Determine whether overlay should be shown right now
        val suppressNow = System.currentTimeMillis() < suppressOverlayUntilMs
        val settingsBlocked = store.isProtectSettings() &&
            isInSettings &&
            System.currentTimeMillis() > store.getSettingsTempUnlockUntilMs()

        val activeLockReason = when {
            settingsBlocked -> "settings_protected"
            store.isLocked() && isWatchingMonitored -> store.getLockReason().ifBlank { "session_limit" }
            shouldLockForBedtime && isWatchingMonitored -> "bedtime"
            shouldLockForDailyCap && isWatchingMonitored -> "daily_cap"
            else -> ""
        }

        if (activeLockReason.isNotBlank() && hasOverlay && !suppressNow && interactive) {
            showOverlayForReason(activeLockReason)
        } else if (overlayManager.isLockShowing) {
            overlayManager.hideLockScreen()
        }

        // 6. Keep notification text informative
        if (tickCount % 30 == 0) {
            val statusText = when {
                store.isLocked() -> "Locked — waiting for parent approval"
                store.isUnlockedForToday() -> "Unlocked for rest of day"
                else -> "Remaining: ${formatMinutesSeconds((budgetSec - sessionWatchedSeconds).coerceAtLeast(0))}"
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIFICATION_ID, buildNotification(statusText))
        }

        if (tickCount % 2 == 0) {
            notifyStateChanged()
        }
    }

    private fun showOverlayForReason(reason: String) {
        val url = if (lastServerIp.isNotBlank()) "http://$lastServerIp:${PrefsStore.WEB_PORT}" else ""
        val watchedTodayStr = formatHumanDuration(todayTotalSeconds)
        val watchedSessionStr = formatHumanDuration(sessionWatchedSeconds)

        val (title, subtitle, summary, canAsk) = when (reason) {
            "bedtime" -> OverlayCopy(
                title = "Goodnight! Bedtime Lock",
                subtitle = "Quiet hours are active (${store.getBedtimeStart()} – ${store.getBedtimeEnd()}).\nAsk a parent on their phone if you need extra time.",
                summary = "Watched today: $watchedTodayStr",
                canAsk = true
            )
            "daily_cap" -> OverlayCopy(
                title = "Daily Screen Limit Reached",
                subtitle = "You've hit today's maximum of ${store.getDailyCapMinutes()} minutes.\nA parent can approve more time from their phone.",
                summary = "Watched today: $watchedTodayStr",
                canAsk = true
            )
            "manual" -> OverlayCopy(
                title = "Paused by Parent",
                subtitle = "A parent paused this app from their phone.\nTake a break and check in when ready!",
                summary = "Watched today: $watchedTodayStr",
                canAsk = true
            )
            "settings_protected" -> OverlayCopy(
                title = "Settings Locked",
                subtitle = "Fire TV Settings are protected by a parent.\nUnlock Settings temporarily from the parent phone page.",
                summary = "Protected by ScreenTime Guard",
                canAsk = false
            )
            else -> OverlayCopy(
                title = "Time's Up! Take a Break",
                subtitle = "You've finished your ${store.getSessionLimitMinutes()}-minute watch time.\nA parent must approve more time on their phone.",
                summary = "This session: $watchedSessionStr  •  Today: $watchedTodayStr",
                canAsk = true
            )
        }

        overlayManager.showLockScreen(
            title = title,
            subtitle = subtitle,
            watchedSummary = summary,
            serverUrl = url,
            requestSent = store.isPendingRequest(),
            canAskParent = canAsk
        )
    }

    private fun refreshOverlayIfNeeded() {
        if (overlayManager.isLockShowing) {
            val reason = when {
                currentForegroundPkg in KnownApps.SETTINGS_PACKAGES && store.isProtectSettings() -> "settings_protected"
                store.isLocked() -> store.getLockReason().ifBlank { "session_limit" }
                isCurrentlyBedtime() && !store.isUnlockedForToday() -> "bedtime"
                store.isDailyCapEnabled() && todayTotalSeconds >= store.getDailyCapMinutes() * 60 && !store.isUnlockedForToday() -> "daily_cap"
                else -> "session_limit"
            }
            showOverlayForReason(reason)
        }
    }

    private fun handleParentAction(action: String, actorName: String = "Parent") {
        handler.post {
            when (action) {
                "grant_30" -> {
                    store.grantExtraMinutes(30, sessionWatchedSeconds, actorName)
                    warningShownForBudget = -1
                    oneMinWarningShownForBudget = -1
                    overlayManager.hideLockScreen()
                    overlayManager.showWarningBanner("✅ $actorName added +30 minutes!", 5_000L)
                }
                "grant_60" -> {
                    store.grantExtraMinutes(60, sessionWatchedSeconds, actorName)
                    warningShownForBudget = -1
                    oneMinWarningShownForBudget = -1
                    overlayManager.hideLockScreen()
                    overlayManager.showWarningBanner("✅ $actorName added +1 hour!", 5_000L)
                }
                "grant_day" -> {
                    store.grantRestOfDay(actorName)
                    overlayManager.hideLockScreen()
                    overlayManager.showWarningBanner("✅ $actorName unlocked for today!", 5_000L)
                }
                "lock_now" -> {
                    store.saveCounters(sessionWatchedSeconds, todayTotalSeconds)
                    store.lockNow(actorName)
                    if (isWatchingMonitored && detector.hasOverlayPermission()) {
                        showOverlayForReason("manual")
                    }
                }
                "reset_session" -> {
                    sessionWatchedSeconds = 0
                    warningShownForBudget = -1
                    oneMinWarningShownForBudget = -1
                    store.resetSessionTimer(actorName)
                    overlayManager.hideLockScreen()
                    overlayManager.showWarningBanner("🔄 $actorName reset the timer!", 4_000L)
                }
                "dismiss_request" -> {
                    store.dismissPendingRequest(actorName)
                    refreshOverlayIfNeeded()
                }
                "allow_settings_10" -> {
                    store.allowSettingsTemporarily(10, actorName)
                    overlayManager.hideLockScreen()
                }
                "settings_updated" -> {
                    refreshOverlayIfNeeded()
                }
                "unpaired" -> {
                    overlayManager.hideLockScreen()
                }
            }
            notifyStateChanged()
        }
    }

    private fun isCurrentlyBedtime(): Boolean {
        if (!store.isBedtimeEnabled()) return false
        val start = parseMinutesOfDay(store.getBedtimeStart()) ?: return false
        val end = parseMinutesOfDay(store.getBedtimeEnd()) ?: return false
        val cal = Calendar.getInstance()
        val now = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return if (start <= end) {
            now in start until end
        } else {
            // Overnight range (e.g. 20:30 to 07:00)
            now >= start || now < end
        }
    }

    private fun parseMinutesOfDay(hhmm: String): Int? {
        val parts = hhmm.split(":")
        if (parts.size != 2) return null
        val h = parts[0].toIntOrNull() ?: return null
        val m = parts[1].toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59) return null
        return h * 60 + m
    }

    fun buildSnapshot(): MonitorSnapshot {
        return MonitorSnapshot(
            currentDate = store.getCurrentDate(),
            currentForegroundApp = currentForegroundPkg,
            currentForegroundLabel = currentForegroundLabel,
            isWatchingMonitoredApp = isWatchingMonitored,
            isScreenInteractive = powerManager.isInteractive,
            isLocked = store.isLocked() ||
                (isCurrentlyBedtime() && !store.isUnlockedForToday()) ||
                (store.isDailyCapEnabled() && todayTotalSeconds >= store.getDailyCapMinutes() * 60 && !store.isUnlockedForToday()),
            lockReason = when {
                store.isLocked() -> store.getLockReason().ifBlank { "session_limit" }
                isCurrentlyBedtime() && !store.isUnlockedForToday() -> "bedtime"
                store.isDailyCapEnabled() && todayTotalSeconds >= store.getDailyCapMinutes() * 60 && !store.isUnlockedForToday() -> "daily_cap"
                else -> ""
            },
            unlockedForToday = store.isUnlockedForToday(),
            sessionWatchedSeconds = sessionWatchedSeconds,
            sessionBudgetSeconds = store.getSessionBudgetSeconds(),
            sessionLimitMinutes = store.getSessionLimitMinutes(),
            todayTotalSeconds = todayTotalSeconds,
            warningMinutes = store.getWarningMinutes(),
            bedtimeEnabled = store.isBedtimeEnabled(),
            bedtimeStart = store.getBedtimeStart(),
            bedtimeEnd = store.getBedtimeEnd(),
            dailyCapEnabled = store.isDailyCapEnabled(),
            dailyCapMinutes = store.getDailyCapMinutes(),
            protectSettings = store.isProtectSettings(),
            settingsTempUnlockUntilMs = store.getSettingsTempUnlockUntilMs(),
            pendingRequest = store.isPendingRequest(),
            pendingRequestTimeMs = store.getPendingRequestTimeMs(),
            pendingRequestApp = store.getPendingRequestApp(),
            monitoredPackages = store.getMonitoredPackages(),
            hasUsagePermission = detector.hasUsageStatsPermission(),
            hasOverlayPermission = detector.hasOverlayPermission(),
            serverIp = lastServerIp.ifBlank { NetworkUtils.getLocalIpAddress() },
            serverPort = PrefsStore.WEB_PORT,
            isPaired = store.isPaired(),
            parentCount = store.getParentCount(),
            recentLogs = store.getLogs()
        )
    }

    private fun getInstalledApps(): List<InstalledAppInfo> {
        return detector.getSelectableApps(store.getMonitoredPackages())
    }

    private fun notifyStateChanged() {
        onStateListener?.invoke(buildSnapshot())
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "ScreenTime Guard Service",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Monitors Fire TV screen time and runs local Wi-Fi parent controls"
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_shield)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openIntent)
            .build()
    }

    private data class OverlayCopy(
        val title: String,
        val subtitle: String,
        val summary: String,
        val canAsk: Boolean
    )

    companion object {
        private const val CHANNEL_ID = "screentime_guard_channel"
        private const val NOTIFICATION_ID = 1001
        private const val TICK_INTERVAL_MS = 1_000L

        @Volatile
        var instance: MonitorService? = null
            private set

        @Volatile
        var onStateListener: ((MonitorSnapshot) -> Unit)? = null

        fun start(context: Context) {
            val intent = Intent(context, MonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun formatMinutesSeconds(totalSec: Int): String {
            val m = totalSec / 60
            val s = totalSec % 60
            return String.format(Locale.US, "%d:%02d", m, s)
        }

        fun formatHumanDuration(totalSec: Int): String {
            val hours = totalSec / 3600
            val mins = (totalSec % 3600) / 60
            return when {
                hours > 0 -> "${hours}h ${mins}m"
                mins > 0 -> "${mins}m"
                else -> "${totalSec}s"
            }
        }
    }
}
