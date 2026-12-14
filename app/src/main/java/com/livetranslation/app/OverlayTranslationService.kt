package com.livetranslation.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat

class OverlayTranslationService : Service() {

    private lateinit var windowManager: WindowManager
    private var overlayView: LinearLayout? = null
    private var statusText: TextView? = null
    private var captionText: TextView? = null
    private var liveClient: GeminiLiveClient? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isPaused = false
    private var currentLang = "Hindi"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()
        setupOverlay()
        startTranslator()
    }

    private fun startForegroundNotification() {
        val channelId = "live_translation_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Live Translation Service",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Live Translation Active")
            .setContentText("Translating English audio in real time")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, notification)
    }

    private fun setupOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#E6101010"))
            setPadding(28, 20, 28, 24)
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        statusText = TextView(this).apply {
            text = "Starting..."
            textSize = 12f
            setTextColor(Color.parseColor("#81C784"))
        }
        topBar.addView(statusText, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val btnLang = Button(this).apply {
            text = "HI/TA"
            textSize = 11f
            setOnClickListener {
                currentLang = if (currentLang == "Hindi") "Tamil" else "Hindi"
                getSharedPreferences("live_trans_prefs", Context.MODE_PRIVATE)
                    .edit().putString("target_lang", currentLang).apply()
                restartTranslator()
            }
        }
        topBar.addView(btnLang)

        val btnPause = Button(this).apply {
            text = "Pause"
            textSize = 11f
            setOnClickListener {
                if (!isPaused) {
                    isPaused = true
                    text = "Start"
                    liveClient?.stop()
                    statusText?.text = "Paused"
                } else {
                    isPaused = false
                    text = "Pause"
                    startTranslator()
                }
            }
        }
        topBar.addView(btnPause)

        val btnClose = Button(this).apply {
            text = "✕"
            textSize = 12f
            setOnClickListener {
                stopSelf()
            }
        }
        topBar.addView(btnClose)

        container.addView(topBar)

        captionText = TextView(this).apply {
            text = "Listening for English speech..."
            textSize = 17f
            setTextColor(Color.WHITE)
            setPadding(0, 14, 0, 4)
            maxLines = 4
        }
        container.addView(captionText)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 140
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        container.setOnTouchListener(object : View.OnTouchListener {
            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - initialTouchX).toInt()
                        params.y = initialY + (event.rawY - initialTouchY).toInt()
                        windowManager.updateViewLayout(container, params)
                        return true
                    }
                }
                return false
            }
        })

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
            apiKey = apiKey,
            targetLanguage = currentLang,
            modelId = modelId,
            onStatusChange = { status ->
                mainHandler.post { statusText?.text = status }
            },
            onCaptionUpdate = { caption ->
                mainHandler.post { captionText?.text = caption }
            },
            onError = { err ->
                mainHandler.post { statusText?.text = err }
            }
        )
        liveClient?.start()
    }

    private fun restartTranslator() {
        isPaused = false
        startTranslator()
    }

    override fun onDestroy() {
        liveClient?.stop()
        overlayView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
            }
        }
        super.onDestroy()
    }
}
