package com.contacts.phone.sms.call.blocker.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.Drawable
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Scale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File

/** Where the camera app writes a contact's new picture, and the square JPEG that is saved to the contact. */
class PhotoFiles : FileProvider() {
    companion object {
        private const val SIDE = 720 // what contacts apps keep; well under the 1 MB a provider call may carry

        fun shot(c: Context): Uri = getUriForFile(c, "${c.packageName}.photo", File(c.cacheDir, "photo").apply { mkdirs() }.resolve("shot.jpg"))

        /** The middle square of the picture behind [data] (a URI or a drawable id), turned upright; null when it can't be read. */
        suspend fun square(c: Context, data: Any): ByteArray? {
            val d = c.imageLoader.execute(ImageRequest.Builder(c).data(data).size(SIDE).scale(Scale.FILL).allowHardware(false).memoryCachePolicy(CachePolicy.DISABLED).build()).drawable ?: return null
            return withContext(Dispatchers.Default) { jpeg(d) }
        }

        private fun jpeg(d: Drawable): ByteArray {
            val w = d.intrinsicWidth.coerceAtLeast(1)
            val h = d.intrinsicHeight.coerceAtLeast(1)
            val k = SIDE.toFloat() / minOf(w, h)
            val src = d.toBitmap((w * k).toInt().coerceAtLeast(SIDE), (h * k).toInt().coerceAtLeast(SIDE))
            val out = Bitmap.createBitmap(SIDE, SIDE, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
            Canvas(out).drawBitmap(src, (SIDE - src.width) / 2f, (SIDE - src.height) / 2f, null)
            return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 90, it) }.toByteArray()
        }
    }
}
