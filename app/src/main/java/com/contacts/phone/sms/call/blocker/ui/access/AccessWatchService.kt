package com.contacts.phone.sms.call.blocker.ui.access

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.contacts.phone.sms.call.blocker.R

/**
 * Does nothing but run while Settings is open, so the access page's poll keeps ticking. Ends itself after the watch.
 * Foreground (short service, ≤ 3 min): some OEMs freeze a background app ~10 s after it leaves even with a started service.
 */
class AccessWatchService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val stop = Runnable { stopSelf() }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Not allowed (app already in the background): carry on as a plain started service.
        runCatching {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.acc_watch_channel), NotificationManager.IMPORTANCE_MIN))
            val n = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_notif)
                .setContentTitle(getString(R.string.app_name)).setContentText(getString(R.string.acc_bring_back))
                .setPriority(NotificationCompat.PRIORITY_MIN).setSilent(true).build()
            val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0
            ServiceCompat.startForeground(this, NOTE_ID, n, type)
        }
        main.removeCallbacks(stop)
        main.postDelayed(stop, SpecialAccess.WATCH_MS)
        return START_NOT_STICKY
    }

    // A short service must stop when its time is up, or the system treats it as an ANR.
    override fun onTimeout(startId: Int) = stopSelf()
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() { main.removeCallbacks(stop); super.onDestroy() }

    private companion object {
        const val CHANNEL = "acc_watch"
        const val NOTE_ID = 4712
    }
}
