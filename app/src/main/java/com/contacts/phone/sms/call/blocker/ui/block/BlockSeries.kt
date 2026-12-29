package com.contacts.phone.sms.call.blocker.ui.block

import android.content.Context
import android.content.SharedPreferences
import android.telephony.TelephonyManager
import androidx.core.content.edit
import com.google.i18n.phonenumbers.PhoneNumberUtil
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * "Block a series": number prefixes ("+91 140", "140") kept beside BlockStore, which only holds whole numbers.
 * Stored as prefix → blockedAt in their own SharedPreferences file.
 * shortcut: BlockScreening must call [matches] for series to actually turn calls away; until the lead wires it, series are listed only.
 */
object BlockSeries {
    data class Series(val prefix: String, val at: Long)

    private var sp: SharedPreferences? = null
    private var region = "US"
    private val all = MutableStateFlow<List<Series>>(emptyList())

    private fun prefs(ctx: Context): SharedPreferences = sp ?: synchronized(this) {
        sp ?: ctx.applicationContext.getSharedPreferences("blocked_series", Context.MODE_PRIVATE).also {
            sp = it
            region = (ctx.getSystemService(TelephonyManager::class.java)?.simCountryIso?.takeIf { r -> r.length == 2 } ?: Locale.getDefault().country).uppercase(Locale.ROOT)
            all.value = read(it)
        }
    }

    private fun read(p: SharedPreferences) = p.all.mapNotNull { (k, v) -> (v as? Long)?.let { Series(k, it) } }.sortedByDescending { it.at }

    fun all(ctx: Context): StateFlow<List<Series>> { prefs(ctx); return all }

    /** "+91 140-22" → "+9114022"; null unless 3–12 digits with an optional leading "+". */
    fun normalize(input: String): String? {
        val t = input.trim()
        if (t.any { !it.isDigit() && it !in "+ -()" } || t.lastIndexOf('+') > 0) return null
        val digits = t.filter(Char::isDigit)
        if (digits.length !in 3..12) return null
        return (if (t.startsWith('+')) "+" else "") + digits
    }

    @Synchronized fun add(ctx: Context, prefix: String) {
        val p = prefs(ctx)
        if (p.contains(prefix)) return
        p.edit(commit = true) { putLong(prefix, System.currentTimeMillis()) }
        all.value = read(p)
    }

    @Synchronized fun remove(ctx: Context, prefix: String) {
        val p = prefs(ctx)
        p.edit(commit = true) { remove(prefix) }
        all.value = read(p)
    }

    /** [number] starts with a blocked series: "+91…" prefixes match the international form, bare ones the national or dialled digits. */
    fun matches(ctx: Context, number: String): Boolean {
        val list = all(ctx).value
        if (list.isEmpty()) return false
        val dialled = number.filter(Char::isDigit)
        if (dialled.isEmpty()) return false
        val parsed = runCatching { PhoneNumberUtil.getInstance().let { u -> u.parse(number, region).let { it.countryCode.toString() to u.getNationalSignificantNumber(it) } } }.getOrNull()
        return list.any { s ->
            val d = s.prefix.filter(Char::isDigit)
            if (s.prefix.startsWith('+')) dialled.startsWith(d) || parsed?.let { (cc, nat) -> (cc + nat).startsWith(d) } == true
            else dialled.startsWith(d) || parsed?.second?.startsWith(d) == true
        }
    }
}
