package com.contacts.phone.sms.call.blocker.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.contacts.phone.sms.call.blocker.Analytics

/** The comeback notification was swiped away: `notification_dismiss`. */
class NotifDismissReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) =
        Analytics.log(c, "notification_dismiss", "type" to i.getStringExtra("type"), "channel" to "comeback").let { }
}
