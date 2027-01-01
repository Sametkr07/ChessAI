package com.chessai.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.pm.ServiceInfo
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

class OverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var analysisText: TextView? = null
    private var registered = false

    private val analysisReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) { refreshAnalysis() }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            createNotificationChannel()
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIFICATION_ID, buildNotification())
            }
            if (!Settings.canDrawOverlays(this)) throw SecurityException("Yüzen pencere izni kapalı.")
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            showOverlay()
            val filter = IntentFilter(ScreenCaptureService.ACTION_ANALYSIS_UPDATED)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(analysisReceiver, filter, RECEIVER_NOT_EXPORTED)
            else @Suppress("DEPRECATION") registerReceiver(analysisReceiver, filter)
            registered = true
            refreshAnalysis()
        } catch (error: Exception) {
            reportOverlayError(error)
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            if (overlayView == null) showOverlay()
            refreshAnalysis()
        } catch (error: Exception) {
            reportOverlayError(error)
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun showOverlay() {
        if (overlayView != null) return
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(8), dp(8))
            setBackgroundColor(Color.rgb(29, 35, 48))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val label = TextView(this).apply {
            text = "♟  CHESS AI"
            textSize = 14f
            setTextColor(Color.WHITE)
            setPadding(dp(4), dp(4), dp(12), dp(4))
        }
        val close = TextView(this).apply {
            text = "✕"
            textSize = 18f
            setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(8), dp(4))
            setOnClickListener { stopSelf() }
        }
        header.addView(label)
        header.addView(close)
        analysisText = TextView(this).apply {
            text = "Tahta bekleniyor…"
            textSize = 11f
            setTextColor(Color.rgb(220, 225, 235))
            setPadding(dp(4), dp(4), dp(4), dp(2))
            maxWidth = dp(290)
        }
        panel.addView(header)
        panel.addView(analysisText)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = dp(16); y = dp(120) }

        label.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> { startX=params.x; startY=params.y; touchX=event.rawX; touchY=event.rawY; return true }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - touchX).toInt()
                        params.y = startY + (event.rawY - touchY).toInt()
                        windowManager.updateViewLayout(panel, params)
                        return true
                    }
                }
                return false
            }
        })
        windowManager.addView(panel, params)
        overlayView = panel
    }

    private fun refreshAnalysis() {
        val prefs = getSharedPreferences("chess_analysis", MODE_PRIVATE)
        val placement = prefs.getString("placement", null)
        val recognized = prefs.getInt("recognized", 0)
        val confidence = prefs.getFloat("confidence", 0f)
        val valid = prefs.getBoolean("valid", false)
        val stable = prefs.getBoolean("stable", false)
        val gridDetected = prefs.getBoolean("grid_detected", false)
        val gridConfidence = prefs.getFloat("grid_confidence", 0f)
        val gridMethod = prefs.getString("grid_method", "—") ?: "—"
        val validation = prefs.getString("validation", "Kontrol ediliyor") ?: "Kontrol ediliyor"
        val engineStatus = prefs.getString("engine_status", "Stockfish hazırlanıyor…") ?: "Stockfish hazırlanıyor…"
        val bestMove = prefs.getString("best_move", null)
        val moveStatus = prefs.getString("move_status", "FEN oyun bilgileri bekleniyor.") ?: "FEN oyun bilgileri bekleniyor."
        val moveLine = if (bestMove != null && bestMove.length >= 4) {
            "ÖNERİLEN HAMLE: ${bestMove.substring(0, 2)} → ${bestMove.substring(2, 4)}" +
                if (bestMove.length > 4) " = ${bestMove.last().uppercaseChar()}" else ""
        } else moveStatus
        val gridLine = if (gridDetected) {
            "TAHTA IZGARASI BULUNDU • %.0f%% • %s".format(gridConfidence * 100f, gridMethod)
        } else {
            "Tahta sınırları aranıyor…"
        }
        analysisText?.text = when {
            placement == null && gridDetected ->
                "$gridLine\nTaş sınıflandırması başlıyor/doğrulanıyor…\n$engineStatus\n$moveLine"
            placement == null ->
                "$gridLine\n$engineStatus\nTahta bulunamadı; taş taraması başlatılmadı.\n$moveLine"
            valid && stable ->
                "$gridLine\nTAŞ KONUMU SABİT • $recognized/64 • %.0f%%\n$placement\n$engineStatus\n$moveLine".format(confidence * 100f)
            valid ->
                "$gridLine\nTaş konumu adayı • ardışık kare bekleniyor • $recognized/64\n$engineStatus\n$moveLine"
            else ->
                "$gridLine\nTaş tanıma • $recognized/64 • %.0f%%\n$validation\n$engineStatus\n$moveLine".format(confidence * 100f)
        }
    }

    private fun reportOverlayError(error: Exception) {
        val reason = error.javaClass.simpleName + ": " + (error.message ?: "Ayrıntı yok")
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit().putString("overlay_error", reason).apply()
        try {
            getSystemService(NotificationManager::class.java).notify(
                NOTIFICATION_ID, buildNotification("Yüzen pencere açılamadı: $reason")
            )
        } catch (_: Exception) { }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Chess AI Assistant", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(message: String = "Yüzen analiz penceresi açık."): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else Notification.Builder(this)
        return builder.setContentTitle("Chess AI Assistant")
            .setContentText(message)
            .setSmallIcon(android.R.drawable.ic_menu_compass).setOngoing(true).build()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        if (registered) { try { unregisterReceiver(analysisReceiver) } catch (_: Exception) { }; registered = false }
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) { } }
        overlayView = null
        analysisText = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL_ID = "chess_overlay"
        private const val NOTIFICATION_ID = 1001
    }
}
