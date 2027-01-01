package com.chessai.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var status: TextView
    private val captureRequestCode = 4107
    private val notificationPermissionRequestCode = 4108

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized && !Settings.canDrawOverlays(this)) {
            status.text = "Yüzen pencere izni gerekli. Önce izin ver."
        }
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
            text = "Sürüm 0.8.0"; textSize = 14f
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
        val orientationButton = Button(this).apply {
            text = if (getSharedPreferences("chess_settings", MODE_PRIVATE).getBoolean("white_at_bottom", true))
                "TAHTA YÖNÜ: BEYAZ ALTTA" else "TAHTA YÖNÜ: SİYAH ALTTA"
            setOnClickListener {
                val prefs = getSharedPreferences("chess_settings", MODE_PRIVATE)
                val next = !prefs.getBoolean("white_at_bottom", true)
                prefs.edit().putBoolean("white_at_bottom", next).apply()
                text = if (next) "TAHTA YÖNÜ: BEYAZ ALTTA" else "TAHTA YÖNÜ: SİYAH ALTTA"
                status.text = "Tahta yönü kaydedildi. Canlı taramayı yeniden başlat."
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
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                status.text = "Ekran taraması durduruldu."
            }
        }
        val note = TextView(this).apply {
            text = "Başlatınca bildirim ve ekran paylaşımı izinleri istenir. Bildirimde FPS, tanınan kare sayısı ve FEN yerleşimi gösterilir. Model cihazda çevrimdışı çalışır."
            textSize = 13f; setTextColor(Color.LTGRAY); gravity = Gravity.CENTER
            setPadding(8, 16, 8, 0)
        }
        listOf(logo, title, version, heading, orientationLabel, orientationGroup, metadataLabel, metadataInput, saveMetadata, status, overlayButton, captureButton, stopButton, note).forEach(root::addView)
        setContentView(root)
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent) else startService(intent)
        status.text = "Yüzen pencere çalışıyor."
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
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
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
            status.text = "Ekran yakalama izni verilmedi."
            return
        }
        val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent) else startService(serviceIntent)
        status.text = "Canlı tarama başladı. Bildirimde FPS ve tahta adayı durumu görünecek."
    }
}
