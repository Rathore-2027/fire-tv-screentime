package com.screentime.firetv.data

import org.json.JSONArray
import org.json.JSONObject

data class ParentProfile(
    val id: String,
    val name: String,
    val createdAtMs: Long
) {
    fun toPublicJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
    }

    fun toDetailJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("createdAtMs", createdAtMs)
    }
}

data class LogEntry(
    val timestampMs: Long,
    val type: String, // "info", "lock", "grant", "request", "settings", "warning"
    val message: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("ts", timestampMs)
        put("type", type)
        put("message", message)
    }

    companion object {
        fun fromJson(obj: JSONObject): LogEntry = LogEntry(
            timestampMs = obj.optLong("ts", 0L),
            type = obj.optString("type", "info"),
            message = obj.optString("message", "")
        )
    }
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isYouTubeVariant: Boolean,
    val isSystemSettings: Boolean,
    val isMonitored: Boolean
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("packageName", packageName)
        put("label", label)
        put("isYouTube", isYouTubeVariant)
        put("isSystemSettings", isSystemSettings)
        put("isMonitored", isMonitored)
    }
}

data class MonitorSnapshot(
    val currentDate: String,
    val currentForegroundApp: String,
    val currentForegroundLabel: String,
    val isWatchingMonitoredApp: Boolean,
    val isScreenInteractive: Boolean,
    val isLocked: Boolean,
    val lockReason: String, // "", "session_limit", "daily_cap", "bedtime", "manual", "settings_protected"
    val unlockedForToday: Boolean,
    val sessionWatchedSeconds: Int,
    val sessionBudgetSeconds: Int,
    val sessionLimitMinutes: Int,
    val todayTotalSeconds: Int,
    val warningMinutes: Int,
    val bedtimeEnabled: Boolean,
    val bedtimeStart: String,
    val bedtimeEnd: String,
    val dailyCapEnabled: Boolean,
    val dailyCapMinutes: Int,
    val protectSettings: Boolean,
    val settingsTempUnlockUntilMs: Long,
    val pendingRequest: Boolean,
    val pendingRequestTimeMs: Long,
    val pendingRequestApp: String,
    val monitoredPackages: Set<String>,
    val hasUsagePermission: Boolean,
    val hasOverlayPermission: Boolean,
    val serverIp: String,
    val serverPort: Int,
    val isPaired: Boolean,
    val parentCount: Int,
    val recentLogs: List<LogEntry>
) {
    val sessionRemainingSeconds: Int
        get() = (sessionBudgetSeconds - sessionWatchedSeconds).coerceAtLeast(0)

    fun toStatusJson(): JSONObject = JSONObject().apply {
        put("currentDate", currentDate)
        put("currentForegroundApp", currentForegroundApp)
        put("currentForegroundLabel", currentForegroundLabel)
        put("isWatchingMonitoredApp", isWatchingMonitoredApp)
        put("isScreenInteractive", isScreenInteractive)
        put("isLocked", isLocked)
        put("lockReason", lockReason)
        put("unlockedForToday", unlockedForToday)
        put("sessionWatchedSeconds", sessionWatchedSeconds)
        put("sessionBudgetSeconds", sessionBudgetSeconds)
        put("sessionRemainingSeconds", sessionRemainingSeconds)
        put("sessionLimitMinutes", sessionLimitMinutes)
        put("todayTotalSeconds", todayTotalSeconds)
        put("warningMinutes", warningMinutes)
        put("bedtimeEnabled", bedtimeEnabled)
        put("bedtimeStart", bedtimeStart)
        put("bedtimeEnd", bedtimeEnd)
        put("dailyCapEnabled", dailyCapEnabled)
        put("dailyCapMinutes", dailyCapMinutes)
        put("protectSettings", protectSettings)
        put("settingsTempUnlockActive", settingsTempUnlockUntilMs > System.currentTimeMillis())
        put("settingsTempUnlockUntilMs", settingsTempUnlockUntilMs)
        put("pendingRequest", pendingRequest)
        put("pendingRequestTimeMs", pendingRequestTimeMs)
        put("pendingRequestApp", pendingRequestApp)
        put("monitoredCount", monitoredPackages.size)
        put("parentCount", parentCount)
        put("hasUsagePermission", hasUsagePermission)
        put("hasOverlayPermission", hasOverlayPermission)
        put("serverUrl", if (serverIp.isNotBlank()) "http://$serverIp:$serverPort" else "")
        put("logs", JSONArray().apply {
            recentLogs.forEach { put(it.toJson()) }
        })
    }
}

object KnownApps {
    val YOUTUBE_PACKAGES = listOf(
        "com.amazon.firetv.youtube",
        "com.google.android.youtube.tv",
        "com.google.android.youtube.tvkids",
        "com.google.android.youtube.tvunplugged",
        "com.liskovsoft.smarttubetv",
        "org.smarttube.stable",
        "org.smarttube.beta",
        "com.teamsmart.videomanager.tv"
    )

    val SETTINGS_PACKAGES = setOf(
        "com.amazon.tv.settings.v2",
        "com.amazon.tv.settings",
        "com.android.tv.settings",
        "com.android.settings"
    )

    val IGNORED_TRANSIENT_PACKAGES = setOf(
        "com.android.systemui",
        "com.amazon.tv.notificationcenter",
        "com.amazon.avod.overlay",
        "com.amazon.tv.ime",
        "android"
    )
}
