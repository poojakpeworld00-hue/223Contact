package com.contacts.phone.sms.call.blocker.ui.callerid

import com.contacts.phone.sms.call.blocker.ui.access.AccessRequest
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms

/**
 * Turning Caller ID on needs the phone permissions first; the caller card and the after-call screen also need
 * "display over other apps", which only the system settings page grants (the access page, via perm_placement `callerid`).
 * Create as a fragment property.
 */
class CallerIdGate(private val f: Fragment, private val vm: () -> CallerIdViewModel) {
    private val ask = f.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) on() else {
            event("CBS_Deactivated", "reason" to "perm_denied")
            Toast.makeText(f.requireContext(), R.string.set_perm_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun event(name: String, vararg p: Pair<String, Any?>) = com.contacts.phone.sms.call.blocker.Analytics.action(f.requireContext(), name, *p)

    /** On: the RC-placed special access of the `callerid` place (overlay, then fsi), once, as the reference's SpecialAccessPrompt. */
    private fun on() {
        event("CBS_Activated")
        event("callerid_toggle", "option" to "caller_id", "on" to true)
        vm().setEnabled(true)
        SpecialAccess.prompt(f, Perms.CALLER_ID)
    }

    /** Activation funnel as the reference: callerid_activate_click, then CBS_Activated or CBS_Deactivated (reason). */
    fun setEnabled(enable: Boolean) = when {
        !enable -> { event("callerid_toggle", "option" to "caller_id", "on" to false); vm().setEnabled(false) }
        else -> {
            event("callerid_activate_click")
            if (Perms.granted(f.requireContext(), Perms.PHONE)) on() else ask.launch(Perms.PHONE)
        }
    }

    /** Opens the system overlay page when the permission is missing. */
    fun overlay() = overlayRequest.start()

    /** As the reference Caller ID screen: the Settings switch with the guide, back by itself once it is on. */
    private val overlayRequest = AccessRequest(f, SpecialAccess.OVERLAY, "caller_id") { vm().refresh() }
}
