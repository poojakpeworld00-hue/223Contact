package com.contacts.phone.sms.call.blocker.ui.lookup

import android.content.Context
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.domain.model.LookupResult
import com.google.i18n.phonenumbers.PhoneNumberToTimeZonesMapper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import org.json.JSONObject
import com.contacts.phone.sms.call.blocker.ui.common.flag
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Name reveal (reference LookupReveal): each caller-ID name (not a saved contact, not spam) stays hidden until the user
 * watches a rewarded ad for it: the main name ("HiddenName" → "NameUnlocked") and the "Also known as" names. A reveal lasts
 * for that look only: a new lookup of the number blurs them again. At most `lookup_reveal.daily_limit` reveals a day
 * (default 5, 0 = no cap). `lookup_reveal.enabled: false` shows every name openly.
 */
object LookupReveal {
    private const val QUOTA = "reveal_quota"
    private fun cfg(c: Context): JSONObject? = AdConfig.obj(c, "lookup_reveal")
    private fun enabled(c: Context) = cfg(c)?.optBoolean("enabled", true) ?: true
    fun limit(c: Context) = (cfg(c)?.optInt("daily_limit", 5) ?: 5).coerceAtLeast(0)

    /** One reveal unlocks one name of one number. */
    private fun id(number: String, name: String) = LookupStore.key(number) + "|" + name.trim().lowercase()

    /** Names revealed in this look, in memory only: they blur again on the next lookup or launch. */
    private val revealed = mutableSetOf<String>()

    fun isRevealed(number: String, name: String) = synchronized(revealed) { id(number, name) in revealed }

    /** A new lookup of [number] starts: its names need a fresh reveal. */
    fun forget(number: String) = synchronized(revealed) { revealed.removeAll { it.startsWith(LookupStore.key(number) + "|") } }

    /**
     * True when [name] (default: [r]'s caller-ID name) is behind a reveal at all, revealed yet or not. A saved number's main
     * name is the user's own, so it never is; [other] names (what other people saved it as) are, even for a saved number.
     */
    fun gated(c: Context, r: LookupResult, name: String? = r.remote?.name, other: Boolean = false) =
        enabled(c) && (r.contact == null || other) && !r.spam && (!other || !name.isNullOrBlank())

    /** True while [name] still needs a reveal. A number not in our data is gated too: reward first, then "Data not found". */
    fun hidden(c: Context, r: LookupResult, name: String? = r.remote?.name, other: Boolean = false) =
        gated(c, r, name, other) && !isRevealed(r.raw, name.orEmpty())

    private fun quota(c: Context) = c.getSharedPreferences(QUOTA, Context.MODE_PRIVATE)
    fun used(c: Context): Int = quota(c).let { if (it.getString("day", null) == LocalDate.now().toString()) it.getInt("count", 0) else 0 }

    /** Reveals left today, or null with no daily cap. */
    fun left(c: Context): Int? = limit(c).takeIf { it > 0 }?.let { (it - used(c)).coerceAtLeast(0) }

    /** False once today's reveals are used up. */
    fun canReveal(c: Context) = limit(c).let { it == 0 || used(c) < it }

    /** The reveal was earned: counts once against today's limit and shows [names] of [number] until its next lookup. */
    fun reveal(c: Context, number: String, names: Collection<String>) {
        com.contacts.phone.sms.call.blocker.Analytics.action(c, "lookup_reveal")
        // Design "LookupNotFound": a reveal only counts when a name is found.
        if (names.any { it.isNotBlank() }) quota(c).edit { putString("day", LocalDate.now().toString()); putInt("count", used(c) + 1) }
        synchronized(revealed) { names.forEach { revealed += id(number, it) } }
    }

    /** Milliseconds until local midnight, when the daily limit resets. */
    fun msToReset(): Long {
        val now = LocalDateTime.now()
        return ChronoUnit.MILLIS.between(now, now.toLocalDate().plusDays(1).atStartOfDay())
    }

    /** "Rahul Kumar" → "R•••• K••••": what Android 11 and older show instead of a blur. */
    fun masked(name: String) = name.split(' ').filter { it.isNotBlank() }
        .joinToString(" ") { it.take(1) + "•".repeat((it.length - 1).coerceIn(2, 5)) }.ifBlank { "•••••" }
}

/** What Number Lookup remembers per number for its history: the caller-ID name, spam verdict and when it was looked up. */
object LookupStore {
    private const val NAMES = "lookup_names"

    internal fun key(number: String) = number.filter { it.isDigit() }.takeLast(10)

    fun keep(c: Context, number: String, name: String?, spam: Boolean) {
        if (name.isNullOrBlank() && !spam) return
        val p = c.getSharedPreferences(NAMES, Context.MODE_PRIVATE)
        val all = runCatching { JSONObject(p.getString("map", "{}")!!) }.getOrDefault(JSONObject())
        all.remove(key(number))
        all.put(key(number), JSONObject().put("n", name.orEmpty()).put("s", spam))
        // Recent lookups keeps 20 numbers; JSONObject keeps insertion order, so the oldest go first.
        while (all.length() > 40) all.remove(all.keys().next())
        p.edit { putString("map", all.toString()) }
    }

    fun seen(c: Context, number: String, at: Long = System.currentTimeMillis()) {
        val p = c.getSharedPreferences(NAMES, Context.MODE_PRIVATE)
        val all = runCatching { JSONObject(p.getString("times", "{}")!!) }.getOrDefault(JSONObject())
        all.remove(key(number)); all.put(key(number), at)
        while (all.length() > 40) all.remove(all.keys().next())
        p.edit { putString("times", all.toString()) }
    }

    fun at(c: Context, number: String): Long? = runCatching {
        JSONObject(c.getSharedPreferences(NAMES, Context.MODE_PRIVATE).getString("times", "{}")!!).optLong(key(number), 0L).takeIf { it > 0 }
    }.getOrNull()

    fun kept(c: Context, number: String): Pair<String, Boolean>? = runCatching {
        JSONObject(c.getSharedPreferences(NAMES, Context.MODE_PRIVATE).getString("map", "{}")!!).optJSONObject(key(number))
            ?.let { it.optString("n") to it.optBoolean("s") }
    }.getOrNull()

}

/** Country, flag and the local time where the number is registered ("6:20 PM IST"), from libphonenumber. */
data class NumberFacts(val country: String, val flag: String, val localTime: String)

internal fun numberFacts(e164: String): NumberFacts {
    val util = PhoneNumberUtil.getInstance()
    val parsed = runCatching { util.parse(e164, null) }.getOrNull() ?: return NumberFacts("—", "", "—")
    val region = util.getRegionCodeForNumber(parsed).orEmpty()
    val country = Locale("", region).displayCountry.ifBlank { "—" }
    val flag = flag(region)
    val unknown = PhoneNumberToTimeZonesMapper.getUnknownTimeZone()
    val zone = runCatching { PhoneNumberToTimeZonesMapper.getInstance().getTimeZonesForNumber(parsed).firstOrNull { it != unknown } }.getOrNull()
    val time = zone?.let { SimpleDateFormat("h:mm a z", Locale.getDefault()).apply { timeZone = TimeZone.getTimeZone(it) }.format(Date()) } ?: "—"
    return NumberFacts(country, flag, time)
}
