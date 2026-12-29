package com.contacts.phone.sms.call.blocker.ui.navigation

import android.content.Context
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ui.block.CallBlocking
import com.contacts.phone.sms.call.blocker.ui.common.Perms

/**
 * First-run screens between the splash and Home, as the reference's FirstRun: the order from RC `onboarding_flow.order`
 * (e.g. "language,fsi,intro,overlay,default_caller,sms"; [DEFAULT] when blank), a screen with `onboarding_flow.<name>.show`
 * false left out (intro always stays), and each screen only while it still has something to ask.
 */
object FirstRunSteps {
    const val DEFAULT = "language,fsi,intro,overlay,default_caller,sms"

    /** Reference step names → our destinations. */
    private val DEST = mapOf(
        "language" to R.id.language, "fsi" to R.id.access, "intro" to R.id.intro,
        "overlay" to R.id.permission, "default_caller" to R.id.defaultCaller, "sms" to R.id.smsPermission,
    )

    /** Pure: the names in RC [value] ([DEFAULT] when blank) that are known steps, repeats dropped. */
    internal fun names(value: String?): List<String> =
        value.orEmpty().ifBlank { DEFAULT }.lowercase().split(',').map { it.trim() }.filter { it in DEST }.distinct()

    /** This run's first-run destinations, in order. */
    fun order(c: Context): List<Int> {
        val flow = AdConfig.obj(c, "onboarding_flow")
        return names(flow?.optString("order"))
            .filter { it == "intro" || flow?.optJSONObject(it)?.optBoolean("show", true) != false }
            .map { DEST.getValue(it) }
    }

    fun due(c: Context, dest: Int) = when (dest) {
        R.id.access -> Perms.pageDue(c, Perms.P.FSI)
        R.id.permission -> Perms.pageDue(c, Perms.P.OVERLAY)
        R.id.smsPermission -> Perms.pageDue(c, Perms.P.SMS) && !Perms.deniedTwice(c, Perms.P.SMS)
        R.id.defaultCaller -> CallBlocking.supported(c) && !CallBlocking.active(c)
        else -> true
    }
}
