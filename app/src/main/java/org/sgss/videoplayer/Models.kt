package org.sgss.videoplayer

import android.net.Uri
import java.util.Locale

data class VideoItem(
    val id: Long,
    val title: String,
    val displayName: String,
    val uri: Uri,
    val path: String,
    val folderName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateModifiedSec: Long,
    val width: Int,
    val height: Int
)

data class FolderItem(
    val name: String,
    val videoCount: Int,
    val totalSizeBytes: Long
)

enum class DriveType {
    INTERNAL,
    SD_CARD,
    USB,
    SAF_TREE
}

data class DriveItem(
    val id: String,
    val name: String,
    val subtitle: String,
    val type: DriveType,
    val rootPath: String? = null,
    val volumeName: String? = null,
    val treeUri: Uri? = null,
    val totalBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val isRemovable: Boolean = false
)

data class SavedDrive(
    val uriString: String,
    val label: String
)

sealed class BrowserEntry {
    data class Directory(
        val name: String,
        val path: String? = null,
        val treeDocId: String? = null,
        val subtitle: String = "Folder"
    ) : BrowserEntry()

    data class Video(val item: VideoItem) : BrowserEntry()
}

enum class SortOrder(val label: String) {
    DATE_DESC("Newest first"),
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest first"),
    DURATION_DESC("Longest first")
}

object VideoExtensions {
    private val SUPPORTED = setOf(
        "mp4", "m4v", "mkv", "avi", "mov", "wmv", "flv", "f4v",
        "webm", "3gp", "3g2", "ts", "mts", "m2ts", "mpg", "mpeg",
        "ogv", "vob", "asf", "divx", "rmvb", "rm"
    )

    fun isVideoFileName(name: String, mimeType: String? = null): Boolean {
        if (!mimeType.isNullOrBlank()) {
            if (mimeType.startsWith("video/", ignoreCase = true)) return true
            if (mimeType.equals("application/x-matroska", ignoreCase = true)) return true
        }
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in SUPPORTED
    }

    fun extensionOf(name: String): String {
        val ext = name.substringAfterLast('.', "").uppercase(Locale.US)
        return if (ext.isNotBlank() && ext.length <= 5) ext else "VIDEO"
    }
}

object FormatUtils {
    fun formatDuration(ms: Long): String {
        if (ms <= 0L) return "00:00"
        val totalSec = ms / 1000L
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%02d:%02d", m, s)
        }
    }

    fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}
