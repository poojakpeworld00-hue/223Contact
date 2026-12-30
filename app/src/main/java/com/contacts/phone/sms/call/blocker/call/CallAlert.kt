package com.contacts.phone.sms.call.blocker.call

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.contacts.phone.sms.call.blocker.R

/**
 * Opens a call screen without "Display over other apps": a full-screen notification (locked: the screen itself opens;
 * phone in use: a heads-up that opens it on a tap).
 */
object CallAlert {
    const val RINGING = 7403
    const val ENDED = 7404
    private const val CHANNEL = "caller_locked"

    /** False when notifications are off. */
    fun show(c: Context, id: Int, target: Intent, title: String, number: String): Boolean {
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return false
        c.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel(CHANNEL, c.getString(R.string.caller_locked_channel), NotificationManager.IMPORTANCE_HIGH)
                .apply { setShowBadge(false); setSound(null, null); enableVibration(false) },
        )
        val open = PendingIntent.getActivity(c, id, target, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun card() = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notif).setContentTitle(title)
        // The channel is silent. Not setSilent(true): that also stops the full-screen intent and the heads-up.
        val n = card().setContentText(number)
            .setCategory(NotificationCompat.CATEGORY_CALL).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(card().build())
            .setContentIntent(open).setFullScreenIntent(open, true)
            .setAutoCancel(true).setTimeoutAfter(2 * 60_000L)
            .build()
        return runCatching { nm.notify(id, n) }.isSuccess
    }

    fun cancel(c: Context, id: Int) = NotificationManagerCompat.from(c).cancel(id)
}
