package com.screentime.firetv.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Thread-safe persistent store for parent credentials, limits, watched timers,
 * monitored apps, and activity logs. Uses PBKDF2-HMAC-SHA256 with random salt
 * so no plaintext PIN or password is ever stored on the Fire TV Stick.
 */
class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("screentime_guard_prefs", Context.MODE_PRIVATE)
    private val lock = Any()
    private val secureRandom = SecureRandom()

    companion object {
        private const val KEY_PAIRED = "is_paired"
        private const val KEY_PWD_HASH = "parent_pwd_hash"
        private const val KEY_PWD_SALT = "parent_pwd_salt"
        private const val KEY_PAIRING_CODE = "pairing_code"

        private const val KEY_MONITORED_APPS = "monitored_apps"
        private const val KEY_SESSION_LIMIT_MIN = "session_limit_min"
        private const val KEY_WARNING_MIN = "warning_min"
        private const val KEY_BEDTIME_ENABLED = "bedtime_enabled"
        private const val KEY_BEDTIME_START = "bedtime_start"
        private const val KEY_BEDTIME_END = "bedtime_end"
        private const val KEY_DAILY_CAP_ENABLED = "daily_cap_enabled"
        private const val KEY_DAILY_CAP_MIN = "daily_cap_min"
        private const val KEY_PROTECT_SETTINGS = "protect_settings"
        private const val KEY_SETTINGS_UNLOCK_UNTIL = "settings_temp_unlock_until"

        private const val KEY_CURRENT_DATE = "current_date"
        private const val KEY_SESSION_WATCHED_SEC = "session_watched_sec"
        private const val KEY_SESSION_BUDGET_SEC = "session_budget_sec"
        private const val KEY_TODAY_TOTAL_SEC = "today_total_sec"
        private const val KEY_IS_LOCKED = "is_locked"
        private const val KEY_LOCK_REASON = "lock_reason"
        private const val KEY_UNLOCKED_TODAY = "unlocked_today"
        private const val KEY_PENDING_REQ = "pending_request"
        private const val KEY_PENDING_REQ_TS = "pending_request_ts"
        private const val KEY_PENDING_REQ_APP = "pending_request_app"
        private const val KEY_LOGS = "activity_logs"

        private const val PBKDF2_ITERATIONS = 60_000 // Fast enough on older Fire TV Sticks (~60ms) yet strong
        private const val PBKDF2_KEY_BITS = 256
        private const val MAX_LOGS = 60
        const val WEB_PORT = 8080

        fun todayString(): String {
            return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        }
    }

    init {
        synchronized(lock) {
            if (!prefs.contains(KEY_MONITORED_APPS)) {
                prefs.edit()
                    .putStringSet(KEY_MONITORED_APPS, KnownApps.YOUTUBE_PACKAGES.toSet())
                    .putInt(KEY_SESSION_LIMIT_MIN, 60)
                    .putInt(KEY_WARNING_MIN, 5)
                    .putInt(KEY_SESSION_BUDGET_SEC, 60 * 60)
                    .putString(KEY_CURRENT_DATE, todayString())
                    .putString(KEY_BEDTIME_START, "20:30")
                    .putString(KEY_BEDTIME_END, "07:00")
                    .putInt(KEY_DAILY_CAP_MIN, 180)
                    .apply()
            }
            if (!isPaired() && prefs.getString(KEY_PAIRING_CODE, "").isNullOrBlank()) {
                regeneratePairingCodeInternal()
            }
        }
    }

    fun isPaired(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_PAIRED, false) &&
            !prefs.getString(KEY_PWD_HASH, null).isNullOrBlank() &&
            !prefs.getString(KEY_PWD_SALT, null).isNullOrBlank()
    }

    /**
     * Returns the active 6-digit one-time pairing code ONLY while unpaired.
     * Once paired, returns an empty string so no secret is ever exposed on TV.
     */
    fun getPairingCode(): String = synchronized(lock) {
        if (isPaired()) return ""
        val existing = prefs.getString(KEY_PAIRING_CODE, "").orEmpty()
        if (existing.length == 6) return existing
        return regeneratePairingCodeInternal()
    }

    private fun regeneratePairingCodeInternal(): String {
        val code = String.format(Locale.US, "%06d", secureRandom.nextInt(1_000_000))
        prefs.edit().putString(KEY_PAIRING_CODE, code).apply()
        return code
    }

    fun completePairing(pairingCodeInput: String, newPassword: String): Boolean = synchronized(lock) {
        if (isPaired()) return false
        val expected = prefs.getString(KEY_PAIRING_CODE, "").orEmpty()
        if (expected.length != 6) return false
        val inputBytes = pairingCodeInput.trim().toByteArray(Charsets.UTF_8)
        val expectedBytes = expected.toByteArray(Charsets.UTF_8)
        if (!MessageDigest.isEqual(inputBytes, expectedBytes)) return false
        if (newPassword.length < 4) return false

        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val hash = pbkdf2(newPassword, salt)

        prefs.edit()
            .putBoolean(KEY_PAIRED, true)
            .putString(KEY_PWD_SALT, salt.toHex())
            .putString(KEY_PWD_HASH, hash.toHex())
            .remove(KEY_PAIRING_CODE)
            .commit()

        addLogInternal("info", "Parent phone paired successfully")
        return true
    }

    fun verifyPassword(password: String): Boolean = synchronized(lock) {
        if (!isPaired() || password.isEmpty()) return false
        val saltHex = prefs.getString(KEY_PWD_SALT, null) ?: return false
        val hashHex = prefs.getString(KEY_PWD_HASH, null) ?: return false
        val actual = pbkdf2(password, saltHex.fromHex())
        return MessageDigest.isEqual(actual, hashHex.fromHex())
    }

    fun changePassword(currentPassword: String, newPassword: String): Boolean = synchronized(lock) {
        if (!verifyPassword(currentPassword)) return false
        if (newPassword.length < 4) return false
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val hash = pbkdf2(newPassword, salt)
        prefs.edit()
            .putString(KEY_PWD_SALT, salt.toHex())
            .putString(KEY_PWD_HASH, hash.toHex())
            .commit()
        addLogInternal("settings", "Parent password changed")
        return true
    }

    fun unpairFromAuthenticatedParent() = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_PAIRED, false)
            .remove(KEY_PWD_HASH)
            .remove(KEY_PWD_SALT)
            .commit()
        regeneratePairingCodeInternal()
        addLogInternal("settings", "Device unpaired by parent — new setup code generated")
    }

    // --- Monitored apps ---

    fun getMonitoredPackages(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY_MONITORED_APPS, emptySet())?.toSet() ?: emptySet()
    }

    fun setMonitoredPackages(packages: Set<String>) = synchronized(lock) {
        val cleaned = packages.filter { it.isNotBlank() && it != "com.screentime.firetv" }.toSet()
        prefs.edit().putStringSet(KEY_MONITORED_APPS, cleaned).apply()
        addLogInternal("settings", "Updated monitored apps (${cleaned.size} selected)")
    }

    // --- Limits & config ---

    fun getSessionLimitMinutes(): Int = synchronized(lock) {
        prefs.getInt(KEY_SESSION_LIMIT_MIN, 60).coerceIn(5, 360)
    }

    fun getWarningMinutes(): Int = synchronized(lock) {
        prefs.getInt(KEY_WARNING_MIN, 5).coerceIn(0, 30)
    }

    fun isBedtimeEnabled(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_BEDTIME_ENABLED, false)
    }

    fun getBedtimeStart(): String = synchronized(lock) {
        prefs.getString(KEY_BEDTIME_START, "20:30") ?: "20:30"
    }

    fun getBedtimeEnd(): String = synchronized(lock) {
        prefs.getString(KEY_BEDTIME_END, "07:00") ?: "07:00"
    }

    fun isDailyCapEnabled(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_DAILY_CAP_ENABLED, false)
    }

    fun getDailyCapMinutes(): Int = synchronized(lock) {
        prefs.getInt(KEY_DAILY_CAP_MIN, 180).coerceIn(15, 720)
    }

    fun isProtectSettings(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_PROTECT_SETTINGS, false)
    }

    fun getSettingsTempUnlockUntilMs(): Long = synchronized(lock) {
        prefs.getLong(KEY_SETTINGS_UNLOCK_UNTIL, 0L)
    }

    fun updateSettings(
        sessionLimitMinutes: Int? = null,
        warningMinutes: Int? = null,
        bedtimeEnabled: Boolean? = null,
        bedtimeStart: String? = null,
        bedtimeEnd: String? = null,
        dailyCapEnabled: Boolean? = null,
        dailyCapMinutes: Int? = null,
        protectSettings: Boolean? = null
    ) = synchronized(lock) {
        val editor = prefs.edit()
        sessionLimitMinutes?.let {
            val clamped = it.coerceIn(5, 360)
            val oldLimit = getSessionLimitMinutes()
            editor.putInt(KEY_SESSION_LIMIT_MIN, clamped)
            // Keep budget sensible if limit changed while not locked
            if (!prefs.getBoolean(KEY_IS_LOCKED, false) && prefs.getInt(KEY_SESSION_BUDGET_SEC, oldLimit * 60) == oldLimit * 60) {
                editor.putInt(KEY_SESSION_BUDGET_SEC, clamped * 60)
            }
        }
        warningMinutes?.let { editor.putInt(KEY_WARNING_MIN, it.coerceIn(0, 30)) }
        bedtimeEnabled?.let { editor.putBoolean(KEY_BEDTIME_ENABLED, it) }
        bedtimeStart?.let { if (isValidTime(it)) editor.putString(KEY_BEDTIME_START, it) }
        bedtimeEnd?.let { if (isValidTime(it)) editor.putString(KEY_BEDTIME_END, it) }
        dailyCapEnabled?.let { editor.putBoolean(KEY_DAILY_CAP_ENABLED, it) }
        dailyCapMinutes?.let { editor.putInt(KEY_DAILY_CAP_MIN, it.coerceIn(15, 720)) }
        protectSettings?.let { editor.putBoolean(KEY_PROTECT_SETTINGS, it) }
        editor.commit()
        addLogInternal("settings", "Parent updated limits/settings")
    }

    fun allowSettingsTemporarily(minutes: Int) = synchronized(lock) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putLong(KEY_SETTINGS_UNLOCK_UNTIL, until).apply()
        addLogInternal("grant", "Settings unlocked for $minutes min")
    }

    // --- Runtime watch state ---

    fun getCurrentDate(): String = synchronized(lock) {
        prefs.getString(KEY_CURRENT_DATE, todayString()) ?: todayString()
    }

    fun getSessionWatchedSeconds(): Int = synchronized(lock) {
        prefs.getInt(KEY_SESSION_WATCHED_SEC, 0)
    }

    fun getSessionBudgetSeconds(): Int = synchronized(lock) {
        prefs.getInt(KEY_SESSION_BUDGET_SEC, getSessionLimitMinutes() * 60)
    }

    fun getTodayTotalSeconds(): Int = synchronized(lock) {
        prefs.getInt(KEY_TODAY_TOTAL_SEC, 0)
    }

    fun isLocked(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_IS_LOCKED, false)
    }

    fun getLockReason(): String = synchronized(lock) {
        prefs.getString(KEY_LOCK_REASON, "").orEmpty()
    }

    fun isUnlockedForToday(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_UNLOCKED_TODAY, false)
    }

    fun isPendingRequest(): Boolean = synchronized(lock) {
        prefs.getBoolean(KEY_PENDING_REQ, false)
    }

    fun getPendingRequestTimeMs(): Long = synchronized(lock) {
        prefs.getLong(KEY_PENDING_REQ_TS, 0L)
    }

    fun getPendingRequestApp(): String = synchronized(lock) {
        prefs.getString(KEY_PENDING_REQ_APP, "").orEmpty()
    }

    fun saveCounters(
        sessionWatchedSeconds: Int,
        todayTotalSeconds: Int
    ) = synchronized(lock) {
        prefs.edit()
            .putInt(KEY_SESSION_WATCHED_SEC, sessionWatchedSeconds)
            .putInt(KEY_TODAY_TOTAL_SEC, todayTotalSeconds)
            .apply()
    }

    fun setLocked(locked: Boolean, reason: String) = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_IS_LOCKED, locked)
            .putString(KEY_LOCK_REASON, if (locked) reason else "")
            .commit()
    }

    fun grantExtraMinutes(minutes: Int, currentWatchedSec: Int) = synchronized(lock) {
        val currentBudget = getSessionBudgetSeconds()
        val wasLocked = isLocked()
        val addSec = minutes * 60
        // If locked or already out of time, give a fresh window from current watched seconds
        val newBudget = if (wasLocked || currentWatchedSec >= currentBudget) {
            currentWatchedSec + addSec
        } else {
            currentBudget + addSec
        }
        prefs.edit()
            .putInt(KEY_SESSION_WATCHED_SEC, currentWatchedSec)
            .putInt(KEY_SESSION_BUDGET_SEC, newBudget)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        val label = if (minutes == 60) "1 hour" else "$minutes min"
        addLogInternal("grant", "Parent granted +$label")
    }

    fun grantRestOfDay() = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_UNLOCKED_TODAY, true)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("grant", "Parent unlocked for rest of day")
    }

    fun lockNow() = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_UNLOCKED_TODAY, false)
            .putBoolean(KEY_IS_LOCKED, true)
            .putString(KEY_LOCK_REASON, "manual")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("lock", "Locked manually by parent")
    }

    fun resetSessionTimer() = synchronized(lock) {
        val limitSec = getSessionLimitMinutes() * 60
        prefs.edit()
            .putInt(KEY_SESSION_WATCHED_SEC, 0)
            .putInt(KEY_SESSION_BUDGET_SEC, limitSec)
            .putBoolean(KEY_UNLOCKED_TODAY, false)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("grant", "Session timer reset (${getSessionLimitMinutes()} min)")
    }

    fun resetForNewDay(newDate: String) = synchronized(lock) {
        val limitSec = getSessionLimitMinutes() * 60
        prefs.edit()
            .putString(KEY_CURRENT_DATE, newDate)
            .putInt(KEY_TODAY_TOTAL_SEC, 0)
            .putInt(KEY_SESSION_WATCHED_SEC, 0)
            .putInt(KEY_SESSION_BUDGET_SEC, limitSec)
            .putBoolean(KEY_UNLOCKED_TODAY, false)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("info", "New day started ($newDate) — timers reset")
    }

    fun setPendingRequest(appLabel: String) = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_PENDING_REQ, true)
            .putLong(KEY_PENDING_REQ_TS, System.currentTimeMillis())
            .putString(KEY_PENDING_REQ_APP, appLabel)
            .commit()
        addLogInternal("request", "Kid asked for more time ($appLabel)")
    }

    fun dismissPendingRequest() = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_PENDING_REQ, false)
            .apply()
    }

    // --- Activity Logs ---

    fun addLog(type: String, message: String) = synchronized(lock) {
        addLogInternal(type, message)
    }

    private fun addLogInternal(type: String, message: String) {
        val arr = readLogsArray()
        val entry = LogEntry(System.currentTimeMillis(), type, message).toJson()
        val updated = JSONArray()
        updated.put(entry)
        val count = minOf(arr.length(), MAX_LOGS - 1)
        for (i in 0 until count) {
            updated.put(arr.getJSONObject(i))
        }
        prefs.edit().putString(KEY_LOGS, updated.toString()).apply()
    }

    fun getLogs(): List<LogEntry> = synchronized(lock) {
        val arr = readLogsArray()
        val list = mutableListOf<LogEntry>()
        for (i in 0 until arr.length()) {
            arr.optJSONObject(i)?.let { list.add(LogEntry.fromJson(it)) }
        }
        list
    }

    private fun readLogsArray(): JSONArray {
        val raw = prefs.getString(KEY_LOGS, null) ?: return JSONArray()
        return try {
            JSONArray(raw)
        } catch (_: Exception) {
            JSONArray()
        }
    }

    // --- Crypto helpers ---

    private fun pbkdf2(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        return factory.generateSecret(spec).encoded
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private fun String.fromHex(): ByteArray {
        val len = length
        val out = ByteArray(len / 2)
        var i = 0
        while (i < len) {
            out[i / 2] = ((Character.digit(this[i], 16) shl 4) +
                Character.digit(this[i + 1], 16)).toByte()
            i += 2
        }
        return out
    }

    private fun isValidTime(value: String): Boolean {
        return Regex("^([01]\\d|2[0-3]):[0-5]\\d$").matches(value)
    }
}
