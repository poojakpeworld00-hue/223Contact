package com.contacts.phone.sms.call.blocker.ui.home

import com.contacts.phone.sms.call.blocker.R

/** The dialer's sizes: key height in dp with the buttons beside the keys, or below them (the keys are wider there). */
enum class KeypadSize(private val side: Float, private val bottom: Float, val label: Int) {
    Small(50f, 46f, R.string.home_pad_small),
    Normal(70f, 58f, R.string.home_pad_normal),
    Large(88f, 76f, R.string.home_pad_large);

    /** Never above [max] (what the screen leaves room for), never below Small. */
    fun key(atBottom: Boolean, max: Float): Float = raw(atBottom).coerceAtMost(max.coerceAtLeast(Small.raw(atBottom)))

    fun next() = entries[(ordinal + 1) % entries.size]

    private fun raw(atBottom: Boolean) = if (atBottom) bottom else side

    companion object {
        fun of(index: Int) = entries.getOrElse(index) { Normal }

        /** The size a drag that ended at [key] dp snaps to. */
        fun nearest(key: Float, atBottom: Boolean, max: Float) = entries.minBy { kotlin.math.abs(it.key(atBottom, max) - key) }
    }
}
