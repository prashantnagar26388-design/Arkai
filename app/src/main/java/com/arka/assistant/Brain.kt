package com.arka.assistant

import android.content.Context
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** role: "user" or "assistant". raw keeps the action tags so the model remembers what it did. */
data class Msg(val role: String, val text: String, val raw: String? = null)

data class Parsed(val raw: String, val speech: String, val actions: List<JSONObject>)

object ActionParser {
    private val rx = Regex("""\[\[ACTION\s*(\{.*?\})\s*\]\]""", RegexOption.DOT_MATCHES_ALL)
    fun parse(raw: String): Parsed {
        val acts = rx.findAll(raw).mapNotNull { m -> runCatching { JSONObject(m.groupValues[1]) }.getOrNull() }.toList()
        return Parsed(raw, rx.replace(raw, "").trim(), acts)
    }
}

object Store {
    private fun p(c: Context) = c.getSharedPreferences("arka", Context.MODE_PRIVATE)
    fun key(c: Context): String = p(c).getString("license", "") ?: ""
    fun saveKey(c: Context, k: String) = p(c).edit().putString("license", k.trim().uppercase()).apply()
    /** How sure the model must be before "Hey Arka" wakes the app (0.60 - 0.95). Higher = fewer false wakes. */
    fun wakeThreshold(c: Context): Float = p(c).getFloat("wake_threshold", 0.90f)
    fun setWakeThreshold(c: Context, v: Float) = p(c).edit().putFloat("wake_threshold", v).apply()
    fun voiceName(c: Context): String = p(c).getString("tts_voice", "") ?: ""
    fun setVoiceName(c: Context, v: String) = p(c).edit().putString("tts_voice", v).apply()
    fun speechRate(c: Context): Float = p(c).getFloat("tts_rate", 1.0f)
    fun setSpeechRate(c: Context, v: Float) = p(c).edit().putFloat("tts_rate", v).apply()
    fun lastGreet(c: Context): Long = p(c).getLong("last_greet", 0L)
    fun setLastGreet(c: Context, v: Long) = p(c).edit().putLong("last_greet", v).apply()
    fun proactive(c: Context): Boolean = p(c).getBoolean("proactive", true)
    fun setProactive(c: Context, v: Boolean) = p(c).edit().putBoolean("proactive", v).apply()
    fun announceMessages(c: Context): Boolean = p(c).getBoolean("announce_msgs", false)
    fun setAnnounceMessages(c: Context, v: Boolean) = p(c).edit().putBoolean("announce_msgs", v).apply()
    fun briefOn(c: Context): Boolean = p(c).getBoolean("brief_on", false)
    fun setBriefOn(c: Context, v: Boolean) = p(c).edit().putBoolean("brief_on", v).apply()
    fun briefHour(c: Context): Int = p(c).getInt("brief_hour", 8)
    fun briefMinute(c: Context): Int = p(c).getInt("brief_min", 0)
    fun setBriefTime(c: Context, h: Int, m: Int) = p(c).edit().putInt("brief_hour", h).putInt("brief_min", m).apply()
    fun pauseWhilePlaying(c: Context): Boolean = p(c).getBoolean("pause_playing", true)
    fun setPauseWhilePlaying(c: Context, v: Boolean) = p(c).edit().putBoolean("pause_playing", v).apply()
    fun bubbleOn(c: Context): Boolean = p(c).getBoolean("bubble_on", true)
    fun setBubbleOn(c: Context, v: Boolean) = p(c).edit().putBoolean("bubble_on", v).apply()
    fun bubbleX(c: Context): Int = p(c).getInt("bubble_x", -1)
    fun bubbleY(c: Context): Int = p(c).getInt("bubble_y", -1)
    fun setBubblePos(c: Context, x: Int, y: Int) = p(c).edit().putInt("bubble_x", x).putInt("bubble_y", y).apply()
    fun wakeSound(c: Context): Boolean = p(c).getBoolean("wake_sound", true)
    fun setWakeSound(c: Context, v: Boolean) = p(c).edit().putBoolean("wake_sound", v).apply()
    fun deviceId(c: Context): String =
        Settings.Secure.getString(c.contentResolver, Settings.Secure.ANDROID_ID) ?: "unknown"
}

object Brain {
    /** False when the last request failed (so the app does not show an error as if Arka said it). */
    @Volatile var lastOk = true

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private fun errorText(code: Int): String = when (code) {
        401 -> "That license key is not valid."
        402 -> "Your Arka subscription has ended. Renew to keep chatting."
        403 -> "This key is locked to another phone or was disabled. Contact support."
        429 -> "Easy, easy. Give me a moment and ask again."
        503 -> "All my brains are busy right now. Try again in a minute."
        else -> "Something broke on my side ($code). Try again."
    }

    /** Checks the key with the server (also activates it on first use). Returns (ok, message). */
    suspend fun activate(ctx: Context, key: String): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        if (BuildConfig.WORKER_URL.isBlank()) return@withContext false to "WORKER_URL missing in local.properties"
        val req = Request.Builder().url(BuildConfig.WORKER_URL + "/status")
            .header("X-License", key.trim().uppercase())
            .header("X-Device", Store.deviceId(ctx)).build()
        try {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) return@withContext false to errorText(res.code)
                val exp = JSONObject(res.body?.string().orEmpty()).optLong("expires_at")
                val date = java.text.SimpleDateFormat("dd MMM yyyy", java.util.Locale.ENGLISH).format(java.util.Date(exp))
                true to "Active until $date"
            }
        } catch (e: Exception) { false to "No internet or server down." }
    }

    suspend fun ask(ctx: Context, history: List<Msg>, screen: Screen? = null, brief: Boolean = false): Parsed =
        ActionParser.parse(reply(ctx, history, screen, brief))

    private suspend fun reply(ctx: Context, history: List<Msg>, screen: Screen?, brief: Boolean): String = withContext(Dispatchers.IO) {
        val msgs = JSONArray()
        history.takeLast(16).forEach {
            msgs.put(JSONObject().put("role", it.role).put("text", it.raw ?: it.text))
        }
        val body = JSONObject().put("messages", msgs).put("context", PhoneInfo.line(ctx))
        if (brief) body.put("brief", true)
        if (screen != null) {
            val sj = JSONObject().put("app", screen.app).put("text", screen.text)
            if (screen.imageB64 != null) sj.put("image", screen.imageB64)
            body.put("screen", sj)
        }
        val req = Request.Builder().url(BuildConfig.WORKER_URL + "/chat")
            .header("X-License", Store.key(ctx))
            .header("X-Device", Store.deviceId(ctx))
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        try {
            client.newCall(req).execute().use { res ->
                if (!res.isSuccessful) { lastOk = false; return@withContext errorText(res.code) }
                lastOk = true
                JSONObject(res.body?.string().orEmpty()).optString("reply").ifBlank { "Hmm, nothing came back." }
            }
        } catch (e: Exception) { lastOk = false; "Network issue, yaar. Check your internet." }
    }
}
