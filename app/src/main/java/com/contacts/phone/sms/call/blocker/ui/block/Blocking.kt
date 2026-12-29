package com.contacts.phone.sms.call.blocker.ui.block

import android.app.role.RoleManager
import android.content.Context
import android.os.Build

/** Blocking works only while Contacts is the "Caller ID & spam app" (call-screening role, Android 10+). */
object CallBlocking {
    private fun roles(ctx: Context) = if (Build.VERSION.SDK_INT >= 29) ctx.getSystemService(RoleManager::class.java) else null

    /** The device can turn calls away at all. */
    fun supported(ctx: Context) = roles(ctx)?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true

    /** Blocked numbers are turned away right now. */
    fun active(ctx: Context) = roles(ctx)?.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) == true
}
