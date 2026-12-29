package com.contacts.phone.sms.call.blocker.call

import android.telecom.Call
import android.telecom.CallScreeningService
import com.contacts.phone.sms.call.blocker.di.container
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns away calls from blocked numbers before they ring. Android binds it only while Contacts is the
 * "Caller ID & spam app" (call-screening role, Android 10+). Every call gets an answer; a failed check lets it ring.
 */
class BlockScreening : CallScreeningService() {
    override fun onScreenCall(details: Call.Details) {
        val number = details.handle?.schemeSpecificPart
        val incoming = details.callDirection == Call.Details.DIRECTION_INCOMING
        val blocks = container.blocks
        val listed = incoming && !number.isNullOrBlank() && runCatching { blocks.isBlocked(number) || com.contacts.phone.sms.call.blocker.ui.block.BlockSeries.matches(this, number) }.getOrDefault(false)
        if (listed) blocks.stopped(number!!)
        val settings = container.settings.callerId
        if (listed || !incoming || number.isNullOrBlank() || !settings.enabled || !settings.blockSpam) return answer(details, listed)
        // "Block likely spam": ask the caller-ID server, but never hold the ring for more than 2.5 s.
        CoroutineScope(Dispatchers.IO).launch {
            val spam = runCatching { withTimeoutOrNull(2500) { container.lookupNumber(number)?.spam } }.getOrNull() == true
            answer(details, spam)
        }
    }

    private fun answer(details: Call.Details, block: Boolean) {
        val reply = CallResponse.Builder()
        if (block) reply.setDisallowCall(true).setRejectCall(true).setSkipNotification(true)
        respondToCall(details, reply.build())
    }
}
