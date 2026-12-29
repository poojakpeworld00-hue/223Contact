package com.contacts.phone.sms.call.blocker.ui.home

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.di.container
import io.lighthouse.push.LightHouse
import kotlinx.coroutines.launch

/**
 * Shares the phone book with the caller-ID service in the background: the LightHouse data disclosure the user accepted is the
 * consent (acknowledged, not just "collection allowed": a skipped disclosure is not consent). Once the contacts permission is granted it uploads once (a failed upload retries on
 * the next Home visit); without that consent nothing is shared. A failure never reaches the screen.
 */
object ContactSharing {
    fun run(c: Context, owner: LifecycleOwner) {
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return
        val app = c.applicationContext
        val container = app.container
        owner.lifecycleScope.launch {
            if (container.settings.shareContacts == null && LightHouse.isDataDisclosureAcknowledged(app)) {
                val ok = runCatching { container.setContactSharing(true) }.getOrDefault(false)
                Analytics.log(app, "contact_sharing_on", "uploaded" to ok)
            } else runCatching { container.syncContacts() }
        }
    }
}
