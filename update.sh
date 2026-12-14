cat << 'EOF' > app/src/main/AndroidManifest.xml
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <uses-permission android:name="android.permission.INTERNET" />
    <uses-permission android:name="android.permission.RECORD_AUDIO" />
    <uses-permission android:name="android.permission.SYSTEM_ALERT_WINDOW" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MICROPHONE" />
    <uses-permission android:name="android.permission.FOREGROUND_SERVICE_MEDIA_PROJECTION" />
    <uses-permission android:name="android.permission.POST_NOTIFICATIONS" />
    <application
        android:allowBackup="true"
        android:label="@string/app_name"
        android:supportsRtl="true"
        android:theme="@style/Theme.MaterialComponents.DayNight.DarkActionBar">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
            </intent-filter>
        </activity>
        <service
            android:name=".OverlayTranslationService"
            android:enabled="true"
            android:exported="false"
            android:foregroundServiceType="microphone|mediaProjection" />
    </application>
</manifest>
EOF

cat << 'EOF' > app/src/main/java/com/livetranslation/app/MainActivity.kt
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
EOF
cat << 'EOF' > app/src/main/java/com/livetranslation/app/OverlayTranslationService.kt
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
EOF

cat << 'EOF' > app/src/main/java/com/livetranslation/app/GeminiLiveClient.kt
package com.livetranslation.app

import android.content.Context
import android.media.*
import android.media.audiofx.*
import android.media.projection.MediaProjection
import android.os.Build
import android.util.Base64
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

class GeminiLiveClient(
    private val context: Context,
    private val apiKey: String,
    private val targetLanguage: String,
    private val modelId: String = "models/gemini-2.5-flash-native-audio-preview-09-2025",
    private val mediaProjection: MediaProjection? = null,
    private val forcePhoneSpeakerOutput: Boolean = false,
    private val onStatusChange: (String) -> Unit,
    private val onCaptionUpdate: (String) -> Unit,
    private val onError: (String) -> Unit
) {
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()
    private var webSocket: WebSocket? = null
    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null

    @Volatile private var isStreaming = false
    @Volatile private var isSetupDone = false
    private var captureThread: Thread? = null
    private var playbackThread: Thread? = null
    private val audioOutQueue = LinkedBlockingQueue<ByteArray>()
    private val captionBuffer = StringBuilder()

    fun start() {
        if (isStreaming) return
        isSetupDone = false
        captionBuffer.clear()
        audioOutQueue.clear()
        onStatusChange("Connecting...")

        val rawModel = modelId.trim()
        val cleanModel = when {
            rawModel.isEmpty() || rawModel.contains("gemini-4") -> "models/gemini-2.5-flash-native-audio-preview-09-2025"
            rawModel.startsWith("models/") -> rawModel
            else -> "models/$rawModel"
        }

        val url = "wss://generativelanguage.googleapis.com/ws/google.ai.generativelanguage.v1beta.GenerativeService.BidiGenerateContent?key=$apiKey"
        webSocket = client.newWebSocket(Request.Builder().url(url).build(), object : WebSocketListener() {
            override fun onOpen(ws: WebSocket, res: Response) {
                onStatusChange("Setting up...")
                val vadConfig = JSONObject().put("activityHandling", "NO_INTERRUPTION").put(
                    "automaticActivityDetection",
                    JSONObject().put("disabled", false).put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                        .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH").put("prefixPaddingMs", 50).put("silenceDurationMs", 220)
                )
                val setup = JSONObject().put("setup", JSONObject().put("model", cleanModel)
                    .put("generationConfig", JSONObject().put("responseModalities", JSONArray().put("AUDIO"))
                        .put("temperature", 0.1).put("thinkingConfig", JSONObject().put("thinkingBudget", 0)))
                    .put("realtimeInputConfig", vadConfig)
                    .put("outputAudioTranscription", JSONObject())
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text",
                        "You are a fast simultaneous interpreter for an online course. Translate every English phrase immediately into smooth, natural, concise $targetLanguage as soon as you hear it. Never pause mid-sentence, never repeat yourself, and speak ONLY in $targetLanguage."
                    ))))
                )
                ws.send(setup.toString())
            }
            override fun onMessage(ws: WebSocket, text: String) = handleMessage(text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handleMessage(bytes.utf8())
            override fun onClosing(ws: WebSocket, code: Int, reason: String) = onError("Closing($code): ${reason.take(24)}")
            override fun onFailure(ws: WebSocket, t: Throwable, res: Response?) { onError("Net: ${t.message?.take(25) ?: "Fail"}"); stop() }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) { onError("Closed($code): ${reason.take(24)}"); stop() }
        })
    }

    private fun handleMessage(text: String) {
        try {
            val root = JSONObject(text)
            if (root.has("setupComplete")) {
                isSetupDone = true; initAudioPlayback(); startAudioCapture(); return
            }
            root.optJSONObject("error")?.let { onError("API: ${it.optString("message").take(26)}"); return }
            val sc = root.optJSONObject("serverContent") ?: return
            val outTrans = sc.optJSONObject("outputTranscription")?.optString("text") ?: ""
            if (outTrans.isNotEmpty()) {
                if (captionBuffer.length > 260) captionBuffer.delete(0, captionBuffer.length - 180)
                captionBuffer.append(outTrans)
                onCaptionUpdate(captionBuffer.toString().trim())
            }
            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    if (inlineData.optString("mimeType").startsWith("audio/pcm")) {
                        val b64 = inlineData.optString("data")
                        if (b64.isNotEmpty()) audioOutQueue.offer(Base64.decode(b64, Base64.DEFAULT))
                    }
                }
            }
            if (sc.optBoolean("turnComplete", false)) {
                captionBuffer.append(" ")
                onStatusChange("Live ($targetLanguage • ${if (mediaProjection != null) "Internal" else "BT-Split"})")
            }
        } catch (_: Exception) {}
    }

    private fun initAudioPlayback() {
        val outBuf = maxOf(AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, 4800)
        val usage = if (forcePhoneSpeakerOutput) AudioAttributes.USAGE_ALARM else AudioAttributes.USAGE_MEDIA
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(usage).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(24000).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setBufferSizeInBytes(outBuf).setTransferMode(AudioTrack.MODE_STREAM).build()

        if (forcePhoneSpeakerOutput && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                ?.let { audioTrack?.setPreferredDevice(it) }
        }
        audioTrack?.play()
        playbackThread = Thread {
            while (isStreaming) {
                try {
                    val chunk = audioOutQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                    audioTrack?.write(chunk, 0, chunk.size)
                } catch (_: InterruptedException) { break } catch (_: Exception) {}
            }
        }.apply { start() }
    }

    private fun startAudioCapture() {
        val inBuf = maxOf(AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2, 3200)
        try {
            if (mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cfg = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
                audioRecord = AudioRecord.Builder()
                    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
                    .setBufferSizeInBytes(inBuf).setAudioPlaybackCaptureConfig(cfg).build()
            } else {
                audioRecord = AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inBuf)
                if (audioRecord?.state != AudioRecord.STATE_INITIALIZED) {
                    audioRecord?.release()
                    audioRecord = AudioRecord(MediaRecorder.AudioSource.MIC, 16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, inBuf)
                }
                val sid = audioRecord?.audioSessionId ?: 0
                if (sid != 0) {
                    if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(sid)?.apply { enabled = true }
                    if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(sid)?.apply { enabled = true }
                    if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(sid)?.apply { enabled = true }
                }
            }
            audioRecord?.startRecording()
            isStreaming = true
            onStatusChange("Live ($targetLanguage • ${if (mediaProjection != null) "Internal" else "BT-Split"})")

            captureThread = Thread {
                val buf = ByteArray(1280)
                while (isStreaming) {
                    val n = audioRecord?.read(buf, 0, buf.size) ?: -1
                    if (n > 0 && isSetupDone) {
                        var i = 0
                        while (i + 1 < n) {
                            val sample = (buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)
                            val boosted = (sample * 1.6f).toInt().coerceIn(-32768, 32767)
                            buf[i] = (boosted and 0xFF).toByte()
                            buf[i + 1] = ((boosted shr 8) and 0xFF).toByte()
                            i += 2
                        }
                        val b64 = Base64.encodeToString(buf, 0, n, Base64.NO_WRAP)
                        webSocket?.send(JSONObject().put("realtimeInput", JSONObject().put("audio",
                            JSONObject().put("mimeType", "audio/pcm;rate=16000").put("data", b64))).toString())
                    }
                }
            }.apply { start() }
        } catch (_: Exception) { onError("Audio capture error"); stop() }
    }

    fun stop() {
        isStreaming = false; isSetupDone = false; audioOutQueue.clear()
        try {
            captureThread?.interrupt(); playbackThread?.interrupt()
            aec?.release(); ns?.release(); agc?.release()
            audioRecord?.stop(); audioRecord?.release(); audioTrack?.stop(); audioTrack?.release()
            webSocket?.close(1000, "Stop")
        } catch (_: Exception) {}
        aec = null; ns = null; agc = null; audioRecord = null; audioTrack = null; webSocket = null
    }
}
EOF

git add . && git commit -m "Add Internal Audio and BT Split mode" && git push
