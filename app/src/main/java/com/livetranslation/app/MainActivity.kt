package com.livetranslation.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {
    private var selectedLang = "Hindi"
    private var audioMode = "INTERNAL"

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val intent = Intent(this, OverlayTranslationService::class.java).apply {
                putExtra("audio_mode", "INTERNAL")
                putExtra("result_code", result.resultCode)
                putExtra("result_data", result.data)
            }
            ContextCompat.startForegroundService(this, intent)
            Toast.makeText(this, "Internal Audio Translator Started", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Capture permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("live_trans_prefs", Context.MODE_PRIVATE)
        selectedLang = prefs.getString("target_lang", "Hindi") ?: "Hindi"
        audioMode = prefs.getString("audio_mode", "INTERNAL") ?: "INTERNAL"

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 48, 48, 48)
            setBackgroundColor(Color.parseColor("#121212"))
        }

        root.addView(TextView(this).apply {
            text = "Live Translation (Pro)"
            textSize = 22f
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, 20)
        })

        val keyInput = EditText(this).apply {
            hint = "Enter Gemini API Key"
            setText(prefs.getString("api_key", ""))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(32, 24, 32, 24)
        }
        root.addView(keyInput)

        val modelInput = EditText(this).apply {
            hint = "Live Model ID"
            setText(prefs.getString("model_id", "models/gemini-2.5-flash-native-audio-preview-09-2025"))
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            setBackgroundColor(Color.parseColor("#1E1E1E"))
            setPadding(32, 24, 32, 24)
        }
        root.addView(modelInput, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 20 })

        val langLabel = TextView(this).apply {
            text = "Target Language: $selectedLang"
            textSize = 15f
            setTextColor(Color.parseColor("#4CAF50"))
            setPadding(0, 28, 0, 12)
        }
        root.addView(langLabel)

        val langRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        langRow.addView(Button(this).apply {
            text = "Hindi"
            setOnClickListener {
                selectedLang = "Hindi"
                langLabel.text = "Target Language: Hindi"
                prefs.edit().putString("target_lang", "Hindi").apply()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        langRow.addView(Button(this).apply {
            text = "Tamil"
            setOnClickListener {
                selectedLang = "Tamil"
                langLabel.text = "Target Language: Tamil"
                prefs.edit().putString("target_lang", "Tamil").apply()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(langRow)

        val modeLabel = TextView(this).apply {
            text = if (audioMode == "INTERNAL") "Mode: Internal App Audio" else "Mode: BT Split (Mic + Speaker)"
            textSize = 14f
            setTextColor(Color.parseColor("#64B5F6"))
            setPadding(0, 28, 0, 12)
        }
        root.addView(modeLabel)

        val modeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        modeRow.addView(Button(this).apply {
            text = "1. Internal Audio"
            setOnClickListener {
                audioMode = "INTERNAL"
                modeLabel.text = "Mode: Internal App Audio"
                prefs.edit().putString("audio_mode", "INTERNAL").apply()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        modeRow.addView(Button(this).apply {
            text = "2. BT Split"
            setOnClickListener {
                audioMode = "MIC_SPLIT"
                modeLabel.text = "Mode: BT Split (Mic + Speaker)"
                prefs.edit().putString("audio_mode", "MIC_SPLIT").apply()
            }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(modeRow)

        root.addView(Button(this).apply {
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
                prefs.edit().putString("api_key", key).putString("model_id", model)
                    .putString("target_lang", selectedLang).putString("audio_mode", audioMode).apply()
                if (!checkPermissions()) return@setOnClickListener
                if (audioMode == "INTERNAL" && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                    projectionLauncher.launch(mpm.createScreenCaptureIntent())
                } else {
                    ContextCompat.startForegroundService(this@MainActivity,
                        Intent(this@MainActivity, OverlayTranslationService::class.java).putExtra("audio_mode", "MIC_SPLIT"))
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 36 })

        root.addView(Button(this).apply {
            text = "Stop Floating Translator"
            setBackgroundColor(Color.parseColor("#C62828"))
            setTextColor(Color.WHITE)
            setOnClickListener { stopService(Intent(this@MainActivity, OverlayTranslationService::class.java)) }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = 18 })

        setContentView(root)
    }

    private fun checkPermissions(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return false
        }
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        if (needed.isNotEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toTypedArray(), 101)
            return false
        }
        return true
    }
}
