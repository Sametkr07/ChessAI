package com.chessai.assistant

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val captureRequestCode = 4107
    private val notificationPermissionRequestCode = 4108
    private var overlayStateReceiverRegistered = false

    private val overlayStateReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                OverlayService.ACTION_STATE_CHANGED -> {
                    val state = intent.getStringExtra(OverlayService.EXTRA_STATE) ?: return
                    renderOverlayState(state, intent.getStringExtra(OverlayService.EXTRA_ERROR))
                }
                ScreenCaptureService.ACTION_STATE_CHANGED -> {
                    val state = intent.getStringExtra(ScreenCaptureService.EXTRA_STATE) ?: return
                    renderCaptureState(state, intent.getStringExtra(ScreenCaptureService.EXTRA_ERROR))
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        registerOverlayStateReceiver()
        if (::status.isInitialized) {
            val prefs = getSharedPreferences("chess_analysis", MODE_PRIVATE)
            if (!Settings.canDrawOverlays(this)) {
                status.text = "Yüzen pencere izni gerekli. Önce izin ver."
            } else {
                val overlayState = prefs.getString(OverlayService.KEY_OVERLAY_STATE, null)
                if (overlayState != null) {
                    renderOverlayState(
                        overlayState,
                        prefs.getString(OverlayService.KEY_OVERLAY_ERROR, null)
                    )
                }
            }
            val captureState = prefs.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null)
            if (captureState != null) {
                renderCaptureState(
                    captureState,
                    prefs.getString(ScreenCaptureService.KEY_CAPTURE_ERROR, null)
                )
            }
        }
    }

    override fun onPause() {
        unregisterOverlayStateReceiver()
        super.onPause()
    }

    private fun registerOverlayStateReceiver() {
        if (overlayStateReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(OverlayService.ACTION_STATE_CHANGED)
            addAction(ScreenCaptureService.ACTION_STATE_CHANGED)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(overlayStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(overlayStateReceiver, filter)
        }
        overlayStateReceiverRegistered = true
    }

    private fun unregisterOverlayStateReceiver() {
        if (!overlayStateReceiverRegistered) return
        try {
            unregisterReceiver(overlayStateReceiver)
        } catch (error: IllegalArgumentException) {
            Log.w("ChessAI.MainActivity", "Overlay state receiver was already unregistered", error)
        } finally {
            overlayStateReceiverRegistered = false
        }
    }

    private fun renderOverlayState(state: String, error: String?) {
        if (!::status.isInitialized) return
        status.text = when (state) {
            OverlayService.STATE_STARTING -> "Yüzen pencere başlatılıyor…"
            OverlayService.STATE_RUNNING -> "Yüzen pencere açık. Kapatmak için paneldeki ✕ düğmesine bas."
            OverlayService.STATE_FAILED -> "Yüzen pencere başlatılamadı: ${error ?: "Ayrıntı kaydedildi."}"
            OverlayService.STATE_STOPPED -> "Yüzen pencere kapatıldı."
            else -> status.text
        }
    }

    private fun renderCaptureState(state: String, error: String?) {
        if (!::status.isInitialized) return
        status.text = when (state) {
            ScreenCaptureService.STATE_STARTING -> "Ekran yakalama başlatılıyor…"
            ScreenCaptureService.STATE_RUNNING -> "Canlı tarama açık. Yakalama ve analiz bilgileri bildirimde gösteriliyor."
            ScreenCaptureService.STATE_FAILED -> "Ekran yakalama başlatılamadı: ${error ?: "Ayrıntı kaydedildi."}"
            ScreenCaptureService.STATE_STOPPED -> "Ekran taraması durduruldu."
            else -> status.text
        }
    }

    private fun storeCaptureFailure(error: Exception) {
        Log.e("ChessAI.MainActivity", "Unable to start screen capture", error)
        val stack = java.io.StringWriter().also { writer ->
            error.printStackTrace(java.io.PrintWriter(writer))
        }.toString()
        val reason = "${error.javaClass.simpleName}: ${error.message ?: "Ayrıntı yok"}"
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
            .putString(ScreenCaptureService.KEY_CAPTURE_STATE, ScreenCaptureService.STATE_FAILED)
            .putString(ScreenCaptureService.KEY_CAPTURE_ERROR, reason)
            .putString(ScreenCaptureService.KEY_CAPTURE_STACKTRACE, stack.take(16_000))
            .putString(
                ScreenCaptureService.KEY_CAPTURE_DIAGNOSTICS,
                "sdk=${Build.VERSION.SDK_INT}; targetSdk=${applicationInfo.targetSdkVersion}; manufacturer=${Build.MANUFACTURER}; device=${Build.DEVICE}"
            )
            .apply()
        renderCaptureState(ScreenCaptureService.STATE_FAILED, reason)
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 32, 28, 32)
            setBackgroundColor(Color.rgb(20, 24, 33))
        }
        val logo = TextView(this).apply {
            text = "♟"; textSize = 56f
            setTextColor(Color.rgb(214, 168, 79)); gravity = Gravity.CENTER
        }
        val title = TextView(this).apply {
            text = "CHESS AI ASSISTANT"; textSize = 23f
            setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, 10, 0, 6)
        }
        val version = TextView(this).apply {
            text = "Sürüm 0.8.2"; textSize = 14f
            setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
        }
        val heading = TextView(this).apply {
            text = "AŞAMA 4 — SATRANÇ TAHTASI TESPİTİ"
            textSize = 18f; setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER; setPadding(0, 24, 0, 8)
        }
        val orientationLabel = TextView(this).apply {
            text = "Tahtada hangi renk altta?"
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, 8, 0, 4)
        }
        val preferences = getSharedPreferences("chess_settings", MODE_PRIVATE)
        val orientationGroup = RadioGroup(this).apply {
            orientation = RadioGroup.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val whiteBottom = RadioButton(this).apply {
            id = android.view.View.generateViewId()
            text = "Beyaz altta"; setTextColor(Color.WHITE)
        }
        val blackBottom = RadioButton(this).apply {
            id = android.view.View.generateViewId()
            text = "Siyah altta"; setTextColor(Color.WHITE)
        }
        orientationGroup.addView(whiteBottom)
        orientationGroup.addView(blackBottom)
        if (preferences.getBoolean("white_at_bottom", true)) whiteBottom.isChecked = true
        else blackBottom.isChecked = true
        orientationGroup.setOnCheckedChangeListener { _, checkedId ->
            preferences.edit().putBoolean("white_at_bottom", checkedId == whiteBottom.id).apply()
            status.text = "Tahta yönü kaydedildi. Yeni taramalarda uygulanacak."
        }
        status = TextView(this).apply {
            text = "Canlı karelerde 8×8 tahta aranır ve çevrimdışı yapay zekâ modeliyle 64 karedeki taşlar sınıflandırılır. Eksik veya şüpheli taş tanıması geçerli konum sayılmaz. İki ardışık taramada aynı geçerli tahta görülmeden konum sabit kabul edilmez. Stockfish 19 motoru eklendi ve başlangıç konumunda UCI öz testi yapılıyor. Ekrandaki konum için hamle, tam FEN ve hamle sırası doğrulanınca gösterilecek."
            textSize = 15f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(8, 8, 8, 18)
        }
        val metadataLabel = TextView(this).apply {
            text = "FEN oyun bilgisi (hamle sırası, rok, geçerken alma, sayaçlar)"
            textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER
            setPadding(0, 8, 0, 4)
        }
        val metadataInput = EditText(this).apply {
            setSingleLine(true)
            hint = "w KQkq - 0 1"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.LTGRAY)
            setText(preferences.getString("fen_metadata", ""))
            textSize = 15f
        }
        val saveMetadata = Button(this).apply {
            text = "FEN BİLGİLERİNİ KAYDET"
            setOnClickListener {
                val metadata = metadataInput.text.toString().trim()
                val parts = metadata.split(Regex("\\s+"))
                if (parts.size != 5 || (parts[0] != "w" && parts[0] != "b")) {
                    status.text = "Beş alan gir: w KQkq - 0 1. Bilgileri mevcut oyuna göre yaz."
                } else {
                    preferences.edit().putString("fen_metadata", metadata).apply()
                    getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                        .remove("best_move").putString("move_status", "Yeni FEN bilgileri kaydedildi; tahta taraması bekleniyor.").apply()
                    status.text = "FEN bilgileri kaydedildi. Doğru hamle sırası ve rok haklarını girdiğinden emin ol."
                    sendBroadcast(Intent(ScreenCaptureService.ACTION_ANALYSIS_UPDATED).setPackage(packageName))
                }
            }
        }
        val overlayButton = Button(this).apply {
            text = "YÜZEN PENCEREYİ BAŞLAT"
            setOnClickListener { startOverlay() }
        }
        val captureButton = Button(this).apply {
            text = "CANLI TARAMAYI BAŞLAT"
            setOnClickListener { requestScreenCapture() }
        }
        val stopButton = Button(this).apply {
            text = "EKRAN TARAMASINI DURDUR"
            setOnClickListener {
                val stopIntent = Intent(this@MainActivity, ScreenCaptureService::class.java)
                    .setAction(ScreenCaptureService.ACTION_STOP)
                try {
                    startService(stopIntent)
                    status.text = "Ekran taraması durduruluyor…"
                } catch (error: Exception) {
                    storeCaptureFailure(error)
                }
            }
        }
        val note = TextView(this).apply {
            text = "Başlatınca ekran paylaşımı izni istenir. Bildirimde yakalama FPS, analiz FPS, CPU, RAM ve termal durum ölçümleri gösterilir. Model cihazda çevrimdışı çalışır."
            textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            setPadding(8, 16, 8, 0)
        }
        listOf(logo, title, version, heading, orientationLabel, orientationGroup, metadataLabel, metadataInput, saveMetadata, status, overlayButton, captureButton, stopButton, note).forEach(root::addView)
        val scrollView = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(scrollView)
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, OverlayService::class.java)
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
            .putString(OverlayService.KEY_OVERLAY_STATE, OverlayService.STATE_STARTING)
            .remove(OverlayService.KEY_OVERLAY_ERROR)
            .remove(OverlayService.KEY_OVERLAY_STACKTRACE)
            .putBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false)
            .apply()
        status.text = "Yüzen pencere başlatılıyor…"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(intent)
            } else {
                startService(intent)
            }
        } catch (error: Exception) {
            Log.e("ChessAI.MainActivity", "Unable to request overlay service start", error)
            val reason = error.javaClass.simpleName + ": " + (error.message ?: "Ayrıntı yok")
            val stack = java.io.StringWriter().also { writer ->
                error.printStackTrace(java.io.PrintWriter(writer))
            }.toString()
            getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                .putString(OverlayService.KEY_OVERLAY_STATE, OverlayService.STATE_FAILED)
                .putString(OverlayService.KEY_OVERLAY_ERROR, reason)
                .putString(OverlayService.KEY_OVERLAY_STACKTRACE, stack.take(16_000))
                .putBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false)
                .apply()
            renderOverlayState(OverlayService.STATE_FAILED, reason)
        }
    }

    private fun requestScreenCapture() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), notificationPermissionRequestCode)
            return
        }
        launchScreenCaptureConsent()
    }

    private fun launchScreenCaptureConsent() {
        try {
            val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
        } catch (error: Exception) {
            storeCaptureFailure(error)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != notificationPermissionRequestCode) return
        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            launchScreenCaptureConsent()
        } else {
            status.text = "Bildirim izni verilmedi. Android uygulama ayarlarından bildirim iznini açıp tekrar dene."
        }
    }

    @Deprecated("Required for MediaProjection consent result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != captureRequestCode) return
        if (resultCode != RESULT_OK || data == null) {
            val reason = "MediaProjection onayı reddedildi veya sonuç eksik. " +
                "resultCode=$resultCode; resultDataPresent=${data != null}"
            Log.w("ChessAI.MainActivity", reason)
            getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
                .putString(ScreenCaptureService.KEY_CAPTURE_STATE, ScreenCaptureService.STATE_STOPPED)
                .putString(ScreenCaptureService.KEY_CAPTURE_ERROR, reason)
                .remove(ScreenCaptureService.KEY_CAPTURE_STACKTRACE)
                .apply()
            status.text = "Ekran yakalama izni verilmedi; tarama başlatılmadı."
            return
        }
        val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        getSharedPreferences("chess_analysis", MODE_PRIVATE).edit()
            .putString(ScreenCaptureService.KEY_CAPTURE_STATE, ScreenCaptureService.STATE_STARTING)
            .remove(ScreenCaptureService.KEY_CAPTURE_ERROR)
            .remove(ScreenCaptureService.KEY_CAPTURE_STACKTRACE)
            .apply()
        status.text = "Ekran yakalama başlatılıyor…"
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        } catch (error: Exception) {
            storeCaptureFailure(error)
        }
    }
}
