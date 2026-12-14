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
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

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
                val vadConfig = JSONObject()
                    .put("activityHandling", "NO_INTERRUPTION")
                    .put(
                        "automaticActivityDetection",
                        JSONObject()
                            .put("disabled", false)
                            .put("startOfSpeechSensitivity", "START_SENSITIVITY_HIGH")
                            .put("endOfSpeechSensitivity", "END_SENSITIVITY_HIGH")
                            .put("prefixPaddingMs", 50)
                            .put("silenceDurationMs", 240)
                    )

                val setup = JSONObject().put(
                    "setup",
                    JSONObject()
                        .put("model", cleanModel)
                        .put(
                            "generationConfig",
                            JSONObject()
                                .put("responseModalities", JSONArray().put("AUDIO"))
                                .put("temperature", 0.2)
                        )
                        .put("realtimeInputConfig", vadConfig)
                        .put("outputAudioTranscription", JSONObject())
                        .put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "You are a fast simultaneous voice interpreter for an online course. Immediately translate incoming English speech into short, natural, spoken $targetLanguage. Speak ONLY in $targetLanguage."
                                    )
                                )
                            )
                        )
                )
                ws.send(setup.toString())
            }

            override fun onMessage(ws: WebSocket, text: String) = handleMessage(text)
            override fun onMessage(ws: WebSocket, bytes: ByteString) = handleMessage(bytes.utf8())
            override fun onClosing(ws: WebSocket, code: Int, reason: String) = onError("Closing($code): ${reason.take(24)}")
            override fun onFailure(ws: WebSocket, t: Throwable, res: Response?) {
                onError("Net: ${t.message?.take(25) ?: "Fail"}")
                stop()
            }
            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                onError("Closed($code): ${reason.take(24)}")
                stop()
            }
        })
    }

    private fun handleMessage(text: String) {
        try {
            val root = JSONObject(text)
            if (root.has("setupComplete")) {
                isSetupDone = true
                initAudioPlayback()
                startAudioCapture()
                return
            }
            root.optJSONObject("error")?.let {
                onError("API: ${it.optString("message").take(26)}")
                return
            }
            val sc = root.optJSONObject("serverContent") ?: return

            val outTrans = sc.optJSONObject("outputTranscription")?.optString("text") ?: ""
            if (outTrans.isNotEmpty()) {
                val displayText = if (targetLanguage.equals("Hindi", ignoreCase = true)) {
                    devanagariToRoman(outTrans)
                } else {
                    outTrans
                }
                if (captionBuffer.length > 260) {
                    captionBuffer.delete(0, captionBuffer.length - 180)
                }
                captionBuffer.append(displayText)
                onCaptionUpdate(captionBuffer.toString().trim())
            }

            val parts = sc.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val mime = inlineData.optString("mimeType")
                    val b64 = inlineData.optString("data")
                    if (mime.contains("audio") && b64.isNotEmpty()) {
                        val pcm = Base64.decode(b64, Base64.DEFAULT)
                        if (pcm.isNotEmpty()) {
                            audioOutQueue.offer(pcm)
                            onStatusChange("Live ($targetLanguage • Speaking)")
                        }
                    }
                }
            }

            if (sc.optBoolean("turnComplete", false)) {
                captionBuffer.append(" ")
                onStatusChange("Live ($targetLanguage • Listening)")
            }
        } catch (_: Exception) {}
    }

    private fun devanagariToRoman(input: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < input.length) {
            val c = input[i]
            val next = if (i + 1 < input.length) input[i + 1] else '\u0000'
            val cons = when (c) {
                'क' -> "k"; 'ख' -> "kh"; 'ग' -> "g"; 'घ' -> "gh"; 'ङ' -> "ng"
                'च' -> "ch"; 'छ' -> "chh"; 'ज' -> "j"; 'झ' -> "jh"; 'ञ' -> "ny"
                'ट' -> "t"; 'ठ' -> "th"; 'ड' -> "d"; 'ढ' -> "dh"; 'ण' -> "n"
                'त' -> "t"; 'थ' -> "th"; 'द' -> "d"; 'ध' -> "dh"; 'न' -> "n"
                'प' -> "p"; 'फ' -> "ph"; 'ब' -> "b"; 'भ' -> "bh"; 'म' -> "m"
                'य' -> "y"; 'र' -> "r"; 'ल' -> "l"; 'व' -> "v"; 'श' -> "sh"
                'ष' -> "sh"; 'स' -> "s"; 'ह' -> "h"; '\u095C' -> "r"; '\u095D' -> "rh"
                else -> null
            }
            if (cons != null) {
                sb.append(cons)
                when (next) {
                    '्' -> { i += 2; continue }
                    'ा' -> { sb.append("aa"); i += 2; continue }
                    'ि' -> { sb.append("i"); i += 2; continue }
                    'ी' -> { sb.append("ee"); i += 2; continue }
                    'ु' -> { sb.append("u"); i += 2; continue }
                    'ू' -> { sb.append("oo"); i += 2; continue }
                    'े' -> { sb.append("e"); i += 2; continue }
                    'ै' -> { sb.append("ai"); i += 2; continue }
                    'ो' -> { sb.append("o"); i += 2; continue }
                    'ौ' -> { sb.append("au"); i += 2; continue }
                    'ृ' -> { sb.append("ri"); i += 2; continue }
                    '़' -> { i += 2; continue }
                    else -> {
                        if (next != ' ' && next != '\u0000' && next != '।' && next != ',') sb.append("a")
                        i++; continue
                    }
                }
            }
            val indep = when (c) {
                'अ' -> "a"; 'आ' -> "aa"; 'इ' -> "i"; 'ई' -> "ee"; 'उ' -> "u"; 'ऊ' -> "oo"
                'ए' -> "e"; 'ऐ' -> "ai"; 'ओ' -> "o"; 'औ' -> "au"
                'ं', 'ँ' -> "n"; 'ः' -> "h"; '।' -> "."; '़' -> ""
                else -> c.toString()
            }
            sb.append(indep)
            i++
        }
        return sb.toString()
    }

    private fun initAudioPlayback() {
        val outBuf = maxOf(
            AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 4,
            9600
        )
        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(24000)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(outBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        audioTrack?.setVolume(1.0f)
        audioTrack?.play()

        playbackThread = Thread {
            while (isStreaming) {
                try {
                    val chunk = audioOutQueue.poll(100, TimeUnit.MILLISECONDS) ?: continue
                    audioTrack?.write(chunk, 0, chunk.size)
                } catch (_: InterruptedException) {
                    break
                } catch (_: Exception) {}
            }
        }.apply { start() }
    }

    private fun startAudioCapture() {
        val inBuf = maxOf(
            AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2,
            3200
        )
        try {
            if (mediaProjection != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val cfg = AudioPlaybackCaptureConfiguration.Builder(mediaProjection)
                    .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                    .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                    .build()
                audioRecord = AudioRecord.Builder()
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(16000)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(inBuf)
                    .setAudioPlaybackCaptureConfig(cfg)
                    .build()
            } else {
                audioRecord = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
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
                val sid = audioRecord?.audioSessionId ?: 0
                if (sid != 0) {
                    if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(sid)?.apply { enabled = true }
                    if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(sid)?.apply { enabled = true }
                    if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(sid)?.apply { enabled = true }
                }
            }
            audioRecord?.startRecording()
            isStreaming = true
            onStatusChange("Live ($targetLanguage • Listening)")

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
                        webSocket?.send(
                            JSONObject().put(
                                "realtimeInput",
                                JSONObject().put(
                                    "audio",
                                    JSONObject()
                                        .put("mimeType", "audio/pcm;rate=16000")
                                        .put("data", b64)
                                )
                            ).toString()
                        )
                    }
                }
            }.apply { start() }
        } catch (_: Exception) {
            onError("Audio capture error")
            stop()
        }
    }

    fun stop() {
        isStreaming = false
        isSetupDone = false
        audioOutQueue.clear()
        try {
            captureThread?.interrupt()
            playbackThread?.interrupt()
            aec?.release()
            ns?.release()
            agc?.release()
            audioRecord?.stop()
            audioRecord?.release()
            audioTrack?.stop()
            audioTrack?.release()
            webSocket?.close(1000, "Stop")
        } catch (_: Exception) {}
        aec = null
        ns = null
        agc = null
        audioRecord = null
        audioTrack = null
        webSocket = null
    }
}
