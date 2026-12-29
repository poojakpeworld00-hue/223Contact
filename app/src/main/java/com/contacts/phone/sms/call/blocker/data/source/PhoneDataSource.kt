package com.contacts.phone.sms.call.blocker.data.source

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef
import com.contacts.phone.sms.call.blocker.domain.model.PhoneRow

/** Blocking reads of the phone's own contacts and call log; repositories move them off the main thread. Nothing leaves the device. */
class PhoneDataSource(context: Context) {
    private val ctx = context.applicationContext
    private val cr get() = ctx.contentResolver

    fun has(perm: String) = ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    fun contacts(): List<Contact> {
        if (!has(Manifest.permission.READ_CONTACTS)) return emptyList()
        val byId = LinkedHashMap<Long, Contact>()
        cr.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED),
            null, null,
            "${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC, ${Phone.IS_SUPER_PRIMARY} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val type = Phone.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString()
                val old = byId[id]
                byId[id] = if (old == null) {
                    Contact(id, c.getString(1) ?: c.getString(2) ?: "", c.getString(2) ?: "", type, c.getInt(5) == 1)
                } else if (type in old.types) old else old.copy(types = old.types + " · " + type)
            }
        }
        return byId.values.toList()
    }

    fun calls(limit: Int = Int.MAX_VALUE, liveNames: Boolean = true): List<CallEntry> {
        if (!has(Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<CallEntry>()
        cr.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE,
                CallLog.Calls.DURATION, CallLog.Calls.CACHED_NUMBER_TYPE, CallLog.Calls.CACHED_NUMBER_LABEL,
                CallLog.Calls.GEOCODED_LOCATION,
            ),
            null, null, "${CallLog.Calls.DATE} DESC",
        )?.use { c ->
            // The call log's CACHED_NAME outlives a deleted contact, so names come from the live contacts (one lookup per number).
            // Without contacts access the cached name is all there is.
            val live = liveNames && has(Manifest.permission.READ_CONTACTS)
            val known = HashMap<String, Pair<String, String>?>()
            while (c.moveToNext() && out.size < limit) {
                val number = c.getString(0) ?: ""
                val (name, label) = if (live) known.getOrPut(number) { liveName(number) } ?: (null to null)
                else c.getString(1)?.takeIf { it.isNotBlank() }?.let { it to cachedLabel(c.getInt(5), c.getString(6)) } ?: (null to null)
                out += CallEntry(number, name, callType(c.getInt(2)), c.getLong(3), c.getLong(4), label, c.getString(7)?.takeIf { it.isNotBlank() })
            }
        }
        return out
    }

    /** The call log's cached number type; none saved (type 0, no label) is null, not Android's "Custom". */
    private fun cachedLabel(type: Int, label: String?) =
        if (type == 0 && label.isNullOrBlank()) null else Phone.getTypeLabel(ctx.resources, type, label).toString()

    /** Name and number-type label of the saved contact for [number], or null when no contact has it. */
    private fun liveName(number: String): Pair<String, String>? {
        if (number.isBlank()) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            cr.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.TYPE, PhoneLookup.LABEL), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { it to Phone.getTypeLabel(ctx.resources, c.getInt(1), c.getString(2)).toString() } else null
            }
        }.getOrNull()
    }

    fun findByNumber(number: String): ContactRef? {
        if (number.isBlank() || !has(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return cr.query(uri, arrayOf(PhoneLookup._ID, PhoneLookup.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) ContactRef(c.getLong(0), c.getString(1) ?: number) else null
        }
    }

    fun detail(id: Long): ContactDetail? {
        if (!has(Manifest.permission.READ_CONTACTS)) return null
        val head = cr.query(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            arrayOf(Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED, Contacts.LOOKUP_KEY), null, null, null,
        )?.use { c -> if (c.moveToFirst()) Triple(c.getString(0) ?: "", c.getInt(1) == 1, c.getString(2) ?: "") else null } ?: return null
        val phones = ArrayList<PhoneRow>()
        val emails = ArrayList<String>()
        var org: String? = null
        cr.query(
            Data.CONTENT_URI,
            arrayOf(Data.MIMETYPE, Data.DATA1, Data.DATA2, Data.DATA3, Data.IS_SUPER_PRIMARY, Data.DATA4),
            "${Data.CONTACT_ID}=?", arrayOf(id.toString()), null,
        )?.use { c ->
            while (c.moveToNext()) {
                val v = c.getString(1) ?: continue
                when (c.getString(0)) {
                    Phone.CONTENT_ITEM_TYPE -> if (phones.none { PhoneNumberUtils.compare(it.number, v) }) {
                        phones += PhoneRow(Phone.getTypeLabel(ctx.resources, c.getInt(2), c.getString(3)).toString(), v, c.getInt(4) == 1)
                    }
                    Email.CONTENT_ITEM_TYPE -> if (v !in emails) emails += v
                    // DATA1 = company, DATA4 = job title
                    Organization.CONTENT_ITEM_TYPE -> org = listOfNotNull(c.getString(5)?.takeIf { it.isNotBlank() }, v.takeIf { it.isNotBlank() }).joinToString(" · ")
                }
            }
        }
        return ContactDetail(id, head.first, head.second, org?.ifBlank { null }, phones, emails, head.third)
    }

    fun setStarred(id: Long, starred: Boolean) {
        if (!has(Manifest.permission.WRITE_CONTACTS)) return
        com.contacts.phone.sms.call.blocker.Analytics.action(ctx, if (starred) "favorite_add" else "favorite_remove")
        cr.update(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            ContentValues().apply { put(Contacts.STARRED, if (starred) 1 else 0) }, null, null,
        )
    }
}

/** The call log's TYPE column as our [CallType]. */
internal fun callType(t: Int) = when (t) {
    CallLog.Calls.OUTGOING_TYPE -> CallType.Outgoing
    CallLog.Calls.MISSED_TYPE -> CallType.Missed
    CallLog.Calls.REJECTED_TYPE -> CallType.Rejected
    CallLog.Calls.BLOCKED_TYPE -> CallType.Blocked
    else -> CallType.Incoming
}
