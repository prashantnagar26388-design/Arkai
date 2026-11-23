package com.arka.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.util.Locale

class MainActivity : ComponentActivity() {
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
        var thr by remember { mutableStateOf(Store.wakeThreshold(ctx)) }
        Text("Wake word strictness: " + String.format("%.2f", thr))
        Text("Higher = fewer false wakes (you must say \"Hey Arka\" clearly). Lower = wakes easier. Switch \"Hey Arka\" off and on after changing.")
        Slider(value = thr, onValueChange = { thr = it; Store.setWakeThreshold(ctx, it) }, valueRange = 0.60f..0.95f)
        Text("Tap each button once and allow. These let Arka call, message, change brightness and wake up by voice.")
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
            if (status == TextToSpeech.SUCCESS) engine?.language = Locale("en", "IN")
        }
        tts = engine
        onDispose { engine.stop(); engine.shutdown() }
    }

    fun send(text: String) {
        val t = text.trim()
        if (t.isEmpty() || thinking) return
        input = ""
        messages.add(Msg("user", t))
        thinking = true
        scope.launch {
            val p = Brain.ask(context, messages.toList())
            val notes = p.actions.mapNotNull { Actions.run(context.applicationContext, it) }
            val shown = (listOf(p.speech) + notes).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "Done." }
            messages.add(Msg("assistant", shown, p.raw))
            thinking = false
            if (voiceOn) tts?.speak(shown, TextToSpeech.QUEUE_FLUSH, null, "arka")
        }
    }

    val micLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) {
            r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { send(it) }
        }
    }

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) ListenerService.start(context)
    }

    LaunchedEffect(messages.size) { listState.animateScrollToItem(messages.lastIndex) }

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Arka", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            IconButton(onClick = openSetup) { Icon(Icons.Filled.Settings, "Setup") }
        }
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
            IconButton(onClick = {
                val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
                    putExtra(RecognizerIntent.EXTRA_PROMPT, "Speak to Arka")
                }
                tts?.stop()
                micLauncher.launch(i)
            }) { Icon(Icons.Filled.Mic, "Speak") }
            IconButton(onClick = { send(input) }) { Icon(Icons.Filled.Send, "Send") }
        }
    }
}
