package com.arka.assistant

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

@Composable
fun KeyScreen(initialKey: String = "", onDone: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember { mutableStateOf(initialKey) }
    var msg by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    fun activate() {
        busy = true; msg = "Checking..."
        scope.launch {
            val (ok, text) = Brain.activate(ctx, key)
            busy = false; msg = text
            if (ok) { Store.saveKey(ctx, key); onDone() }
        }
    }
    // Coming back from the payment page with a key: activate automatically.
    LaunchedEffect(Unit) { if (initialKey.isNotBlank()) activate() }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().imePadding().padding(24.dp),
        verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Arka", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text("Enter your license key to start")
        Spacer(Modifier.height(16.dp))
        OutlinedTextField(key, { key = it }, placeholder = { Text("ARKA-XXXX-XXXX-XXXX") }, singleLine = true)
        Spacer(Modifier.height(12.dp))
        Button(enabled = !busy && key.isNotBlank(), onClick = { activate() }) { Text("Activate") }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.WORKER_URL + "/buy")))
        }) { Text("Buy a subscription") }
        Spacer(Modifier.height(12.dp))
        Text(msg)
    }
}
