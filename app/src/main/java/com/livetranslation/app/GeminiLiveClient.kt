package com.livetranslation.app

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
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
    private var audioTrack: AudioTrack? = null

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
                val setup = JSONObject().put(
                    "setup",
                    JSONObject()
                        .put("model", cleanModel)
                        .put(
                            "generationConfig",
                            JSONObject()
                                .put("responseModalities", JSONArray().put("AUDIO"))
                                .put("temperature", 0.2)
                                .put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                        )
                        .put("outputAudioTranscription", JSONObject())
                        .put(
                            "systemInstruction",
                            JSONObject().put(
                                "parts",
                                JSONArray().put(
                                    JSONObject().put(
                                        "text",
                                        "You are a simultaneous voice translator. Translate incoming English speech immediately into natural, clear spoken $targetLanguage. Speak ONLY the $targetLanguage translation—never speak English, never explain."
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

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                onError("Closing($code): ${reason.take(24)}")
            }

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
                initAudioTrack()
                startAudio()
                return
            }

            root.optJSONObject("error")?.let {
                onError("API: ${it.optString("message").take(26)}")
                return
            }

            val serverContent = root.optJSONObject("serverContent") ?: return

            // Sirf asli translated voice ka text (thinking text ignore hoga)
            val outTrans = serverContent.optJSONObject("outputTranscription")?.optString("text") ?: ""
            if (outTrans.isNotEmpty()) {
                appendCaption(outTrans)
            }

            // Translated voice (24kHz PCM audio) speaker par play karein
            val parts = serverContent.optJSONObject("modelTurn")?.optJSONArray("parts")
            if (parts != null) {
                for (i in 0 until parts.length()) {
                    val inlineData = parts.optJSONObject(i)?.optJSONObject("inlineData") ?: continue
                    val mime = inlineData.optString("mimeType")
                    val b64Audio = inlineData.optString("data")
                    if (mime.startsWith("audio/pcm") && b64Audio.isNotEmpty()) {
                        val pcmBytes = Base64.decode(b64Audio, Base64.DEFAULT)
                        audioTrack?.write(pcmBytes, 0, pcmBytes.size)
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

    private fun appendCaption(chunk: String) {
        if (captionBuffer.length > 260) {
            captionBuffer.delete(0, captionBuffer.length - 180)
        }
        captionBuffer.append(chunk)
        onCaptionUpdate(captionBuffer.toString().trim())
    }

    private fun initAudioTrack() {
        val outBuf = maxOf(
            AudioTrack.getMinBufferSize(24000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2,
            4800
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
        audioTrack?.play()
    }

    private fun startAudio() {
        val inBuf = maxOf(
            AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT) * 2,
            3200
        )
        try {
            audioRecord = AudioRecord(
                MediaRecorder.AudioSource.MIC,
                16000,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                inBuf
            )
            audioRecord?.startRecording()
            isStreaming = true
            onStatusChange("Live ($targetLanguage)")

            captureThread = Thread {
                val buf = ByteArray(1600) // ~50ms audio per chunk
                var chunksSent = 0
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
                                "audio",
                                JSONObject()
                                    .put("mimeType", "audio/pcm;rate=16000")
                                    .put("data", b64)
                            )
                        )
                        webSocket?.send(msg.toString())

                        // Har ~3.5 second mein flush taaki bina 2 min ruke turant voice + text aaye
                        chunksSent++
                        if (chunksSent >= 70) {
                            chunksSent = 0
                            webSocket?.send(
                                JSONObject().put(
                                    "realtimeInput",
                                    JSONObject().put("audioStreamEnd", true)
                                ).toString()
                            )
                        }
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
            audioTrack?.stop()
            audioTrack?.release()
            webSocket?.close(1000, "Stop")
        } catch (_: Exception) {
        }
        audioRecord = null
        audioTrack = null
        webSocket = null
    }
}
