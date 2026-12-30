package com.contacts.phone.sms.call.blocker

import android.content.Context
import android.content.res.Configuration
import android.os.Build
import android.os.LocaleList

/**
 * Android 8–12: AppCompat's per-app language reaches only AppCompat screens, so the app context (notifications, the
 * caller overlay) and the other activities take the picked language from here. Android 13+ does it system-wide.
 */
object AppLocale {
    fun wrap(base: Context): Context {
        if (Build.VERSION.SDK_INT >= 33) return base
        val tag = base.getSharedPreferences("app", Context.MODE_PRIVATE).getString("language", null) ?: return base
        val config = Configuration(base.resources.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) }
        return base.createConfigurationContext(config)
    }

    /** After a pick in the app: the running app context follows at once, not only after a restart. */
    @Suppress("DEPRECATION")
    fun update(c: Context, tag: String) {
        if (Build.VERSION.SDK_INT >= 33) return
        val res = c.applicationContext.resources
        res.updateConfiguration(Configuration(res.configuration).apply { setLocales(LocaleList.forLanguageTags(tag)) }, res.displayMetrics)
    }
}
