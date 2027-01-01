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
import android.widget.LinearLayout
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
            text = "♟"
            textSize = 56f
            setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER
        }
        val title = TextView(this).apply {
            text = "CHESS AI ASSISTANT"
            textSize = 23f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 10, 0, 6)
        }
        val version = TextView(this).apply {
            text = "Sürüm 0.4.1"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }
        val heading = TextView(this).apply {
            text = "AŞAMA 3 — CANLI EKRAN YAKALAMA"
            textSize = 18f
            setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER
            setPadding(0, 24, 0, 12)
        }
        status = TextView(this).apply {
            text = "Ekran yakalama izninle sürekli kare akışı başlatır. Bu sürüm henüz satranç tahtasını tanımaz ve hamle önermez."
            textSize = 15f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(8, 8, 8, 18)
        }

        val overlayButton = Button(this).apply {
            text = "YÜZEN PENCEREYİ BAŞLAT"
            setOnClickListener { startOverlay() }
        }
        val captureButton = Button(this).apply {
            text = "CANLI EKRAN YAKALAMAYI BAŞLAT"
            setOnClickListener { requestScreenCapture() }
        }
        val stopButton = Button(this).apply {
            text = "EKRAN YAKALAMAYI DURDUR"
            setOnClickListener {
                stopService(Intent(this@MainActivity, ScreenCaptureService::class.java))
                status.text = "Ekran yakalama durduruldu."
            }
        }
        val note = TextView(this).apply {
            text = "Başlatınca önce bildirim izni, ardından Android'in ekran paylaşımı onayı istenir. Onay verirsen ekran kareleri uygulama içinde işlenmek üzere alınır. İstediğin an Durdur düğmesini kullanabilirsin."
            textSize = 13f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(8, 16, 8, 0)
        }

        root.addView(logo)
        root.addView(title)
        root.addView(version)
        root.addView(heading)
        root.addView(status)
        root.addView(overlayButton)
        root.addView(captureButton)
        root.addView(stopButton)
        root.addView(note)
        setContentView(root)
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ))
            return
        }
        val intent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
        else startService(intent)
        status.text = "Yüzen pencere çalışıyor."
    }

    private fun requestScreenCapture() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                notificationPermissionRequestCode
            )
            return
        }
        launchScreenCaptureConsent()
    }

    private fun launchScreenCaptureConsent() {
        val manager = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        startActivityForResult(manager.createScreenCaptureIntent(), captureRequestCode)
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != notificationPermissionRequestCode) return

        if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            launchScreenCaptureConsent()
        } else {
            status.text = "Bildirim izni verilmedi. Canlı yakalama bildirimi görünmeyebilir. Android uygulama ayarlarından bildirim iznini açıp tekrar dene."
        }
    }

    @Deprecated("Required for MediaProjection consent result on supported Android versions")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != captureRequestCode) return

        if (resultCode != RESULT_OK || data == null) {
            status.text = "Ekran yakalama izni verilmedi. İstersen daha sonra tekrar deneyebilirsin."
            return
        }

        val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
            putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, resultCode)
            putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, data)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
        else startService(serviceIntent)
        status.text = "Canlı ekran akışı başlatıldı. Bildirimde kare akışı ve FPS bilgisi görünmelidir. Tahta tanıma sonraki aşamadır."
    }
}
