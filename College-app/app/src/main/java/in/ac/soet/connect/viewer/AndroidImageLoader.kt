@file:android.annotation.SuppressLint("ExifInterface")

package `in`.ac.soet.connect.viewer

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import java.io.File

/**
 * Bounds-first, downsampled image decoding for the offline image viewer. Applies EXIF orientation
 * via the platform ExifInterface (API 24+); animated images show their first frame.
 *
 * The platform ExifInterface is used deliberately instead of adding androidx.exifinterface as a
 * new dependency; only local app-private files are inspected and failures fall back to no rotation.
 */
object AndroidImageLoader {

    fun load(file: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(file.absolutePath, bounds)
        } catch (_: OutOfMemoryError) {
            throw ViewerParseException("Image is too large to decode")
        } catch (_: Exception) {
            throw ViewerParseException("Image could not be read")
        }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) {
            throw ViewerParseException("Image could not be decoded")
        }
        val sampleSize = ImageDecodePolicy.calculateSampleSize(width, height)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = try {
            BitmapFactory.decodeFile(file.absolutePath, options)
        } catch (_: OutOfMemoryError) {
            throw ViewerParseException("Image is too large to decode")
        } catch (_: Exception) {
            throw ViewerParseException("Image could not be decoded")
        } ?: throw ViewerParseException("Image could not be decoded")
        return applyExifOrientation(file, decoded)
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        if (orientation == ExifInterface.ORIENTATION_NORMAL ||
            orientation == ExifInterface.ORIENTATION_UNDEFINED
        ) {
            return bitmap
        }
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                matrix.setRotate(180f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            else -> return bitmap
        }
        return try {
            val rotated = Bitmap.createBitmap(
                bitmap,
                0,
                0,
                bitmap.width,
                bitmap.height,
                matrix,
                true,
            )
            if (rotated != bitmap) {
                bitmap.recycle()
            }
            rotated
        } catch (_: OutOfMemoryError) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw ViewerParseException("Image is too large to decode")
        } catch (_: Exception) {
            if (!bitmap.isRecycled) bitmap.recycle()
            throw ViewerParseException("Image could not be decoded")
        }
    }
}
