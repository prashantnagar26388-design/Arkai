package com.arka.assistant

import android.app.Notification
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Time and battery line that is sent with every message, so Arka can greet by time of day or warn about a low battery. */
object PhoneInfo {
    fun line(ctx: Context): String {
        val now = SimpleDateFormat("EEEE d MMM yyyy, h:mm a", Locale.ENGLISH).format(Date())
        var bat = ""
        try {
            val bi = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (bi != null) {
                val lvl = bi.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = bi.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                val st = bi.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
                val charging = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
                if (lvl >= 0 && scale > 0) bat = ", battery " + (lvl * 100 / scale) + "%" + (if (charging) " (charging)" else " (not charging)")
            }
        } catch (_: Exception) {}
        return now + bat
    }
}

/** The last notifications Arka has seen (needs "Notification access" in Setup). Nothing is stored on disk or sent anywhere unless the user asks Arka to read them. */
object Notif {
    data class Item(val app: String, val title: String, val text: String, val time: Long, val reply: Notification.Action? = null)

    val recent = CopyOnWriteArrayList<Item>()

    fun add(i: Item) {
        recent.add(0, i)
        while (recent.size > 30) recent.removeAt(recent.size - 1)
    }

    fun enabled(ctx: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    /** Sends a quick reply through the newest chat notification that allows it (WhatsApp, SMS, Telegram...). */
    fun reply(ctx: Context, text: String, to: String): String {
        val item = recent.firstOrNull { it.reply != null && (to.isBlank() || it.title.contains(to, ignoreCase = true)) }
            ?: return "I could not find a chat I can reply to. The notification may be gone."
        val act = item.reply ?: return "That chat does not allow quick replies."
        val inputs = act.remoteInputs ?: return "That chat does not allow quick replies."
        return try {
            val bundle = Bundle()
            for (ri in inputs) bundle.putCharSequence(ri.resultKey, text)
            val intent = Intent()
            RemoteInput.addResultsToIntent(inputs, intent, bundle)
            act.actionIntent.send(ctx, 0, intent)
            "Replied to " + item.title + "."
        } catch (e: Exception) {
            "Sorry, that reply did not go through."
        }
    }

    /** Spoken summary of the newest notifications. */
    fun summary(ctx: Context): String {
        if (!enabled(ctx)) return "Turn on notification access for Arka in Setup, then I can read your messages."
        val items = recent.filter { it.text.isNotBlank() }.take(5)
        if (items.isEmpty()) return "No new notifications right now."
        return items.joinToString(" ") { it.app + ", " + it.title + ": " + it.text.take(120) + "." }
    }
}

class ArkaNotificationListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val n = sbn ?: return
        if (n.packageName == packageName || n.isOngoing) return
        val ex = n.notification.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val app = try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(n.packageName, 0)).toString()
        } catch (_: Exception) { n.packageName }
        if ((n.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        val reply = n.notification.actions?.firstOrNull { a -> a.remoteInputs?.isNotEmpty() == true }
        Notif.add(Notif.Item(app, title, text, n.postTime, reply))
        val isMessage = n.notification.category == Notification.CATEGORY_MESSAGE ||
            n.packageName in setOf("com.whatsapp", "com.whatsapp.w4b", "org.telegram.messenger", "com.google.android.apps.messaging", "com.samsung.android.messaging")
        if (isMessage && text.isNotBlank() && Store.announceMessages(this)) {
            val line = title + " on " + app + " says: " + text.take(160)
            Handler(Looper.getMainLooper()).post { ListenerService.instance?.announceMessage(line) }
        }
    }
}
