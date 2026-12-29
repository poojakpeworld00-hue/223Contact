package com.contacts.phone.sms.call.blocker.data.source

import com.contacts.phone.sms.call.blocker.R
import android.content.Context
import android.telephony.TelephonyManager
import com.contacts.phone.sms.call.blocker.domain.model.NumberInfo
import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberToCarrierMapper
import com.google.i18n.phonenumbers.PhoneNumberUtil
import com.google.i18n.phonenumbers.PhoneNumberUtil.PhoneNumberType
import com.google.i18n.phonenumbers.Phonenumber
import com.google.i18n.phonenumbers.geocoding.PhoneNumberOfflineGeocoder
import java.util.Locale

/**
 * Offline number facts from Google's libphonenumber metadata: location, carrier and line type.
 */
class NumberInfoSource(context: Context) {
    private val ctx = context.applicationContext
    private val util by lazy { PhoneNumberUtil.getInstance() }

    fun region(): String {
        val tm = ctx.getSystemService(TelephonyManager::class.java)
        return listOf(tm?.networkCountryIso, tm?.simCountryIso, Locale.getDefault().country)
            .firstOrNull { !it.isNullOrBlank() }?.uppercase() ?: "IN"
    }

    fun countryCode() = "+" + util.getCountryCodeForRegion(region())

    /** Blocking: the first call loads metadata from disk. */
    fun info(raw: String): NumberInfo? {
        val n: Phonenumber.PhoneNumber = try {
            util.parse(raw, region())
        } catch (_: NumberParseException) {
            return null
        }
        if (!util.isPossibleNumber(n)) return null
        val loc = Locale.getDefault()
        val type = when (util.getNumberType(n)) {
            PhoneNumberType.MOBILE -> ctx.getString(R.string.info_line_mobile)
            PhoneNumberType.FIXED_LINE -> ctx.getString(R.string.info_line_landline)
            PhoneNumberType.FIXED_LINE_OR_MOBILE -> ctx.getString(R.string.info_line_mobile_or_landline)
            PhoneNumberType.TOLL_FREE -> ctx.getString(R.string.info_line_toll_free)
            PhoneNumberType.VOIP -> ctx.getString(R.string.info_line_voip)
            PhoneNumberType.PREMIUM_RATE -> ctx.getString(R.string.info_line_premium)
            else -> ctx.getString(R.string.info_unknown)
        }
        return NumberInfo(
            e164 = util.format(n, PhoneNumberUtil.PhoneNumberFormat.E164),
            formatted = util.format(n, PhoneNumberUtil.PhoneNumberFormat.INTERNATIONAL),
            location = PhoneNumberOfflineGeocoder.getInstance().getDescriptionForNumber(n, loc).ifBlank { ctx.getString(R.string.info_unknown) },
            carrier = PhoneNumberToCarrierMapper.getInstance().getNameForNumber(n, loc).ifBlank { ctx.getString(R.string.info_unknown) },
            lineType = type,
        )
    }

    data class UploadRow(val e164: String, val name: String, val city: String?, val state: String?)

    /**
     * Phone book → upload rows: valid numbers only, as E.164, each once. Location columns follow the reference app
     * without a device location: a home-country number gets its own region (India: telecom circle) in `state`,
     * a foreign one its region in `city` and its country in `state` (the API has no country column).
     */
    fun uploadRows(contacts: List<Pair<String, String>>, region: String = region()): List<UploadRow> {
        val seen = HashSet<String>()
        return contacts.mapNotNull { (rawName, rawNumber) ->
            val name = rawName.trim()
            val n = runCatching { util.parse(rawNumber.trim(), region) }.getOrNull()
            if (name.isEmpty() || n == null || !util.isValidNumber(n)) return@mapNotNull null
            val e164 = util.format(n, PhoneNumberUtil.PhoneNumberFormat.E164)
            if (!seen.add(e164)) return@mapNotNull null
            val numberRegion = util.getRegionCodeForNumber(n) ?: region
            val country = Locale("", numberRegion).getDisplayCountry(Locale.ENGLISH).takeIf { it.isNotBlank() && it != numberRegion }
            val area = PhoneNumberOfflineGeocoder.getInstance().getDescriptionForNumber(n, Locale.ENGLISH)
                .trim().takeIf { it.isNotEmpty() && !it.equals(country, true) }
            if (numberRegion == region) UploadRow(e164, name, null, area) else UploadRow(e164, name, area, country)
        }
    }
}
