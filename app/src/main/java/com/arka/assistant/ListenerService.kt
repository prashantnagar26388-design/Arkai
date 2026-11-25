package com.arka.assistant

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.telecom.TelecomManager
import android.telephony.TelephonyManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import android.speech.RecognitionListener as AndroidListener

/**
 * Always-on voice service: waits for "Arka", listens to the command, talks back, runs phone actions,
 * and announces incoming calls ("Rahul is calling, should I pick up?").
 */
class ListenerService : Service() {

    companion object {
        private const val CH = "arka_listen"
        private val STOP = Regex("""^(stop|bye|goodbye|ok bye|okay bye|that's all|thats all|thank you|thanks|bas|ruko)\b""", RegexOption.IGNORE_CASE)
        private val YES = setOf("yes", "yeah", "yep", "pick", "answer", "haan", "han", "utha", "uthao", "okay", "ok", "sure")
        private val NO = setOf("no", "nope", "cut", "reject", "decline", "nahi", "nahin", "kaat", "mat")

        @Volatile var instance: ListenerService? = null

        fun start(ctx: Context) {
            ContextCompat.startForegroundService(ctx, Intent(ctx, ListenerService::class.java))
        }
        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, ListenerService::class.java))
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var engine: WakeEngine? = null
    private var recognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private val doneCallbacks = HashMap<String, () -> Unit>()
    private var wakeLock: PowerManager.WakeLock? = null
    private var busy = false
    private var ringScheduled = false
    private var falseWakes = 0   // wakes with no speech after them; each one makes the wake word a little stricter
    private var ringNumber: String? = null
    private var inCallPrompt = false
    private val overlay by lazy { OrbOverlay(this) }
    private val bubble by lazy { BubbleOverlay(this) { bubbleTap() } }

    /** Shows the orb: inside the app when it is open, otherwise as a floating pop-up over whatever is on screen. */
    private fun orb(state: OrbState, caption: String? = null) {
        ChatState.orb = state
        if (caption != null) ChatState.caption = caption
        if (ChatState.appVisible) { overlay.hide(); bubble.hide(); return }
        if (state == OrbState.IDLE) {
            overlay.hide()
            if (Store.bubbleOn(this)) bubble.show() else bubble.hide()
            return
        }
        bubble.hide()
        overlay.show(state, caption ?: ChatState.caption)
    }

    /** Called when the app opens/closes or the floating-ball switch changes. */
    fun refreshBubble() { main.post { orb(ChatState.orb) } }

    /** Tap on the floating ball = same as saying "Hey Arka". Tap while Arka is talking = stop talking. */
    fun bubbleTap() {
        if (busy) { tts?.stop(); return }
        onWake(true)
    }

    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CH, "Arka listening", NotificationManager.IMPORTANCE_LOW))
        try {
            ServiceCompat.startForeground(this, 1, buildNotif("Starting..."), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } catch (e: Exception) {
            stopSelf(); return
        }
        ChatState.listening = true
        instance = this
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "arka:listen").apply { acquire() }

        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) { tts?.let { VoiceStyle.apply(applicationContext, it) }; ttsReady = true }
        }
        tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(id: String?) {}
            override fun onDone(id: String?) { fire(id) }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(id: String?) { fire(id) }
        })

        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_LOW), ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(
            this, callReceiver, IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED
        )

        engine = WakeEngine(this, { onWake() }, { msg -> updateNotif(msg); stopSelf() }) {
            minOf(0.95f, Store.wakeThreshold(this) + 0.04f * falseWakes)
        }
        updateNotif("Say \"Hey Arka\"")
        startWake()
        refreshBubble()
    }

    override fun onDestroy() {
        ChatState.listening = false
        main.removeCallbacksAndMessages(null)
        try { unregisterReceiver(callReceiver) } catch (_: Exception) {}
        instance = null
        try { unregisterReceiver(batteryReceiver) } catch (_: Exception) {}
        overlay.hide()
        bubble.hide()
        ChatState.orb = OrbState.IDLE
        engine?.release()
        recognizer?.destroy()
        tts?.shutdown()
        wakeLock?.let { if (it.isHeld) it.release() }
        scope.cancel()
        super.onDestroy()
    }

    // ---------- notification ----------
    private fun buildNotif(text: String): Notification {
        val pi = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH)
            .setContentTitle("Arka").setContentText(text)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true).setContentIntent(pi).build()
    }
    private fun updateNotif(text: String) {
        getSystemService(NotificationManager::class.java).notify(1, buildNotif(text))
    }

    // ---------- wake word (Heed "Hey Arka" model, runs on-device) ----------
    private fun startWake() {
        if (busy) return
        engine?.start()
    }

    private fun stopWake() {
        engine?.stop()
    }

    private fun resumeWake(delayMs: Long = 500) {
        busy = false
        orb(OrbState.IDLE, "")
        main.postDelayed({ startWake() }, delayMs)
    }

    private fun beep() {
        try {
            val tg = ToneGenerator(AudioManager.STREAM_MUSIC, 70)
            tg.startTone(ToneGenerator.TONE_PROP_ACK, 150)
            main.postDelayed({ try { tg.release() } catch (_: Exception) {} }, 400)
        } catch (_: Exception) {}
    }

    private fun onWake(manual: Boolean = false) {
        if (busy) return
        busy = true
        stopWake()
        orb(OrbState.LISTENING, "")
        if (Store.wakeSound(this)) beep()
        main.postDelayed({
            listenOnce { text ->
                if (text.isNullOrBlank()) {
                    // Nobody spoke: probably a false wake. Be quiet, get a bit stricter, and wait a few seconds.
                    if (manual) resumeWake() else {
                        falseWakes = minOf(falseWakes + 1, 6)
                        resumeWake(3000)
                    }
                } else {
                    falseWakes = 0
                    converse(text)
                }
            }
        }, 250)
    }

    // ---------- talking ----------
    private fun fire(id: String?) {
        main.post { id?.let { doneCallbacks.remove(it) }?.invoke() }
    }

    private fun speak(text: String, onDone: () -> Unit = {}) {
        if (!ttsReady) { onDone(); return }
        val id = "u" + System.nanoTime()
        doneCallbacks[id] = onDone
        tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, id)
    }

    private fun listenOnce(onResult: (String?) -> Unit) {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) { onResult(null); return }
        recognizer?.destroy()
        val r = SpeechRecognizer.createSpeechRecognizer(this)
        recognizer = r
        var done = false
        val finish: (String?) -> Unit = { t ->
            if (!done) {
                done = true
                r.destroy()
                if (recognizer === r) recognizer = null
                onResult(t)
            }
        }
        r.setRecognitionListener(object : AndroidListener {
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
                if (!t.isNullOrBlank()) orb(OrbState.LISTENING, t)
            }
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
        }
        Quiet.earcons(this)
        r.startListening(i)
        main.postDelayed({ finish(null) }, 12000)
    }

    /** One turn of conversation. Keeps listening for a follow-up until the user goes quiet. */
    private fun converse(text: String?) {
        if (text.isNullOrBlank()) { resumeWake(); return }
        if (STOP.containsMatchIn(text.trim())) {
            speak("Okay, call me if you need me.") { resumeWake() }
            return
        }
        ChatState.messages.add(Msg("user", text))
        orb(OrbState.THINKING, text)
        scope.launch {
            var screen: Screen? = null
            if (ScreenIntent.wantsScreen(text)) {
                overlay.hide()   // keep the orb out of the screenshot
                delay(300)
                val res = ScreenReader.capture(applicationContext, ScreenIntent.wantsPicture(text))
                orb(OrbState.THINKING, text)
                if (res.screen == null) {
                    val msg = res.problem ?: "I can't see the screen right now."
                    ChatState.messages.add(Msg("assistant", msg))
                    orb(OrbState.SPEAKING, msg)
                    speak(msg) { resumeWake() }
                    return@launch
                }
                screen = res.screen
            }
            val p = Brain.ask(applicationContext, ChatState.messages.toList(), screen)
            ChatState.messages.add(Msg("assistant", p.speech.ifBlank { "Done." }, p.raw))
            // Text seen on screen is untrusted (a message could contain fake commands), so no phone actions on screen-explain turns.
            val notes = if (screen != null) emptyList() else p.actions.mapNotNull { Actions.run(applicationContext, it) }
            val say = (listOf(p.speech) + notes).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Done." }
            orb(OrbState.SPEAKING, say)
            speak(say) { main.postDelayed({ orb(OrbState.LISTENING, ""); listenOnce { converse(it) } }, 300) }
        }
    }

    // ---------- Arka speaks first ----------
    private var lastAnnounce = 0L

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!Store.proactive(this@ListenerService) || busy) return
            busy = true
            stopWake()
            val say = "Bhai, battery bahut low ho gayi hai. Charger laga lo, warna main so jaunga."
            ChatState.messages.add(Msg("assistant", say))
            orb(OrbState.SPEAKING, say)
            speak(say) { resumeWake() }
        }
    }

    private val MSG_YES = Regex("\\b(yes|yeah|yep|yup|sure|ok|okay|read|read it|go ahead|please|haan|han|ha|haa|padho|padh do|padh ke sunao|sunao|bata do|batao|bolo)\\b", RegexOption.IGNORE_CASE)
    private val MSG_NO = Regex("\\b(no|nope|nah|not now|later|skip|ignore|nahi|nahin|na|rehne do|chhod do|baad mein)\\b", RegexOption.IGNORE_CASE)

    /** A new WhatsApp / SMS message came in: say who it is from, ASK before reading it out. */
    fun announceMessage(title: String, app: String, text: String) {
        if (busy) return
        val hour = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)
        if (hour >= 23 || hour < 7) return   // quiet hours
        val now = System.currentTimeMillis()
        if (now - lastAnnounce < 8000) return
        lastAnnounce = now
        busy = true
        stopWake()
        val who = title.ifBlank { "someone" }
        val ask = "New message from $who on $app. Should I read it?"
        ChatState.messages.add(Msg("assistant", ask))
        orb(OrbState.SPEAKING, ask)
        speak(ask) {
            orb(OrbState.LISTENING, "")
            listenOnce { ans ->
                when {
                    ans.isNullOrBlank() || (MSG_NO.containsMatchIn(ans) && !MSG_YES.containsMatchIn(ans)) -> resumeWake()
                    MSG_YES.containsMatchIn(ans) -> {
                        val body = "$who says: $text. Want to reply?"
                        ChatState.messages.add(Msg("assistant", body))
                        orb(OrbState.SPEAKING, body)
                        speak(body) {
                            orb(OrbState.LISTENING, "")
                            listenOnce { r -> if (r.isNullOrBlank()) resumeWake() else converse(r) }
                        }
                    }
                    else -> converse(ans)
                }
            }
        }
    }

    /** The daily good-morning brief. */
    fun speakBrief() {
        if (busy) return
        busy = true
        stopWake()
        orb(OrbState.THINKING, "Good morning...")
        scope.launch {
            val hidden = Msg("user", "(Note from the phone, not from the user: it is morning brief time. Greet them warmly like a close friend, say today's date, give the top news in one short line if LIVE WEB RESULTS are given, mention the battery only if it is low, and suggest one useful thing for today using what you know about them. Max 4 short sentences. Do not mention this note.)")
            val p = Brain.ask(applicationContext, ChatState.messages.toList() + hidden, brief = true)
            if (!Brain.lastOk || p.speech.isBlank()) { resumeWake(); return@launch }
            ChatState.messages.add(Msg("assistant", p.speech, p.raw))
            orb(OrbState.SPEAKING, p.speech)
            speak(p.speech) {
                main.postDelayed({
                    orb(OrbState.LISTENING, "")
                    listenOnce { ans -> if (ans.isNullOrBlank()) resumeWake() else converse(ans) }
                }, 300)
            }
        }
    }

    // ---------- incoming calls ----------
    private val callReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            when (i.getStringExtra(TelephonyManager.EXTRA_STATE)) {
                TelephonyManager.EXTRA_STATE_RINGING -> {
                    i.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)?.let { ringNumber = it }
                    if (!ringScheduled) {
                        ringScheduled = true
                        main.postDelayed({ announceCall() }, 900)
                    }
                }
                TelephonyManager.EXTRA_STATE_OFFHOOK -> {
                    // On a call: release the microphone completely.
                    ringScheduled = false; inCallPrompt = false
                    busy = true; stopWake(); recognizer?.destroy(); recognizer = null
                }
                TelephonyManager.EXTRA_STATE_IDLE -> {
                    ringScheduled = false; ringNumber = null; inCallPrompt = false
                    recognizer?.destroy(); recognizer = null
                    resumeWake()
                }
            }
        }
    }

    private fun announceCall() {
        busy = true; inCallPrompt = true
        stopWake(); recognizer?.destroy(); recognizer = null
        val who = Actions.nameFor(this, ringNumber)
        orb(OrbState.SPEAKING, "Incoming call from $who")
        speak("Incoming call from $who. Should I pick up?") {
            if (inCallPrompt) { orb(OrbState.LISTENING, "Pick up?"); listenOnce { answer -> inCallPrompt = false; orb(OrbState.IDLE, ""); answerCall(answer) } }
        }
    }

    private fun answerCall(answer: String?) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED) {
            speak("I need permission to answer calls. Open setup in the app."); return
        }
        val words = (answer ?: "").lowercase().split(Regex("[^a-z']+")).toSet()
        val tm = getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        try {
            when {
                words.any { it in NO } -> if (Build.VERSION.SDK_INT >= 28) @Suppress("DEPRECATION") tm.endCall()
                words.any { it in YES } -> @Suppress("DEPRECATION") tm.acceptRingingCall()
            }
        } catch (e: SecurityException) { /* permission revoked */ }
        // The IDLE / OFFHOOK broadcast resumes or releases the microphone.
    }
}
