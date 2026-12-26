package com.screentime.firetv.web

import com.screentime.firetv.data.InstalledAppInfo
import com.screentime.firetv.data.MonitorSnapshot
import com.screentime.firetv.data.ParentProfile
import com.screentime.firetv.data.PrefsStore
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Lightweight, zero-dependency embedded HTTP server running on port 8080 over home Wi-Fi.
 * Supports multiple parents (e.g. Mom & Dad) with independent named profiles, PBKDF2
 * passwords, simultaneous phone sessions, single-use 15-min invite codes, CSRF tokens,
 * and rate limiting on failed attempts.
 */
class LocalWebServer(
    private val store: PrefsStore,
    private val snapshotProvider: () -> MonitorSnapshot,
    private val appsProvider: () -> List<InstalledAppInfo>,
    private val onAction: (action: String, actorName: String) -> Unit
) {
    private val port = PrefsStore.WEB_PORT
    private val secureRandom = SecureRandom()
    private val sessions = ConcurrentHashMap<String, Session>()
    private val failedAttempts = ConcurrentHashMap<String, AttemptTracker>()

    @Volatile
    var isRunning = false
        private set

    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var pool: ExecutorService? = null

    private data class Session(
        val token: String,
        val csrfToken: String,
        val parentId: String,
        val parentName: String,
        val expiresAtMs: Long
    )

    private data class AttemptTracker(
        var count: Int = 0,
        var lockedUntilMs: Long = 0L
    )

    private data class HttpRequest(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
        val clientIp: String
    )

    fun start() {
        if (isRunning) return
        isRunning = true
        pool = Executors.newFixedThreadPool(8)
        acceptThread = Thread({
            try {
                val ss = ServerSocket(port, 32, InetAddress.getByName("0.0.0.0")).apply {
                    reuseAddress = true
                }
                serverSocket = ss
                while (isRunning) {
                    try {
                        val socket = ss.accept()
                        socket.soTimeout = 6_000
                        pool?.execute { handleConnection(socket) }
                    } catch (_: Exception) {
                        if (!isRunning) break
                    }
                }
            } catch (_: Exception) {
                isRunning = false
            }
        }, "ScreenTimeWebServer").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        isRunning = false
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        pool?.shutdownNow()
        pool = null
        acceptThread = null
    }

    private fun handleConnection(socket: Socket) {
        socket.use { s ->
            try {
                val input = BufferedInputStream(s.getInputStream())
                val output = s.getOutputStream()
                val req = readHttpRequest(input, s.inetAddress?.hostAddress ?: "unknown") ?: return
                routeRequest(req, output)
            } catch (_: SocketTimeoutException) {
            } catch (_: Exception) {
            }
        }
    }

    private fun readHttpRequest(input: BufferedInputStream, clientIp: String): HttpRequest? {
        val headerBytes = ArrayList<Byte>(512)
        var state = 0
        while (headerBytes.size < MAX_HEADER_BYTES) {
            val b = input.read()
            if (b == -1) return null
            headerBytes.add(b.toByte())
            state = when {
                state == 0 && b == '\r'.code -> 1
                state == 1 && b == '\n'.code -> 2
                state == 2 && b == '\r'.code -> 3
                state == 3 && b == '\n'.code -> 4
                b == '\r'.code -> 1
                else -> 0
            }
            if (state == 4) break
        }
        if (state != 4) return null

        val headerText = String(headerBytes.toByteArray(), Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        if (lines.isEmpty()) return null
        val requestLine = lines[0].split(" ")
        if (requestLine.size < 2) return null

        val method = requestLine[0].uppercase()
        val rawPath = requestLine[1].substringBefore('?')
        val path = if (rawPath.startsWith("/")) rawPath else "/$rawPath"

        val headers = mutableMapOf<String, String>()
        for (i in 1 until lines.size) {
            val line = lines[i]
            val idx = line.indexOf(':')
            if (idx > 0) {
                headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
            }
        }

        val contentLength = headers["content-length"]?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        if (contentLength > MAX_BODY_BYTES) return null

        val bodyBytes = ByteArray(contentLength)
        var readTotal = 0
        while (readTotal < contentLength) {
            val n = input.read(bodyBytes, readTotal, contentLength - readTotal)
            if (n <= 0) break
            readTotal += n
        }

        return HttpRequest(
            method = method,
            path = path,
            headers = headers,
            body = String(bodyBytes, 0, readTotal, Charsets.UTF_8),
            clientIp = clientIp
        )
    }

    private fun routeRequest(req: HttpRequest, out: OutputStream) {
        cleanupExpiredSessions()

        if (req.method == "GET" && (req.path == "/" || req.path == "/index.html")) {
            sendResponse(
                out = out,
                status = "200 OK",
                contentType = "text/html; charset=utf-8",
                body = WebDashboardHtml.HTML
            )
            return
        }

        if (req.method == "GET" && req.path == "/favicon.ico") {
            sendResponse(out, "204 No Content", "text/plain", "")
            return
        }

        // Public bootstrap info — exposes only parent display names (never secrets or watch stats)
        if (req.method == "GET" && req.path == "/api/boot") {
            val session = getValidSession(req)
            val parentsArr = JSONArray()
            if (store.isPaired()) {
                store.getParents().forEach { parentsArr.put(it.toPublicJson()) }
            }
            val json = JSONObject().apply {
                put("paired", store.isPaired())
                put("authenticated", session != null)
                put("parents", parentsArr)
                put("inviteActive", store.getActiveInvite() != null)
                if (session != null) {
                    put("csrfToken", session.csrfToken)
                    put("currentParentId", session.parentId)
                    put("currentParentName", session.parentName)
                }
            }
            sendJson(out, "200 OK", json)
            return
        }

        // First-time phone pairing (creates Parent #1 using 6-digit code shown on TV)
        if (req.method == "POST" && req.path == "/api/pair") {
            val rateKey = "pair_global"
            val lockedSec = checkRateLimitSeconds(rateKey)
            if (lockedSec > 0) {
                sendJson(out, "429 Too Many Requests", errorJson("Too many attempts. Wait ${lockedSec}s."))
                return
            }
            if (store.isPaired()) {
                sendJson(out, "400 Bad Request", errorJson("Already paired. Please sign in."))
                return
            }
            val body = parseJson(req.body)
            val code = body.optString("code", "").trim()
            val name = body.optString("name", "Parent 1").trim()
            val password = body.optString("password", "")
            if (password.length < 4) {
                sendJson(out, "400 Bad Request", errorJson("Password/PIN must be at least 4 characters."))
                return
            }
            val profile = store.completePairing(code, name, password)
            if (profile == null) {
                recordFailedAttempt(rateKey)
                sendJson(out, "401 Unauthorized", errorJson("Invalid setup code. Check your TV screen."))
                return
            }
            clearFailedAttempts(rateKey)
            val session = createSession(profile)
            val resp = JSONObject().apply {
                put("ok", true)
                put("csrfToken", session.csrfToken)
                put("currentParentId", session.parentId)
                put("currentParentName", session.parentName)
            }
            sendJson(out, "200 OK", resp, listOf(sessionCookieHeader(session.token)))
            onAction("settings_updated", profile.name)
            return
        }

        // Second parent joining with a 15-minute single-use invite code
        if (req.method == "POST" && req.path == "/api/parents/join") {
            val rateKey = "invite_global"
            val lockedSec = checkRateLimitSeconds(rateKey)
            if (lockedSec > 0) {
                sendJson(out, "429 Too Many Requests", errorJson("Too many attempts. Wait ${lockedSec}s."))
                return
            }
            if (!store.isPaired()) {
                sendJson(out, "400 Bad Request", errorJson("Complete initial TV setup first."))
                return
            }
            if (store.getActiveInvite() == null) {
                sendJson(out, "400 Bad Request", errorJson("No active invite code. Ask the other parent to generate one."))
                return
            }
            val body = parseJson(req.body)
            val code = body.optString("code", "").trim()
            val name = body.optString("name", "").trim()
            val password = body.optString("password", "")
            if (name.isBlank()) {
                sendJson(out, "400 Bad Request", errorJson("Please enter your name (e.g. Mom or Dad)."))
                return
            }
            if (password.length < 4) {
                sendJson(out, "400 Bad Request", errorJson("Password must be at least 4 characters."))
                return
            }
            val profile = store.joinWithInviteCode(code, name, password)
            if (profile == null) {
                recordFailedAttempt(rateKey)
                sendJson(out, "401 Unauthorized", errorJson("Invalid invite code, expired code, or duplicate name."))
                return
            }
            clearFailedAttempts(rateKey)
            val session = createSession(profile)
            val resp = JSONObject().apply {
                put("ok", true)
                put("csrfToken", session.csrfToken)
                put("currentParentId", session.parentId)
                put("currentParentName", session.parentName)
            }
            sendJson(out, "200 OK", resp, listOf(sessionCookieHeader(session.token)))
            onAction("settings_updated", profile.name)
            return
        }

        // Sign in (individual parent account)
        if (req.method == "POST" && req.path == "/api/login") {
            val rateKey = "login_${req.clientIp}"
            val lockedSec = checkRateLimitSeconds(rateKey)
            if (lockedSec > 0) {
                sendJson(out, "429 Too Many Requests", errorJson("Too many wrong attempts. Try again in ${lockedSec}s."))
                return
            }
            if (!store.isPaired()) {
                sendJson(out, "400 Bad Request", errorJson("Device not set up yet."))
                return
            }
            val body = parseJson(req.body)
            val parentId = body.optString("parentId", "").trim()
            val password = body.optString("password", "")
            val profile = store.authenticateParent(parentId, password)
            if (profile == null) {
                recordFailedAttempt(rateKey)
                sendJson(out, "401 Unauthorized", errorJson("Incorrect password."))
                return
            }
            clearFailedAttempts(rateKey)
            val session = createSession(profile)
            val resp = JSONObject().apply {
                put("ok", true)
                put("csrfToken", session.csrfToken)
                put("currentParentId", session.parentId)
                put("currentParentName", session.parentName)
            }
            sendJson(out, "200 OK", resp, listOf(sessionCookieHeader(session.token)))
            return
        }

        if (req.method == "POST" && req.path == "/api/logout") {
            val token = extractCookie(req.headers["cookie"], SESSION_COOKIE)
            if (token != null) sessions.remove(token)
            sendJson(
                out,
                "200 OK",
                JSONObject().put("ok", true),
                listOf("Set-Cookie: $SESSION_COOKIE=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict")
            )
            return
        }

        // Everything below requires valid authenticated session
        val session = getValidSession(req)
        if (session == null) {
            sendJson(out, "401 Unauthorized", errorJson("Authentication required."))
            return
        }

        if (req.method == "POST") {
            val csrf = req.headers["x-csrf-token"].orEmpty()
            if (csrf.isEmpty() || csrf != session.csrfToken) {
                sendJson(out, "403 Forbidden", errorJson("Security token expired. Reload page."))
                return
            }
        }

        val actorName = store.getParentName(session.parentId)

        when {
            req.method == "GET" && req.path == "/api/status" -> {
                val json = snapshotProvider().toStatusJson().apply {
                    put("currentParentId", session.parentId)
                    put("currentParentName", actorName)
                }
                sendJson(out, "200 OK", json)
            }

            req.method == "GET" && req.path == "/api/apps" -> {
                val arr = JSONArray()
                appsProvider().forEach { arr.put(it.toJson()) }
                sendJson(out, "200 OK", JSONObject().put("apps", arr))
            }

            req.method == "GET" && req.path == "/api/parents" -> {
                val arr = JSONArray()
                store.getParents().forEach { arr.put(it.toDetailJson()) }
                val invite = store.getActiveInvite()
                val json = JSONObject().apply {
                    put("parents", arr)
                    put("currentParentId", session.parentId)
                    if (invite != null) {
                        put("inviteCode", invite.first)
                        put("inviteExpiresMs", invite.second)
                    }
                }
                sendJson(out, "200 OK", json)
            }

            req.method == "POST" && req.path == "/api/parents/add" -> {
                val body = parseJson(req.body)
                val name = body.optString("name", "").trim()
                val password = body.optString("password", "")
                if (name.isBlank()) {
                    sendJson(out, "400 Bad Request", errorJson("Enter a name (e.g. Mom or Dad)."))
                    return
                }
                if (password.length < 4) {
                    sendJson(out, "400 Bad Request", errorJson("Password must be at least 4 characters."))
                    return
                }
                val added = store.addParentDirectly(name, password, actorName)
                if (added == null) {
                    sendJson(out, "400 Bad Request", errorJson("Name already exists or max parents reached."))
                    return
                }
                sendJson(out, "200 OK", JSONObject().put("ok", true).put("parent", added.toDetailJson()))
            }

            req.method == "POST" && req.path == "/api/parents/invite" -> {
                val (code, exp) = store.generateInviteCode(actorName)
                sendJson(
                    out,
                    "200 OK",
                    JSONObject().put("ok", true).put("inviteCode", code).put("inviteExpiresMs", exp)
                )
            }

            req.method == "POST" && req.path == "/api/parents/invite/cancel" -> {
                store.cancelInvite()
                sendJson(out, "200 OK", JSONObject().put("ok", true))
            }

            req.method == "POST" && req.path == "/api/parents/remove" -> {
                val body = parseJson(req.body)
                val targetId = body.optString("parentId", "").trim()
                if (!store.removeParent(targetId, actorName)) {
                    sendJson(out, "400 Bad Request", errorJson("Cannot remove the last remaining parent."))
                    return
                }
                // Sign out removed parent's sessions immediately
                sessions.entries.removeIf { it.value.parentId == targetId }
                sendJson(out, "200 OK", JSONObject().put("ok", true))
            }

            req.method == "POST" && req.path == "/api/action" -> {
                val body = parseJson(req.body)
                val action = body.optString("action", "")
                val allowed = setOf(
                    "grant_30",
                    "grant_60",
                    "grant_day",
                    "lock_now",
                    "reset_session",
                    "dismiss_request",
                    "allow_settings_10"
                )
                if (action !in allowed) {
                    sendJson(out, "400 Bad Request", errorJson("Unknown action."))
                    return
                }
                onAction(action, actorName)
                sendJson(out, "200 OK", JSONObject().put("ok", true))
            }

            req.method == "POST" && req.path == "/api/apps" -> {
                val body = parseJson(req.body)
                val arr = body.optJSONArray("packages")
                if (arr == null) {
                    sendJson(out, "400 Bad Request", errorJson("Missing packages list."))
                    return
                }
                val selected = mutableSetOf<String>()
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i, "").trim()
                    if (pkg.isNotBlank()) selected.add(pkg)
                }
                store.setMonitoredPackages(selected, actorName)
                onAction("settings_updated", actorName)
                sendJson(out, "200 OK", JSONObject().put("ok", true).put("count", selected.size))
            }

            req.method == "POST" && req.path == "/api/settings" -> {
                val body = parseJson(req.body)
                store.updateSettings(
                    sessionLimitMinutes = if (body.has("sessionLimitMinutes")) body.optInt("sessionLimitMinutes", 60) else null,
                    warningMinutes = if (body.has("warningMinutes")) body.optInt("warningMinutes", 5) else null,
                    bedtimeEnabled = if (body.has("bedtimeEnabled")) body.optBoolean("bedtimeEnabled") else null,
                    bedtimeStart = if (body.has("bedtimeStart")) body.optString("bedtimeStart") else null,
                    bedtimeEnd = if (body.has("bedtimeEnd")) body.optString("bedtimeEnd") else null,
                    dailyCapEnabled = if (body.has("dailyCapEnabled")) body.optBoolean("dailyCapEnabled") else null,
                    dailyCapMinutes = if (body.has("dailyCapMinutes")) body.optInt("dailyCapMinutes", 180) else null,
                    protectSettings = if (body.has("protectSettings")) body.optBoolean("protectSettings") else null,
                    actorName = actorName
                )
                onAction("settings_updated", actorName)
                sendJson(out, "200 OK", JSONObject().put("ok", true))
            }

            req.method == "POST" && req.path == "/api/change-password" -> {
                val body = parseJson(req.body)
                val current = body.optString("currentPassword", "")
                val next = body.optString("newPassword", "")
                if (next.length < 4) {
                    sendJson(out, "400 Bad Request", errorJson("New password must be at least 4 characters."))
                    return
                }
                if (!store.changePassword(session.parentId, current, next)) {
                    sendJson(out, "401 Unauthorized", errorJson("Current password is incorrect."))
                    return
                }
                sendJson(out, "200 OK", JSONObject().put("ok", true))
            }

            req.method == "POST" && req.path == "/api/unpair" -> {
                store.unpairFromAuthenticatedParent(actorName)
                sessions.clear()
                onAction("unpaired", actorName)
                sendJson(
                    out,
                    "200 OK",
                    JSONObject().put("ok", true),
                    listOf("Set-Cookie: $SESSION_COOKIE=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict")
                )
            }

            else -> {
                sendJson(out, "404 Not Found", errorJson("Not found."))
            }
        }
    }

    private fun createSession(profile: ParentProfile): Session {
        val token = randomHex(32)
        val csrf = randomHex(20)
        val session = Session(
            token = token,
            csrfToken = csrf,
            parentId = profile.id,
            parentName = profile.name,
            expiresAtMs = System.currentTimeMillis() + SESSION_TTL_MS
        )
        sessions[token] = session
        return session
    }

    private fun getValidSession(req: HttpRequest): Session? {
        val token = extractCookie(req.headers["cookie"], SESSION_COOKIE) ?: return null
        val session = sessions[token] ?: return null
        if (session.expiresAtMs < System.currentTimeMillis()) {
            sessions.remove(token)
            return null
        }
        // Invalidate if parent was deleted from another phone
        if (store.getParents().none { it.id == session.parentId }) {
            sessions.remove(token)
            return null
        }
        return session
    }

    private fun cleanupExpiredSessions() {
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { it.value.expiresAtMs < now }
    }

    private fun sessionCookieHeader(token: String): String {
        val maxAge = SESSION_TTL_MS / 1000
        return "Set-Cookie: $SESSION_COOKIE=$token; Path=/; Max-Age=$maxAge; HttpOnly; SameSite=Strict"
    }

    private fun extractCookie(cookieHeader: String?, name: String): String? {
        if (cookieHeader.isNullOrBlank()) return null
        for (part in cookieHeader.split(";")) {
            val eq = part.indexOf('=')
            if (eq > 0 && part.substring(0, eq).trim() == name) {
                return part.substring(eq + 1).trim()
            }
        }
        return null
    }

    private fun checkRateLimitSeconds(key: String): Long {
        val tracker = failedAttempts[key] ?: return 0L
        val remaining = tracker.lockedUntilMs - System.currentTimeMillis()
        return if (remaining > 0) (remaining + 999) / 1000 else 0L
    }

    private fun recordFailedAttempt(key: String) {
        val tracker = failedAttempts.getOrPut(key) { AttemptTracker() }
        synchronized(tracker) {
            if (tracker.lockedUntilMs > 0 && tracker.lockedUntilMs < System.currentTimeMillis()) {
                tracker.count = 0
                tracker.lockedUntilMs = 0
            }
            tracker.count++
            if (tracker.count >= 5) {
                tracker.lockedUntilMs = System.currentTimeMillis() + 60_000L
            }
        }
    }

    private fun clearFailedAttempts(key: String) {
        failedAttempts.remove(key)
    }

    private fun randomHex(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(it) }
    }

    private fun parseJson(raw: String): JSONObject {
        return try {
            if (raw.isBlank()) JSONObject() else JSONObject(raw)
        } catch (_: Exception) {
            JSONObject()
        }
    }

    private fun errorJson(msg: String): JSONObject = JSONObject().put("ok", false).put("error", msg)

    private fun sendJson(
        out: OutputStream,
        status: String,
        json: JSONObject,
        extraHeaders: List<String> = emptyList()
    ) {
        sendResponse(out, status, "application/json; charset=utf-8", json.toString(), extraHeaders)
    }

    private fun sendResponse(
        out: OutputStream,
        status: String,
        contentType: String,
        body: String,
        extraHeaders: List<String> = emptyList()
    ) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val sb = StringBuilder()
        sb.append("HTTP/1.1 ").append(status).append("\r\n")
        sb.append("Content-Type: ").append(contentType).append("\r\n")
        sb.append("Content-Length: ").append(bytes.size).append("\r\n")
        sb.append("Cache-Control: no-store\r\n")
        sb.append("X-Content-Type-Options: nosniff\r\n")
        sb.append("X-Frame-Options: DENY\r\n")
        sb.append("Connection: close\r\n")
        for (h in extraHeaders) {
            sb.append(h).append("\r\n")
        }
        sb.append("\r\n")
        out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
        if (bytes.isNotEmpty()) out.write(bytes)
        out.flush()
    }

    companion object {
        private const val SESSION_COOKIE = "st_session"
        private const val SESSION_TTL_MS = 24 * 60 * 60 * 1000L
        private const val MAX_HEADER_BYTES = 16 * 1024
        private const val MAX_BODY_BYTES = 64 * 1024
    }
}
