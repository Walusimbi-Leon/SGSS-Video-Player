package org.sgss.videoplayer

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import java.io.File

object VideoScanner {

    fun scanVideos(context: Context): List<VideoItem> {
        val seenKeys = HashSet<String>()
        val result = mutableListOf<VideoItem>()

        val collections: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val volumes = MediaStore.getExternalVolumeNames(context)
                if (volumes.isEmpty()) listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
                else volumes.map { MediaStore.Video.Media.getContentUri(it) }
            }.getOrDefault(listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI))
        } else {
            listOf(MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        }

        for (collection in collections) {
            queryCollection(context, collection).forEach { item ->
                val key = item.path.takeIf { it.isNotBlank() } ?: item.uri.toString()
                if (seenKeys.add(key)) {
                    result.add(item)
                }
            }
        }
        return result
    }

    fun scanVolumeVideos(context: Context, volumeName: String): List<VideoItem> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                queryCollection(context, MediaStore.Video.Media.getContentUri(volumeName))
            }.getOrDefault(emptyList())
        } else {
            queryCollection(context, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
        }
    }

    private fun queryCollection(context: Context, collection: Uri): List<VideoItem> {
        val result = mutableListOf<VideoItem>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATA,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.DATE_MODIFIED,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT
        )
        val sort = "${MediaStore.Video.Media.DATE_MODIFIED} DESC"

        runCatching {
            context.contentResolver.query(collection, projection, null, null, sort)?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val bucketCol = cursor.getColumnIndex(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_MODIFIED)
                val wCol = cursor.getColumnIndex(MediaStore.Video.Media.WIDTH)
                val hCol = cursor.getColumnIndex(MediaStore.Video.Media.HEIGHT)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val displayName = cursor.getString(nameCol) ?: cursor.getString(titleCol) ?: "Video $id"
                    val title = cursor.getString(titleCol) ?: displayName
                    val path = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    val bucket = if (bucketCol >= 0) cursor.getString(bucketCol) else null
                    val folder = bucket?.takeIf { it.isNotBlank() }
                        ?: path.takeIf { it.isNotBlank() }?.let { File(it).parentFile?.name }
                        ?: "Videos"
                    val duration = cursor.getLong(durCol).coerceAtLeast(0L)
                    val size = cursor.getLong(sizeCol).coerceAtLeast(0L)
                    val dateMod = cursor.getLong(dateCol).coerceAtLeast(0L)
                    val width = if (wCol >= 0) cursor.getInt(wCol).coerceAtLeast(0) else 0
                    val height = if (hCol >= 0) cursor.getInt(hCol).coerceAtLeast(0) else 0
                    val uri = ContentUris.withAppendedId(collection, id)

                    result.add(
                        VideoItem(
                            id = id,
                            title = title,
                            displayName = displayName,
                            uri = uri,
                            path = path,
                            folderName = folder,
                            durationMs = duration,
                            sizeBytes = size,
                            dateModifiedSec = dateMod,
                            width = width,
                            height = height
                        )
                    )
                }
            }
        }
        return result
    }
}
