package com.livetranslation.app

import android.content.Context
import android.media.*
import android.media.audiofx.*
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.util.Base64
import okhttp3.*
import okio.ByteString
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs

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
    private var internalRecord: AudioRecord? = null
    private var micRecord: AudioRecord? = null
    private var aec: AcousticEchoCanceler? = null
    private var ns: NoiseSuppressor? = null
    private var agc: AutomaticGainControl? = null
    private var tts: TextToSpeech? = null
    @Volatile private var isTtsReady = false

    @Volatile private var isStreaming = false
    @Volatile private var isSetupDone = false
    private var captureThread: Thread? = null
    private val captionBuffer = StringBuilder()
    private val sentenceBuffer = StringBuilder()

    fun start() {
        if (isStreaming) return
        isSetupDone = false
        captionBuffer.clear()
        sentenceBuffer.clear()
        onStatusChange("Connecting...")

        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val loc = if (targetLanguage.equals("Tamil", ignoreCase = true)) {
                    Locale("ta", "IN")
                } else {
                    Locale("hi", "IN")
                }
                tts?.language = loc
                tts?.setSpeechRate(1.12f)
                tts?.setPitch(1.0f)
                isTtsReady = true
            }
        }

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
                            .put("prefixPaddingMs", 40)
                            .put("silenceDurationMs", 200)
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
                                        "You are a fast simultaneous interpreter for an online course. Immediately translate incoming English speech into short, natural, spoken $targetLanguage phrases. Output ONLY in $targetLanguage."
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

    private fun speakSmooth(rawText: String) {
        val clean = rawText.trim()
        if (clean.isEmpty() || !isTtsReady) return
        val params = Bundle()
        params.putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f)
        params.putInt(TextToSpeech.Engine.KEY_PARAM_STREAM, AudioManager.STREAM_MUSIC)
        tts?.speak(clean, TextToSpeech.QUEUE_ADD, params, "utt_${System.nanoTime()}")
        onStatusChange("Live ($targetLanguage • Speaking)")
    }

    private fun handleMessage(text: String) {
        try {
            val root = JSONObject(text)
            if (root.has("setupComplete")) {
                isSetupDone = true
                startHybridAudioCapture()
                return
            }
            root.optJSONObject("error")?.let {
                onError("API: ${it.optString("message").take(26)}")
                return
            }
            val sc = root.optJSONObject("serverContent") ?: return

            val outTrans = sc.optJSONObject("outputTranscription")?.optString("text") ?: ""
            if (outTrans.isNotEmpty()) {
                sentenceBuffer.append(outTrans)
                val current = sentenceBuffer.toString()
                if (current.contains("।") || current.contains(".") || current.contains("?") || current.contains(",") || current.length >= 32) {
                    speakSmooth(current)
                    sentenceBuffer.clear()
                }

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

            if (sc.optBoolean("turnComplete", false)) {
                if (sentenceBuffer.isNotEmpty()) {
                    speakSmooth(sentenceBuffer.toString())
                    sentenceBuffer.clear()
                }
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

    private fun maxAmplitude(buf: ByteArray, len: Int): Int {
        var peak = 0
        var i = 0
        while (i + 1 < len) {
            val sample = (buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)
            val a = abs(sample)
            if (a > peak) peak = a
            i += 2
        }
        return peak
    }

    private fun startHybridAudioCapture() {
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
                internalRecord = AudioRecord.Builder()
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
                internalRecord?.startRecording()
            }

            micRecord = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                inBuf
            )
            if (micRecord?.state != AudioRecord.STATE_INITIALIZED) {
                micRecord?.release()
                micRecord = AudioRecord(
                    MediaRecorder.AudioSource.MIC,
                    16000,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    inBuf
                )
            }
            val sid = micRecord?.audioSessionId ?: 0
            if (sid != 0) {
                if (AcousticEchoCanceler.isAvailable()) aec = AcousticEchoCanceler.create(sid)?.apply { enabled = true }
                if (NoiseSuppressor.isAvailable()) ns = NoiseSuppressor.create(sid)?.apply { enabled = true }
                if (AutomaticGainControl.isAvailable()) agc = AutomaticGainControl.create(sid)?.apply { enabled = true }
            }
            micRecord?.startRecording()

            isStreaming = true
            onStatusChange("Live ($targetLanguage • Listening)")

            captureThread = Thread {
                val intBuf = ByteArray(1280)
                val micBuf = ByteArray(1280)
                var silentFrames = 0

                while (isStreaming) {
                    var activeBuf: ByteArray? = null
                    var activeLen = 0

                    if (internalRecord != null) {
                        val nInt = internalRecord?.read(intBuf, 0, intBuf.size) ?: -1
                        if (nInt > 0 && maxAmplitude(intBuf, nInt) > 80) {
                            activeBuf = intBuf
                            activeLen = nInt
                            silentFrames = 0
                        } else {
                            silentFrames++
                        }
                    }

                    val nMic = micRecord?.read(micBuf, 0, micBuf.size) ?: -1
                    if (activeBuf == null && nMic > 0 && (internalRecord == null || silentFrames > 15)) {
                        activeBuf = micBuf
                        activeLen = nMic
                    }

                    if (activeBuf != null && activeLen > 0 && isSetupDone) {
                        var i = 0
                        while (i + 1 < activeLen) {
                            val sample = (activeBuf[i + 1].toInt() shl 8) or (activeBuf[i].toInt() and 0xFF)
                            val boosted = (sample * 1.8f).toInt().coerceIn(-32768, 32767)
                            activeBuf[i] = (boosted and 0xFF).toByte()
                            activeBuf[i + 1] = ((boosted shr 8) and 0xFF).toByte()
                            i += 2
                        }
                        val b64 = Base64.encodeToString(activeBuf, 0, activeLen, Base64.NO_WRAP)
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
        sentenceBuffer.clear()
        try {
            captureThread?.interrupt()
            tts?.stop()
            tts?.shutdown()
            aec?.release()
            ns?.release()
            agc?.release()
            internalRecord?.stop()
            internalRecord?.release()
            micRecord?.stop()
            micRecord?.release()
            webSocket?.close(1000, "Stop")
        } catch (_: Exception) {}
        tts = null
        aec = null
        ns = null
        agc = null
        internalRecord = null
        micRecord = null
        webSocket = null
    }
}
