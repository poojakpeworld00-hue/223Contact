package com.contacts.phone.sms.call.blocker.data.source

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract.PhoneLookup
import android.provider.Telephony.Sms
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef

/** The inbox chips, in the design's order after "All". */
enum class SmsCat { Personal, Otp, Transactions, Offers, Spam }

data class SmsThread(
    val id: Long, val address: String, val name: String?, val contactId: Long?, val body: String, val date: Long,
    val unread: Int, val cat: SmsCat, val otp: String?, val photo: String? = null,
) {
    /** Alphanumeric sender IDs ("AD-HDFCBK") are businesses: no reply, no call. */
    val business get() = isBusiness(address)
}

data class SmsMessage(val body: String, val date: Long, val mine: Boolean)

/** Read-only access to the phone's SMS store (needs READ_SMS; the app never writes or sends). */
object SmsSource {
    fun granted(c: Context) = ContextCompat.checkSelfPermission(c, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    // Only the default SMS app may set the provider's READ flag, so a conversation opened here is remembered locally:
    // thread id → date of its newest message when opened; anything older no longer counts as unread.
    private fun seen(c: Context) = c.getSharedPreferences("sms_seen", Context.MODE_PRIVATE)

    /** The conversation was opened: its messages up to [newest] are read. */
    fun markRead(c: Context, thread: Long, newest: Long) = seen(c).edit().putLong(thread.toString(), newest).apply()

    /** One entry per conversation, newest first ([only]: just that conversation). [blocked] marks a sender as spam. */
    fun threads(c: Context, blocked: (String) -> Boolean, only: Long? = null): List<SmsThread> {
        if (!granted(c)) return emptyList()
        val read = seen(c).all
        // Pass 1 walks every SMS but reads only small number columns (a big inbox has 100k+ texts): newest message id per thread, unread counts.
        val newest = LinkedHashMap<Long, Long>()
        val unread = HashMap<Long, Int>()
        c.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms.THREAD_ID, Sms._ID, Sms.DATE, Sms.READ, Sms.TYPE),
            "${Sms.TYPE} != ${Sms.MESSAGE_TYPE_DRAFT}" + if (only != null) " AND ${Sms.THREAD_ID} = ?" else "", only?.let { arrayOf(it.toString()) }, "${Sms.DATE} DESC",
        )?.use { k ->
            while (k.moveToNext()) {
                val id = k.getLong(0)
                if (id !in newest) newest[id] = k.getLong(1)
                if (k.getInt(3) == 0 && k.getInt(4) == Sms.MESSAGE_TYPE_INBOX && k.getLong(2) > ((read[id.toString()] as? Long) ?: 0L)) unread[id] = (unread[id] ?: 0) + 1
            }
        }
        // Pass 2 reads sender and text of just those newest messages, in chunks (SQLite caps bound arguments).
        val latest = HashMap<Long, Triple<String, String, Long>>()
        newest.values.chunked(500).forEach { ids ->
            c.contentResolver.query(
                Sms.CONTENT_URI, arrayOf(Sms._ID, Sms.ADDRESS, Sms.BODY, Sms.DATE), "${Sms._ID} IN (${ids.joinToString(",") { "?" }})", ids.map(Long::toString).toTypedArray(), null,
            )?.use { k -> while (k.moveToNext()) latest[k.getLong(0)] = Triple(k.getString(1).orEmpty(), k.getString(2).orEmpty(), k.getLong(3)) }
        }
        val names = HashMap<String, ContactRef?>()
        return newest.mapNotNull { (id, msg) ->
            val (address, body, date) = latest[msg] ?: return@mapNotNull null
            val contact = if (isBusiness(address)) null else names.getOrPut(address) { contactFor(c, address) }
            val cat = classify(address, body, blocked(address), contact != null)
            SmsThread(id, address, contact?.name, contact?.id, body, date, unread[id] ?: 0, cat, if (cat == SmsCat.Otp) otpIn(body) else null, contact?.photo)
        }
    }

    // shortcut: the newest 500 messages of a thread; add paging if people need older history.
    /** A conversation's messages, oldest first. */
    fun messages(c: Context, thread: Long): List<SmsMessage> {
        if (!granted(c)) return emptyList()
        val out = ArrayList<SmsMessage>()
        c.contentResolver.query(Sms.CONTENT_URI, arrayOf(Sms.BODY, Sms.DATE, Sms.TYPE), "${Sms.THREAD_ID} = ? AND ${Sms.TYPE} != ${Sms.MESSAGE_TYPE_DRAFT}", arrayOf(thread.toString()), "${Sms.DATE} DESC")?.use { k ->
            while (k.moveToNext() && out.size < 500) out += SmsMessage(k.getString(0).orEmpty(), k.getLong(1), k.getInt(2) != Sms.MESSAGE_TYPE_INBOX)
        }
        return out.asReversed()
    }

    /** Everything texted with any of [numbers] (one person's), oldest first. */
    fun messagesWith(c: Context, numbers: List<String>): List<SmsMessage> = threadsWith(c, numbers).keys.flatMap { messages(c, it) }.sortedBy { it.date }

    /** The conversations with any of [numbers] → the date of their newest message. SQLite narrows by the last digits, then the full numbers decide. */
    fun threadsWith(c: Context, numbers: List<String>): Map<Long, Long> {
        val tails = numbers.map { it.filter(Char::isDigit).takeLast(7) }.filter { it.isNotEmpty() }.distinct()
        if (!granted(c) || tails.isEmpty()) return emptyMap()
        val out = LinkedHashMap<Long, Long>()
        c.contentResolver.query(
            Sms.CONTENT_URI, arrayOf(Sms.THREAD_ID, Sms.ADDRESS, Sms.DATE),
            tails.joinToString(" OR ") { "REPLACE(REPLACE(${Sms.ADDRESS},' ',''),'-','') LIKE ?" }, tails.map { "%$it" }.toTypedArray(), "${Sms.DATE} DESC",
        )?.use { k ->
            while (k.moveToNext()) {
                val address = k.getString(1).orEmpty()
                if (k.getLong(0) !in out && numbers.any { sameSender(it, address) }) out[k.getLong(0)] = k.getLong(2)
            }
        }
        return out
    }

    /** The sender of [thread] (for a thread opened by id). */
    fun thread(c: Context, id: Long, blocked: (String) -> Boolean): SmsThread? = threads(c, blocked, only = id).firstOrNull()

    fun contactFor(c: Context, number: String): ContactRef? {
        if (number.isBlank() || ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            c.contentResolver.query(Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number)), arrayOf(PhoneLookup._ID, PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null)?.use {
                if (it.moveToFirst()) ContactRef(it.getLong(0), it.getString(1) ?: number, it.getString(2)) else null
            }
        }.getOrNull()
    }
}

internal fun isBusiness(address: String) = address.any(Char::isLetter)

/** One sender under two spellings. Sender IDs ("JK-BOBSMS-S") must match as text: [PhoneNumberUtils.compare] sees only digits and calls any two of them equal. */
internal fun sameSender(a: String, b: String) = a.equals(b, ignoreCase = true) || !isBusiness(a) && !isBusiness(b) && PhoneNumberUtils.compare(a, b)

/** India's DLT sender IDs end in -P for promotional texts ("AD-AIRTEL-P"); -T, -S and -G are transactional, service and government. */
internal fun isPromo(address: String) = address.endsWith("-P", ignoreCase = true)

// A bare "code" or "pin" is not enough: "use code 2024" is a promo and "never share your PIN" a bank warning.
private val OTP_WORDS = Regex("(?i)\\b(otp|one[- ]time|verification|passcode)\\b|\\b(code|pin)\\s*(is\\b|:)|\\bis your (\\w+ )?(code|pin)\\b")
// A finished debit or credit that also says "never share your OTP" is a transaction, not a code to copy.
private val POSTED = Regex("(?i)\\b(debited|credited|spent|avl\\.? bal|available balance)\\b")
private val OTP_DIGITS = Regex("(?<![\\d.,₹])(\\d{3}[ -]\\d{3}|\\d{4,8})(?![\\d,.]\\d)")
// Words of money that moved, not a price: "Rs 1099 recharge karein" is an ad.
private val MONEY = Regex("(?i)\\b(debited|credited|a/c|acct|txn|transaction|upi|avl\\.? bal|available balance|spent|refund(ed)?|withdrawn|pnr|emi)\\b")
private val SCAM = Regex("(?i)\\b(won|winner|prize|lottery|jackpot|claim now|kyc|blocked today)\\b")
private val LINK = Regex("(?i)(https?://|www\\.|bit\\.ly|\\.[a-z]{2,4}/)")

/** The code in an OTP message ("482 913" kept as written), or null. */
internal fun otpIn(body: String): String? = if (OTP_WORDS.containsMatchIn(body) && !POSTED.containsMatchIn(body)) OTP_DIGITS.find(body)?.value else null

/**
 * The inbox chip for a message, checked in order: blocked or scam-with-link → Spam, promotional sender → Offers, a code → OTP, money words → Transactions,
 * other business senders → Offers, people → Personal. Saved contacts are never Spam unless blocked.
 */
internal fun classify(address: String, body: String, blocked: Boolean, saved: Boolean): SmsCat = when {
    blocked -> SmsCat.Spam
    !saved && SCAM.containsMatchIn(body) && LINK.containsMatchIn(body) -> SmsCat.Spam
    isPromo(address) -> SmsCat.Offers
    otpIn(body) != null -> SmsCat.Otp
    isBusiness(address) && MONEY.containsMatchIn(body) -> SmsCat.Transactions
    isBusiness(address) -> SmsCat.Offers
    else -> SmsCat.Personal
}
