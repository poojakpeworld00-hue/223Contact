package com.contacts.phone.sms.call.blocker.ui.callerid

import com.contacts.phone.sms.call.blocker.ui.access.AccessRequest
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ui.access.SpecialAccess
import com.contacts.phone.sms.call.blocker.ui.block.BlockUi
import com.contacts.phone.sms.call.blocker.ui.common.Intents
import com.contacts.phone.sms.call.blocker.ui.common.Perms

/**
 * Turning Caller ID on asks for the "Caller ID & spam app" role first (sheet, then the system popup), as the reference, then the phone permissions; the caller card and the after-call screen also need
 * "display over other apps", which only the system settings page grants (the access page, via perm_placement `callerid`).
 * Create as a fragment property.
 */
class CallerIdGate(private val f: Fragment, private val vm: () -> CallerIdViewModel) {
    private var asked = emptyList<Perms.P>()
    private val ask = f.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        val c = f.requireContext()
        Perms.answered(c, "caller_id", *NEEDS.filter { it in asked }.toTypedArray())
        if (Perms.granted(c, Perms.PHONE)) on() else {
            event("CBS_Deactivated", "reason" to "perm_denied")
            Toast.makeText(f.requireContext(), R.string.set_perm_denied, Toast.LENGTH_SHORT).show()
        }
    }

    private fun event(name: String, vararg p: Pair<String, Any?>) = com.contacts.phone.sms.call.blocker.Analytics.action(f.requireContext(), name, *p)

    /** On: the RC-placed special access of the `callerid` place (overlay, then fsi), once per app open, as the reference's SpecialAccessPrompt. */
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
            BlockUi.callerIdGate(f, { why -> if (f.context != null) event("CBS_Deactivated", "reason" to why) }) { if (f.context != null) phone() }
        }
    }

    private fun phone() {
        val c = f.requireContext()
        when {
            Perms.granted(c, Perms.PHONE) -> on()
            Perms.blocked(c, "caller_id", *NEEDS) -> Unit
            else -> { asked = NEEDS.filter { !Perms.granted(c, it) }; ask.launch(Perms.PHONE) }
        }
    }

    /** Opens the system overlay page when the permission is missing. */
    fun overlay() = overlayRequest.start()

    /** As the reference Caller ID screen: the Settings switch with the guide, back by itself once it is on. */
    private val overlayRequest = AccessRequest(f, SpecialAccess.OVERLAY, "caller_id") { vm().refresh() }

    private companion object { val NEEDS = arrayOf(Perms.P.PHONE_STATE, Perms.P.CALL_LOG, Perms.P.CALLS) } // Perms.PHONE
}
