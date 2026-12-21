package org.sgss.videoplayer

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.DocumentsContract
import android.provider.MediaStore
import java.io.File
import java.util.Locale

object DriveManager {

    private val IGNORED_STORAGE_DIRS = setOf(
        "self", "emulated", "knox-emulated", "enc_emulated", "obb"
    )

    fun discoverDrives(context: Context, prefs: PlaybackPrefs): List<DriveItem> {
        val drives = mutableListOf<DriveItem>()
        val seenPaths = HashSet<String>()
        val seenVolumes = HashSet<String>()

        // 1. StorageManager volumes (Android phones, tablets, TV, and ChromeOS ARC++/ARCVM)
        val sm = context.getSystemService(Context.STORAGE_SERVICE) as? StorageManager
        if (sm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                for (vol in sm.storageVolumes) {
                    if (vol.state != Environment.MEDIA_MOUNTED && vol.state != Environment.MEDIA_MOUNTED_READ_ONLY) {
                        continue
                    }
                    val dir: File? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vol.directory
                    } else {
                        runCatching {
                            val m = vol.javaClass.getMethod("getPath")
                            (m.invoke(vol) as? String)?.let { File(it) }
                        }.getOrNull()
                    }
                    val path = dir?.absolutePath
                    val desc = runCatching { vol.getDescription(context) }.getOrNull().orEmpty()
                    val isRemovable = vol.isRemovable
                    val type = when {
                        !isRemovable && vol.isPrimary -> DriveType.INTERNAL
                        desc.contains("usb", ignoreCase = true) -> DriveType.USB
                        desc.contains("sd", ignoreCase = true) -> DriveType.SD_CARD
                        isRemovable -> DriveType.USB
                        else -> DriveType.INTERNAL
                    }
                    val label = desc.ifBlank {
                        when (type) {
                            DriveType.INTERNAL -> "Internal Storage"
                            DriveType.SD_CARD -> "SD Card"
                            DriveType.USB -> "USB Drive"
                            DriveType.SAF_TREE -> "External Drive"
                        }
                    }
                    val volName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vol.mediaStoreVolumeName
                    } else if (vol.isPrimary) {
                        "external_primary"
                    } else {
                        dir?.name?.lowercase(Locale.US)
                    }
                    val stats = path?.let { readSpace(it) }
                    val subtitle = buildDriveSubtitle(
                        type = type,
                        path = path,
                        freeBytes = stats?.first ?: 0L,
                        totalBytes = stats?.second ?: 0L
                    )
                    if (path != null) seenPaths.add(canonicalOrRaw(path))
                    if (volName != null) seenVolumes.add(volName.lowercase(Locale.US))

                    drives.add(
                        DriveItem(
                            id = "vol_${volName ?: path ?: label}",
                            name = label,
                            subtitle = subtitle,
                            type = type,
                            rootPath = path,
                            volumeName = volName,
                            totalBytes = stats?.second ?: 0L,
                            freeBytes = stats?.first ?: 0L,
                            isRemovable = isRemovable
                        )
                    )
                }
            }
        }

        // 2. Fallback: ensure Internal Storage is always listed
        val primaryDir = Environment.getExternalStorageDirectory()
        val primaryCanon = canonicalOrRaw(primaryDir.absolutePath)
        if (seenPaths.add(primaryCanon)) {
            val stats = readSpace(primaryDir.absolutePath)
            drives.add(
                0,
                DriveItem(
                    id = "internal_primary",
                    name = "Internal Storage",
                    subtitle = buildDriveSubtitle(DriveType.INTERNAL, primaryDir.absolutePath, stats.first, stats.second),
                    type = DriveType.INTERNAL,
                    rootPath = primaryDir.absolutePath,
                    volumeName = "external_primary",
                    totalBytes = stats.second,
                    freeBytes = stats.first,
                    isRemovable = false
                )
            )
            seenVolumes.add("external_primary")
        }

        // 3. Extra MediaStore mounted volumes (catches SD cards / USB sticks on ChromeOS & Android 10+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                for (volName in MediaStore.getExternalVolumeNames(context)) {
                    val lower = volName.lowercase(Locale.US)
                    if (lower in seenVolumes || lower == "external") continue
                    seenVolumes.add(lower)
                    val guessDir = File("/storage", volName.uppercase(Locale.US))
                    val validPath = guessDir.takeIf { it.exists() && it.isDirectory && it.canRead() }?.absolutePath
                    if (validPath != null) seenPaths.add(canonicalOrRaw(validPath))
                    val stats = validPath?.let { readSpace(it) }
                    val label = if (lower == "external_primary") "Internal Storage" else "External Drive ($volName)"
                    drives.add(
                        DriveItem(
                            id = "ms_$lower",
                            name = label,
                            subtitle = buildDriveSubtitle(DriveType.USB, validPath ?: "Volume: $volName", stats?.first ?: 0L, stats?.second ?: 0L),
                            type = DriveType.USB,
                            rootPath = validPath,
                            volumeName = volName,
                            totalBytes = stats?.second ?: 0L,
                            freeBytes = stats?.first ?: 0L,
                            isRemovable = true
                        )
                    )
                }
            }
        }

        // 4. Direct mount directory scan (/storage/*, /mnt/chromeos/removable/*, /mnt/media_rw/*)
        val mountRoots = listOf(
            File("/storage"),
            File("/mnt/chromeos/removable"),
            File("/mnt/media_rw")
        )
        for (mountRoot in mountRoots) {
            val children = runCatching { mountRoot.listFiles() }.getOrNull() ?: continue
            for (child in children) {
                if (!child.isDirectory || !child.canRead()) continue
                if (child.name.lowercase(Locale.US) in IGNORED_STORAGE_DIRS) continue
                val canon = canonicalOrRaw(child.absolutePath)
                if (!seenPaths.add(canon)) continue
                val stats = readSpace(child.absolutePath)
                val isChromeOs = mountRoot.absolutePath.contains("chromeos", ignoreCase = true)
                val type = if (isChromeOs || mountRoot.name == "media_rw") DriveType.USB else DriveType.SD_CARD
                val label = child.name
                drives.add(
                    DriveItem(
                        id = "dir_$canon",
                        name = label,
                        subtitle = buildDriveSubtitle(type, child.absolutePath, stats.first, stats.second),
                        type = type,
                        rootPath = child.absolutePath,
                        volumeName = null,
                        totalBytes = stats.second,
                        freeBytes = stats.first,
                        isRemovable = true
                    )
                )
            }
        }

        // 5. Persisted SAF external drives / folders (ideal for Chromebook USB sticks & SD cards!)
        val heldPerms = context.contentResolver.persistedUriPermissions
            .filter { it.isReadPermission }
            .map { it.uri.toString() }
            .toSet()

        for (saved in prefs.getSavedDrives()) {
            val uri = runCatching { Uri.parse(saved.uriString) }.getOrNull() ?: continue
            val accessible = saved.uriString in heldPerms
            drives.add(
                DriveItem(
                    id = "saf_${saved.uriString}",
                    name = saved.label,
                    subtitle = if (accessible) "External Drive / Folder • Tap to browse" else "Access expired — re-add drive",
                    type = DriveType.SAF_TREE,
                    treeUri = uri,
                    isRemovable = true
                )
            )
        }

        return drives
    }

    fun listFilesystemEntries(dir: File): List<BrowserEntry> {
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return emptyList()
        val dirs = mutableListOf<BrowserEntry.Directory>()
        val videos = mutableListOf<BrowserEntry.Video>()

        for (f in children) {
            if (f.name.startsWith(".")) continue
            if (f.isDirectory) {
                if (f.name == "Android" && dir.parent == "/storage") continue
                val count = runCatching {
                    f.listFiles()?.count { !it.name.startsWith(".") && (it.isDirectory || VideoExtensions.isVideoFileName(it.name)) } ?: 0
                }.getOrDefault(0)
                val sub = if (count == 1) "1 item" else if (count > 1) "$count items" else "Folder"
                dirs.add(BrowserEntry.Directory(name = f.name, path = f.absolutePath, subtitle = sub))
            } else if (f.isFile && VideoExtensions.isVideoFileName(f.name)) {
                videos.add(
                    BrowserEntry.Video(
                        VideoItem(
                            id = f.absolutePath.hashCode().toLong(),
                            title = f.nameWithoutExtension,
                            displayName = f.name,
                            uri = Uri.fromFile(f),
                            path = f.absolutePath,
                            folderName = dir.name,
                            durationMs = 0L,
                            sizeBytes = f.length(),
                            dateModifiedSec = f.lastModified() / 1000L,
                            width = 0,
                            height = 0
                        )
                    )
                )
            }
        }

        dirs.sortBy { it.name.lowercase(Locale.US) }
        videos.sortBy { it.item.displayName.lowercase(Locale.US) }
        return dirs + videos
    }

    fun listTreeEntries(context: Context, treeUri: Uri, parentDocId: String?): List<BrowserEntry> {
        val docId = parentDocId ?: runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, docId)
        }.getOrNull() ?: return emptyList()

        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )

        val dirs = mutableListOf<BrowserEntry.Directory>()
        val videos = mutableListOf<BrowserEntry.Video>()

        runCatching {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)

                while (cursor.moveToNext()) {
                    val childId = if (idCol >= 0) cursor.getString(idCol) ?: continue else continue
                    val name = if (nameCol >= 0) cursor.getString(nameCol) ?: childId else childId
                    if (name.startsWith(".")) continue
                    val mime = if (mimeCol >= 0) cursor.getString(mimeCol) ?: "" else ""
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    val lastMod = if (modCol >= 0) cursor.getLong(modCol).coerceAtLeast(0L) / 1000L else 0L

                    if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                        dirs.add(BrowserEntry.Directory(name = name, treeDocId = childId, subtitle = "Folder"))
                    } else if (VideoExtensions.isVideoFileName(name, mime)) {
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                        videos.add(
                            BrowserEntry.Video(
                                VideoItem(
                                    id = docUri.toString().hashCode().toLong(),
                                    title = name.substringBeforeLast('.'),
                                    displayName = name,
                                    uri = docUri,
                                    path = "",
                                    folderName = docId.substringAfterLast('/'),
                                    durationMs = 0L,
                                    sizeBytes = size,
                                    dateModifiedSec = lastMod,
                                    width = 0,
                                    height = 0
                                )
                            )
                        )
                    }
                }
            }
        }

        dirs.sortBy { it.name.lowercase(Locale.US) }
        videos.sortBy { it.item.displayName.lowercase(Locale.US) }
        return dirs + videos
    }

    fun listVolumeVideosAsEntries(context: Context, volumeName: String): List<BrowserEntry> {
        return VideoScanner.scanVolumeVideos(context, volumeName)
            .sortedBy { it.displayName.lowercase(Locale.US) }
            .map { BrowserEntry.Video(it) }
    }

    private fun readSpace(path: String): Pair<Long, Long> = runCatching {
        val stat = StatFs(path)
        Pair(stat.availableBytes, stat.totalBytes)
    }.getOrDefault(Pair(0L, 0L))

    private fun canonicalOrRaw(path: String): String = runCatching {
        File(path).canonicalPath
    }.getOrDefault(path)

    private fun buildDriveSubtitle(type: DriveType, path: String?, freeBytes: Long, totalBytes: Long): String {
        val kind = when (type) {
            DriveType.INTERNAL -> "Internal"
            DriveType.SD_CARD -> "SD Card"
            DriveType.USB -> "USB / External"
            DriveType.SAF_TREE -> "External Drive"
        }
        val space = if (totalBytes > 0L) {
            "${FormatUtils.formatSize(freeBytes)} free of ${FormatUtils.formatSize(totalBytes)}"
        } else {
            path ?: "Mounted"
        }
        return "$kind • $space"
    }
}
