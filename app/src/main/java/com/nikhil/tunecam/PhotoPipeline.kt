package com.nikhil.tunecam

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PhotoPipeline {

    class Result(val uri: Uri, val thumb: Bitmap)

    fun run(context: Context, jpeg: ByteArray, look: Look, mirror: Boolean): Result {
        val exifIn = ExifInterface(ByteArrayInputStream(jpeg))
        var orientation = exifIn.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)

        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size, opts)
            ?: throw IllegalStateException("decode failed")
        val processed = PhotoProcessor.process(bmp, look)
        bmp.recycle()

        val tmp = File(context.cacheDir, "tmp_${System.currentTimeMillis()}.jpg")
        FileOutputStream(tmp).use { processed.compress(Bitmap.CompressFormat.JPEG, 96, it) }

        if (mirror) {
            orientation = when (orientation) {
                ExifInterface.ORIENTATION_NORMAL -> ExifInterface.ORIENTATION_FLIP_HORIZONTAL
                ExifInterface.ORIENTATION_ROTATE_180 -> ExifInterface.ORIENTATION_FLIP_VERTICAL
                ExifInterface.ORIENTATION_ROTATE_90 -> ExifInterface.ORIENTATION_TRANSPOSE
                ExifInterface.ORIENTATION_ROTATE_270 -> ExifInterface.ORIENTATION_TRANSVERSE
                else -> orientation
            }
        }
        val exifOut = ExifInterface(tmp.absolutePath)
        val tags = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_MAKE,
            ExifInterface.TAG_MODEL, ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FLASH, ExifInterface.TAG_WHITE_BALANCE,
            ExifInterface.TAG_EXPOSURE_BIAS_VALUE, ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY
        )
        for (t in tags) exifIn.getAttribute(t)?.let { exifOut.setAttribute(t, it) }
        exifOut.setAttribute(ExifInterface.TAG_SOFTWARE, "TuneCam")
        exifOut.setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
        exifOut.saveAttributes()

        val uri = saveToGallery(context, tmp)
        tmp.delete()

        val tw = 220
        val th = (220f * processed.height / processed.width).toInt().coerceAtLeast(1)
        var thumb = Bitmap.createScaledBitmap(processed, tw, th, true)
        processed.recycle()
        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90, ExifInterface.ORIENTATION_TRANSPOSE -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270, ExifInterface.ORIENTATION_TRANSVERSE -> 270f
            else -> 0f
        }
        if (deg != 0f) {
            val m = Matrix().apply { postRotate(deg) }
            thumb = Bitmap.createBitmap(thumb, 0, 0, thumb.width, thumb.height, m, true)
        }
        return Result(uri, thumb)
    }

    private fun saveToGallery(context: Context, file: File): Uri {
        val name = "IMG_" + SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US).format(Date()) + ".jpg"
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis())
        }
        if (Build.VERSION.SDK_INT >= 29) {
            values.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/Camera")
            values.put(MediaStore.Images.Media.IS_PENDING, 1)
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert failed")
            resolver.openOutputStream(uri)!!.use { os -> FileInputStream(file).use { it.copyTo(os) } }
            val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            return uri
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), "Camera")
            dir.mkdirs()
            val dest = File(dir, name)
            FileInputStream(file).use { i -> FileOutputStream(dest).use { o -> i.copyTo(o) } }
            @Suppress("DEPRECATION")
            values.put(MediaStore.Images.Media.DATA, dest.absolutePath)
            MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf("image/jpeg"), null)
            return resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert failed")
        }
    }
}
