package id.dwiki.pusatpribadi.receipt

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Downscales a receipt image from a content [Uri] to a JPEG whose longest side is at most
 * [MAX_DIMENSION_PX] pixels, keeping peak RAM low via [BitmapFactory.Options.inSampleSize]
 * and recycling bitmaps immediately in `finally`. Writes zero temporary files to disk.
 */
object ReceiptDownscaler {
    const val MAX_DIMENSION_PX = 1280
    private const val JPEG_QUALITY = 82

    fun calculateInSampleSize(width: Int, height: Int, maxDim: Int = MAX_DIMENSION_PX): Int {
        if (width <= 0 || height <= 0 || maxDim <= 0) return 1
        var sample = 1
        var longest = max(width, height)
        while (longest / 2 >= maxDim) {
            sample *= 2
            longest /= 2
        }
        return sample
    }

    /** Returns JPEG bytes (≤1280px longest side) in memory, or null if the URI cannot be decoded. */
    fun downscaleToJpeg(resolver: ContentResolver, uri: Uri, maxDim: Int = MAX_DIMENSION_PX): ByteArray? {
        // Read once into memory so one-shot ACTION_SEND FileProvider / Samsung Gallery streams never fail on a second open.
        val rawBytes = try {
            resolver.openInputStream(uri)?.use { stream ->
                val buf = ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                var total = 0
                val maxRead = 16 * 1024 * 1024
                while (true) {
                    val n = stream.read(chunk)
                    if (n <= 0) break
                    total += n
                    if (total > maxRead) return null
                    buf.write(chunk, 0, n)
                }
                buf.toByteArray()
            }
        } catch (_: Exception) {
            null
        } ?: return null
        if (rawBytes.isEmpty()) return null

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, bounds)

        val srcW = bounds.outWidth
        val srcH = bounds.outHeight
        if (srcW <= 0 || srcH <= 0) return null

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = calculateInSampleSize(srcW, srcH, maxDim)
            inPreferredConfig = Bitmap.Config.RGB_565
        }

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size, decodeOpts) ?: return null

        var scaled: Bitmap? = null
        return try {
            val w = decoded.width
            val h = decoded.height
            val longest = max(w, h)
            val target = if (longest > maxDim) {
                val ratio = maxDim.toFloat() / longest.toFloat()
                val newW = max(1, (w * ratio).roundToInt())
                val newH = max(1, (h * ratio).roundToInt())
                Bitmap.createScaledBitmap(decoded, newW, newH, true).also { scaled = it }
            } else {
                decoded
            }
            ByteArrayOutputStream().use { out ->
                if (!target.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) return null
                out.toByteArray().takeIf { it.isNotEmpty() }
            }
        } finally {
            if (scaled != null && scaled !== decoded && !scaled!!.isRecycled) {
                scaled!!.recycle()
            }
            if (!decoded.isRecycled) {
                decoded.recycle()
            }
        }
    }

    /** Wraps compressed JPEG bytes as the `image` multipart part expected by `POST /v1/receipts/parse`. */
    fun toMultipartPart(jpegBytes: ByteArray): MultipartBody.Part =
        MultipartBody.Part.createFormData(
            "image",
            "receipt.jpg",
            jpegBytes.toRequestBody("image/jpeg".toMediaType()),
        )
}
