package com.contacts.phone.sms.call.blocker.ads

import android.app.Activity
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.BuildConfig
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability

/**
 * Play in-app update (`In_App_Update_Show`, `_Force_Show`, `_Mode` flexible / immediate, `_Min_Version`, `_Interval`
 * sessions between asks). Below `_Min_Version`, or with `_Force_Show`, the update is immediate (full screen).
 * A finished flexible download installs at once.
 */
object InAppUpdate {
    private var checked = false

    fun check(activity: Activity) {
        if (checked || !AdConfig.bool(activity, "In_App_Update_Show")) return
        checked = true
        val p = activity.getSharedPreferences("ad_counters", android.content.Context.MODE_PRIVATE)
        val session = p.getInt("update_sessions", 0) + 1
        p.edit { putInt("update_sessions", session) }
        val force = AdConfig.bool(activity, "In_App_Update_Force_Show") || BuildConfig.VERSION_CODE < AdConfig.int(activity, "In_App_Update_Min_Version", 0)
        if (!force && (session - 1) % AdConfig.int(activity, "In_App_Update_Interval", 1).coerceAtLeast(1) != 0) return
        val type = if (force || AdConfig.str(activity, "In_App_Update_Mode").equals("immediate", true)) AppUpdateType.IMMEDIATE else AppUpdateType.FLEXIBLE
        val manager = AppUpdateManagerFactory.create(activity)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE || !info.isUpdateTypeAllowed(type) || activity.isFinishing) return@addOnSuccessListener
            if (type == AppUpdateType.FLEXIBLE) {
                lateinit var listener: InstallStateUpdatedListener
                listener = InstallStateUpdatedListener { state ->
                    if (state.installStatus() == InstallStatus.DOWNLOADED) { manager.unregisterListener(listener); offerRestart(activity, manager) }
                    if (state.installStatus() == InstallStatus.INSTALLED) Analytics.log(activity, "update_installed")
                }
                manager.registerListener(listener)
            }
            Ads.skipNextAppOpen = true
            Analytics.log(activity, "update_shown", "type" to if (type == AppUpdateType.IMMEDIATE) "immediate" else "flexible")
            runCatching { manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(type).build(), REQUEST) }
        }
    }

    /** Back on screen: finish a downloaded flexible update, or resume an immediate one that was in progress. */
    fun resume(activity: Activity) {
        if (!AdConfig.bool(activity, "In_App_Update_Show")) return
        val manager = AppUpdateManagerFactory.create(activity)
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (activity.isFinishing) return@addOnSuccessListener
            if (info.installStatus() == InstallStatus.DOWNLOADED) offerRestart(activity, manager)
            else if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                Ads.skipNextAppOpen = true
                runCatching { manager.startUpdateFlowForResult(info, activity, AppUpdateOptions.newBuilder(AppUpdateType.IMMEDIATE).build(), REQUEST) }
            }
        }
    }

    private fun offerRestart(activity: Activity, manager: com.google.android.play.core.appupdate.AppUpdateManager) {
        if (activity.isFinishing || activity.isDestroyed) return
        androidx.appcompat.app.AlertDialog.Builder(activity)
            .setMessage(com.contacts.phone.sms.call.blocker.R.string.update_restart)
            .setPositiveButton(com.contacts.phone.sms.call.blocker.R.string.update_restart_action) { _, _ -> manager.completeUpdate() }
            .show()
    }

    private const val REQUEST = 7501
}
