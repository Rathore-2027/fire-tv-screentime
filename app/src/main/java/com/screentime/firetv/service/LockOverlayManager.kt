package com.screentime.firetv.service

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import com.screentime.firetv.R
import com.screentime.firetv.ui.QrCodeGenerator

/**
 * Manages the full-screen Fire TV blocking overlay (when time is up, bedtime,
 * daily cap, manual lock, or protected Settings) and the non-intrusive
 * countdown warning pill.
 *
 * No PIN pad is ever displayed on the TV — parents approve strictly from their phone.
 */
class LockOverlayManager(
    private val context: Context,
    private val onRequestMoreTime: () -> Unit,
    private val onGoHome: () -> Unit
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var lockView: View? = null
    private var lastQrUrl: String = ""
    private var warningView: TextView? = null
    private val hideWarningRunnable = Runnable { hideWarningInternal() }

    val isLockShowing: Boolean
        get() = lockView != null

    private fun overlayWindowType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    fun showLockScreen(
        title: String,
        subtitle: String,
        watchedSummary: String,
        serverUrl: String,
        requestSent: Boolean,
        canAskParent: Boolean = true
    ) {
        mainHandler.post {
            try {
                if (lockView == null) {
                    val inflater = LayoutInflater.from(context)
                    val view = inflater.inflate(R.layout.overlay_lock, null)

                    // Intercept Back key so kids can't dismiss the overlay back to YouTube
                    view.isFocusableInTouchMode = true
                    view.setOnKeyListener { _, keyCode, event ->
                        if (event.action == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_BACK) {
                            goHome()
                            true
                        } else {
                            false
                        }
                    }

                    val btnAsk = view.findViewById<Button>(R.id.btnOverlayAskParent)
                    val btnHome = view.findViewById<Button>(R.id.btnOverlayGoHome)

                    btnAsk.setOnClickListener {
                        onRequestMoreTime()
                    }
                    btnHome.setOnClickListener {
                        goHome()
                    }

                    // Keep key listener attached to focusable buttons too
                    val backHandler = View.OnKeyListener { _, keyCode, event ->
                        if (event.action == KeyEvent.ACTION_UP && keyCode == KeyEvent.KEYCODE_BACK) {
                            goHome()
                            true
                        } else {
                            false
                        }
                    }
                    btnAsk.setOnKeyListener(backHandler)
                    btnHome.setOnKeyListener(backHandler)

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        overlayWindowType(),
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                            WindowManager.LayoutParams.FLAG_FULLSCREEN or
                            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.CENTER
                    }

                    windowManager.addView(view, params)
                    lockView = view
                    lastQrUrl = ""

                    // Default focus on the friendly button
                    if (canAskParent) {
                        btnAsk.requestFocus()
                    } else {
                        btnHome.requestFocus()
                    }
                }

                bindLockContent(
                    view = lockView!!,
                    title = title,
                    subtitle = subtitle,
                    watchedSummary = watchedSummary,
                    serverUrl = serverUrl,
                    requestSent = requestSent,
                    canAskParent = canAskParent
                )
            } catch (_: Exception) {
                // Can happen briefly if overlay permission is revoked
            }
        }
    }

    private fun bindLockContent(
        view: View,
        title: String,
        subtitle: String,
        watchedSummary: String,
        serverUrl: String,
        requestSent: Boolean,
        canAskParent: Boolean
    ) {
        view.findViewById<TextView>(R.id.tvLockTitle).text = title
        view.findViewById<TextView>(R.id.tvLockSubtitle).text = subtitle
        view.findViewById<TextView>(R.id.tvLockWatched).text = watchedSummary

        val urlText = if (serverUrl.isNotBlank()) serverUrl else "Connect Fire TV to Wi-Fi"
        view.findViewById<TextView>(R.id.tvLockUrl).text = urlText

        val qrImage = view.findViewById<ImageView>(R.id.ivLockQr)
        if (serverUrl.isNotBlank() && serverUrl != lastQrUrl) {
            QrCodeGenerator.generate(serverUrl, 300)?.let {
                qrImage.setImageBitmap(it)
                qrImage.visibility = View.VISIBLE
            }
            lastQrUrl = serverUrl
        } else if (serverUrl.isBlank()) {
            qrImage.visibility = View.GONE
            lastQrUrl = ""
        }

        val btnAsk = view.findViewById<Button>(R.id.btnOverlayAskParent)
        if (!canAskParent) {
            btnAsk.visibility = View.GONE
        } else {
            btnAsk.visibility = View.VISIBLE
            if (requestSent) {
                btnAsk.text = "Request Sent! Waiting for Parent"
                btnAsk.isEnabled = false
                btnAsk.alpha = 0.85f
            } else {
                btnAsk.text = "Ask Parent for More Time"
                btnAsk.isEnabled = true
                btnAsk.alpha = 1.0f
            }
        }
    }

    fun hideLockScreen() {
        mainHandler.post {
            val view = lockView ?: return@post
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: Exception) {
            } finally {
                lockView = null
                lastQrUrl = ""
            }
        }
    }

    fun showWarningBanner(message: String, durationMs: Long = 9_000L) {
        mainHandler.post {
            try {
                mainHandler.removeCallbacks(hideWarningRunnable)
                val tv = warningView ?: TextView(context).apply {
                    textSize = 18f
                    setTextColor(0xFFFFFFFF.toInt())
                    setPadding(36, 20, 36, 20)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.RECTANGLE
                        cornerRadius = 40f
                        setColor(0xE6D97706.toInt()) // Warm amber pill
                        setStroke(2, 0xFFFDE68A.toInt())
                    }
                    elevation = 12f

                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                        overlayWindowType(),
                        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.TOP or Gravity.END
                        x = 40
                        y = 36
                    }
                    windowManager.addView(this, params)
                    warningView = this
                }
                tv.text = message
                mainHandler.postDelayed(hideWarningRunnable, durationMs)
            } catch (_: Exception) {
            }
        }
    }

    private fun hideWarningInternal() {
        val view = warningView ?: return
        try {
            windowManager.removeViewImmediate(view)
        } catch (_: Exception) {
        } finally {
            warningView = null
        }
    }

    fun hideAll() {
        hideLockScreen()
        mainHandler.post { hideWarningInternal() }
    }

    private fun goHome() {
        onGoHome()
        hideLockScreen()
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        try {
            context.startActivity(homeIntent)
        } catch (_: Exception) {
        }
    }
}
