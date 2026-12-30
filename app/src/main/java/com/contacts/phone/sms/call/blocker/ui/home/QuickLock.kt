package com.contacts.phone.sms.call.blocker.ui.home

import android.content.Context
import android.widget.Toast
import androidx.core.content.edit
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.withResumed
import com.contacts.phone.sms.call.blocker.Analytics
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ads.Rewarded
import com.contacts.phone.sms.call.blocker.ui.lookup.unlockDialog
import kotlinx.coroutines.launch

/**
 * Quick dial keys that open with a rewarded ad, one ad per key, for good. RC `quick_dial_lock {enabled, id, keys {"5": id, …}}`:
 * a key's own unit, else `id`, else `googleRewarded`. No block = keys 5-9. With no unit or ads off nothing is locked,
 * as there would be no way to open it.
 */
internal object QuickLock {
    private fun prefs(c: Context) = c.getSharedPreferences("quick_dial_lock", Context.MODE_PRIVATE)
    private fun cfg(c: Context) = AdConfig.obj(c, "quick_dial_lock")
    private fun unit(c: Context, key: Int) = cfg(c)?.run { optJSONObject("keys")?.optString("$key")?.trim().orEmpty().ifEmpty { optString("id").trim() } }.orEmpty()

    private fun keys(c: Context): Set<Int> {
        val o = cfg(c) ?: return DEFAULT
        if (!o.optBoolean("enabled", true)) return emptySet()
        return o.optJSONObject("keys")?.keys()?.asSequence()?.mapNotNull(String::toIntOrNull)?.toSet() ?: DEFAULT
    }

    /** [used]: someone is already on the key, so it stays theirs. */
    fun locked(c: Context, key: Int, used: Boolean) =
        shut(key, used, keys(c), prefs(c).getStringSet("open", null).orEmpty()) && Rewarded.on(c, unit(c, key))

    internal fun shut(key: Int, used: Boolean, keys: Set<Int>, open: Set<String>) = !used && key in keys && "$key" !in open

    /** Runs [go] at once for an open key; a locked one asks first and opens only after its ad was watched. */
    fun ask(f: Fragment, key: Int, used: Boolean, go: () -> Unit) {
        val c = f.requireContext()
        if (!locked(c, key, used)) return go()
        val id = unit(c, key)
        Rewarded.preload(c, id)
        unlockDialog(f, key) {
            val a = f.activity ?: return@unlockDialog
            Rewarded.show(a, id, "quick_dial_$key", adOnly = true) { res ->
                if (res == Rewarded.Result.UNAVAILABLE) Toast.makeText(a, R.string.lk_reveal_no_ad, Toast.LENGTH_SHORT).show()
                if (res != Rewarded.Result.EARNED) return@show
                prefs(a).run { edit { putStringSet("open", getStringSet("open", null).orEmpty() + "$key") } }
                Analytics.action(a, "quick_dial_unlock", "key" to key)
                // The ad closes before the app is back in front, and navigation is ignored until then.
                f.lifecycleScope.launch { f.withResumed(go) }
            }
        }
    }

    private val DEFAULT = (5..9).toSet()
}
