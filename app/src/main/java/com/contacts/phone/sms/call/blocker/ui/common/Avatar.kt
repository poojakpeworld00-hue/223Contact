package com.contacts.phone.sms.call.blocker.ui.common

import android.content.Context
import android.view.View
import androidx.core.content.ContextCompat
import coil.imageLoader
import coil.request.Disposable
import coil.request.ImageRequest
import coil.size.Scale
import coil.transform.CircleCropTransformation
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

/**
 * The picture saved for a contact, as a circle over the initials this view already draws; null (or a picture that
 * can't be read) leaves the initials. Safe in recycled rows: a new call drops the one before.
 * [keep]: for a view that always shows the same person, the picture on it stays until the new one is ready.
 */
fun View.photo(uri: String?, keep: Boolean = false) {
    if (uri != null && foreground != null && getTag(R.id.photoUri) == uri) return
    (getTag(R.id.photoJob) as? Disposable)?.dispose()
    if (!keep || uri == null) foreground = null
    setTag(R.id.photoUri, uri)
    setTag(R.id.photoJob, uri?.let {
        val side = layoutParams.width.takeIf { w -> w > 0 } ?: (48 * resources.displayMetrics.density).toInt()
        context.imageLoader.enqueue(ImageRequest.Builder(context).data(it).size(side).scale(Scale.FILL).transformations(CircleCropTransformation()).target { d -> foreground = d }.build())
    })
}
