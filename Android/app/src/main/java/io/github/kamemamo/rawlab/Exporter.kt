package io.github.kamemamo.rawlab

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.ExifInterface
import android.os.Environment
import android.provider.MediaStore
import io.github.kamemamo.rawlab.decoder.NativeDecoder
import io.github.kamemamo.rawlab.decoder.RawMetadata
import java.io.File
import java.io.IOException
import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Locale

/** 全画素で現像して、「写真」に新しい写真として足す */
object Exporter {
    fun export(context: Context, item: RawItem, edit: Edit) {
        val file = File.createTempFile("export", ".jpg", context.cacheDir)
        try {
            val decoder = NativeDecoder.open(item.raw.readBytes())
            val metadata = decoder.metadata
            val bitmap = Renderer.full(decoder.decode(), edit)
            try {
                file.outputStream().use {
                    if (!bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, it)) throw IOException()
                }
            } finally {
                bitmap.recycle()
            }
            copyExif(item.raw, metadata, file)
            publish(context, file, "${item.name}_RawLab.jpg", metadata)
        } finally {
            file.delete()
        }
    }

    private fun publish(context: Context, file: File, name: String, metadata: RawMetadata) {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/RawLab")
            captureTime(metadata)?.let { put(MediaStore.Images.Media.DATE_TAKEN, it) }
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: throw IOException()
        try {
            (resolver.openOutputStream(uri) ?: throw IOException()).use { out -> file.inputStream().use { it.copyTo(out) } }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Exception) {
            // 書きかけの写真を残さない
            resolver.delete(uri, null, null)
            throw e
        }
    }

    private fun captureTime(metadata: RawMetadata): Long? = try {
        metadata.dateTime?.let { SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).parse(it)?.time }
    } catch (_: ParseException) {
        null
    }

    /** 撮影日時・カメラ・レンズ・位置などを引き継ぐ。向きと大きさは現像で変わるので写さない */
    private fun copyExif(raw: File, metadata: RawMetadata, file: File) {
        val out = ExifInterface(file)
        try {
            val source = ExifInterface(raw)
            TAGS.forEach { tag -> source.getAttribute(tag)?.let { out.setAttribute(tag, it) } }
        } catch (_: IOException) {
            // 読めない形なら、デコーダーが読んだ値だけにする
        }
        fun fill(tag: String, value: String?) {
            if (!value.isNullOrBlank() && out.getAttribute(tag).isNullOrBlank()) out.setAttribute(tag, value)
        }
        fun number(v: Double) = if (v > 0) v.toString() else null
        fill(ExifInterface.TAG_MAKE, metadata.make)
        fill(ExifInterface.TAG_MODEL, metadata.model)
        fill("LensModel", metadata.lens)
        fill(ExifInterface.TAG_DATETIME_ORIGINAL, metadata.dateTime)
        fill(ExifInterface.TAG_EXPOSURE_TIME, number(metadata.shutter))
        fill(ExifInterface.TAG_F_NUMBER, number(metadata.aperture))
        fill(ExifInterface.TAG_ISO_SPEED_RATINGS, if (metadata.iso > 0) metadata.iso.toInt().toString() else null)
        fill(ExifInterface.TAG_FOCAL_LENGTH, if (metadata.focalLength > 0) "${(metadata.focalLength * 100).toInt()}/100" else null)
        out.setAttribute(ExifInterface.TAG_SOFTWARE, "RawLab")
        out.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
        out.saveAttributes()
    }

    private const val QUALITY = 95

    private val TAGS = listOf(
        ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
        "OffsetTime", "OffsetTimeOriginal", "OffsetTimeDigitized",
        ExifInterface.TAG_EXPOSURE_TIME, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_EXPOSURE_PROGRAM, ExifInterface.TAG_EXPOSURE_MODE, ExifInterface.TAG_EXPOSURE_BIAS_VALUE,
        ExifInterface.TAG_METERING_MODE, ExifInterface.TAG_LIGHT_SOURCE, ExifInterface.TAG_FLASH,
        ExifInterface.TAG_WHITE_BALANCE, ExifInterface.TAG_SCENE_CAPTURE_TYPE,
        ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, ExifInterface.TAG_MAX_APERTURE_VALUE,
        "LensMake", "LensModel", "LensSpecification",
        ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP, ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_IMG_DIRECTION, ExifInterface.TAG_GPS_IMG_DIRECTION_REF,
    )
}
