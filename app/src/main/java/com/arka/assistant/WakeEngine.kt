package com.arka.assistant

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.NoiseSuppressor
import android.os.Handler
import android.os.Looper
import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import org.json.JSONObject
import java.nio.FloatBuffer

/**
 * Always-on "Hey Arka" detector. Reads the microphone in 100 ms chunks, runs the Heed preprocessing
 * (HeedDetector, tested against the reference) and the tiny ONNX model, and calls onWake on the main thread.
 * The detector stops itself after a trigger so the microphone is free for speech recognition.
 */
class WakeEngine(
    private val ctx: Context,
    private val onWake: () -> Unit,
    private val onError: (String) -> Unit,
    private val thresholdProvider: () -> Float,
) {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false
    private var thread: Thread? = null
    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var noise: NoiseSuppressor? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "arka-wake").also { it.start() }
    }

    fun stop() {
        running = false
        val t = thread
        if (t != null && t !== Thread.currentThread()) {
            try { t.join(1000) } catch (_: InterruptedException) {}
        }
        thread = null
    }

    fun release() {
        stop()
        try { session?.close() } catch (_: Exception) {}
        session = null
    }

    @SuppressLint("MissingPermission")
    private fun createRecord(): AudioRecord? {
        val rate = 16000
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val size = maxOf(minBuf, 1600 * 2 * 4)
        for (src in intArrayOf(MediaRecorder.AudioSource.VOICE_RECOGNITION, MediaRecorder.AudioSource.MIC)) {
            val r = AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            if (r.state == AudioRecord.STATE_INITIALIZED) return r
            r.release()
        }
        return null
    }

    private fun infer(mel: FloatArray): Float {
        val e = env ?: return 0f
        val s = session ?: return 0f
        OnnxTensor.createTensor(e, FloatBuffer.wrap(mel), longArrayOf(1, 40, 101)).use { input ->
            s.run(mapOf("mel" to input)).use { res ->
                val v = res.get(0).value
                val logit = when (v) {
                    is FloatArray -> v[0]
                    is Array<*> -> (v[0] as FloatArray)[0]
                    else -> 0f
                }
                return HeedDetector.sigmoid(logit)
            }
        }
    }

    private fun loop() {
        var rec: AudioRecord? = null
        try {
            val meta = JSONObject(ctx.assets.open("arka/wake.json").bufferedReader().use { it.readText() })
            val trig = meta.optJSONObject("trigger")
            val gate = meta.optJSONObject("energy_gate")
            val det = HeedDetector(
                thresholdProvider(),
                maxOf(4, trig?.optInt("consecutive_frames", 2) ?: 2),
                trig?.optDouble("refractory_seconds", 0.7) ?: 0.7,
                gate?.optDouble("rms_threshold_dbfs", -55.0) ?: -55.0,
                gate?.optDouble("voice_band_min_fraction", 0.15) ?: 0.15,
            )
            if (session == null) {
                val e = OrtEnvironment.getEnvironment()
                env = e
                session = e.createSession(ctx.assets.open("arka/wake.onnx").readBytes(), OrtSession.SessionOptions())
            }
            rec = createRecord()
            if (rec == null) { main.post { onError("Could not open the microphone.") }; running = false; return }
            try { if (NoiseSuppressor.isAvailable()) noise = NoiseSuppressor.create(rec.audioSessionId)?.also { it.enabled = true } } catch (_: Throwable) {}
            rec.startRecording()
            val chunk = 1600
            val pcm = ShortArray(chunk)
            val scratch = FloatArray(chunk)
            while (running) {
                var got = 0
                while (got < chunk && running) {
                    val r = rec.read(pcm, got, chunk - got)
                    if (r <= 0) { running = false; break }
                    got += r
                }
                if (got < chunk) break
                det.ingestPcm16(pcm, chunk, scratch)
                if (!det.gatePass()) { det.onGated(); continue }
                val prob = infer(det.computeMel())
                if (det.onProbability(prob, System.nanoTime())) {
                    running = false
                    main.post { onWake() }
                }
            }
        } catch (e: Throwable) {
            running = false
            main.post { onError("Wake word failed: " + (e.message ?: e.javaClass.simpleName)) }
        } finally {
            try { noise?.release() } catch (_: Exception) {}
            noise = null
            try { rec?.stop() } catch (_: Exception) {}
            try { rec?.release() } catch (_: Exception) {}
        }
    }
}
