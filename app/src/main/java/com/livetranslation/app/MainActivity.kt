package com.livetranslation.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private var selectedLang = "Hindi"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val prefs = getSharedPreferences("live_trans_prefs", Context.MODE_PRIVATE)
        selectedLang = prefs.getString("target_lang", "Hindi") ?: "Hindi"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        val title = TextView(this).apply {
            text = "Live Translation"
            textSize = 24f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 24)
        }
        root.addView(title)

        val keyInput = EditText(this).apply {
            hint = "Enter Gemini API Key"
            setText(prefs.getString("api_key", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(32, 28, 32, 28)
        }
        root.addView(keyInput)

        val modelInput = EditText(this).apply {
            hint = "Live Model ID"
            setText(prefs.getString("model_id", "models/gemini-2.5-flash-native-audio-preview-09-2025"))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(32, 28, 32, 28)
        }
        val lpModel = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 24 }
        root.addView(modelInput, lpModel)

        val langLabel = TextView(this).apply {
            text = "Selected Language: $selectedLang"
            textSize = 16f
            setTextColor(Color.parseColor("#4CAF50"))
            setPadding(0, 32, 0, 16)
        }
        root.addView(langLabel)

        val langRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val btnHindi = Button(this).apply {
            text = "Hindi (हिन्दी)"
            setOnClickListener {
                selectedLang = "Hindi"
                langLabel.text = "Selected Language: Hindi"
                prefs.edit().putString("target_lang", "Hindi").apply()
            }
        }

        val btnTamil = Button(this).apply {
            text = "Tamil (தமிழ்)"
            setOnClickListener {
                selectedLang = "Tamil"
                langLabel.text = "Selected Language: Tamil"
                prefs.edit().putString("target_lang", "Tamil").apply()
            }
        }

        langRow.addView(btnHindi, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        langRow.addView(btnTamil, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        root.addView(langRow)

        val btnStart = Button(this).apply {
            text = "Start Floating Translator"
            setBackgroundColor(Color.parseColor("#2E7D32"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                val key = keyInput.text.toString().trim()
                val model = modelInput.text.toString().trim()
                if (key.isEmpty()) {
                    Toast.makeText(this@MainActivity, "Pehle Gemini API Key dalein", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                prefs.edit()
                    .putString("api_key", key)
                    .putString("model_id", model)
                    .putString("target_lang", selectedLang)
                    .apply()

                if (checkAndRequestPermissions()) {
                    val intent = Intent(this@MainActivity, OverlayTranslationService::class.java)
                    ContextCompat.startForegroundService(this@MainActivity, intent)
                    Toast.makeText(this@MainActivity, "Floating Translator Started", Toast.LENGTH_SHORT).show()
                }
            }
        }
        val lpStart = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 40 }
        root.addView(btnStart, lpStart)

        val btnStop = Button(this).apply {
            text = "Stop Floating Translator"
            setBackgroundColor(Color.parseColor("#C62828"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                stopService(Intent(this@MainActivity, OverlayTranslationService::class.java))
                Toast.makeText(this@MainActivity, "Stopped", Toast.LENGTH_SHORT).show()
            }
        }
        val lpStop = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        root.addView(btnStop, lpStop)

        setContentView(root)
    }

    private fun checkAndRequestPermissions(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Display over other apps permission ON karein", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return false
        }

        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
            return false
        }
        return true
    }
}
