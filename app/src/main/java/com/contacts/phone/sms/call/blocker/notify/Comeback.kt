package com.contacts.phone.sms.call.blocker.notify

import android.app.Activity
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.graphics.drawable.toBitmap
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.contacts.phone.sms.call.blocker.MainActivity
import com.contacts.phone.sms.call.blocker.R
import org.json.JSONObject
import java.time.LocalDate
import java.util.concurrent.TimeUnit

/** RC `combackNotification` (same shape as GPSFinder's); in-code defaults when missing. */
internal data class ComebackConfig(
    val enabled: Boolean = true,
    val leaveDelayMin: Int = 30,
    val minGapMin: Int = 180,
    val maxPerDay: Int = 2,
    val triggers: Set<String> = ALL,
    val skipWhenOverlay: Boolean = true,
) {
    companion object {
        val ALL = setOf("background", "home", "recents", "unlock", "charger_in", "charger_out", "boot")

        fun parse(raw: String): ComebackConfig {
            val o = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
            val t = o.optJSONObject("triggers")
            return ComebackConfig(
                o.optBoolean("enabled", true), o.optInt("leave_delay_minutes", 30), o.optInt("min_gap_minutes", 180),
                o.optInt("max_per_day", 2), ALL.filter { t?.optBoolean(it, true) ?: true }.toSet(), o.optBoolean("skip_when_overlay", true),
            )
        }

        /** Whether one more can post now: under today's cap and past the gap since the last one. */
        fun underCap(countToday: Int, lastAt: Long, now: Long, cfg: ComebackConfig) =
            countToday < cfg.maxPerDay && now - lastAt >= cfg.minGapMin * 60_000L
    }
}

/**
 * The "come back" notification. Leaving the app (background / Home / Recents) posts it after `leave_delay_minutes`;
 * coming back cancels it. Unlock and charger in / out post at once while the process is alive, boot via [BootReceiver].
 * shortcut: unlock / charger are heard only while the process lives (no always-on service), as in GPSFinder.
 * Capped per day and by a minimum gap; off for users who allowed Display over other apps (they get the call-back screen).
 */
object Comeback : Application.ActivityLifecycleCallbacks {
    private const val CHANNEL = "comeback"
    private const val ID = 7301
    private const val WORK = "comeback_leave"
    private const val PREFS = "comeback"
    private const val LEAVE_GRACE_MS = 1_000L

    private var started = 0
    private var lastStoppedAt = 0L

    /** Why the user is leaving: "background", "home", "recents"; "none" = no notification for this leave. */
    @Volatile private var leaveReason = "background"

    /** RC `reminder_setting` (audience half of `ad_config`) shows the Reminder row in Settings; shown unless it says false. */
    fun reminderShown(c: Context) = AdConfig.root(c).optBoolean("reminder_setting", true)

    /** The user's own switch: off until they turn it on, and never on without notifications allowed. */
    fun reminderOn(c: Context) = reminderShown(c) && c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("reminder_on", false) &&
        NotificationManagerCompat.from(c).areNotificationsEnabled()

    fun setReminder(c: Context, on: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putBoolean("reminder_on", on) }
        Analytics.log(c, if (on) "reminder_on" else "reminder_off")
        if (!on) cancelAll(c)
    }

    private fun cancelAll(c: Context) {
        WorkManager.getInstance(c).cancelUniqueWork(WORK)
        NotificationManagerCompat.from(c).cancel(ID)
    }

    private fun config(c: Context) = ComebackConfig.parse(AdConfig.obj(c, "combackNotification")?.toString().orEmpty())

    /** One of our screens is in front, or was a moment ago (Home / Recents broadcasts land as the screen is left). */
    fun ours(now: Long = System.currentTimeMillis()) = started > 0 || now - lastStoppedAt < LEAVE_GRACE_MS

    fun install(app: Application) {
        app.registerActivityLifecycleCallbacks(this)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (started > 0) return
                post(c, when (i.action) {
                    Intent.ACTION_USER_PRESENT -> "unlock"
                    Intent.ACTION_POWER_CONNECTED -> "charger_in"
                    Intent.ACTION_POWER_DISCONNECTED -> "charger_out"
                    else -> return
                })
            }
        }
        runCatching {
            ContextCompat.registerReceiver(app, r, IntentFilter().apply {
                addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_POWER_CONNECTED); addAction(Intent.ACTION_POWER_DISCONNECTED)
            }, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun onActivityStarted(activity: Activity) {
        if (started++ == 0) {
            WorkManager.getInstance(activity).cancelUniqueWork(WORK); leaveReason = "background"
            // RC hid the option: what is scheduled or posted goes away too.
            if (!reminderShown(activity)) cancelAll(activity)
        }
    }

    override fun onActivityStopped(activity: Activity) {
        lastStoppedAt = System.currentTimeMillis()
        if (--started > 0 || activity.isChangingConfigurations) return
        // We sent the user out (dialer, messages, share sheet, a Settings page): not a leave.
        if (OwnTrip.recent || com.contacts.phone.sms.call.blocker.ads.Ads.skipNextAppOpen) leaveReason = "none"
        schedule(activity)
    }

    /** Home / Recents heard on one of our screens; the Play Store opened by us on Recents = no notification this time. */
    fun leftWithKey(c: Context, recents: Boolean, playStoreOpened: Boolean) {
        leaveReason = if (playStoreOpened) "none" else if (recents) "recents" else "home"
        if (started == 0) schedule(c)
    }

    private fun schedule(c: Context) {
        val cfg = config(c)
        val wm = WorkManager.getInstance(c)
        if (!cfg.enabled || !reminderOn(c) || leaveReason !in cfg.triggers) { wm.cancelUniqueWork(WORK); return }
        wm.enqueueUniqueWork(
            WORK, ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ComebackWorker>().setInitialDelay(cfg.leaveDelayMin.toLong(), TimeUnit.MINUTES)
                .setInputData(workDataOf("trigger" to leaveReason)).build(),
        )
    }

    /** Posts for [trigger] unless off, capped, overlay-skipped, or notifications are not allowed. */
    fun post(c: Context, trigger: String) {
        val cfg = config(c)
        if (!cfg.enabled || !reminderOn(c) || trigger !in cfg.triggers) return
        if (cfg.skipWhenOverlay && Settings.canDrawOverlays(c)) return
        val nm = NotificationManagerCompat.from(c)
        if (!nm.areNotificationsEnabled()) return
        val prefs = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = LocalDate.now().toString()
        val count = if (prefs.getString("day", null) == today) prefs.getInt("count", 0) else 0
        val now = System.currentTimeMillis()
        if (!ComebackConfig.underCap(count, prefs.getLong("last", 0L), now, cfg)) return
        val group = group(trigger)
        val lines = COPY.getValue(group)
        val i = (prefs.getInt("variant_$group", -1) + 1).mod(lines.size)
        prefs.edit { putString("day", today); putInt("count", count + 1); putLong("last", now); putInt("variant_$group", i) }
        val (titleRes, textRes) = lines[i]
        val title = c.getString(titleRes)
        val text = c.getString(textRes)
        c.getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.notif_channel_reminders), NotificationManager.IMPORTANCE_HIGH).apply { setShowBadge(false) })
        fun tap(action: String?, code: Int) = PendingIntent.getActivity(
            c, code, Intent(c, MainActivity::class.java).setAction(action).putExtra(MainActivity.EXTRA_NOTIF, "comeback_$trigger").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title).setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setColor(ContextCompat.getColor(c, R.color.primary)).setLargeIcon(ContextCompat.getDrawable(c, R.mipmap.ic_launcher)?.toBitmap(192, 192))
            .setPriority(NotificationCompat.PRIORITY_HIGH).setVisibility(NotificationCompat.VISIBILITY_PUBLIC).setAutoCancel(true)
            .setContentIntent(tap(Intent.ACTION_MAIN, 1))
            .setDeleteIntent(PendingIntent.getBroadcast(c, 4, Intent(c, NotifDismissReceiver::class.java).putExtra("type", group), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .addAction(0, c.getString(R.string.notif_action_lookup), tap(MainActivity.LOOKUP, 2))
            .addAction(0, c.getString(R.string.notif_action_missed), tap(MainActivity.MISSED, 3))
            .build()
        runCatching { nm.notify(ID, n) }
        Analytics.log(c, "notification_show", "type" to group, "channel" to CHANNEL)
    }

    private fun group(trigger: String) = when (trigger) {
        "unlock" -> "unlock"
        "boot" -> "boot"
        "charger_in", "charger_out" -> "charger"
        else -> "leave"
    }

    /** Lines rotate per group so the same one is not shown twice in a row. No personal data: safe on the lock screen. */
    private val COPY = mapOf(
        "leave" to listOf(R.string.notif_leave_1_title to R.string.notif_leave_1_text, R.string.notif_leave_2_title to R.string.notif_leave_2_text, R.string.notif_leave_3_title to R.string.notif_leave_3_text),
        "unlock" to listOf(R.string.notif_unlock_1_title to R.string.notif_unlock_1_text, R.string.notif_unlock_2_title to R.string.notif_unlock_2_text),
        "charger" to listOf(R.string.notif_charger_1_title to R.string.notif_charger_1_text, R.string.notif_charger_2_title to R.string.notif_charger_2_text),
        "boot" to listOf(R.string.notif_boot_1_title to R.string.notif_boot_1_text),
    )

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

class ComebackWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        Comeback.post(applicationContext, inputData.getString("trigger") ?: "background")
        return Result.success()
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Comeback.post(context, "boot")
    }
}

/** Marks a trip out that we started (dialer, share sheet, Play Store, a Settings page), so it is not counted as leaving. */
object OwnTrip {
    @Volatile private var at = 0L
    @Volatile private var pending = false
    /** [leaves] false for a full-screen ad inside the app: the process does not stop, so nothing should skip the next real return. */
    fun mark(leaves: Boolean = true) { at = System.currentTimeMillis(); if (leaves) pending = true }
    val recent get() = System.currentTimeMillis() - at < 3_000L

    /** True once after a trip we started: the next return to the app is not an App Open moment. */
    fun consume(): Boolean = pending.also { pending = false }
}
