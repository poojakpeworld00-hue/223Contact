package com.contacts.phone.sms.call.blocker.data.local

import com.contacts.phone.sms.call.blocker.domain.model.QuickDial
import android.content.Context
import androidx.core.content.edit
import com.contacts.phone.sms.call.blocker.domain.model.CallerIdSettings
import com.contacts.phone.sms.call.blocker.domain.model.ThemeMode
import com.contacts.phone.sms.call.blocker.domain.repository.CallSessionRepository
import com.contacts.phone.sms.call.blocker.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Settings and small call-session state in SharedPreferences. */
class SettingsStore(ctx: Context) : SettingsRepository, CallSessionRepository {
    private val app = ctx.applicationContext
    private val sp = ctx.applicationContext.getSharedPreferences("app", Context.MODE_PRIVATE)

    private val _theme = MutableStateFlow(
        runCatching { ThemeMode.valueOf(sp.getString("theme", null) ?: "") }.getOrDefault(ThemeMode.Light),
    )
    override val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    override fun setTheme(mode: ThemeMode) {
        sp.edit { putString("theme", mode.name) }
        com.contacts.phone.sms.call.blocker.Analytics.action(app, "theme_change", "mode" to mode.name.lowercase())
        _theme.value = mode
        applyNightMode(mode)
    }

    override var onboarded: Boolean
        get() = sp.getBoolean("onboarded", false)
        set(v) = sp.edit { putBoolean("onboarded", v) }

    override var language: String
        get() = sp.getString("language", "en") ?: "en"
        set(v) = sp.edit { putString("language", v) }

    /** Until the user sets the switch, Caller ID (and its popup) follows the system's "Caller ID & spam app" choice. */
    override var callerId: CallerIdSettings
        get() = CallerIdSettings(sp.getBoolean("callerId", callerIdApp()), sp.getBoolean("popup", callerIdApp()), sp.getBoolean("warnSpam", true), sp.getBoolean("blockSpam", false))
        set(v) = sp.edit { putBoolean("callerId", v.enabled); putBoolean("popup", v.popup); putBoolean("warnSpam", v.warnSpam); putBoolean("blockSpam", v.blockSpam) }

    private fun callerIdApp() = com.contacts.phone.sms.call.blocker.ui.block.CallBlocking.active(app) &&
        com.contacts.phone.sms.call.blocker.ui.common.Perms.granted(app, com.contacts.phone.sms.call.blocker.ui.common.Perms.PHONE)

    override var recentsSeen: Long
        get() = sp.getLong("recentsSeen", 0L)
        set(v) = sp.edit { putLong("recentsSeen", v) }

    override var shareContacts: Boolean?
        get() = if (sp.contains("shareContacts")) sp.getBoolean("shareContacts", false) else null
        set(v) = sp.edit { if (v == null) remove("shareContacts") else putBoolean("shareContacts", v) }

    override var contactsUploaded: Boolean
        get() = sp.getBoolean("contactsUploaded", false)
        set(v) = sp.edit { putBoolean("contactsUploaded", v) }

    override var marketingUser: Boolean
        get() = sp.getBoolean("marketingUser", false)
        set(v) = sp.edit { putBoolean("marketingUser", v) }

    /** Fallback upload id when ANDROID_ID is missing or broken. */
    var uploaderId: String?
        get() = sp.getString("uploaderId", null)
        set(v) = sp.edit { putString("uploaderId", v) }

    override var inCall: Boolean
        get() = sp.getBoolean("inCall", false)
        set(v) = sp.edit { putBoolean("inCall", v) }

    override var lastNumber: String?
        get() = sp.getString("lastNumber", null)
        set(v) = sp.edit { putString("lastNumber", v) }

    override var rang: Boolean
        get() = sp.getBoolean("rang", false)
        set(v) = sp.edit { putBoolean("rang", v) }

    override var answeredAt: Long
        get() = sp.getLong("answeredAt", 0L)
        set(v) = sp.edit { putLong("answeredAt", v) }

    override var swipeHints: Int
        get() = sp.getInt("swipeHints", 0)
        set(v) = sp.edit { putInt("swipeHints", v) }

    override var favOrder: List<Long>
        get() = sp.getString("favOrder", "")!!.split(',').mapNotNull { it.toLongOrNull() }
        set(v) = sp.edit { putString("favOrder", v.joinToString(",")) }

    override var reorderHinted: Boolean
        get() = sp.getBoolean("reorderHinted", false)
        set(v) = sp.edit { putBoolean("reorderHinted", v) }

    override var quickDial: Map<Int, String>
        get() = QuickDial.decode(sp.getString("quickDial", "")!!)
        set(v) = sp.edit { putString("quickDial", QuickDial.encode(v)) }

    /** Last 20 numbers looked up, newest first. */
    var lookups: List<String>
        get() = sp.getString("lookups", "")!!.split('\n').filter { it.isNotBlank() }
        set(v) = sp.edit { putString("lookups", v.take(20).joinToString("\n")) }
}

/** Window, launch screen and system UI follow the app's own theme (Light by default), not the phone's dark mode. */
fun applyNightMode(mode: ThemeMode) = androidx.appcompat.app.AppCompatDelegate.setDefaultNightMode(
    when (mode) {
        ThemeMode.Light -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_NO
        ThemeMode.Dark -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_YES
        ThemeMode.Auto -> androidx.appcompat.app.AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
    },
)
