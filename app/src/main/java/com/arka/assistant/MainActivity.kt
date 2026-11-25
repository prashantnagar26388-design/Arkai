package com.arka.assistant

import android.Manifest
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onStart() { super.onStart(); ChatState.appVisible = true; ListenerService.instance?.refreshBubble() }
    override fun onStop() { ChatState.appVisible = false; ListenerService.instance?.refreshBubble(); super.onStop() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val deepKey = intent?.data?.getQueryParameter("key") ?: ""
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface {
                    var ok by remember { mutableStateOf(Store.key(this@MainActivity).isNotBlank()) }
                    var setup by remember { mutableStateOf(false) }
                    when {
                        !ok -> KeyScreen(deepKey) { ok = true }
                        setup -> SetupScreen { setup = false }
                        else -> ChatScreen { setup = true }
                    }
                }
            }
        }
    }
}

private val PERMS: Array<String> = buildList {
    add(Manifest.permission.RECORD_AUDIO)
    add(Manifest.permission.CALL_PHONE)
    add(Manifest.permission.READ_CONTACTS)
    add(Manifest.permission.SEND_SMS)
    add(Manifest.permission.READ_PHONE_STATE)
    add(Manifest.permission.READ_CALL_LOG)
    add(Manifest.permission.ANSWER_PHONE_CALLS)
    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
fun SetupScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Setup", style = MaterialTheme.typography.headlineSmall)
        Text("Build: ${BuildConfig.BUILD_STAMP} UTC", style = MaterialTheme.typography.bodySmall)
        var previewTts by remember { mutableStateOf<TextToSpeech?>(null) }
        var voices by remember { mutableStateOf<List<Voice>>(emptyList()) }
        var voiceName by remember { mutableStateOf(Store.voiceName(ctx)) }
        var rate by remember { mutableStateOf(Store.speechRate(ctx)) }
        var wakeSound by remember { mutableStateOf(Store.wakeSound(ctx)) }
        DisposableEffect(Unit) {
            var eng: TextToSpeech? = null
            eng = TextToSpeech(ctx) { st ->
                if (st == TextToSpeech.SUCCESS) eng?.let { voices = VoiceStyle.candidates(it).take(8); previewTts = it }
            }
            onDispose { eng?.stop(); eng?.shutdown() }
        }
        Text("Arka's voice", style = MaterialTheme.typography.titleMedium)
        Button(onClick = {
            val t = previewTts
            if (t != null && voices.isNotEmpty()) {
                val idx = voices.indexOfFirst { it.name == voiceName }
                val next = voices[(idx + 1) % voices.size]
                voiceName = next.name
                Store.setVoiceName(ctx, next.name)
                t.setVoice(next)
                t.setSpeechRate(Store.speechRate(ctx))
                t.speak("Hi, I am Arka. How do I sound?", TextToSpeech.QUEUE_FLUSH, null, "demo")
            }
        }, modifier = Modifier.fillMaxWidth()) { Text("Try the next voice") }
        Text("Current: " + (if (voiceName.isBlank()) "automatic (best available)" else voiceName))
        Text("Speaking speed: " + String.format("%.2f", rate))
        Slider(value = rate, onValueChange = { rate = it; Store.setSpeechRate(ctx, it) }, valueRange = 0.8f..1.3f)
        Text("For the most natural voice, install Google's \"Speech Services\" voices (Settings > Text-to-speech output). Switch \"Hey Arka\" off and on after changing the voice.")
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Soft beep when Arka wakes", modifier = Modifier.weight(1f))
            Switch(checked = wakeSound, onCheckedChange = { wakeSound = it; Store.setWakeSound(ctx, it) })
        }
        var thr by remember { mutableStateOf(Store.wakeThreshold(ctx)) }
        Text("Wake word strictness: " + String.format("%.2f", thr))
        Text("Higher = fewer false wakes (you must say \"Hey Arka\" clearly). Lower = wakes easier. Switch \"Hey Arka\" off and on after changing.")
        Slider(value = thr, onValueChange = { thr = it; Store.setWakeThreshold(ctx, it) }, valueRange = 0.60f..0.95f)
        Text("Tap each button once and allow. These let Arka call, message, change brightness and wake up by voice.")
        var proactive by remember { mutableStateOf(Store.proactive(ctx)) }
        var announce by remember { mutableStateOf(Store.announceMessages(ctx)) }
        var briefOn by remember { mutableStateOf(Store.briefOn(ctx)) }
        var bubbleOn by remember { mutableStateOf(Store.bubbleOn(ctx)) }
        var pausePlay by remember { mutableStateOf(Store.pauseWhilePlaying(ctx)) }
        var briefTime by remember { mutableStateOf(String.format("%02d:%02d", Store.briefHour(ctx), Store.briefMinute(ctx))) }
        Text("Arka speaks first", style = MaterialTheme.typography.titleMedium)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Battery warnings and friendly tips", modifier = Modifier.weight(1f))
            Switch(checked = proactive, onCheckedChange = { proactive = it; Store.setProactive(ctx, it) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Read new messages aloud (WhatsApp, SMS). Needs step 5. Quiet from 11 pm to 7 am.", modifier = Modifier.weight(1f))
            Switch(checked = announce, onCheckedChange = { announce = it; Store.setAnnounceMessages(ctx, it) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Do not react to \"Hey Arka\" or talk while music or a call is playing (use the floating ball instead)", modifier = Modifier.weight(1f))
            Switch(checked = pausePlay, onCheckedChange = { pausePlay = it; Store.setPauseWhilePlaying(ctx, it) })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Floating ball: tap it on any screen to talk to Arka (needs \"Display over other apps\")", modifier = Modifier.weight(1f))
            Switch(checked = bubbleOn, onCheckedChange = { bubbleOn = it; Store.setBubbleOn(ctx, it); ListenerService.instance?.refreshBubble() })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Good-morning brief (date, news, ideas for your day)", modifier = Modifier.weight(1f))
            Switch(checked = briefOn, onCheckedChange = { briefOn = it; Store.setBriefOn(ctx, it); Brief.schedule(ctx) })
        }
        OutlinedButton(onClick = {
            TimePickerDialog(ctx, { _, h, m ->
                Store.setBriefTime(ctx, h, m)
                briefTime = String.format("%02d:%02d", h, m)
                Brief.schedule(ctx)
            }, Store.briefHour(ctx), Store.briefMinute(ctx), false).show()
        }, modifier = Modifier.fillMaxWidth()) { Text("Brief time: " + briefTime) }
        Button(onClick = { permLauncher.launch(PERMS) }, modifier = Modifier.fillMaxWidth()) {
            Text("1. Allow mic, phone, contacts, SMS")
        }
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
        }, modifier = Modifier.fillMaxWidth()) { Text("2. Allow display over other apps") }
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName)))
        }, modifier = Modifier.fillMaxWidth()) { Text("3. Allow changing brightness") }
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName)))
        }, modifier = Modifier.fillMaxWidth()) { Text("4. Stop battery saver from killing Arka") }
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }, modifier = Modifier.fillMaxWidth()) { Text("5. Let Arka read your notifications (WhatsApp etc.)") }
        Button(onClick = {
            ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }, modifier = Modifier.fillMaxWidth()) { Text("6. Let Arka see your screen (\"what is this?\")") }
        Text("Turn on \"Arka screen helper\". Android 13+: if the switch is grey, open Settings > Apps > Arka > menu (3 dots) > Allow restricted settings, then try again. Arka looks only when you ask, skips password fields and banking apps. The same restricted-settings step applies to notification access (step 5).")
        Text("On Oppo, Vivo, Xiaomi, Realme: also open phone Settings > Apps > Arka and turn on Auto-start, and lock Arka in the recent apps screen.")
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@Composable
fun ChatScreen(openSetup: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val messages = ChatState.messages
    var input by remember { mutableStateOf("") }
    var thinking by remember { mutableStateOf(false) }
    var voiceOn by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()

    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        var engine: TextToSpeech? = null
        engine = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) engine?.let { VoiceStyle.apply(context.applicationContext, it) }
        }
        engine?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) { ChatState.orb = OrbState.SPEAKING }
            override fun onDone(utteranceId: String?) { ChatState.orb = OrbState.IDLE }
            @Suppress("OVERRIDE_DEPRECATION")
            override fun onError(utteranceId: String?) { ChatState.orb = OrbState.IDLE }
        })
        tts = engine
        onDispose { engine.stop(); engine.shutdown() }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || thinking) return
        input = ""
        messages.add(Msg("user", t))
        thinking = true
        ChatState.orb = OrbState.THINKING
        scope.launch {
            val p = Brain.ask(context, messages.toList())
            val notes = p.actions.mapNotNull { Actions.run(context.applicationContext, it) }
            val shown = (listOf(p.speech) + notes).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Done." }
            messages.add(Msg("assistant", shown, p.raw))
            thinking = false
            if (voiceOn) tts?.speak(shown, TextToSpeech.QUEUE_FLUSH, null, "arka") else ChatState.orb = OrbState.IDLE
        }
    }

    val voice = remember { VoiceInput(context) }
    DisposableEffect(Unit) { onDispose { voice.stop() } }

    fun talk() {
        tts?.stop()
        ChatState.orb = OrbState.LISTENING
        ChatState.caption = ""
        voice.listen({ part -> ChatState.caption = part }) { text ->
            ChatState.caption = ""
            if (text.isNullOrBlank()) ChatState.orb = OrbState.IDLE else send(text)
        }
    }

    val talkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) talk()
    }
    fun tapToTalk() {
        val has = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (has) talk() else talkPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ListenerService.start(context)
    }

    LaunchedEffect(messages.size) { listState.animateScrollToItem(messages.lastIndex) }

    // A friendly check-in when the app is opened (at most once every 6 hours).
    LaunchedEffect(Unit) {
        if (Store.key(context).isNotBlank() && System.currentTimeMillis() - Store.lastGreet(context) > 6 * 3600_000L) {
            Store.setLastGreet(context, System.currentTimeMillis())
            ChatState.orb = OrbState.THINKING
            val hidden = Msg("user", "(Note from the phone, not from the user: the app was just opened. Greet them like a close friend in one or two short sentences using the time and battery in PHONE NOW, and maybe suggest something. Do not mention this note.)")
            val p = Brain.ask(context, messages.toList() + hidden)
            if (Brain.lastOk && p.speech.isNotBlank()) {
                messages.add(Msg("assistant", p.speech, p.raw))
                if (voiceOn) { delay(1200); tts?.speak(p.speech, TextToSpeech.QUEUE_FLUSH, null, "arka") } else ChatState.orb = OrbState.IDLE
            } else ChatState.orb = OrbState.IDLE
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Arka", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = openSetup) { Icon(Icons.Filled.Settings, "Setup") }
        }
        AndroidView(
            factory = { OrbView(it) },
            update = { it.state = ChatState.orb; it.caption = ChatState.caption },
            modifier = Modifier.fillMaxWidth().height(190.dp).clickable { tapToTalk() }
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hey Arka (always listening)", modifier = Modifier.weight(1f))
            Switch(checked = ChatState.listening, onCheckedChange = { on ->
                if (on) {
                    val has = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    if (has) ListenerService.start(context) else micPermission.launch(Manifest.permission.RECORD_AUDIO)
                } else ListenerService.stop(context)
            })
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Voice replies", modifier = Modifier.weight(1f))
            Switch(checked = voiceOn, onCheckedChange = { voiceOn = it; if (!it) tts?.stop() })
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(messages) { m ->
                val mine = m.role == "user"
                Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = if (mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) { Text(m.text, Modifier.padding(12.dp)) }
                }
            }
            if (thinking) item { Text("Arka is thinking...", style = MaterialTheme.typography.bodySmall) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                modifier = Modifier.weight(1f), placeholder = { Text("Talk to Arka") }, maxLines = 4
            )
            IconButton(onClick = { tapToTalk() }) { Icon(Icons.Filled.Mic, "Speak") }
            IconButton(onClick = { send(input) }) { Icon(Icons.Filled.Send, "Send") }
        }
    }
}
