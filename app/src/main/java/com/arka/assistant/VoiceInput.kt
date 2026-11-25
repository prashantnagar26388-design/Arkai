package com.arka.assistant

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** In-app microphone: listens without Google's pop-up dialog and reports words live (for the orb caption). */
class VoiceInput(private val ctx: Context) {
    private val main = Handler(Looper.getMainLooper())
    private var rec: SpeechRecognizer? = null

    fun listen(onPartial: (String) -> Unit, onDone: (String?) -> Unit) {
        stop()
        if (!SpeechRecognizer.isRecognitionAvailable(ctx)) { onDone(null); return }
        val r = SpeechRecognizer.createSpeechRecognizer(ctx)
        rec = r
        var done = false
        val finish: (String?) -> Unit = { t ->
            if (!done) {
                done = true
                try { r.destroy() } catch (_: Exception) {}
                if (rec === r) rec = null
                onDone(t)
            }
        }
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onError(error: Int) { finish(null) }
            override fun onResults(results: Bundle?) {
                finish(results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull())
            }
            override fun onPartialResults(partialResults: Bundle?) {
                val t = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (!t.isNullOrBlank()) onPartial(t)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        Quiet.earcons(ctx)
        r.startListening(i)
        main.postDelayed({ finish(null) }, 12000)
    }

    fun stop() {
        rec?.let { try { it.destroy() } catch (_: Exception) {} }
        rec = null
    }
}
