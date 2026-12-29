package com.contacts.phone.sms.call.blocker.data.local

import android.content.Context
import com.contacts.phone.sms.call.blocker.Analytics
import android.telephony.TelephonyManager
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.domain.model.BlockedNumber
import com.contacts.phone.sms.call.blocker.domain.repository.BlockListRepository
import com.contacts.phone.sms.call.blocker.domain.repository.NumberProblem
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/** Blocked numbers in their own SharedPreferences file: number → "blockedAt,stopped". */
class BlockStore(ctx: Context) : BlockListRepository {
    private val app = ctx.applicationContext
    private val sp = ctx.applicationContext.getSharedPreferences("blocked", Context.MODE_PRIVATE)
    private val region = (ctx.getSystemService(TelephonyManager::class.java)?.simCountryIso?.takeIf { it.length == 2 } ?: Locale.getDefault().country).uppercase(Locale.ROOT)
    private val _blocked = MutableStateFlow(read())
    override val blocked: StateFlow<List<BlockedNumber>> = _blocked.asStateFlow()

    private fun read() = sp.all.mapNotNull { (n, v) ->
        val parts = (v as? String)?.split(',') ?: return@mapNotNull null
        BlockedNumber(n, parts[0].toLongOrNull() ?: 0L, parts.getOrNull(1)?.toIntOrNull() ?: 0)
    }.sortedByDescending { it.at }

    /** The blocked list with its numbers parsed once: lists ask [isBlocked] for every row. */
    @Volatile private var keyed: Pair<List<BlockedNumber>, List<NumberKey>>? = null

    private fun matches(number: String): List<BlockedNumber> {
        val all = _blocked.value
        val keys = keyed?.takeIf { it.first === all }?.second ?: all.map { NumberKey(it.number, region) }.also { keyed = all to it }
        val asked = NumberKey(number, region)
        return all.filterIndexed { i, _ -> keys[i].same(asked) }
    }

    override fun isBlocked(number: String) = matches(number).isNotEmpty()

    override fun problem(number: String) = numberProblem(number, region)

    // Every block goes through here (block page, Recents, call-back screen), so the number is checked here too.
    @Synchronized override fun block(number: String): Boolean {
        val n = number.trim()
        if (problem(n) != null) return false
        if (isBlocked(n)) return true
        sp.edit(commit = true) { putString(n, "${System.currentTimeMillis()},0") }
        _blocked.value = read()
        Analytics.action(app, "block_add")
        return true
    }

    @Synchronized override fun unblock(number: String) {
        val hits = matches(number)
        sp.edit(commit = true) { hits.forEach { remove(it.number) } }
        _blocked.value = read()
        if (hits.isNotEmpty()) Analytics.action(app, "block_remove")
    }

    @Synchronized override fun stopped(number: String) {
        val hit = matches(number).firstOrNull() ?: return
        sp.edit(commit = true) { putString(hit.number, "${hit.at},${hit.stopped + 1}") }
        _blocked.value = read()
        Analytics.log(app, "block_call_stopped")
    }
}

/** Same number in any format: equal digits, or the same country and national number ("+91 98201 77310" = "098201 77310" in India). */
internal class NumberKey(number: String, region: String) {
    private val digits = number.filter(Char::isDigit)
    private val national by lazy { national(number, region) }

    fun same(o: NumberKey): Boolean {
        if (digits.isEmpty() || o.digits.isEmpty()) return false
        if (digits == o.digits) return true
        val n = national ?: return false
        return n.second.length >= 6 && n == o.national
    }
}

/**
 * Typed number check: digits with optional spaces, dashes and brackets, "+" only first, 3–15 digits (E.164 max).
 * Up to 6 digits without "+" is a short code (SMS senders, service numbers); anything longer must be a real number
 * range for its country ([region] when there's no "+"). shortcut: ranges come from the bundled libphonenumber
 * metadata, so a brand-new range is refused until the library is updated.
 */
internal fun numberProblem(input: String, region: String): NumberProblem? {
    val t = input.trim()
    val digits = t.count(Char::isDigit)
    if (digits == 0) return NumberProblem.EMPTY
    if (t.any { !it.isDigit() && it !in "+ -()" } || t.lastIndexOf('+') > 0 || digits !in 3..15) return NumberProblem.INVALID
    // 112, 100, 911…: never blockable, whatever the length rules below say.
    val dial = t.filter { it.isDigit() || it == '+' }
    if (runCatching { com.google.i18n.phonenumbers.ShortNumberInfo.getInstance().isEmergencyNumber(dial, region) }.getOrDefault(false)) return NumberProblem.EMERGENCY
    if (!t.startsWith('+') && digits <= 6) return null
    val ok = runCatching { PhoneNumberUtil.getInstance().let { it.isValidNumber(it.parse(t, region)) } }.getOrDefault(false)
    return if (ok) null else NumberProblem.INVALID
}

/** (country code, national number); a number without "+" takes the SIM's country. */
private fun national(n: String, region: String): Pair<Int, String>? = runCatching {
    val util = PhoneNumberUtil.getInstance()
    val p = util.parse(n, region)
    p.countryCode to util.getNationalSignificantNumber(p)
}.getOrNull()
