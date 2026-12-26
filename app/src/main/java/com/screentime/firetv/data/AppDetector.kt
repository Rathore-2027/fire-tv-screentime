package com.screentime.firetv.data

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Process
import android.provider.Settings

class AppDetector(private val context: Context) {

    private val usageStatsManager: UsageStatsManager? =
        context.getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager

    private val packageManager: PackageManager = context.packageManager

    @Volatile
    private var lastDetectedPackage: String = ""

    private var seeded = false
    private val labelCache = mutableMapOf<String, String>()

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlayPermission(): Boolean {
        return Settings.canDrawOverlays(context)
    }

    /**
     * Detects the current foreground app using UsageEvents.
     * Caches the last known foreground app because videos can play for an hour
     * without generating a new ACTIVITY_RESUMED event.
     */
    fun getForegroundPackage(): String {
        val usm = usageStatsManager ?: return lastDetectedPackage
        if (!hasUsageStatsPermission()) return ""

        val now = System.currentTimeMillis()
        val lookbackMs = if (!seeded) 12 * 60 * 60 * 1000L else 20_000L
        seeded = true

        try {
            val events = usm.queryEvents(now - lookbackMs, now)
            val event = UsageEvents.Event()
            var latestPkg: String? = null
            var latestTs = 0L

            while (events.hasNextEvent()) {
                events.getNextEvent(event)
                val type = event.eventType
                val isForeground = type == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && type == UsageEvents.Event.ACTIVITY_RESUMED)
                if (isForeground && event.timeStamp >= latestTs) {
                    val pkg = event.packageName ?: continue
                    if (pkg in KnownApps.IGNORED_TRANSIENT_PACKAGES) continue
                    latestPkg = pkg
                    latestTs = event.timeStamp
                }
            }

            if (latestPkg != null) {
                lastDetectedPackage = latestPkg
                return latestPkg
            }
        } catch (_: Exception) {
            // Fall through to cached/fallback lookup
        }

        if (lastDetectedPackage.isNotBlank()) {
            return lastDetectedPackage
        }

        // Fallback via daily aggregated stats if no recent event found
        return try {
            val stats = usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, now - 6 * 60 * 60 * 1000L, now)
            val best = stats?.filter { it.packageName !in KnownApps.IGNORED_TRANSIENT_PACKAGES }
                ?.maxByOrNull { it.lastTimeUsed }
            best?.packageName?.also { lastDetectedPackage = it } ?: ""
        } catch (_: Exception) {
            ""
        }
    }

    fun getAppLabel(packageName: String): String {
        if (packageName.isBlank()) return "Home Screen"
        labelCache[packageName]?.let { return it }

        val label = try {
            val appInfo = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(appInfo).toString()
        } catch (_: Exception) {
            when {
                packageName.contains("youtube.tvkids", ignoreCase = true) -> "YouTube Kids"
                packageName.contains("youtube", ignoreCase = true) -> "YouTube"
                packageName.contains("smarttube", ignoreCase = true) -> "SmartTube"
                packageName.contains("launcher", ignoreCase = true) ||
                    packageName.contains("firehomestarter", ignoreCase = true) -> "Fire TV Home"
                packageName in KnownApps.SETTINGS_PACKAGES -> "Fire TV Settings"
                else -> packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            }
        }
        labelCache[packageName] = label
        return label
    }

    /**
     * Lists launchable apps on the Fire TV Stick so parents can pick which apps to limit.
     * YouTube variants always appear first.
     */
    fun getSelectableApps(monitoredPackages: Set<String>): List<InstalledAppInfo> {
        val discovered = linkedMapOf<String, InstalledAppInfo>()
        val intents = listOf(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        )

        for (intent in intents) {
            val resolved = packageManager.queryIntentActivities(intent, 0)
            for (ri in resolved) {
                val pkg = ri.activityInfo?.packageName ?: continue
                if (pkg == context.packageName) continue
                if (pkg in discovered) continue
                val label = try {
                    ri.loadLabel(packageManager).toString().ifBlank { getAppLabel(pkg) }
                } catch (_: Exception) {
                    getAppLabel(pkg)
                }
                val isYt = pkg in KnownApps.YOUTUBE_PACKAGES ||
                    pkg.contains("youtube", ignoreCase = true) ||
                    pkg.contains("smarttube", ignoreCase = true)
                val isSettings = pkg in KnownApps.SETTINGS_PACKAGES
                discovered[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    label = label,
                    isYouTubeVariant = isYt,
                    isSystemSettings = isSettings,
                    isMonitored = pkg in monitoredPackages
                )
            }
        }

        // Also include any monitored YouTube package that might not show under launcher query
        for (pkg in KnownApps.YOUTUBE_PACKAGES) {
            if (pkg in discovered) continue
            val installed = try {
                packageManager.getPackageInfo(pkg, 0)
                true
            } catch (_: Exception) {
                false
            }
            if (installed) {
                discovered[pkg] = InstalledAppInfo(
                    packageName = pkg,
                    label = getAppLabel(pkg),
                    isYouTubeVariant = true,
                    isSystemSettings = false,
                    isMonitored = pkg in monitoredPackages
                )
            }
        }

        return discovered.values.sortedWith(
            compareByDescending<InstalledAppInfo> { it.isYouTubeVariant }
                .thenByDescending { it.isMonitored }
                .thenBy { it.isSystemSettings }
                .thenBy { it.label.lowercase() }
        )
    }

    fun resetCache() {
        lastDetectedPackage = ""
        seeded = false
        labelCache.clear()
    }
}
