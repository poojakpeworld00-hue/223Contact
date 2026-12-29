package com.contacts.phone.sms.call.blocker.ui.common

import android.content.Context
import androidx.core.content.ContextCompat
import com.contacts.phone.sms.call.blocker.R

/** The design's initials avatars: one tint pair per name, stable across launches (blue, purple, amber, pink, teal, green). */
object Avatar {
    private val TINTS = listOf(
        R.color.av_blue_bg to R.color.av_blue_fg, R.color.av_purple_bg to R.color.av_purple_fg,
        R.color.av_amber_bg to R.color.av_amber_fg, R.color.av_pink_bg to R.color.av_pink_fg,
        R.color.av_teal_bg to R.color.av_teal_fg, R.color.av_green_bg to R.color.av_green_fg,
    )

    /** (background, foreground) colours for [name]. */
    fun tint(c: Context, name: String): Pair<Int, Int> =
        TINTS[Math.floorMod(name.trim().lowercase().hashCode(), TINTS.size)].let { ContextCompat.getColor(c, it.first) to ContextCompat.getColor(c, it.second) }
}
