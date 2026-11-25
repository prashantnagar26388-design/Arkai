package com.arka.assistant

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Instant commands that need no AI and no internet, so they answer in a split second (like Siri). */
object Local {
    private val IC = RegexOption.IGNORE_CASE
    private val CALL1 = Regex("""^(?:please\s+)?(?:call|phone|dial)\s+(?:to\s+)?(.+)$""", IC)
    private val CALL2 = Regex("""^(.+?)\s+(?:ko\s+)?(?:call|phone|fone)\s*(?:karo|kar do|kar|lagao|laga do|laga)$""", IC)
    private val TAIL = Regex("""\s+(please|now|jaldi|yaar|bhai)$""", IC)
    private val TORCH = Regex("""\b(torch|flashlight|flash light)\b""", IC)
    private val OFF = Regex("""\b(off|band|bandh|bund|stop)\b""", IC)
    private val ON = Regex("""\b(on|chalu|jala|jalao|jalado|start|enable)\b""", IC)
    private val TIME = Regex("""^(?:what(?:'s| is) the time|what time is it|tell me the time|time kya (?:hua|hai)|samay kya hai|kitne baje)""", IC)

    /** "call Rahul" / "Rahul ko call karo" -> "Rahul". Returns null for anything else. */
    fun callTarget(text: String): String? {
        val t = text.trim().trimEnd('.', '?', '!')
        val raw = CALL1.find(t)?.groupValues?.get(1) ?: CALL2.find(t)?.groupValues?.get(1) ?: return null
        val name = raw.replace(TAIL, "").trim()
        return if (name.isBlank() || name.split(" ").size > 4) null else name
    }

    /** Spoken answer plus an optional action, or null when the AI should handle the sentence. */
    fun quick(text: String): Pair<String, JSONObject?>? {
        val t = text.trim().trimEnd('.', '?', '!')
        if (t.length < 40 && TORCH.containsMatchIn(t)) {
            val off = OFF.containsMatchIn(t)
            val on = ON.containsMatchIn(t)
            if (off != on) {
                val action = JSONObject().put("type", "torch").put("state", if (on) "on" else "off")
                return Pair(if (on) "Torch on." else "Torch off.", action)
            }
        }
        if (TIME.containsMatchIn(t)) {
            val now = SimpleDateFormat("h:mm a", Locale.ENGLISH).format(Date())
            return Pair("It's $now.", null)
        }
        return null
    }
}
