package com.arka.assistant

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import java.util.Calendar

/** Schedules the daily "good morning" brief. */
object Brief {
    private const val ACTION = "com.arka.assistant.BRIEF"

    private fun pending(ctx: Context): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 77, Intent(ctx, BriefReceiver::class.java).setAction(ACTION),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(ctx)
        am.cancel(pi)
        if (!Store.briefOn(ctx)) return
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, Store.briefHour(ctx))
            set(Calendar.MINUTE, Store.briefMinute(ctx))
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis() + 60_000) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)   // may fire a few minutes late, that is fine
    }
}

class BriefReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        Brief.schedule(ctx)   // always line up the next day (also after a reboot)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || !Store.briefOn(ctx)) return
        val svc = ListenerService.instance
        if (svc != null) {
            Handler(Looper.getMainLooper()).post { svc.speakBrief() }
            return
        }
        // Arka is not listening in the background: leave a friendly notification instead.
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("arka_brief", "Arka morning brief", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_IMMUTABLE
        )
        Store.setLastGreet(ctx, 0L)   // so Arka greets when the app opens
        nm.notify(
            2,
            NotificationCompat.Builder(ctx, "arka_brief").setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("Good morning!").setContentText("Tap to hear Arka's brief")
                .setContentIntent(open).setAutoCancel(true).build()
        )
    }
}
