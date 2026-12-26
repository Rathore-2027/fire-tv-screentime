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
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Thread-safe persistent store for parent credentials (supports multiple parents
 * with individual names & passwords), limits, watched timers, monitored apps,
 * and activity logs. Uses PBKDF2-HMAC-SHA256 with random per-parent salt so no
 * plaintext PIN or password is ever stored on the Fire TV Stick.
 */
class PrefsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("screentime_guard_prefs", Context.MODE_PRIVATE)
    private val lock = Any()
    private val secureRandom = SecureRandom()

    private data class StoredParent(
        val id: String,
        val name: String,
        val saltHex: String,
        val hashHex: String,
        val createdAtMs: Long
    ) {
        fun toProfile() = ParentProfile(id = id, name = name, createdAtMs = createdAtMs)
        fun toJson() = JSONObject().apply {
            put("id", id)
            put("name", name)
            put("salt", saltHex)
            put("hash", hashHex)
            put("createdAtMs", createdAtMs)
        }
    }

    companion object {
        private const val KEY_PAIRED = "is_paired"
        private const val KEY_PWD_HASH = "parent_pwd_hash" // legacy v1.0.0 migration
        private const val KEY_PWD_SALT = "parent_pwd_salt" // legacy v1.0.0 migration
        private const val KEY_PARENTS_JSON = "parents_json"
        private const val KEY_PAIRING_CODE = "pairing_code"
        private const val KEY_INVITE_CODE = "parent_invite_code"
        private const val KEY_INVITE_EXPIRES = "parent_invite_expires_ms"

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

        private const val PBKDF2_ITERATIONS = 60_000
        private const val PBKDF2_KEY_BITS = 256
        private const val MAX_LOGS = 80
        private const val MAX_PARENTS = 6
        const val INVITE_TTL_MS = 15 * 60 * 1000L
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

            // Migrate legacy v1.0.0 single-parent account seamlessly
            if (!prefs.contains(KEY_PARENTS_JSON)) {
                val oldHash = prefs.getString(KEY_PWD_HASH, null)
                val oldSalt = prefs.getString(KEY_PWD_SALT, null)
                if (!oldHash.isNullOrBlank() && !oldSalt.isNullOrBlank()) {
                    val migrated = listOf(
                        StoredParent(
                            id = UUID.randomUUID().toString().take(8),
                            name = "Parent 1",
                            saltHex = oldSalt,
                            hashHex = oldHash,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                    saveParentsInternal(migrated)
                    prefs.edit()
                        .remove(KEY_PWD_HASH)
                        .remove(KEY_PWD_SALT)
                        .putBoolean(KEY_PAIRED, true)
                        .apply()
                }
            }

            if (!isPaired() && prefs.getString(KEY_PAIRING_CODE, "").isNullOrBlank()) {
                regeneratePairingCodeInternal()
            }
        }
    }

    fun isPaired(): Boolean = synchronized(lock) {
        readParentsInternal().isNotEmpty()
    }

    fun getParentCount(): Int = synchronized(lock) {
        readParentsInternal().size
    }

    fun getParents(): List<ParentProfile> = synchronized(lock) {
        readParentsInternal().map { it.toProfile() }
    }

    fun getParentName(parentId: String): String = synchronized(lock) {
        readParentsInternal().firstOrNull { it.id == parentId }?.name ?: "Parent"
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

    fun completePairing(pairingCodeInput: String, parentName: String, newPassword: String): ParentProfile? =
        synchronized(lock) {
            if (isPaired()) return null
            val expected = prefs.getString(KEY_PAIRING_CODE, "").orEmpty()
            if (expected.length != 6) return null
            if (!MessageDigest.isEqual(
                    pairingCodeInput.trim().toByteArray(Charsets.UTF_8),
                    expected.toByteArray(Charsets.UTF_8)
                )
            ) return null
            if (newPassword.length < 4) return null

            val cleanName = sanitizeName(parentName, "Parent 1")
            val created = buildStoredParent(cleanName, newPassword)
            saveParentsInternal(listOf(created))
            prefs.edit()
                .putBoolean(KEY_PAIRED, true)
                .remove(KEY_PAIRING_CODE)
                .commit()

            addLogInternal("info", "$cleanName paired phone & enabled protection")
            return created.toProfile()
        }

    fun authenticateParent(parentId: String, password: String): ParentProfile? = synchronized(lock) {
        if (password.isEmpty()) return null
        val parents = readParentsInternal()
        if (parents.isEmpty()) return null

        val target = if (parentId.isNotBlank()) {
            parents.firstOrNull { it.id == parentId } ?: return null
        } else {
            // Legacy convenience: match any parent if only 1 or id omitted
            return parents.firstOrNull { checkPassword(it, password) }?.toProfile()
        }
        return if (checkPassword(target, password)) target.toProfile() else null
    }

    fun addParentDirectly(name: String, password: String, actorName: String): ParentProfile? =
        synchronized(lock) {
            val parents = readParentsInternal().toMutableList()
            if (parents.size >= MAX_PARENTS) return null
            if (password.length < 4) return null
            val cleanName = sanitizeName(name, "Parent ${parents.size + 1}")
            if (parents.any { it.name.equals(cleanName, ignoreCase = true) }) return null

            val created = buildStoredParent(cleanName, password)
            parents.add(created)
            saveParentsInternal(parents)
            addLogInternal("settings", "$actorName added $cleanName as a parent")
            return created.toProfile()
        }

    fun generateInviteCode(actorName: String): Pair<String, Long> = synchronized(lock) {
        val code = String.format(Locale.US, "%06d", secureRandom.nextInt(1_000_000))
        val expiresAt = System.currentTimeMillis() + INVITE_TTL_MS
        prefs.edit()
            .putString(KEY_INVITE_CODE, code)
            .putLong(KEY_INVITE_EXPIRES, expiresAt)
            .commit()
        addLogInternal("settings", "$actorName created a 15-min invite code for another parent")
        code to expiresAt
    }

    fun getActiveInvite(): Pair<String, Long>? = synchronized(lock) {
        val code = prefs.getString(KEY_INVITE_CODE, "").orEmpty()
        val exp = prefs.getLong(KEY_INVITE_EXPIRES, 0L)
        if (code.length == 6 && exp > System.currentTimeMillis()) {
            code to exp
        } else {
            if (code.isNotEmpty()) {
                prefs.edit().remove(KEY_INVITE_CODE).remove(KEY_INVITE_EXPIRES).apply()
            }
            null
        }
    }

    fun joinWithInviteCode(inviteCodeInput: String, name: String, password: String): ParentProfile? =
        synchronized(lock) {
            val active = getActiveInvite() ?: return null
            if (!MessageDigest.isEqual(
                    inviteCodeInput.trim().toByteArray(Charsets.UTF_8),
                    active.first.toByteArray(Charsets.UTF_8)
                )
            ) return null
            val parents = readParentsInternal().toMutableList()
            if (parents.size >= MAX_PARENTS) return null
            if (password.length < 4) return null

            val cleanName = sanitizeName(name, "Parent ${parents.size + 1}")
            if (parents.any { it.name.equals(cleanName, ignoreCase = true) }) return null

            val created = buildStoredParent(cleanName, password)
            parents.add(created)
            saveParentsInternal(parents)
            // Single-use invite code cleared immediately
            prefs.edit()
                .remove(KEY_INVITE_CODE)
                .remove(KEY_INVITE_EXPIRES)
                .commit()

            addLogInternal("info", "$cleanName joined as a parent using invite code")
            return created.toProfile()
        }

    fun cancelInvite() = synchronized(lock) {
        prefs.edit().remove(KEY_INVITE_CODE).remove(KEY_INVITE_EXPIRES).apply()
    }

    fun removeParent(targetId: String, actorName: String): Boolean = synchronized(lock) {
        val parents = readParentsInternal().toMutableList()
        if (parents.size <= 1) return false // Always keep at least one parent
        val idx = parents.indexOfFirst { it.id == targetId }
        if (idx < 0) return false
        val removed = parents.removeAt(idx)
        saveParentsInternal(parents)
        addLogInternal("settings", "$actorName removed ${removed.name}")
        return true
    }

    fun changePassword(parentId: String, currentPassword: String, newPassword: String): Boolean =
        synchronized(lock) {
            if (newPassword.length < 4) return false
            val parents = readParentsInternal().toMutableList()
            val idx = parents.indexOfFirst { it.id == parentId }
            if (idx < 0) return false
            val target = parents[idx]
            if (!checkPassword(target, currentPassword)) return false

            val salt = ByteArray(16)
            secureRandom.nextBytes(salt)
            val hash = pbkdf2(newPassword, salt)
            parents[idx] = target.copy(saltHex = salt.toHex(), hashHex = hash.toHex())
            saveParentsInternal(parents)
            addLogInternal("settings", "${target.name} changed their password")
            return true
        }

    fun unpairFromAuthenticatedParent(actorName: String) = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_PAIRED, false)
            .remove(KEY_PARENTS_JSON)
            .remove(KEY_PWD_HASH)
            .remove(KEY_PWD_SALT)
            .remove(KEY_INVITE_CODE)
            .remove(KEY_INVITE_EXPIRES)
            .commit()
        regeneratePairingCodeInternal()
        addLogInternal("settings", "Device unpaired by $actorName — new setup code generated")
    }

    private fun buildStoredParent(name: String, password: String): StoredParent {
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val hash = pbkdf2(password, salt)
        return StoredParent(
            id = UUID.randomUUID().toString().take(8),
            name = name,
            saltHex = salt.toHex(),
            hashHex = hash.toHex(),
            createdAtMs = System.currentTimeMillis()
        )
    }

    private fun checkPassword(parent: StoredParent, password: String): Boolean {
        val actual = pbkdf2(password, parent.saltHex.fromHex())
        return MessageDigest.isEqual(actual, parent.hashHex.fromHex())
    }

    private fun sanitizeName(raw: String, fallback: String): String {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ").take(24)
        return cleaned.ifBlank { fallback }
    }

    private fun readParentsInternal(): List<StoredParent> {
        val raw = prefs.getString(KEY_PARENTS_JSON, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<StoredParent>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id", "")
                val name = obj.optString("name", "")
                val salt = obj.optString("salt", "")
                val hash = obj.optString("hash", "")
                if (id.isNotBlank() && name.isNotBlank() && salt.isNotBlank() && hash.isNotBlank()) {
                    list.add(StoredParent(id, name, salt, hash, obj.optLong("createdAtMs", 0L)))
                }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun saveParentsInternal(list: List<StoredParent>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        prefs.edit().putString(KEY_PARENTS_JSON, arr.toString()).commit()
    }

    // --- Monitored apps ---

    fun getMonitoredPackages(): Set<String> = synchronized(lock) {
        prefs.getStringSet(KEY_MONITORED_APPS, emptySet())?.toSet() ?: emptySet()
    }

    fun setMonitoredPackages(packages: Set<String>, actorName: String = "Parent") = synchronized(lock) {
        val cleaned = packages.filter { it.isNotBlank() && it != "com.screentime.firetv" }.toSet()
        prefs.edit().putStringSet(KEY_MONITORED_APPS, cleaned).apply()
        addLogInternal("settings", "$actorName updated monitored apps (${cleaned.size} selected)")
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
        protectSettings: Boolean? = null,
        actorName: String = "Parent"
    ) = synchronized(lock) {
        val editor = prefs.edit()
        sessionLimitMinutes?.let {
            val clamped = it.coerceIn(5, 360)
            val oldLimit = getSessionLimitMinutes()
            editor.putInt(KEY_SESSION_LIMIT_MIN, clamped)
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
        addLogInternal("settings", "$actorName updated limits/settings")
    }

    fun allowSettingsTemporarily(minutes: Int, actorName: String = "Parent") = synchronized(lock) {
        val until = System.currentTimeMillis() + minutes * 60_000L
        prefs.edit().putLong(KEY_SETTINGS_UNLOCK_UNTIL, until).apply()
        addLogInternal("grant", "$actorName unlocked Settings for $minutes min")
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

    fun saveCounters(sessionWatchedSeconds: Int, todayTotalSeconds: Int) = synchronized(lock) {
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

    fun grantExtraMinutes(minutes: Int, currentWatchedSec: Int, actorName: String = "Parent") =
        synchronized(lock) {
            val currentBudget = getSessionBudgetSeconds()
            val wasLocked = isLocked()
            val addSec = minutes * 60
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
            addLogInternal("grant", "$actorName granted +$label")
        }

    fun grantRestOfDay(actorName: String = "Parent") = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_UNLOCKED_TODAY, true)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("grant", "$actorName unlocked for rest of day")
    }

    fun lockNow(actorName: String = "Parent") = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_UNLOCKED_TODAY, false)
            .putBoolean(KEY_IS_LOCKED, true)
            .putString(KEY_LOCK_REASON, "manual")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("lock", "$actorName locked screen manually")
    }

    fun resetSessionTimer(actorName: String = "Parent") = synchronized(lock) {
        val limitSec = getSessionLimitMinutes() * 60
        prefs.edit()
            .putInt(KEY_SESSION_WATCHED_SEC, 0)
            .putInt(KEY_SESSION_BUDGET_SEC, limitSec)
            .putBoolean(KEY_UNLOCKED_TODAY, false)
            .putBoolean(KEY_IS_LOCKED, false)
            .putString(KEY_LOCK_REASON, "")
            .putBoolean(KEY_PENDING_REQ, false)
            .commit()
        addLogInternal("grant", "$actorName reset session timer (${getSessionLimitMinutes()} min)")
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

    fun dismissPendingRequest(actorName: String = "Parent") = synchronized(lock) {
        prefs.edit()
            .putBoolean(KEY_PENDING_REQ, false)
            .apply()
        addLogInternal("info", "$actorName dismissed time request")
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
