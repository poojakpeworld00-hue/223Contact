package com.contacts.phone.sms.call.blocker.ui.navigation

import android.content.Context
import com.contacts.phone.sms.call.blocker.R
import com.contacts.phone.sms.call.blocker.ads.AdConfig
import com.contacts.phone.sms.call.blocker.ui.block.CallBlocking
import com.contacts.phone.sms.call.blocker.ui.common.Perms

/**
 * First-run screens between the splash and Home, as the reference's FirstRun: the order from RC `onboarding_flow.order`
 * (e.g. "language,fsi,intro,overlay,default_caller,sms"; [DEFAULT] when blank), a screen with `onboarding_flow.<name>.show`
 * false left out, and each screen only while it still has something to ask. `intro_pages` picks the intro's pages. Each screen
 * (`language`, `fsi`, `onb_1`…`onb_4`, `overlay`, `default_caller`, `sms`) also has `skip` (its Skip / Not now),
 * `on_back` (next | prev | exit | none) and `auto_next` + `auto_next_sec`.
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

    private const val INTRO = "onb_1,onb_2,onb_3,onb_4"

    /** Pure: the intro pages in RC [value] (all four when blank) as 0-based numbers, in its order; unknown names and repeats dropped. */
    internal fun introNumbers(value: String?): List<Int> =
        value.orEmpty().ifBlank { INTRO }.lowercase().split(',').map { it.trim() }.filter { it in INTRO.split(',') }.distinct().map { it.last() - '1' }

    /** Pure: the auto-next delay, 0 when off. */
    internal fun autoNextMs(on: Boolean, sec: Int) = if (on && sec > 0) sec * 1000L else 0L

    private fun screen(c: Context, name: String) = AdConfig.obj(c, "onboarding_flow", name)
    private fun shown(c: Context, name: String) = screen(c, name)?.optBoolean("show", true) != false
    fun skip(c: Context, name: String) = screen(c, name)?.optBoolean("skip", true) != false
    fun onBack(c: Context, name: String, default: String) = screen(c, name)?.optString("on_back").orEmpty().trim().lowercase().ifBlank { default }
    fun autoNextMs(c: Context, name: String) = screen(c, name).let { autoNextMs(it?.optBoolean("auto_next", false) == true, it?.optInt("auto_next_sec", 0) ?: 0) }

    /** The intro pages of this run (0-based numbers). */
    fun introPages(c: Context) = introNumbers(AdConfig.obj(c, "onboarding_flow")?.optString("intro_pages")).filter { shown(c, "onb_${it + 1}") }

    /** This run's pages by their `onboarding_ads` name, the intro as its pages; [open], the page in front, always counts. */
    fun pages(c: Context, open: String? = null): List<String> = order(c).flatMap { dest ->
        val name = DEST.entries.first { it.value == dest }.key
        when {
            name == "intro" -> introPages(c).map { "onb_${it + 1}" }
            name == open || due(c, dest) -> listOf(name)
            else -> emptyList()
        }
    }

    /** The step before [dest] that can still show, or null. */
    fun prev(c: Context, dest: Int): Int? = order(c).let { all -> all.take(all.indexOf(dest).coerceAtLeast(0)).lastOrNull { due(c, it) } }

    /** This run's first-run destinations, in order. */
    fun order(c: Context): List<Int> {
        return names(AdConfig.obj(c, "onboarding_flow")?.optString("order")).filter { shown(c, it) }.map { DEST.getValue(it) }
    }

    fun due(c: Context, dest: Int) = when (dest) {
        R.id.intro -> introPages(c).isNotEmpty()
        R.id.access -> Perms.pageDue(c, Perms.P.FSI)
        R.id.permission -> Perms.pageDue(c, Perms.P.OVERLAY)
        R.id.smsPermission -> Perms.pageDue(c, Perms.P.SMS)
        R.id.defaultCaller -> CallBlocking.supported(c) && !CallBlocking.active(c)
        else -> true
    }
}
