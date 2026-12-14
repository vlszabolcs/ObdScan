package dev.obdscan.ai

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Photos attached to AI chats, in app-private storage. Every photo is shrunk to at most
 * [MAX_SIDE] px and re-encoded as JPEG: that keeps uploads small and drops all EXIF data,
 * including the GPS position the camera writes into the original.
 */
class ChatImages(private val dir: File) {

    init { dir.mkdirs() }

    fun file(name: String): File {
        require(isValidName(name)) { "Bad image name" }
        return File(dir, name)
    }

    /** Copies [uri] (camera shot or gallery pick) into the store; returns the new file name. */
    fun import(resolver: ContentResolver, uri: Uri): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Couldn't read this image" }
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, MAX_SIDE) }
        val raw = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalArgumentException("Couldn't read this image")
        val rotation = runCatching { resolver.openInputStream(uri)?.use { rotationOf(ExifInterface(it)) } }.getOrNull() ?: 0
        val (w, h) = fit(raw.width, raw.height, MAX_SIDE)
        val m = Matrix().apply {
            postScale(w / raw.width.toFloat(), h / raw.height.toFloat())
            if (rotation != 0) postRotate(rotation.toFloat())
        }
        val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
        val name = "${UUID.randomUUID()}.jpg"
        val tmp = File(dir, "$name.tmp")
        FileOutputStream(tmp).use { out.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        tmp.renameTo(File(dir, name))
        if (out !== raw) out.recycle()
        raw.recycle()
        return name
    }

    fun bytes(name: String): ByteArray = file(name).readBytes()

    /** For the cloud API: the photo inline as a data URL. */
    fun dataUrl(name: String): String = "data:image/jpeg;base64," + Base64.encodeToString(bytes(name), Base64.NO_WRAP)

    fun delete(names: Collection<String>) = names.filter(::isValidName).forEach { File(dir, it).delete() }

    companion object {
        const val MAX_SIDE = 1024
        const val MAX_PER_MESSAGE = 3

        fun isValidName(name: String) = name.matches(Regex("[A-Za-z0-9-]{1,64}\\.jpg"))

        /** Largest power of two that still decodes at least [maxSide] px on the long side. */
        fun sampleSize(w: Int, h: Int, maxSide: Int): Int {
            var s = 1
            while (max(w, h) / (s * 2) >= maxSide) s *= 2
            return s
        }

        /** Scales (w, h) down so the long side is at most [maxSide]; never scales up. */
        fun fit(w: Int, h: Int, maxSide: Int): Pair<Int, Int> {
            val k = min(1.0, maxSide.toDouble() / max(w, h))
            return max(1, (w * k).roundToInt()) to max(1, (h * k).roundToInt())
        }

        private fun rotationOf(exif: ExifInterface) = when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90
            ExifInterface.ORIENTATION_ROTATE_180 -> 180
            ExifInterface.ORIENTATION_ROTATE_270 -> 270
            else -> 0
        }
    }
}
