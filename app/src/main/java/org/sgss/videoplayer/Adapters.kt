package org.sgss.videoplayer

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private object VideoThumbLoader {
    @Suppress("DEPRECATION")
    fun load(context: Context, item: VideoItem): Bitmap? = runCatching {
        when (item.uri.scheme) {
            "file" -> {
                val path = item.path.ifBlank { item.uri.path.orEmpty() }
                if (path.isNotBlank()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ThumbnailUtils.createVideoThumbnail(File(path), Size(320, 180), null)
                    } else {
                        ThumbnailUtils.createVideoThumbnail(path, MediaStore.Video.Thumbnails.MINI_KIND)
                    } ?: extractFrameFromPath(path)
                } else null
            }
            "content" -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    runCatching {
                        context.contentResolver.loadThumbnail(item.uri, Size(320, 180), null)
                    }.getOrNull() ?: extractFrameFromUri(context, item.uri)
                } else {
                    if (item.uri.authority == MediaStore.AUTHORITY && item.id > 0L) {
                        runCatching {
                            MediaStore.Video.Thumbnails.getThumbnail(
                                context.contentResolver,
                                item.id,
                                MediaStore.Video.Thumbnails.MINI_KIND,
                                null
                            )
                        }.getOrNull() ?: extractFrameFromUri(context, item.uri)
                    } else {
                        extractFrameFromUri(context, item.uri)
                    }
                }
            }
            else -> null
        }
    }.getOrNull()

    private fun extractFrameFromPath(path: String): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(path)
            mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }

    private fun extractFrameFromUri(context: Context, uri: android.net.Uri): Bitmap? {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(context, uri)
            mmr.getFrameAtTime(1_000_000L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { mmr.release() }
        }
    }
}

class VideoAdapter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: PlaybackPrefs,
    private val onClick: (VideoItem, Int) -> Unit,
    private val onLongClick: (VideoItem) -> Unit
) : RecyclerView.Adapter<VideoAdapter.VH>() {

    private val items = mutableListOf<VideoItem>()
    private val thumbCache = object : LruCache<String, Bitmap>(64) {}

    fun submitList(newItems: List<VideoItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    fun getItems(): List<VideoItem> = items

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        bindVideoRow(context, scope, prefs, thumbCache, holder, item)

        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(items[pos], pos)
        }
        holder.itemView.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onLongClick(items[pos])
            true
        }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val imgThumb: ImageView = v.findViewById(R.id.imgThumb)
        val tvDuration: TextView = v.findViewById(R.id.tvDuration)
        val progressResume: ProgressBar = v.findViewById(R.id.progressResume)
        val tvTitle: TextView = v.findViewById(R.id.tvTitle)
        val tvMeta: TextView = v.findViewById(R.id.tvMeta)
    }
}

private fun bindVideoRow(
    context: Context,
    scope: CoroutineScope,
    prefs: PlaybackPrefs,
    thumbCache: LruCache<String, Bitmap>,
    holder: VideoAdapter.VH,
    item: VideoItem
) {
    holder.tvTitle.text = item.displayName
    val extLabel = VideoExtensions.extensionOf(item.displayName)
    val resPart = if (item.width > 0 && item.height > 0) "${item.width}×${item.height} • " else "$extLabel • "
    val folderPart = if (item.folderName.isNotBlank()) " • ${item.folderName}" else ""
    holder.tvMeta.text = "$resPart${FormatUtils.formatSize(item.sizeBytes)}$folderPart"

    if (item.durationMs > 0L) {
        holder.tvDuration.visibility = View.VISIBLE
        holder.tvDuration.text = FormatUtils.formatDuration(item.durationMs)
    } else {
        holder.tvDuration.visibility = View.VISIBLE
        holder.tvDuration.text = extLabel
    }

    val savedPos = prefs.getPosition(item.uri.toString())
    if (savedPos > 0L && item.durationMs > 0L) {
        holder.progressResume.visibility = View.VISIBLE
        holder.progressResume.progress = ((savedPos * 100L) / item.durationMs).toInt().coerceIn(1, 100)
    } else {
        holder.progressResume.visibility = View.GONE
    }

    val key = item.uri.toString()
    holder.imgThumb.tag = key
    val cached = thumbCache.get(key)
    if (cached != null) {
        holder.imgThumb.setImageBitmap(cached)
    } else {
        holder.imgThumb.setImageResource(R.drawable.ic_video_placeholder)
        scope.launch(Dispatchers.IO) {
            val bmp = VideoThumbLoader.load(context, item)
            if (bmp != null) {
                thumbCache.put(key, bmp)
                withContext(Dispatchers.Main) {
                    if (holder.imgThumb.tag == key) {
                        holder.imgThumb.setImageBitmap(bmp)
                    }
                }
            }
        }
    }
}

class FolderAdapter(
    private val onClick: (FolderItem) -> Unit
) : RecyclerView.Adapter<FolderAdapter.VH>() {

    private val items = mutableListOf<FolderItem>()

    fun submitList(newItems: List<FolderItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.tvName.text = item.name
        val label = if (item.videoCount == 1) "1 video" else "${item.videoCount} videos"
        holder.tvMeta.text = "$label • ${FormatUtils.formatSize(item.totalSizeBytes)}"
        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(items[pos])
        }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val tvName: TextView = v.findViewById(R.id.tvFolderName)
        val tvMeta: TextView = v.findViewById(R.id.tvFolderMeta)
    }
}

class DriveAdapter(
    private val onClick: (DriveItem) -> Unit,
    private val onLongClick: (DriveItem) -> Unit
) : RecyclerView.Adapter<DriveAdapter.VH>() {

    private val items = mutableListOf<DriveItem>()

    fun submitList(newItems: List<DriveItem>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun getItemCount(): Int = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_drive, parent, false)
        return VH(v)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = items[position]
        holder.imgIcon.setImageResource(
            when (item.type) {
                DriveType.INTERNAL -> R.drawable.ic_storage
                DriveType.SD_CARD, DriveType.USB, DriveType.SAF_TREE -> R.drawable.ic_usb
            }
        )
        holder.tvName.text = item.name
        holder.tvMeta.text = item.subtitle
        holder.itemView.setOnClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onClick(items[pos])
        }
        holder.itemView.setOnLongClickListener {
            val pos = holder.bindingAdapterPosition
            if (pos != RecyclerView.NO_POSITION) onLongClick(items[pos])
            true
        }
    }

    class VH(v: View) : RecyclerView.ViewHolder(v) {
        val imgIcon: ImageView = v.findViewById(R.id.imgDriveIcon)
        val tvName: TextView = v.findViewById(R.id.tvDriveName)
        val tvMeta: TextView = v.findViewById(R.id.tvDriveMeta)
    }
}

class BrowserAdapter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: PlaybackPrefs,
    private val onDirClick: (BrowserEntry.Directory) -> Unit,
    private val onVideoClick: (VideoItem, List<VideoItem>, Int) -> Unit,
    private val onVideoLongClick: (VideoItem, List<VideoItem>) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        private const val TYPE_DIR = 0
        private const val TYPE_VIDEO = 1
    }

    private val entries = mutableListOf<BrowserEntry>()
    private val thumbCache = object : LruCache<String, Bitmap>(64) {}

    fun submitList(newEntries: List<BrowserEntry>) {
        entries.clear()
        entries.addAll(newEntries)
        notifyDataSetChanged()
    }

    private fun currentVideos(): List<VideoItem> =
        entries.filterIsInstance<BrowserEntry.Video>().map { it.item }

    override fun getItemCount(): Int = entries.size

    override fun getItemViewType(position: Int): Int =
        if (entries[position] is BrowserEntry.Directory) TYPE_DIR else TYPE_VIDEO

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == TYPE_DIR) {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_folder, parent, false)
            FolderAdapter.VH(v)
        } else {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_video, parent, false)
            VideoAdapter.VH(v)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val entry = entries[position]) {
            is BrowserEntry.Directory -> {
                val fh = holder as FolderAdapter.VH
                fh.tvName.text = entry.name
                fh.tvMeta.text = entry.subtitle
                fh.itemView.setOnClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        (entries[pos] as? BrowserEntry.Directory)?.let(onDirClick)
                    }
                }
            }
            is BrowserEntry.Video -> {
                val vh = holder as VideoAdapter.VH
                bindVideoRow(context, scope, prefs, thumbCache, vh, entry.item)
                vh.itemView.setOnClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        val v = (entries[pos] as? BrowserEntry.Video)?.item ?: return@setOnClickListener
                        val videos = currentVideos()
                        val vIdx = videos.indexOfFirst { it.uri == v.uri }.coerceAtLeast(0)
                        onVideoClick(v, videos, vIdx)
                    }
                }
                vh.itemView.setOnLongClickListener {
                    val pos = holder.bindingAdapterPosition
                    if (pos != RecyclerView.NO_POSITION) {
                        val v = (entries[pos] as? BrowserEntry.Video)?.item ?: return@setOnLongClickListener true
                        onVideoLongClick(v, currentVideos())
                    }
                    true
                }
            }
        }
    }
}
