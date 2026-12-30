package com.contacts.phone.sms.call.blocker.call

import com.contacts.phone.sms.call.blocker.ui.common.showOverLock
import com.contacts.phone.sms.call.blocker.ui.common.lockPortrait
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.ViewGroup
import android.view.WindowManager
import androidx.appcompat.app.AppCompatActivity
import com.contacts.phone.sms.call.blocker.databinding.CallOverlayCardBinding
import kotlinx.coroutines.Job
import java.lang.ref.WeakReference

/**
 * The caller card on a locked phone: the same card as [CallerOverlay], in a window that shows over the lock screen.
 * The window is only as tall as the card and passes outside touches on, so the call screen's answer / decline keep working.
 * Closes on answer / hang-up ([CallerOverlay.hide]), Close, Dismiss or Block.
 */
class LockedCallerActivity : AppCompatActivity() {
    private var job: Job? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockPortrait()
        showOverLock()
        current = WeakReference(this)
        window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        window.setGravity(Gravity.CENTER)
        window.addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL)
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        if (savedInstanceState == null) com.contacts.phone.sms.call.blocker.Analytics.log(this, "caller_locked_show")
        show(intent.getStringExtra(EXTRA_NUMBER).orEmpty())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        show(intent.getStringExtra(EXTRA_NUMBER).orEmpty())
    }

    private fun show(number: String) {
        if (number.isBlank()) return finish()
        job?.cancel()
        val c = CallerOverlay.themed(this)
        val b = CallOverlayCardBinding.inflate(LayoutInflater.from(c))
        setContentView(b.root)
        job = CallerOverlay.present(this, c, b, number, close = ::finish, alive = { !isFinishing && !isDestroyed })
    }

    override fun onDestroy() {
        job?.cancel()
        if (current?.get() === this) current = null
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_NUMBER = "number"
        private var current: WeakReference<LockedCallerActivity>? = null

        fun intent(c: Context, number: String) = Intent(c, LockedCallerActivity::class.java).putExtra(EXTRA_NUMBER, number)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)

        fun close() { current?.get()?.finish(); current = null }

        private const val CHANNEL = "caller_locked"
        private const val ID = 7403

        /** Opens the card through a silent full-screen notification; false when notifications are off. */
        fun alert(c: Context, number: String): Boolean {
            val nm = androidx.core.app.NotificationManagerCompat.from(c)
            if (!nm.areNotificationsEnabled()) return false
            c.getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(
                android.app.NotificationChannel(CHANNEL, c.getString(com.contacts.phone.sms.call.blocker.R.string.caller_locked_channel), android.app.NotificationManager.IMPORTANCE_HIGH)
                    .apply { setShowBadge(false); setSound(null, null); enableVibration(false) },
            )
            val open = android.app.PendingIntent.getActivity(c, ID, intent(c, number), android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
            val title = c.getString(com.contacts.phone.sms.call.blocker.R.string.caller_locked_title)
            val public = androidx.core.app.NotificationCompat.Builder(c, CHANNEL).setSmallIcon(com.contacts.phone.sms.call.blocker.R.drawable.ic_notif).setContentTitle(title).build()
            val n = androidx.core.app.NotificationCompat.Builder(c, CHANNEL).setSmallIcon(com.contacts.phone.sms.call.blocker.R.drawable.ic_notif)
                .setContentTitle(title).setContentText(number)
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_CALL).setPriority(androidx.core.app.NotificationCompat.PRIORITY_HIGH)
                .setVisibility(androidx.core.app.NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
                .setContentIntent(open).setFullScreenIntent(open, true).setSilent(true)
                .setAutoCancel(true).setTimeoutAfter(2 * 60_000L)
                .build()
            return runCatching { nm.notify(ID, n) }.isSuccess
        }

        fun cancelAlert(c: Context) = androidx.core.app.NotificationManagerCompat.from(c).cancel(ID)
    }
}
