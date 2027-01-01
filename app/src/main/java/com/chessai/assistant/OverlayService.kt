package com.chessai.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import java.io.PrintWriter
import java.io.StringWriter

/**
 * Owns the floating chess control window.
 *
 * Service promotion and window attachment are deliberately performed from
 * onStartCommand(): startForegroundService() is followed by prompt foreground
 * promotion, and a failed attachment is reported without taking down the
 * calling Activity.
 */
class OverlayService : Service() {
    private lateinit var windowManager: WindowManager
    private var overlayView: View? = null
    private var analysisText: TextView? = null
    private var registered = false
    private var foregroundStarted = false

    private val analysisReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshAnalysis()
        }
    }

    override fun onCreate() {
        super.onCreate()
        Log.i(TAG, "OverlayService created")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelfResult(startId)
            return START_NOT_STICKY
        }

        // Repeated start requests are intentionally idempotent, but only while
        // Android still grants the special overlay permission and the View is attached.
        if (foregroundStarted && overlayView != null) {
            if (!Settings.canDrawOverlays(this)) {
                failForMissingOverlayPermission(startId)
                return START_NOT_STICKY
            }
            if (overlayView?.isAttachedToWindow == true) {
                getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                    .putBoolean(KEY_OVERLAY_ATTACHED, true)
                    .apply()
                refreshAnalysis()
                publishState(STATE_RUNNING)
                return START_NOT_STICKY
            }

            Log.w(TAG, "Overlay View is no longer attached; rebuilding the window")
            cleanupWindow()
        }

        publishState(STATE_STARTING)
        try {
            createNotificationChannel()
            ensureForeground()
            if (!Settings.canDrawOverlays(this)) {
                throw SecurityException("Yüzen pencere izni kapalı. Android ayarlarından izin ver.")
            }

            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            showOverlay()
            registerAnalysisReceiver()
            refreshAnalysis()
            getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
                .putBoolean(KEY_OVERLAY_ATTACHED, true)
                .apply()
            publishState(STATE_RUNNING)
            Log.i(TAG, "Overlay window attached successfully")
        } catch (error: Exception) {
            failStartup(error, startId)
        }

        return START_NOT_STICKY
    }

    private fun failForMissingOverlayPermission(startId: Int) {
        failStartup(
            SecurityException("Yüzen pencere izni kapalı. Android ayarlarından izin ver."),
            startId
        )
    }

    private fun ensureForeground() {
        if (foregroundStarted) return

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
        foregroundStarted = true
    }

    private fun registerAnalysisReceiver() {
        if (registered) return
        val filter = IntentFilter(ScreenCaptureService.ACTION_ANALYSIS_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(analysisReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(analysisReceiver, filter)
        }
        registered = true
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

        val text = TextView(this).apply {
            text = "Tahta bekleniyor…"
            textSize = 11f
            setTextColor(Color.rgb(220, 225, 235))
            setPadding(dp(4), dp(4), dp(4), dp(2))
            maxWidth = dp(290)
        }
        panel.addView(header)
        panel.addView(text)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE
            },
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(120)
        }

        label.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(view: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - touchX).toInt()
                        params.y = startY + (event.rawY - touchY).toInt()
                        try {
                            if (overlayView === panel) {
                                windowManager.updateViewLayout(panel, params)
                            }
                        } catch (error: Exception) {
                            Log.e(TAG, "Overlay drag failed; stopping the overlay safely", error)
                            publishFailure(error)
                            stopSelf()
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
                }
                return false
            }
        })

        // Assign the reference only after WindowManager confirms attachment.
        windowManager.addView(panel, params)
        overlayView = panel
        analysisText = text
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

    private fun failStartup(error: Exception, startId: Int) {
        Log.e(
            TAG,
            "Overlay startup failed (sdk=${Build.VERSION.SDK_INT}, targetSdk=${applicationInfo.targetSdkVersion}, manufacturer=${Build.MANUFACTURER}, device=${Build.DEVICE})",
            error
        )
        publishFailure(error)
        cleanupWindow()
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }
        stopSelfResult(startId)
    }

    private fun publishFailure(error: Exception) {
        val reason = "${error.javaClass.simpleName}: ${error.message ?: "Ayrıntı yok"}"
        val stack = StringWriter().also { writer ->
            error.printStackTrace(PrintWriter(writer))
        }.toString()

        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_OVERLAY_STATE, STATE_FAILED)
            .putString(KEY_OVERLAY_ERROR, reason)
            .putString(KEY_OVERLAY_STACKTRACE, stack.take(MAX_STACKTRACE_LENGTH))
            .putString(
                KEY_OVERLAY_DIAGNOSTICS,
                "sdk=${Build.VERSION.SDK_INT}; targetSdk=${applicationInfo.targetSdkVersion}; manufacturer=${Build.MANUFACTURER}; device=${Build.DEVICE}"
            )
            .putBoolean(KEY_OVERLAY_ATTACHED, false)
            .apply()
        sendStateBroadcast(STATE_FAILED, reason)
    }

    private fun publishState(state: String) {
        val editor = getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putString(KEY_OVERLAY_STATE, state)
        if (state == STATE_STARTING || state == STATE_RUNNING) {
            editor.remove(KEY_OVERLAY_ERROR)
                .remove(KEY_OVERLAY_STACKTRACE)
        }
        if (state != STATE_RUNNING) editor.putBoolean(KEY_OVERLAY_ATTACHED, false)
        editor.apply()
        sendStateBroadcast(state, null)
    }

    private fun sendStateBroadcast(state: String, error: String?) {
        val update = Intent(ACTION_STATE_CHANGED)
            .setPackage(packageName)
            .putExtra(EXTRA_STATE, state)
        if (error != null) update.putExtra(EXTRA_ERROR, error)
        sendBroadcast(update)
    }

    private fun cleanupWindow() {
        if (registered) {
            try {
                unregisterReceiver(analysisReceiver)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to unregister overlay receiver cleanly", error)
            } finally {
                registered = false
            }
        }

        val attachedView = overlayView
        if (attachedView != null) {
            try {
                if (::windowManager.isInitialized) windowManager.removeViewImmediate(attachedView)
            } catch (error: Exception) {
                Log.w(TAG, "Unable to remove overlay window cleanly", error)
            }
        }
        overlayView = null
        analysisText = null
        getSharedPreferences(PREFERENCES, MODE_PRIVATE).edit()
            .putBoolean(KEY_OVERLAY_ATTACHED, false)
            .apply()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Chess AI Assistant",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)
                .createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder.setContentTitle("Chess AI Assistant")
            .setContentText("Yüzen analiz penceresi açık.")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroy() {
        cleanupWindow()
        if (foregroundStarted) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foregroundStarted = false
        }

        val prefs = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        if (prefs.getString(KEY_OVERLAY_STATE, null) != STATE_FAILED) {
            publishState(STATE_STOPPED)
        }
        Log.i(TAG, "OverlayService destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val TAG = "ChessAI.OverlayService"
        private const val CHANNEL_ID = "chess_overlay"
        private const val NOTIFICATION_ID = 1001
        private const val PREFERENCES = "chess_analysis"
        private const val MAX_STACKTRACE_LENGTH = 16_000

        const val ACTION_STOP = "com.chessai.assistant.action.STOP_OVERLAY"
        const val ACTION_STATE_CHANGED = "com.chessai.assistant.action.OVERLAY_STATE_CHANGED"
        const val EXTRA_STATE = "overlay_state"
        const val EXTRA_ERROR = "overlay_error"

        const val KEY_OVERLAY_STATE = "overlay_state"
        const val KEY_OVERLAY_ERROR = "overlay_error"
        const val KEY_OVERLAY_STACKTRACE = "overlay_error_stacktrace"
        const val KEY_OVERLAY_DIAGNOSTICS = "overlay_diagnostics"
        const val KEY_OVERLAY_ATTACHED = "overlay_attached"

        const val STATE_STARTING = "starting"
        const val STATE_RUNNING = "running"
        const val STATE_FAILED = "failed"
        const val STATE_STOPPED = "stopped"
    }
}
