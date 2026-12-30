package com.contacts.phone.sms.call.blocker.domain.model

/** Domain entities: plain Kotlin, no Android types, so use cases and their tests run on the JVM. */

/** [photo]: content URI of the picture saved in the phone, everywhere below. [accounts]: where the contact is stored. */
data class Contact(
    val id: Long, val name: String, val number: String, val types: String, val starred: Boolean,
    val photo: String? = null, val accounts: List<ContactAccount> = emptyList(),
)

/** By the place of their id in [ids]; people not in it stay in their order after the rest. */
fun List<Contact>.inOrder(ids: List<Long>): List<Contact> = sortedBy { c -> ids.indexOf(c.id).let { if (it < 0) Int.MAX_VALUE else it } }

/** In the order they are listed. */
enum class AccountKind { Google, Phone, Sim, WhatsApp, Other }

/** [name] tells accounts of one kind apart (the Google address, the SIM slot); [label]: the app behind an [AccountKind.Other] one. */
data class ContactAccount(val kind: AccountKind, val name: String = "", val label: String = "")

private val SIM = Regex("(^|[^a-z])[ur]?u?sim([^a-z]|$)")
private val ON_PHONE = Regex("local.?phone|contacts?\\.(phone|device|default|local)|huawei\\.phone|local.?account")

/** What a contacts account is, from the type its app or the phone maker gave it (none: saved on the phone). */
fun accountKind(type: String?): AccountKind {
    val t = type?.lowercase().orEmpty()
    return when {
        t == "com.google" -> AccountKind.Google
        t.startsWith("com.whatsapp") -> AccountKind.WhatsApp
        SIM.containsMatchIn(t) -> AccountKind.Sim
        t.isEmpty() || ON_PHONE.containsMatchIn(t) -> AccountKind.Phone
        else -> AccountKind.Other
    }
}

/** [Rejected]: the user declined it. [Blocked]: turned away before it rang. Neither is a missed call. */
enum class CallType { Incoming, Outgoing, Missed, Rejected, Blocked }

data class CallEntry(
    val number: String, val name: String?, val type: CallType, val date: Long,
    val duration: Long, val label: String?, val location: String?,
    /** Calls folded into this Recents row: same number, same type, back to back, same day. */
    val count: Int = 1,
    val photo: String? = null,
) {
    val missed get() = type == CallType.Missed
    val blocked get() = type == CallType.Blocked
    /** Every other call that came in, answered or not, so the Incoming filter still lists declined and blocked ones. */
    val incoming get() = type == CallType.Incoming || type == CallType.Rejected || blocked
    val outgoing get() = type == CallType.Outgoing
}

data class PhoneRow(val label: String, val number: String, val primary: Boolean)

data class ContactDetail(
    val id: Long, val name: String, val starred: Boolean, val org: String?,
    val phones: List<PhoneRow>, val emails: List<String>, val lookupKey: String,
    val photo: String? = null,
)

/** Saved contact that owns a number. */
data class ContactRef(val id: Long, val name: String, val photo: String? = null)

data class NumberInfo(val e164: String, val formatted: String, val location: String, val carrier: String, val lineType: String)

/** What the caller-ID server knows about a number. [aka]: every name people saved it under, with how many people. */
data class RemoteCaller(val name: String?, val spam: Boolean, val place: String?, val carrier: String?, val aka: List<Pair<String, Int>> = emptyList())

data class LookupResult(val info: NumberInfo, val contact: ContactRef?, val remote: RemoteCaller? = null) {
    val raw get() = info.e164
    /** Saved name first, then the server's best name. */
    val name get() = contact?.name ?: remote?.name
    val spam get() = contact == null && remote?.spam == true
    val location get() = remote?.place ?: info.location
    val carrier get() = remote?.carrier ?: info.carrier
}

data class Frequent(val name: String, val number: String, val calls: Int, val photo: String? = null)

enum class CallFilter { All, Missed, Incoming, Outgoing }

enum class ThemeMode { Light, Dark, Auto }

data class CallerIdSettings(val enabled: Boolean, val popup: Boolean, val warnSpam: Boolean = true, val blockSpam: Boolean = false)

/** The result as the user wants to see it: without the red spam warning when "Warn about spam" is off. */
fun LookupResult.spamWarning(on: Boolean) = if (on || remote?.spam != true) this else copy(remote = remote.copy(spam = false))

/** A number the user blocked; [stopped] counts the calls turned away since. */
data class BlockedNumber(val number: String, val at: Long, val stopped: Int)
