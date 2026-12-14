mkdir -p .github/workflows app/src/main/java/com/livetranslation/app app/src/main/res/values gradle/wrapper

cat << 'EOF' > .github/workflows/build.yml
name: Build Debug APK
on:
  push:
    branches: [ main ]
jobs:
  build:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v4
      - name: Set up JDK 17
        uses: actions/setup-java@v4
        with:
          java-version: '17'
          distribution: 'temurin'
      - name: Setup Gradle
        uses: gradle/actions/setup-gradle@v3
        with:
          gradle-version: '8.4'
      - name: Build Debug APK
        run: gradle assembleDebug --no-daemon
      - name: Upload APK
        uses: actions/upload-artifact@v4
        with:
          name: Live-Translation-APK
          path: app/build/outputs/apk/debug/app-debug.apk
EOF

cat << 'EOF' > settings.gradle.kts
pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}
rootProject.name = "LiveTranslation"
include(":app")
EOF

cat << 'EOF' > build.gradle.kts
plugins {
    id("com.android.application") version "8.2.2" apply false
    id("org.jetbrains.kotlin.android") version "1.9.22" apply false
}
EOF

cat << 'EOF' > gradle.properties
org.gradle.jvmargs=-Xmx2048m -Dfile.encoding=UTF-8
android.useAndroidX=true
kotlin.code.style=official
EOF

cat << 'EOF' > app/build.gradle.kts
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
android {
    namespace = "com.livetranslation.app"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.livetranslation.app"
        minSdk = 26
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }
    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}
dependencies {
    implementation("androidx.core:core-ktx:1.12.0")
    implementation("androidx.appcompat:appcompat:1.6.1")
    implementation("com.google.android.material:material:1.11.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
}
EOF

cat << 'EOF' > app/src/main/res/values/strings.xml
<resources>
    <string name="app_name">Live Translation</string>
</resources>
EOF

cat << 'EOF' > app/src/main/AndroidManifest.xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />

    <application
        android:allowBackup="true"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.MaterialComponents.DayNight.DarkActionBar">
        <activity
            android:name=".MainActivity"
            android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <service
            android:name=".OverlayTranslationService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="microphone" />
    </application>
</manifest>
EOF

cat << 'EOF' > app/src/main/java/com/livetranslation/app/MainActivity.kt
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
EOF

cat << 'EOF' > app/src/main/java/com/livetranslation/app/OverlayTranslationService.kt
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
EOF

cat << 'EOF' > app/src/main/java/com/livetranslation/app/GeminiLiveClient.kt
package com.livetranslation.app

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.util.Base64
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class GeminiLiveClient(
    private val apiKey: String,
    private val targetLanguage: String,
    private val modelId: String = "models/gemini-2.5-flash-native-audio-preview-09-2025",
    private val onStatusChange: (String) -> Unit,
    private val onCaptionUpdate: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null

    @Volatile private var isStreaming = false
    @Volatile private var isSetupDone = false
    private var captureThread: Thread? = null
    private val captionBuffer = StringBuilder()

    fun start() {
        if (isStreaming) return
        isSetupDone = false
        captionBuffer.clear()
        onStatusChange("Connecting...")

        val rawModel = modelId.trim()
        val cleanModel = when {
            rawModel.isEmpty() || rawModel.contains("gemini-4") ->
                "models/gemini-2.5-flash-native-audio-preview-09-2025"
            rawModel.startsWith("models/") -> rawModel
            else -> "models/$rawModel"
        }

        val url =
            "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"

        webSocket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, res: Response) {
                onStatusChange("Setting up...")
                val vadConfig = JSONObject().put(
                    "automaticActivityDetection",
                    JSONObject()
                        .put("disabled", false)
                        .put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                        .put("prefixPaddingMs", 80)
                        .put("silenceDurationMs", 250)
                )
                val setup = JSONObject().put(
                    "setup",
                    JSONObject()
                        .put("model", cleanModel)
                        .put(
                            "generationConfig",
                            JSONObject()
                                .put("responseModalities", JSONArray().put("TEXT"))
                                .put("temperature", 0.2)
                        )
                        .put("realtimeInputConfig", vadConfig)
                        .put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "You are a live subtitle translator. Translate incoming English speech immediately into natural, easy-to-read $targetLanguage text captions only. Output ONLY the $targetLanguage translation—no English, no notes, no formatting."
                                    )
                                )
                            )
                        )
                )
                ws.send(setup.toString())
            }

            override fun onMessage(ws: WebSocket, text: String) {
                handleMessage(text)
            }

            override fun onMessage(ws: WebSocket, bytes: ByteString) {
                handleMessage(bytes.utf8())
            }

            override fun onFailure(ws: WebSocket, t: Throwable, res: Response?) {
                onError("Net: ${t.message?.take(25) ?: "Fail"}")
                stop()
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                onError("Closed($code): ${reason.take(22)}")
                stop()
            }
        })
    }

    private fun handleMessage(text: String) {
        try {
            val root = JSONObject(text)
            if (root.has("setupComplete")) {
                isSetupDone = true
                startAudio()
                return
            }

            root.optJSONObject("error")?.let {
                onError("API: ${it.optString("message").take(26)}")
                return
            }

            val serverContent = root.optJSONObject("serverContent") ?: return
            val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val chunk = parts.optJSONObject(i)?.optString("text") ?: continue
                    if (chunk.isNotEmpty()) {
                        if (captionBuffer.length > 260) {
                            captionBuffer.delete(0, captionBuffer.length - 180)
                        }
                        captionBuffer.append(chunk)
                        onCaptionUpdate(captionBuffer.toString().trim())
                    }
                }
            }

            if (serverContent.optBoolean("turnComplete", false)) {
                captionBuffer.append(" ")
                onStatusChange("Live ($targetLanguage)")
            }
        } catch (_: Exception) {
        }
    }

    private fun startAudio() {
        val inBuf = maxOf(
            AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2,
            3200
        )
        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.UNPROCESSED,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                inBuf
            )
            if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                audioRecord?.release()
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    inBuf
                )
            }
            audioRecord?.startRecording()
            isStreaming = true
            onStatusChange("Live ($targetLanguage)")

            captureThread = Thread {
                val buf = ByteArray(1600)
                while (isStreaming) {
                    val n = audioRecord?.read(buf, 0, buf.size) ?: -1
                    if (n > 0 && isSetupDone) {
                        var i = 0
                        while (i + 1 < n) {
                            val low = buf[i].toInt() and 0xFF
                            val high = buf[i + 1].toInt()
                            val sample = (high shl 8) or low
                            val boosted = (sample * 2.0f).toInt().coerceIn(-32768, 32767)
                            buf[i] = (boosted and 0xFF).toByte()
                            buf[i + 1] = ((boosted shr 8) and 0xFF).toByte()
                            i += 2
                        }

                        val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                        val msg = JSONObject().put(
                            "realtimeInput",
                            JSONObject().put(
                                "mediaChunks",
                                JSONArray().put(
                                    JSONObject()
                                        .put("mimeType", "audio/pcm;rate=16000")
                                        .put("data", b64)
                                )
                            )
                        )
                        webSocket?.send(msg.toString())
                    }
                }
            }.apply { start() }
        } catch (_: SecurityException) {
            onError("Mic denied")
            stop()
        }
    }

    fun stop() {
        isStreaming = false
        isSetupDone = false
        try {
            captureThread?.interrupt()
            audioRecord?.stop()
            audioRecord?.release()
            webSocket?.close(1000, "Stop")
        } catch (_: Exception) {
        }
        audioRecord = null
        webSocket = null
    }
}
EOF

git add . && git commit -m "Build complete Live Translation App" && git push
