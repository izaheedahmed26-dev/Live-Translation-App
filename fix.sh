python3 -c '
p = "app/src/main/java/com/livetranslation/app/GeminiLiveClient.kt"
s = open(p).read()
i = s.find("    fun stop()")
if i != -1:
    s = s[:i]
s = s.rstrip()
if s.endswith("}"):
    s = s[:-1].rstrip()
s += """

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
"""
open(p, "w").write(s)
' && git add . && git commit -m "Fix stop function" && git push
