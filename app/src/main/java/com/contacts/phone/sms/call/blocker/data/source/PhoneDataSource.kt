package com.contacts.phone.sms.call.blocker.data.source

import android.Manifest
import android.accounts.AccountManager
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.Contacts
import android.provider.ContactsContract.Data
import android.provider.ContactsContract.PhoneLookup
import android.provider.ContactsContract.RawContacts
import android.telephony.PhoneNumberUtils
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.domain.model.AccountKind
import com.contacts.phone.sms.call.blocker.domain.model.CallEntry
import com.contacts.phone.sms.call.blocker.domain.model.CallType
import com.contacts.phone.sms.call.blocker.domain.model.Contact
import com.contacts.phone.sms.call.blocker.domain.model.ContactAccount
import com.contacts.phone.sms.call.blocker.domain.model.ContactDetail
import com.contacts.phone.sms.call.blocker.domain.model.ContactRef
import com.contacts.phone.sms.call.blocker.domain.model.PhoneRow
import com.contacts.phone.sms.call.blocker.domain.model.accountKind

/** Blocking reads of the phone's own contacts and call log; repositories move them off the main thread. Nothing leaves the device. */
class PhoneDataSource(context: Context) {
    private val ctx = context.applicationContext
    private val cr get() = ctx.contentResolver

    fun has(perm: String) = ContextCompat.checkSelfPermission(ctx, perm) == PackageManager.PERMISSION_GRANTED

    fun contacts(): List<Contact> {
        if (!has(Manifest.permission.READ_CONTACTS)) return emptyList()
        val byId = LinkedHashMap<Long, Contact>()
        val stored = runCatching { accounts() }.getOrDefault(emptyMap()) // the list matters more than where it is kept
        cr.query(
            Phone.CONTENT_URI,
            arrayOf(Phone.CONTACT_ID, Phone.DISPLAY_NAME_PRIMARY, Phone.NUMBER, Phone.TYPE, Phone.LABEL, Phone.STARRED, Phone.PHOTO_URI),
            null, null,
            "${Phone.DISPLAY_NAME_PRIMARY} COLLATE LOCALIZED ASC, ${Phone.IS_SUPER_PRIMARY} DESC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val type = Phone.getTypeLabel(ctx.resources, c.getInt(3), c.getString(4)).toString()
                val old = byId[id]
                byId[id] = if (old == null) {
                    Contact(id, c.getString(1) ?: c.getString(2) ?: "", c.getString(2) ?: "", type, c.getInt(5) == 1, c.getString(6), stored[id].orEmpty())
                } else if (type in old.types) old else old.copy(types = old.types + " · " + type)
            }
        }
        return byId.values.toList()
    }

    /** Contact id → the accounts it is stored in. */
    private fun accounts(): Map<Long, List<ContactAccount>> {
        val names = HashMap<String, String>()
        val types by lazy { AccountManager.get(ctx).authenticatorTypes }
        fun label(type: String) = names.getOrPut(type) {
            types.firstOrNull { it.type == type }?.let { ctx.packageManager.getText(it.packageName, it.labelId, null) }?.toString().orEmpty()
        }
        val out = HashMap<Long, List<ContactAccount>>()
        val made = HashMap<Pair<String?, String?>, ContactAccount>()
        cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts.CONTACT_ID, RawContacts.ACCOUNT_TYPE, RawContacts.ACCOUNT_NAME), "${RawContacts.DELETED}=0", null, null)?.use { c ->
            while (c.moveToNext()) {
                val type = c.getString(1)
                val account = made.getOrPut(type to c.getString(2)) {
                    when (val kind = accountKind(type)) {
                        AccountKind.Phone -> ContactAccount(kind)
                        AccountKind.WhatsApp -> ContactAccount(kind, if (type == "com.whatsapp") "WhatsApp" else "WhatsApp Business")
                        AccountKind.Other -> ContactAccount(kind, c.getString(2).orEmpty().ifBlank { type }, label(type))
                        else -> ContactAccount(kind, c.getString(2).orEmpty())
                    }
                }
                val id = c.getLong(0)
                val old = out[id]
                if (old == null) out[id] = listOf(account) else if (account !in old) out[id] = old + account
            }
        }
        return out
    }

    fun calls(limit: Int = Int.MAX_VALUE, liveNames: Boolean = true): List<CallEntry> {
        if (!has(Manifest.permission.READ_CALL_LOG)) return emptyList()
        val out = ArrayList<CallEntry>()
        cr.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE,
                CallLog.Calls.DURATION, CallLog.Calls.CACHED_NUMBER_TYPE, CallLog.Calls.CACHED_NUMBER_LABEL,
                CallLog.Calls.GEOCODED_LOCATION, CallLog.Calls.CACHED_PHOTO_URI,
            ),
            null, null, "${CallLog.Calls.DATE} DESC",
        )?.use { c ->
            // The call log's CACHED_NAME outlives a deleted contact, so names come from the live contacts (one lookup per number).
            // Without contacts access the cached name is all there is.
            val live = liveNames && has(Manifest.permission.READ_CONTACTS)
            val known = HashMap<String, Saved?>()
            while (c.moveToNext() && out.size < limit) {
                val number = c.getString(0) ?: ""
                val who = if (live) known.getOrPut(number) { liveName(number) }
                else c.getString(1)?.takeIf { it.isNotBlank() }?.let { Saved(it, cachedLabel(c.getInt(5), c.getString(6)), c.getString(8)) }
                out += CallEntry(number, who?.name, callType(c.getInt(2)), c.getLong(3), c.getLong(4), who?.label, c.getString(7)?.takeIf { it.isNotBlank() }, photo = who?.photo)
            }
        }
        return out
    }

    /** The call log's cached number type; none saved (type 0, no label) is null, not Android's "Custom". */
    private fun cachedLabel(type: Int, label: String?) =
        if (type == 0 && label.isNullOrBlank()) null else Phone.getTypeLabel(ctx.resources, type, label).toString()

    private class Saved(val name: String, val label: String?, val photo: String?)

    /** The saved contact for [number], or null when no contact has it. */
    private fun liveName(number: String): Saved? {
        if (number.isBlank()) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return runCatching {
            cr.query(uri, arrayOf(PhoneLookup.DISPLAY_NAME, PhoneLookup.TYPE, PhoneLookup.LABEL, PhoneLookup.PHOTO_URI), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0)?.takeIf { it.isNotBlank() }?.let { Saved(it, Phone.getTypeLabel(ctx.resources, c.getInt(1), c.getString(2)).toString(), c.getString(3)) } else null
            }
        }.getOrNull()
    }

    fun findByNumber(number: String): ContactRef? {
        if (number.isBlank() || !has(Manifest.permission.READ_CONTACTS)) return null
        val uri = Uri.withAppendedPath(PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
        return cr.query(uri, arrayOf(PhoneLookup._ID, PhoneLookup.DISPLAY_NAME, PhoneLookup.PHOTO_URI), null, null, null)?.use { c ->
            if (c.moveToFirst()) ContactRef(c.getLong(0), c.getString(1) ?: number, c.getString(2)) else null
        }
    }

    fun detail(id: Long): ContactDetail? {
        if (!has(Manifest.permission.READ_CONTACTS)) return null
        var photo: String? = null
        val head = cr.query(
            ContentUris.withAppendedId(Contacts.CONTENT_URI, id),
            arrayOf(Contacts.DISPLAY_NAME_PRIMARY, Contacts.STARRED, Contacts.LOOKUP_KEY, Contacts.PHOTO_URI), null, null, null,
        )?.use { c -> if (c.moveToFirst()) { photo = c.getString(3); Triple(c.getString(0) ?: "", c.getInt(1) == 1, c.getString(2) ?: "") } else null } ?: return null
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
        return ContactDetail(id, head.first, head.second, org?.ifBlank { null }, phones, emails, head.third, photo)
    }

    /** Saves [jpeg] as the contact's picture, or removes the pictures it has (null). */
    fun setPhoto(id: Long, jpeg: ByteArray?): Boolean {
        if (!has(Manifest.permission.WRITE_CONTACTS)) return false
        val mine = "${Data.CONTACT_ID}=? AND ${Data.MIMETYPE}=?"
        if (jpeg == null) return cr.delete(Data.CONTENT_URI, mine, arrayOf(id.toString(), Photo.CONTENT_ITEM_TYPE)) > 0
        // One person can be stored in several accounts: the picture goes where it is kept best (Google syncs it; SIM cards and WhatsApp hold none).
        val rank = listOf(AccountKind.Google, AccountKind.Phone, AccountKind.Other, AccountKind.Sim, AccountKind.WhatsApp)
        val raw = cr.query(RawContacts.CONTENT_URI, arrayOf(RawContacts._ID, RawContacts.ACCOUNT_TYPE), "${RawContacts.CONTACT_ID}=? AND ${RawContacts.DELETED}=0", arrayOf(id.toString()), null)?.use { c ->
            generateSequence { if (c.moveToNext()) c.getLong(0) to rank.indexOf(accountKind(c.getString(1))) else null }.toList()
        }?.minByOrNull { it.second }?.first ?: return false
        val row = cr.query(Data.CONTENT_URI, arrayOf(Data._ID), "${Data.RAW_CONTACT_ID}=? AND ${Data.MIMETYPE}=?", arrayOf(raw.toString(), Photo.CONTENT_ITEM_TYPE), null)
            ?.use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        val v = ContentValues().apply { put(Photo.PHOTO, jpeg); put(Data.IS_PRIMARY, 1); put(Data.IS_SUPER_PRIMARY, 1) }
        if (row != null) return cr.update(ContentUris.withAppendedId(Data.CONTENT_URI, row), v, null, null) > 0
        v.put(Data.RAW_CONTACT_ID, raw)
        v.put(Data.MIMETYPE, Photo.CONTENT_ITEM_TYPE)
        return cr.insert(Data.CONTENT_URI, v) != null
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
