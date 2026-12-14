package com.livetranslation.app

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.*
import androidx.core.app.NotificationCompat

class OverlayTranslationService : Service() {
    private lateinit var windowManager: WindowManager
    private var overlayView: LinearLayout? = null
    private var statusText: TextView? = null
    private var captionText: TextView? = null
    private var liveClient: GeminiLiveClient? = null
    private var mediaProjection: MediaProjection? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isPaused = false
    private var currentLang = "Hindi"
    private var currentMode = "INTERNAL"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        setupOverlay()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        currentMode = intent?.getStringExtra("audio_mode") ?: "MIC_SPLIT"
        val resultCode = intent?.getIntExtra("result_code", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("result_data", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("result_data")
        }

        val hasProj = currentMode == "INTERNAL" && resultCode == Activity.RESULT_OK && resultData != null
        val channelId = "live_translation_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(channelId, "Live Translation", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Live Translation Active")
            .setContentText("Translating course audio")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val type = if (hasProj) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            else ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(1, notif, type)
        } else {
            startForeground(1, notif)
        }

        mediaProjection?.stop()
        mediaProjection = null
        if (hasProj && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            mediaProjection = (getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager)
                .getMediaProjection(resultCode, resultData!!)
        } else {
            currentMode = "MIC_SPLIT"
        }

        startTranslator()
        return START_NOT_STICKY
    }

    private fun setupOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6101010"))
            setPadding(28, 20, 28, 24)
        }
        val topBar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        statusText = TextView(this).apply { text = "Starting..."; textSize = 12f; setTextColor(Color.parseColor("#81C784")) }
        topBar.addView(statusText, LinearLayout.LayoutParams(0, -2, 1f))

        topBar.addView(Button(this).apply {
            text = "HI/TA"; textSize = 11f
            setOnClickListener {
                currentLang = if (currentLang == "Hindi") "Tamil" else "Hindi"
                getSharedPreferences("live_trans_prefs", Context.MODE_PRIVATE).edit().putString("target_lang", currentLang).apply()
                isPaused = false; startTranslator()
            }
        })
        topBar.addView(Button(this).apply {
            text = "Pause"; textSize = 11f
            setOnClickListener {
                if (!isPaused) { isPaused = true; text = "Start"; liveClient?.stop(); statusText?.text = "Paused" }
                else { isPaused = false; text = "Pause"; startTranslator() }
            }
        })
        topBar.addView(Button(this).apply { text = "✕"; textSize = 12f; setOnClickListener { stopSelf() } })
        container.addView(topBar)

        captionText = TextView(this).apply {
            text = "Listening to course..."; textSize = 17f; setTextColor(Color.WHITE); setPadding(0, 14, 0, 4); maxLines = 4
        }
        container.addView(captionText)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(-1, -2, layoutType, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT)
            .apply { gravity = Gravity.TOP or Gravity.START; x = 0; y = 140 }

        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        container.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { ix = params.x; iy = params.y; tx = e.rawX; ty = e.rawY; true }
                MotionEvent.ACTION_MOVE -> { params.x = ix + (e.rawX - tx).toInt(); params.y = iy + (e.rawY - ty).toInt(); windowManager.updateViewLayout(container, params); true }
                else -> false
            }
        }
        overlayView = container
        windowManager.addView(container, params)
    }

    private fun startTranslator() {
        val prefs = getSharedPreferences("live_trans_prefs", Context.MODE_PRIVATE)
        val apiKey = prefs.getString("api_key", "") ?: ""
        val modelId = prefs.getString("model_id", "models/gemini-2.5-flash-native-audio-preview-09-2025") ?: ""
        currentLang = prefs.getString("target_lang", "Hindi") ?: "Hindi"

        liveClient?.stop()
        liveClient = GeminiLiveClient(
            context = this, apiKey = apiKey, targetLanguage = currentLang, modelId = modelId,
            mediaProjection = if (currentMode == "INTERNAL") mediaProjection else null,
            forcePhoneSpeakerOutput = (currentMode == "MIC_SPLIT"),
            onStatusChange = { s -> mainHandler.post { statusText?.text = s } },
            onCaptionUpdate = { c -> mainHandler.post { captionText?.text = c } },
            onError = { e -> mainHandler.post { statusText?.text = e } }
        )
        liveClient?.start()
    }

    override fun onDestroy() {
        liveClient?.stop()
        mediaProjection?.stop()
        overlayView?.let { try { windowManager.removeView(it) } catch (_: Exception) {} }
        super.onDestroy()
    }
}
