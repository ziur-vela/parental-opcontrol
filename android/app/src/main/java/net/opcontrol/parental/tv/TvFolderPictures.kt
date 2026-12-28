// Copyright (c) 2026 Ziur / OpControl IT Solutions
// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0

package net.opcontrol.parental.tv

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import net.opcontrol.parental.core.TvPictureShow

/** Pictures of the TV's own Pictures folder, such as the ones Sofadrop saves there. */
object TvFolderPictures {
    const val SOFADROP_PACKAGE = "com.rfmarcos.sofadrop"

    val permission: String
        get() = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_IMAGES
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun allowed(context: Context): Boolean =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    fun list(context: Context): List<String> {
        if (!allowed(context) || Build.VERSION.SDK_INT < 29) return emptyList()
        return try {
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val found = ArrayList<Pair<String, String>>()
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.RELATIVE_PATH),
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("Pictures/%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                while (cursor.moveToNext() && found.size < 500) {
                    found.add(ContentUris.withAppendedId(collection, cursor.getLong(0)).toString() to cursor.getString(1).orEmpty())
                }
            }
            TvPictureShow.choose(found)
        } catch (_: Exception) {
            emptyList()
        }
    }

    class Entry(val uri: String, val name: String, val folder: String)

    /** Everything in the Pictures folder for the picker; the parent's own pictures first, Sofadrop's last. */
    fun entries(context: Context): List<Entry> {
        if (!allowed(context) || Build.VERSION.SDK_INT < 29) return emptyList()
        return try {
            val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            val found = ArrayList<Entry>()
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.RELATIVE_PATH),
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("Pictures/%", "Download/%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                while (cursor.moveToNext() && found.size < 200) {
                    found.add(
                        Entry(
                            ContentUris.withAppendedId(collection, cursor.getLong(0)).toString(),
                            TvPictureShow.niceName(cursor.getString(1).orEmpty()),
                            cursor.getString(2).orEmpty()
                        )
                    )
                }
            }
            found.sortedBy { if (TvPictureShow.isSofadrop(it.folder)) 1 else 0 }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Keeps an own copy of the chosen picture, so it stays when the original is moved or deleted.
     * Copies that no app and no background uses any more are removed.
     */
    fun keepCopy(context: Context, uriText: String): String? {
        val bitmap = load(context, uriText) ?: return null
        return try {
            val folder = java.io.File(context.filesDir, "tv-own-pictures").apply { mkdirs() }
            val config = TvConfigStore(context).load()
            val used = (config.apps.map { it.customPictureUri } + config.customWallpaperUri).filterNotNull().toSet()
            folder.listFiles()?.forEach { if (Uri.fromFile(it).toString() !in used) it.delete() }
            val file = java.io.File(folder, "${System.currentTimeMillis()}.jpg")
            file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            Uri.fromFile(file).toString()
        } catch (_: Exception) {
            null
        } finally {
            bitmap.recycle()
        }
    }

    fun thumbnail(context: Context, uriText: String, width: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < 28) return null
        return try {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, Uri.parse(uriText))) { decoder, info, _ ->
                val scale = width.toFloat() / info.size.width
                if (scale < 1f) decoder.setTargetSize(width, (info.size.height * scale).toInt().coerceAtLeast(1))
                decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Fills 1280x720, never larger, so a big photo cannot use up the TV's memory. */
    fun load(context: Context, uriText: String): Bitmap? {
        if (Build.VERSION.SDK_INT < 28) return null
        return try {
            val source = ImageDecoder.createSource(context.contentResolver, Uri.parse(uriText))
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val scale = maxOf(1280f / info.size.width, 720f / info.size.height)
                if (scale < 1f) {
                    decoder.setTargetSize(
                        (info.size.width * scale).toInt().coerceAtLeast(1),
                        (info.size.height * scale).toInt().coerceAtLeast(1)
                    )
                }
                decoder.memorySizePolicy = ImageDecoder.MEMORY_POLICY_LOW_RAM
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } catch (_: Throwable) {
            null
        }
    }
}
