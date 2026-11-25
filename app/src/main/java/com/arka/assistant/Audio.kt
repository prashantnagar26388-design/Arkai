package com.arka.assistant

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import java.util.Locale

object Quiet {
    private val main = Handler(Looper.getMainLooper())

    /** Silences the system "listening" ding of the speech recognizer for a moment (only streams that were not already muted). */
    fun earcons(ctx: Context, ms: Long = 900) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val muted = ArrayList<Int>()
        for (s in intArrayOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_SYSTEM, AudioManager.STREAM_NOTIFICATION)) {
            try {
                if (!am.isStreamMute(s)) {
                    am.adjustStreamVolume(s, AudioManager.ADJUST_MUTE, 0)
                    muted.add(s)
                }
            } catch (_: Throwable) {}
        }
        main.postDelayed({
            for (s in muted) try { am.adjustStreamVolume(s, AudioManager.ADJUST_UNMUTE, 0) } catch (_: Throwable) {}
        }, ms)
    }
}

object VoiceStyle {
    private fun score(v: Voice): Int {
        var s = v.quality
        if (v.locale.country == "IN") s += 300
        if (v.name.contains("network", ignoreCase = true)) s += 200   // network voices are usually the natural-sounding ones
        return s
    }

    fun candidates(tts: TextToSpeech): List<Voice> {
        val all = try { tts.voices?.toList() ?: emptyList() } catch (_: Exception) { emptyList() }
        return all.filter { it.locale.language == "en" && it.features?.contains("notInstalled") != true }
            .sortedByDescending { score(it) }
    }

    /** Picks the voice saved in Setup, otherwise the best English voice, and sets the speaking speed. */
    fun apply(ctx: Context, tts: TextToSpeech) {
        try {
            val list = candidates(tts)
            val saved = Store.voiceName(ctx)
            val v = list.firstOrNull { it.name == saved } ?: list.firstOrNull()
            if (v != null) tts.setVoice(v) else tts.setLanguage(Locale("en", "IN"))
            tts.setSpeechRate(Store.speechRate(ctx))
            tts.setPitch(1.0f)
        } catch (_: Exception) {
            tts.setLanguage(Locale("en", "IN"))
        }
    }
}
