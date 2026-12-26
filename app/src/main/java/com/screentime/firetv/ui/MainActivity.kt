package com.screentime.firetv.ui

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.screentime.firetv.R
import com.screentime.firetv.ScreenTimeApp
import com.screentime.firetv.data.MonitorSnapshot
import com.screentime.firetv.data.PrefsStore
import com.screentime.firetv.service.MonitorService
import com.screentime.firetv.util.NetworkUtils

class MainActivity : AppCompatActivity() {

    private lateinit var store: PrefsStore
    private var lastQrUrl = ""

    private lateinit var layoutSetup: LinearLayout
    private lateinit var layoutStatus: LinearLayout
    private lateinit var layoutPermButtons: LinearLayout
    private lateinit var tvPairingCode: TextView
    private lateinit var tvStatusBadge: TextView
    private lateinit var tvMainStatusTitle: TextView
    private lateinit var tvMainStatusDesc: TextView
    private lateinit var pbSession: ProgressBar
    private lateinit var tvSessionStats: TextView
    private lateinit var tvTodayStats: TextView
    private lateinit var btnMainAskParent: Button
    private lateinit var tvPermUsage: TextView
    private lateinit var tvPermOverlay: TextView
    private lateinit var btnGrantUsage: Button
    private lateinit var btnGrantOverlay: Button
    private lateinit var ivMainQr: ImageView
    private lateinit var tvMainUrl: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        store = (application as ScreenTimeApp).store

        layoutSetup = findViewById(R.id.layoutSetup)
        layoutStatus = findViewById(R.id.layoutStatus)
        layoutPermButtons = findViewById(R.id.layoutPermButtons)
        tvPairingCode = findViewById(R.id.tvPairingCode)
        tvStatusBadge = findViewById(R.id.tvStatusBadge)
        tvMainStatusTitle = findViewById(R.id.tvMainStatusTitle)
        tvMainStatusDesc = findViewById(R.id.tvMainStatusDesc)
        pbSession = findViewById(R.id.pbSession)
        tvSessionStats = findViewById(R.id.tvSessionStats)
        tvTodayStats = findViewById(R.id.tvTodayStats)
        btnMainAskParent = findViewById(R.id.btnMainAskParent)
        tvPermUsage = findViewById(R.id.tvPermUsage)
        tvPermOverlay = findViewById(R.id.tvPermOverlay)
        btnGrantUsage = findViewById(R.id.btnGrantUsage)
        btnGrantOverlay = findViewById(R.id.btnGrantOverlay)
        ivMainQr = findViewById(R.id.ivMainQr)
        tvMainUrl = findViewById(R.id.tvMainUrl)

        btnGrantUsage.setOnClickListener {
            openSafeSettings(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        }

        btnGrantOverlay.setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            openSafeSettings(intent)
        }

        btnMainAskParent.setOnClickListener {
            store.setPendingRequest("YouTube")
            MonitorService.instance?.buildSnapshot()?.let { render(it) }
        }

        // Start foreground monitor + local phone approval web server
        MonitorService.start(this)
    }

    override fun onResume() {
        super.onResume()
        MonitorService.onStateListener = { snapshot ->
            runOnUiThread { render(snapshot) }
        }
        MonitorService.instance?.buildSnapshot()?.let { render(it) } ?: renderInitial()
    }

    override fun onPause() {
        MonitorService.onStateListener = null
        super.onPause()
    }

    private fun renderInitial() {
        val app = application as ScreenTimeApp
        val ip = NetworkUtils.getLocalIpAddress()
        val url = if (ip.isNotBlank()) "http://$ip:${PrefsStore.WEB_PORT}" else ""
        updateQr(url)
        updatePermissions(app.detector.hasUsageStatsPermission(), app.detector.hasOverlayPermission())
        val paired = store.isPaired()
        layoutSetup.visibility = if (paired) View.GONE else View.VISIBLE
        layoutStatus.visibility = if (paired) View.VISIBLE else View.GONE
        if (!paired) {
            tvPairingCode.text = formatPairingCode(store.getPairingCode())
        }
    }

    private fun render(s: MonitorSnapshot) {
        val url = if (s.serverIp.isNotBlank()) "http://${s.serverIp}:${s.serverPort}" else ""
        updateQr(url)
        updatePermissions(s.hasUsagePermission, s.hasOverlayPermission)

        if (!s.isPaired) {
            layoutSetup.visibility = View.VISIBLE
            layoutStatus.visibility = View.GONE
            tvPairingCode.text = formatPairingCode(store.getPairingCode())
            tvStatusBadge.text = "SETUP NEEDED"
            tvStatusBadge.setTextColor(Color.parseColor("#FCD34D"))
            tvStatusBadge.setBackgroundColor(Color.parseColor("#33F59E0B"))
            return
        }

        layoutSetup.visibility = View.GONE
        layoutStatus.visibility = View.VISIBLE

        when {
            s.unlockedForToday -> {
                tvStatusBadge.text = "UNLOCKED TODAY"
                tvStatusBadge.setTextColor(Color.parseColor("#6EE7B7"))
                tvStatusBadge.setBackgroundColor(Color.parseColor("#2610B981"))
                tvMainStatusTitle.text = "Unlocked for Rest of Day"
                tvMainStatusDesc.text = "A parent unlocked screen time until midnight."
                pbSession.progress = 0
                btnMainAskParent.visibility = View.GONE
            }
            s.isLocked -> {
                tvStatusBadge.text = "LOCKED"
                tvStatusBadge.setTextColor(Color.parseColor("#FDA4AF"))
                tvStatusBadge.setBackgroundColor(Color.parseColor("#33F43F5E"))
                tvMainStatusTitle.text = when (s.lockReason) {
                    "bedtime" -> "Bedtime Lock Active"
                    "daily_cap" -> "Daily Limit Reached"
                    "manual" -> "Paused by Parent"
                    else -> "Time's Up! Waiting for Parent"
                }
                tvMainStatusDesc.text = "Scan the QR code on a parent's phone to grant +30m, +1h, or unlock today."
                pbSession.progress = 100
                btnMainAskParent.visibility = View.VISIBLE
                if (s.pendingRequest) {
                    btnMainAskParent.text = "Request Sent! Waiting for Parent"
                    btnMainAskParent.isEnabled = false
                    btnMainAskParent.alpha = 0.85f
                } else {
                    btnMainAskParent.text = "Ask Parent for More Time"
                    btnMainAskParent.isEnabled = true
                    btnMainAskParent.alpha = 1f
                }
            }
            else -> {
                tvStatusBadge.text = if (s.isWatchingMonitoredApp) "WATCHING NOW" else "PROTECTED"
                tvStatusBadge.setTextColor(Color.parseColor(if (s.isWatchingMonitoredApp) "#FCD34D" else "#6EE7B7"))
                tvStatusBadge.setBackgroundColor(Color.parseColor(if (s.isWatchingMonitoredApp) "#33F59E0B" else "#2610B981"))
                tvMainStatusTitle.text = "ScreenTime Guard is Active"
                val leftStr = MonitorService.formatMinutesSeconds(s.sessionRemainingSeconds)
                tvMainStatusDesc.text = "${s.monitoredPackages.size} app(s) monitored • $leftStr left before parent approval is required."
                val pct = ((s.sessionWatchedSeconds.toFloat() / s.sessionBudgetSeconds.coerceAtLeast(1)) * 100).toInt().coerceIn(0, 100)
                pbSession.progress = pct
                btnMainAskParent.visibility = View.GONE
            }
        }

        tvSessionStats.text = "Session: ${MonitorService.formatHumanDuration(s.sessionWatchedSeconds)} / ${MonitorService.formatHumanDuration(s.sessionBudgetSeconds)}"
        tvTodayStats.text = "Today: ${MonitorService.formatHumanDuration(s.todayTotalSeconds)}"
    }

    private fun updateQr(url: String) {
        if (url.isNotBlank()) {
            tvMainUrl.text = url
            if (url != lastQrUrl) {
                QrCodeGenerator.generate(url, 360)?.let {
                    ivMainQr.setImageBitmap(it)
                    ivMainQr.visibility = View.VISIBLE
                }
                lastQrUrl = url
            }
        } else {
            tvMainUrl.text = "Connect Fire TV to Wi-Fi"
            ivMainQr.visibility = View.INVISIBLE
            lastQrUrl = ""
        }
    }

    private fun updatePermissions(hasUsage: Boolean, hasOverlay: Boolean) {
        tvPermUsage.text = if (hasUsage) "Usage Access: ✓ Granted" else "Usage Access: ✗ Needed"
        tvPermUsage.setTextColor(Color.parseColor(if (hasUsage) "#6EE7B7" else "#FDA4AF"))

        tvPermOverlay.text = if (hasOverlay) "Overlay: ✓ Granted" else "Overlay: ✗ Needed"
        tvPermOverlay.setTextColor(Color.parseColor(if (hasOverlay) "#6EE7B7" else "#FDA4AF"))

        val missingAny = !hasUsage || !hasOverlay
        layoutPermButtons.visibility = if (missingAny) View.VISIBLE else View.GONE
        btnGrantUsage.visibility = if (hasUsage) View.GONE else View.VISIBLE
        btnGrantOverlay.visibility = if (hasOverlay) View.GONE else View.VISIBLE
    }

    private fun formatPairingCode(code: String): String {
        return if (code.length == 6) "${code.substring(0, 3)} ${code.substring(3)}" else "------"
    }

    private fun openSafeSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }
}
