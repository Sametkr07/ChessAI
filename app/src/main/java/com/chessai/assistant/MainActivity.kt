package com.chessai.assistant

import android.app.Activity
import android.content.Intent
import android.graphics.Color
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildScreen()
    }

    override fun onResume() {
        super.onResume()
        if (::status.isInitialized) {
            status.text = if (Settings.canDrawOverlays(this)) {
                "Yüzen pencere izni verildi. Başlat düğmesine dokun."
            } else {
                "Yüzen pencereyi kullanmak için diğer uygulamaların üzerinde gösterme izni gerekiyor."
            }
        }
    }

    private fun buildScreen() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(32, 40, 32, 40)
            setBackgroundColor(Color.rgb(20, 24, 33))
        }

        val logo = TextView(this).apply {
            text = "♟"
            textSize = 64f
            setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER
        }

        val title = TextView(this).apply {
            text = "CHESS AI ASSISTANT"
            textSize = 24f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 12, 0, 8)
        }

        val version = TextView(this).apply {
            text = "Sürüm 0.2.0"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }

        val heading = TextView(this).apply {
            text = "AŞAMA 2"
            textSize = 20f
            setTextColor(Color.rgb(214, 168, 79))
            gravity = Gravity.CENTER
            setPadding(0, 28, 0, 12)
        }

        status = TextView(this).apply {
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(12, 8, 12, 20)
        }

        val startButton = Button(this).apply {
            text = "YÜZEN PENCEREYİ BAŞLAT"
            setOnClickListener { enableOrStartOverlay() }
        }

        val info = TextView(this).apply {
            text = "Pencereyi taşımak için CHESS AI yazısına basılı tut. Kapatmak için ✕ düğmesine dokun."
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
            setPadding(8, 24, 8, 0)
        }

        root.addView(logo)
        root.addView(title)
        root.addView(version)
        root.addView(heading)
        root.addView(status)
        root.addView(startButton)
        root.addView(info)
        setContentView(root)
    }

    private fun enableOrStartOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }

        val serviceIntent = Intent(this, OverlayService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        status.text = "Yüzen pencere başlatıldı. Ana ekrana dönerek deneyebilirsin."
    }
}
