package app.fuellog.ui.common

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.util.UUID
import kotlin.math.max

/**
 * Receipt and job-card photos. They live in the app's private files/photos folder, shrunk to at most
 * [MAX_SIDE] px, and are not part of backups or sync (only the file name travels).
 */
object Photos {
    private const val MAX_SIDE = 1600

    fun dir(context: Context) = File(context.filesDir, "photos").apply { mkdirs() }
    fun file(context: Context, name: String) = File(dir(context), name)
    fun exists(context: Context, name: String?) = name != null && file(context, name).isFile

    /** A fresh file the camera app can write to, and its content Uri. */
    fun cameraTarget(context: Context): Pair<File, Uri> {
        val d = File(context.cacheDir, "camera").apply { mkdirs() }
        d.listFiles()?.forEach { it.delete() } // leftovers from an earlier shot
        val f = File(d, "shot-${UUID.randomUUID()}.jpg")
        return f to FileProvider.getUriForFile(context, context.packageName + ".files", f)
    }

    /** Copies an image (gallery Uri or the camera file) into the photos folder, shrunk. Returns its file name, or null. */
    fun import(context: Context, source: Uri): String? = runCatching {
        val bitmap = decode(context, source) ?: return null
        val name = "${UUID.randomUUID()}.jpg"
        file(context, name).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        bitmap.recycle()
        name
    }.getOrNull()

    fun delete(context: Context, name: String?) {
        if (name != null) file(context, name).delete()
    }

    /** A small copy for showing on screen. */
    fun thumbnail(context: Context, name: String, side: Int = 480): Bitmap? {
        val f = file(context, name)
        if (!f.isFile) return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= side) sample *= 2
        return BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun decode(context: Context, uri: Uri): Bitmap? =
        if (Build.VERSION.SDK_INT >= 28) {
            // ImageDecoder applies the camera's EXIF rotation for us.
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val s = max(info.size.width, info.size.height)
                if (s > MAX_SIDE) {
                    val k = MAX_SIDE.toFloat() / s
                    decoder.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE) sample *= 2
            context.contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        }
}
