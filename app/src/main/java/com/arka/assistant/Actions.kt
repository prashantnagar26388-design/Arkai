package com.arka.assistant

import android.Manifest
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import org.json.JSONObject

/** Executes the [[ACTION {...}]] tags that the AI returns. Returns a short note when something needs the user's attention. */
object Actions {
    private fun has(ctx: Context, perm: String) =
        ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    fun run(ctx: Context, a: JSONObject): String? = try {
        when (a.optString("type")) {
            "torch" -> torch(ctx, a.optString("state") != "off")
            "brightness" -> brightness(ctx, a.optInt("percent", 50))
            "volume" -> volume(ctx, a.optInt("percent", 50))
            "call" -> call(ctx, a.optString("to"))
            "sms" -> sms(ctx, a.optString("to"), a.optString("text"))
            "open_app" -> openApp(ctx, a.optString("name"))
            "play_music" -> playMusic(ctx, a.optString("query"))
            "alarm" -> alarm(ctx, a.optInt("hour", 7), a.optInt("minute", 0), a.optString("label"))
            "timer" -> timer(ctx, a.optInt("seconds", 60), a.optString("label"))
            "read_notifications" -> Notif.summary(ctx)
            "reply_message" -> Notif.reply(ctx, a.optString("text"), a.optString("to"))
            else -> null
        }
    } catch (e: Exception) {
        "That action failed."
    }

    private fun torch(ctx: Context, on: Boolean): String? {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return "I could not find a flashlight."
        cm.setTorchMode(id, on)
        return null
    }

    private fun brightness(ctx: Context, percent: Int): String? {
        if (!Settings.System.canWrite(ctx)) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + ctx.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return "I need permission to change brightness. Allow it on the screen that just opened."
        }
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(ctx.contentResolver, Settings.System.SCREEN_BRIGHTNESS, percent.coerceIn(1, 100) * 255 / 100)
        return null
    }

    private fun volume(ctx: Context, percent: Int): String? {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        am.setStreamVolume(AudioManager.STREAM_MUSIC, percent.coerceIn(0, 100) * max / 100, 0)
        return null
    }

    private fun resolveNumber(ctx: Context, to: String): String? {
        if (Regex("^[+0-9 ()-]{5,}$").matches(to.trim())) return to.filter { it.isDigit() || it == '+' }
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return null
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$to%"), null
        )?.use { if (it.moveToFirst()) return it.getString(0) }
        return null
    }

    /** Name for an incoming number, or the number itself if not in contacts. */
    fun nameFor(ctx: Context, number: String?): String {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return "an unknown number"
        val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) return it.getString(0) }
        return number
    }

    data class Contact(val name: String, val number: String, val starred: Boolean = false)

    /**
     * Contacts that match a spoken name, best match only. Every spoken word must start a word of the saved name
     * ("rahul" does not match "Sharma Electric"), the closest name wins, and only a real tie is returned as several people.
     */
    fun findContacts(ctx: Context, query: String): List<Contact> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        if (Regex("^[+0-9 ()-]{5,}$").matches(q)) return listOf(Contact(q, q.filter { it.isDigit() || it == '+' }))
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) return emptyList()
        val words = q.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        val key = words.maxByOrNull { it.length } ?: words[0]
        val all = ArrayList<Contact>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.STARRED
            ),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%$key%"), null
        )?.use { while (it.moveToNext()) all.add(Contact(it.getString(0) ?: "", it.getString(1) ?: "", it.getInt(2) == 1)) }

        val scored = ArrayList<Pair<Contact, Int>>()
        for (c in all) {
            val name = c.name.lowercase()
            val nameWords = name.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }
            if (!words.all { w -> nameWords.any { it.startsWith(w) } }) continue
            var score = when {
                name == q.lowercase() -> 100
                words.all { w -> nameWords.any { it == w } } -> 80
                nameWords.firstOrNull()?.startsWith(words[0]) == true -> 60
                else -> 40
            }
            score -= (nameWords.size - words.size).coerceAtLeast(0)   // fewer extra words in the saved name = closer match
            scored.add(Pair(c, score))
        }
        if (scored.isEmpty()) return emptyList()
        val best = scored.maxOf { it.second }
        var top = scored.filter { it.second == best }.map { it.first }
            .distinctBy { c -> c.number.filter { it.isDigit() }.takeLast(10) }
        if (top.size > 1) {
            val fav = top.filter { it.starred }
            if (fav.size == 1) top = fav
        }
        return top.take(3)
    }

    /** Places the call. Only used after the user has said yes. */
    fun dial(ctx: Context, number: String): String? {
        if (!has(ctx, Manifest.permission.CALL_PHONE)) return "I need phone permission to make calls. Open Setup in the app."
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        tm.placeCall(Uri.fromParts("tel", number, null), Bundle())
        return null
    }

    private fun call(ctx: Context, to: String): String? {
        if (!has(ctx, Manifest.permission.CALL_PHONE)) return "I need phone permission to make calls. Open Setup in the app."
        val number = resolveNumber(ctx, to) ?: return "I could not find $to in your contacts."
        val tm = ctx.getSystemService(Context.TELECOM_SERVICE) as TelecomManager
        tm.placeCall(Uri.fromParts("tel", number, null), Bundle())
        return null
    }

    private fun sms(ctx: Context, to: String, text: String): String? {
        if (!has(ctx, Manifest.permission.SEND_SMS)) return "I need SMS permission. Open Setup in the app."
        val number = resolveNumber(ctx, to) ?: return "I could not find $to in your contacts."
        @Suppress("DEPRECATION")
        val sm = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else SmsManager.getDefault()
        sm.sendMultipartTextMessage(number, null, sm.divideMessage(text), null, null)
        return null
    }

    private fun openApp(ctx: Context, name: String): String? {
        val pm = ctx.packageManager
        val main = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val app = pm.queryIntentActivities(main, 0).firstOrNull {
            it.loadLabel(pm).toString().contains(name, ignoreCase = true)
        } ?: return "I could not find an app called $name."
        val launch = pm.getLaunchIntentForPackage(app.activityInfo.packageName) ?: return "I could not open $name."
        ctx.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return null
    }

    private fun playMusic(ctx: Context, query: String): String? {
        val i = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
            putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
            putExtra(SearchManager.QUERY, query)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            ctx.startActivity(i)
        } catch (e: Exception) {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(query)))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        return null
    }

    private fun alarm(ctx: Context, hour: Int, minute: Int, label: String): String? {
        val i = Intent(AlarmClock.ACTION_SET_ALARM).apply {
            putExtra(AlarmClock.EXTRA_HOUR, hour.coerceIn(0, 23))
            putExtra(AlarmClock.EXTRA_MINUTES, minute.coerceIn(0, 59))
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
        return null
    }

    private fun timer(ctx: Context, seconds: Int, label: String): String? {
        val i = Intent(AlarmClock.ACTION_SET_TIMER).apply {
            putExtra(AlarmClock.EXTRA_LENGTH, seconds.coerceIn(1, 86400))
            if (label.isNotBlank()) putExtra(AlarmClock.EXTRA_MESSAGE, label)
            putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(i)
        return null
    }
}
