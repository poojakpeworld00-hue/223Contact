package com.contacts.phone.sms.call.blocker.ui.common

import android.Manifest
import com.contacts.phone.sms.call.blocker.R
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telecom.PhoneAccount
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.core.content.ContextCompat

/** Hands each action to the system app that owns it (dialer, messages, contacts editor). */
object Intents {
    fun open(ctx: Context, i: Intent) {
        if (ctx !is Activity) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        com.contacts.phone.sms.call.blocker.notify.OwnTrip.mark()
        try {
            ctx.startActivity(i)
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(ctx, ctx.getString(R.string.common_no_app), Toast.LENGTH_SHORT).show()
        } catch (_: RuntimeException) { // not allowed, or too much data (sharing thousands of contacts)
            Toast.makeText(ctx, ctx.getString(R.string.common_not_allowed), Toast.LENGTH_SHORT).show()
        }
    }

    private const val CALL_PERM_REQ = 4107
    private var pendingCall: String? = null

    /** Calls [number] directly; without CALL_PHONE, asks for it from the app's screens (until refused twice), else opens the dialer. */
    fun call(ctx: Context, number: String) {
        val main = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is com.contacts.phone.sms.call.blocker.MainActivity } as? Activity
        if (main == null || ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED || Perms.deniedTwice(ctx, Perms.P.CALLS)) return place(ctx, number)
        pendingCall = number
        androidx.core.app.ActivityCompat.requestPermissions(main, arrayOf(Manifest.permission.CALL_PHONE), CALL_PERM_REQ)
    }

    /** MainActivity's permission result: the pending call goes ahead, direct when allowed, through the dialer when not. */
    fun onPermissionResult(a: Activity, code: Int) {
        if (code != CALL_PERM_REQ) return
        Perms.answered(a, "call", Perms.P.CALLS)
        pendingCall?.let { pendingCall = null; place(a, it) }
    }

    private fun place(ctx: Context, number: String) {
        val uri = Uri.fromParts("tel", number, null)
        val direct = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "call_start", "source" to "app")
        open(ctx, Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri))
    }

    /** The carrier's voicemail; the phone app answers when none is set up. */
    fun voicemail(ctx: Context) {
        val direct = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        open(ctx, Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.parse("voicemail:")))
    }

    /** Whether a SIM in this phone says it can make video calls now; false without the phone permission. */
    fun canVideo(ctx: Context): Boolean = try {
        val telecom = ctx.getSystemService(TelecomManager::class.java)
        telecom?.callCapablePhoneAccounts.orEmpty().any { telecom.getPhoneAccount(it)?.hasCapabilities(PhoneAccount.CAPABILITY_VIDEO_CALLING) == true }
    } catch (_: SecurityException) {
        false
    }

    /** A video call: the dialer is asked to start with video; phones or carriers without video calling fall back to a voice call. */
    fun video(ctx: Context, number: String) {
        com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "video_call_click")
        val direct = ContextCompat.checkSelfPermission(ctx, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        open(ctx, Intent(if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)).putExtra("android.telecom.extra.START_CALL_WITH_VIDEO_STATE", 3))
    }

    /** The SMS app at [number], with [text] already written. */
    fun sms(ctx: Context, number: String, text: String? = null) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "sms_click").let { open(ctx, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)).putExtra("sms_body", text)) }

    /** WhatsApp chat with a number in international form ("+91…"); wa.me wants digits only. */
    fun whatsapp(ctx: Context, e164: String) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "whatsapp_click").let { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/" + e164.filter(Char::isDigit)))) }

    fun email(ctx: Context, to: String) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "email_click").let { open(ctx, Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", to, null))) }

    fun save(ctx: Context, number: String?) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "contact_save_click").let { open(
        ctx,
        Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .apply { if (number != null) putExtra(ContactsContract.Intents.Insert.PHONE, number) },
    ) }

    /** The system contact picker, then that contact's editor with [number] added. */
    fun addToExisting(ctx: Context, number: String) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "contact_add_existing_click").let { open(
        ctx,
        Intent(Intent.ACTION_INSERT_OR_EDIT).setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE).putExtra(ContactsContract.Intents.Insert.PHONE, number),
    ) }

    fun edit(ctx: Context, id: Long) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "contact_edit_click").let {
        open(ctx, Intent(Intent.ACTION_EDIT, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id))) }

    fun share(ctx: Context, lookupKey: String) {
        com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "contact_share_click")
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_VCARD_URI, lookupKey)
        val send = Intent(Intent.ACTION_SEND).setType(ContactsContract.Contacts.CONTENT_VCARD_TYPE)
            .putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        open(ctx, Intent.createChooser(send, null))
    }

    fun shareText(ctx: Context, text: String) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "share_click").let {
        open(ctx, Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)) }

    fun rate(ctx: Context) = com.contacts.phone.sms.call.blocker.Analytics.action(ctx, "rate_click").let { open(ctx, Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=${ctx.packageName}"))) }

    /** This app's App info page, where the system Uninstall button is (needs no permission, unlike ACTION_DELETE). */
    fun appInfo(ctx: Context) = open(ctx, Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", ctx.packageName, null)))
}
