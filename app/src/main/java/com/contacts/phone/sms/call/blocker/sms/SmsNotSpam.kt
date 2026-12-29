package com.contacts.phone.sms.call.blocker.sms

import android.content.Context
import android.telephony.PhoneNumberUtils
import androidx.core.content.edit

/** Senders the user marked "Not spam": never shown as spam again (thread and alert). Kept on this phone only. */
object SmsNotSpam {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("sms_not_spam", Context.MODE_PRIVATE)
    private fun all(c: Context) = sp(c).getStringSet("numbers", emptySet()).orEmpty()

    fun has(c: Context, address: String) = all(c).any { it == address || PhoneNumberUtils.compare(it, address) }

    fun add(c: Context, address: String) = sp(c).edit { putStringSet("numbers", all(c) + address) }
}
