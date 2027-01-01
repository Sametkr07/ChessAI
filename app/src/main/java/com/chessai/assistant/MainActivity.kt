package com.chessai.assistant

import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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
            text = "Sürüm 0.1.0"
            textSize = 14f
            setTextColor(Color.LTGRAY)
            gravity = Gravity.CENTER
        }

        val status = TextView(this).apply {
            text = "AŞAMA 1\nTemel Android uygulaması başarıyla açıldı.\n\nYüzen pencere ve ekran yakalama henüz eklenmedi."
            textSize = 16f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(18, 28, 18, 28)
        }

        root.addView(logo)
        root.addView(title)
        root.addView(version)
        root.addView(status)
        setContentView(root)
    }
}
