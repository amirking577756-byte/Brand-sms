package com.example.util

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

object ImageUtils {

    private const val MAX_LONGEST_SIDE = 1600
    private const val JPEG_QUALITY = 80

    fun pendingUploadsDir(context: Context): File {
        return File(context.filesDir, "pending_uploads").apply { mkdirs() }
    }

    fun clearPendingUploads(context: Context) {
        val dir = File(context.filesDir, "pending_uploads")
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    fun createCameraImageUri(context: Context): Uri {
        val cameraDir = File(context.cacheDir, "camera").apply { mkdirs() }
        val file = File(cameraDir, "capture_${System.currentTimeMillis()}.jpg")
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun resolveImageUrl(rawUrl: String): String {
        if (rawUrl.startsWith("http://") || rawUrl.startsWith("https://")) {
            return rawUrl
        }
        val base = BuildConfig.BASE_URL.trimEnd('/')
        val path = if (rawUrl.startsWith("/")) rawUrl else "/$rawUrl"
        return base + path
    }

    /**
     * Compresses an image from [sourceUri] to JPEG (longest side <= 1600 px, quality 80)
     * with EXIF rotation applied, writing to [destFile].
     */
    suspend fun compressToJpeg(
        context: Context,
        sourceUri: Uri,
        destFile: File
    ): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, bounds)
        } ?: return@withContext null

        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return@withContext null

        var inSampleSize = 1
        val maxRaw = max(rawW, rawH)
        while (maxRaw / inSampleSize > MAX_LONGEST_SIDE * 2) {
            inSampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = resolver.openInputStream(sourceUri)?.use { input ->
            BitmapFactory.decodeStream(input, null, decodeOpts)
        } ?: return@withContext null

        // Apply EXIF rotation
        val orientation = try {
            resolver.openInputStream(sourceUri)?.use { input ->
                ExifInterface(input).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (_: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }

        val rotated = rotateBitmapIfNeeded(bitmap, orientation)
        if (rotated !== bitmap) {
            bitmap.recycle()
            bitmap = rotated
        }

        // Scale longest side to <= 1600 px
        val longest = max(bitmap.width, bitmap.height)
        if (longest > MAX_LONGEST_SIDE) {
            val scale = MAX_LONGEST_SIDE.toFloat() / longest.toFloat()
            val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
            if (scaled !== bitmap) {
                bitmap.recycle()
                bitmap = scaled
            }
        }

        val finalW = bitmap.width
        val finalH = bitmap.height

        destFile.parentFile?.mkdirs()
        FileOutputStream(destFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        }
        bitmap.recycle()
        finalW to finalH
    }

    private fun rotateBitmapIfNeeded(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    suspend fun saveImageToGallery(
        context: Context,
        okHttpClient: OkHttpClient,
        imageUrl: String?,
        localPath: String?
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val bytes: ByteArray = when {
                !localPath.isNullOrBlank() && File(localPath).exists() -> {
                    File(localPath).readBytes()
                }
                !imageUrl.isNullOrBlank() -> {
                    val resolved = resolveImageUrl(imageUrl)
                    val req = Request.Builder().url(resolved).get().build()
                    okHttpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) {
                            error("Download failed (HTTP ${resp.code})")
                        }
                        resp.body?.bytes() ?: error("Empty image body")
                    }
                }
                else -> error("No image source available")
            }

            val fileName = "BrandSMS_${System.currentTimeMillis()}.jpg"
            val resolver = context.contentResolver

            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/Brand SMS Support"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create MediaStore entry")

            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
            } ?: error("Could not write image file")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val updateValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, updateValues, null, null)
            }
        }
    }
}
