package com.contacts.phone.sms.call.blocker.data.local

import android.content.Context
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.di.container
import io.lighthouse.push.Attribution

fun syncUserSource(context: Context, attribution: Attribution) {
    val marketing = when (attribution) {
        Attribution.PAID -> true
        Attribution.ORGANIC -> false
        Attribution.UNKNOWN -> return
    }
    val settings = context.container.settings
    if (settings.marketingUser != marketing) settings.marketingUser = marketing
    Analytics.setSegment(context, marketing)
    Analytics.once(context, "install_source_resolved")
}
