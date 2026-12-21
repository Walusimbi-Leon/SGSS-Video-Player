package org.sgss.videoplayer

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.tabs.TabLayout
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.ArrayDeque
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private enum class MainTab { VIDEOS, FOLDERS, DRIVES }

    private sealed class BrowserTarget {
        data class FilesystemDir(val path: String) : BrowserTarget()
        data class SafTreeDir(val treeUri: Uri, val docId: String?) : BrowserTarget()
        data class MediaVolume(val volumeName: String) : BrowserTarget()
    }

    private data class BrowserFrame(
        val title: String,
        val target: BrowserTarget
    )

    private lateinit var prefs: PlaybackPrefs
    private lateinit var recyclerView: RecyclerView
    private lateinit var videoAdapter: VideoAdapter
    private lateinit var folderAdapter: FolderAdapter
    private lateinit var driveAdapter: DriveAdapter
    private lateinit var browserAdapter: BrowserAdapter
    private lateinit var layoutEmpty: LinearLayout
    private lateinit var tvEmptyMessage: TextView
    private lateinit var btnPermission: MaterialButton
    private lateinit var btnAddDrive: MaterialButton
    private lateinit var btnEmptyAddDrive: MaterialButton
    private lateinit var progressBar: ProgressBar
    private lateinit var tabLayout: TabLayout
    private lateinit var etSearch: EditText
    private lateinit var btnBackFolder: ImageButton
    private lateinit var imgToolbarLogo: ImageView
    private lateinit var tvToolbarTitle: TextView

    private var allVideos: List<VideoItem> = emptyList()
    private var detectedDrives: List<DriveItem> = emptyList()
    private var currentBrowserEntries: List<BrowserEntry> = emptyList()
    private var activeTab: MainTab = MainTab.VIDEOS
    private var activeFolder: String? = null
    private var activeDrive: DriveItem? = null
    private val browserStack: ArrayDeque<BrowserFrame> = ArrayDeque()
    private var sortOrder: SortOrder = SortOrder.DATE_DESC

    private val mediaReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            loadDrives(refreshUi = (activeTab == MainTab.DRIVES && activeDrive == null))
            if (hasVideoPermission()) {
                loadVideos(silent = true)
            }
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            refreshList()
        }
        loadDrives(refreshUi = (activeTab == MainTab.DRIVES && activeDrive == null))
    }

    private val openFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val display = uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
            launchPlayer(uri, display, "", emptyList(), 0, forceStartZero = false)
        }
    }

    private val openTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val label = resolveTreeLabel(uri)
            prefs.addSavedDrive(uri.toString(), label)
            val addedDrive = DriveItem(
                id = "saf_$uri",
                name = label,
                subtitle = "External Drive / Folder • Tap to browse",
                type = DriveType.SAF_TREE,
                treeUri = uri,
                isRemovable = true
            )
            loadDrives(refreshUi = false)
            openDrive(addedDrive)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = PlaybackPrefs(this)
        sortOrder = prefs.getSortOrder()

        recyclerView = findViewById(R.id.recyclerView)
        layoutEmpty = findViewById(R.id.layoutEmpty)
        tvEmptyMessage = findViewById(R.id.tvEmptyMessage)
        btnPermission = findViewById(R.id.btnPermission)
        btnAddDrive = findViewById(R.id.btnAddDrive)
        btnEmptyAddDrive = findViewById(R.id.btnEmptyAddDrive)
        progressBar = findViewById(R.id.progressBar)
        tabLayout = findViewById(R.id.tabLayout)
        etSearch = findViewById(R.id.etSearch)
        btnBackFolder = findViewById(R.id.btnBackFolder)
        imgToolbarLogo = findViewById(R.id.imgToolbarLogo)
        tvToolbarTitle = findViewById(R.id.tvToolbarTitle)

        videoAdapter = VideoAdapter(
            context = this,
            scope = lifecycleScope,
            prefs = prefs,
            onClick = { item, index ->
                launchPlayer(item.uri, item.displayName, item.path, videoAdapter.getItems(), index, forceStartZero = false)
            },
            onLongClick = { item -> showVideoOptions(item, videoAdapter.getItems()) }
        )

        folderAdapter = FolderAdapter { folder ->
            activeFolder = folder.name
            updateHeader()
            refreshList()
        }

        driveAdapter = DriveAdapter(
            onClick = { drive -> openDrive(drive) },
            onLongClick = { drive -> showDriveOptions(drive) }
        )

        browserAdapter = BrowserAdapter(
            context = this,
            scope = lifecycleScope,
            prefs = prefs,
            onDirClick = { dir -> openSubdirectory(dir) },
            onVideoClick = { item, playlist, index ->
                launchPlayer(item.uri, item.displayName, item.path, playlist, index, forceStartZero = false)
            },
            onVideoLongClick = { item, playlist -> showVideoOptions(item, playlist) }
        )

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = videoAdapter

        tabLayout.addTab(tabLayout.newTab().setText(R.string.tab_videos))
        tabLayout.addTab(tabLayout.newTab().setText(R.string.tab_folders))
        tabLayout.addTab(tabLayout.newTab().setText(R.string.tab_drives))

        tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                activeTab = when (tab.position) {
                    1 -> MainTab.FOLDERS
                    2 -> MainTab.DRIVES
                    else -> MainTab.VIDEOS
                }
                activeFolder = null
                activeDrive = null
                browserStack.clear()
                currentBrowserEntries = emptyList()
                updateHeader()
                if (activeTab == MainTab.DRIVES) {
                    loadDrives(refreshUi = true)
                } else {
                    refreshList()
                }
            }
            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {
                if (tab.position == 2 && activeDrive == null) {
                    loadDrives(refreshUi = true)
                }
            }
        })

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                refreshList()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnBackFolder.setOnClickListener { handleBackNavigation() }

        btnAddDrive.setOnClickListener { launchDrivePicker() }
        btnEmptyAddDrive.setOnClickListener { launchDrivePicker() }

        findViewById<ImageButton>(R.id.btnOpenFile).setOnClickListener {
            launchFilePicker()
        }
        findViewById<MaterialButton>(R.id.btnEmptyOpenFile).setOnClickListener {
            launchFilePicker()
        }
        findViewById<ImageButton>(R.id.btnSort).setOnClickListener { showSortDialog() }
        findViewById<ImageButton>(R.id.btnAbout).setOnClickListener {
            startActivity(Intent(this, AboutActivity::class.java))
        }
        btnPermission.setOnClickListener { requestVideoPermission() }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_EJECT)
            addDataScheme("file")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mediaReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(mediaReceiver, filter)
        }

        loadDrives(refreshUi = false)
        if (hasVideoPermission()) {
            loadVideos()
        } else {
            requestVideoPermission()
            refreshList()
        }
    }

    override fun onResume() {
        super.onResume()
        if (activeTab == MainTab.DRIVES && activeDrive == null) {
            loadDrives(refreshUi = true)
        } else if (activeDrive != null) {
            browserAdapter.notifyDataSetChanged()
        } else if (hasVideoPermission() && allVideos.isNotEmpty()) {
            videoAdapter.notifyDataSetChanged()
        } else if (hasVideoPermission() && allVideos.isEmpty()) {
            loadVideos()
        }
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(mediaReceiver) }
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (!handleBackNavigation()) {
            super.onBackPressed()
        }
    }

    private fun handleBackNavigation(): Boolean {
        if (activeDrive != null) {
            if (browserStack.size > 1) {
                browserStack.pop()
                val parent = browserStack.peek()
                if (parent != null) {
                    updateHeader()
                    loadBrowserTarget(parent.target)
                    return true
                }
            }
            activeDrive = null
            browserStack.clear()
            currentBrowserEntries = emptyList()
            activeTab = MainTab.DRIVES
            tabLayout.getTabAt(2)?.select()
            updateHeader()
            loadDrives(refreshUi = true)
            return true
        }
        if (activeFolder != null) {
            activeFolder = null
            activeTab = MainTab.FOLDERS
            tabLayout.getTabAt(1)?.select()
            updateHeader()
            refreshList()
            return true
        }
        return false
    }

    private fun launchFilePicker() {
        openFileLauncher.launch(arrayOf("video/*", "application/x-matroska", "application/octet-stream"))
    }

    private fun launchDrivePicker() {
        runCatching {
            openTreeLauncher.launch(null)
        }.onFailure {
            Toast.makeText(this, "Could not open storage picker on this device.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun resolveTreeLabel(treeUri: Uri): String {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
        if (docId.isNotBlank()) {
            val cleaned = docId.substringAfterLast(':').substringAfterLast('/').trim()
            if (cleaned.isNotBlank()) return cleaned
            val volumePrefix = docId.substringBefore(':').trim()
            if (volumePrefix.isNotBlank() && !volumePrefix.equals("primary", ignoreCase = true)) {
                return "Drive ($volumePrefix)"
            }
        }
        return treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?.takeIf { it.isNotBlank() } ?: "External Drive"
    }

    private fun requiredPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
            arrayOf(Manifest.permission.READ_MEDIA_VIDEO)
        else ->
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasVideoPermission(): Boolean {
        return when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VIDEO) == PackageManager.PERMISSION_GRANTED
            else ->
                ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun requestVideoPermission() {
        permissionLauncher.launch(requiredPermissions())
    }

    private fun loadVideos(silent: Boolean = false) {
        if (!silent) {
            progressBar.visibility = View.VISIBLE
            layoutEmpty.visibility = View.GONE
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val found = VideoScanner.scanVideos(this@MainActivity)
            withContext(Dispatchers.Main) {
                allVideos = found
                if (!silent) progressBar.visibility = View.GONE
                if (activeDrive == null && activeTab != MainTab.DRIVES) {
                    refreshList()
                }
            }
        }
    }

    private fun loadDrives(refreshUi: Boolean) {
        if (refreshUi) {
            progressBar.visibility = View.VISIBLE
            layoutEmpty.visibility = View.GONE
        }
        lifecycleScope.launch(Dispatchers.IO) {
            val drives = DriveManager.discoverDrives(this@MainActivity, prefs)
            withContext(Dispatchers.Main) {
                detectedDrives = drives
                if (refreshUi) {
                    progressBar.visibility = View.GONE
                    if (activeTab == MainTab.DRIVES && activeDrive == null) {
                        refreshList()
                    }
                }
            }
        }
    }

    private fun openDrive(drive: DriveItem) {
        activeDrive = drive
        activeFolder = null
        browserStack.clear()
        val rootTarget = when {
            drive.treeUri != null -> BrowserTarget.SafTreeDir(drive.treeUri, null)
            drive.rootPath != null && File(drive.rootPath).canRead() -> BrowserTarget.FilesystemDir(drive.rootPath)
            drive.volumeName != null -> BrowserTarget.MediaVolume(drive.volumeName)
            else -> {
                activeDrive = null
                Toast.makeText(
                    this,
                    "Tap “Add USB / SD Drive” to grant access to ${drive.name}.",
                    Toast.LENGTH_LONG
                ).show()
                launchDrivePicker()
                return
            }
        }
        browserStack.push(BrowserFrame(drive.name, rootTarget))
        updateHeader()
        loadBrowserTarget(rootTarget, fallbackVolumeName = drive.volumeName)
    }

    private fun openSubdirectory(dir: BrowserEntry.Directory) {
        val currentTarget = browserStack.peek()?.target ?: return
        val nextTarget = when {
            dir.treeDocId != null && currentTarget is BrowserTarget.SafTreeDir ->
                BrowserTarget.SafTreeDir(currentTarget.treeUri, dir.treeDocId)
            dir.path != null ->
                BrowserTarget.FilesystemDir(dir.path)
            else -> return
        }
        browserStack.push(BrowserFrame(dir.name, nextTarget))
        updateHeader()
        loadBrowserTarget(nextTarget)
    }

    private fun loadBrowserTarget(target: BrowserTarget, fallbackVolumeName: String? = null) {
        progressBar.visibility = View.VISIBLE
        layoutEmpty.visibility = View.GONE
        lifecycleScope.launch(Dispatchers.IO) {
            var entries = when (target) {
                is BrowserTarget.FilesystemDir -> DriveManager.listFilesystemEntries(File(target.path))
                is BrowserTarget.SafTreeDir -> DriveManager.listTreeEntries(this@MainActivity, target.treeUri, target.docId)
                is BrowserTarget.MediaVolume -> DriveManager.listVolumeVideosAsEntries(this@MainActivity, target.volumeName)
            }
            if (entries.isEmpty() && target is BrowserTarget.FilesystemDir && !fallbackVolumeName.isNullOrBlank()) {
                entries = DriveManager.listVolumeVideosAsEntries(this@MainActivity, fallbackVolumeName)
            }
            withContext(Dispatchers.Main) {
                currentBrowserEntries = entries
                progressBar.visibility = View.GONE
                refreshList()
            }
        }
    }

    private fun updateHeader() {
        val driveFrameTitle = if (activeDrive != null) browserStack.peek()?.title ?: activeDrive?.name else null
        when {
            driveFrameTitle != null -> {
                btnBackFolder.visibility = View.VISIBLE
                imgToolbarLogo.visibility = View.GONE
                tvToolbarTitle.text = driveFrameTitle
                tabLayout.visibility = View.GONE
                btnAddDrive.visibility = View.GONE
            }
            activeFolder != null -> {
                btnBackFolder.visibility = View.VISIBLE
                imgToolbarLogo.visibility = View.GONE
                tvToolbarTitle.text = activeFolder
                tabLayout.visibility = View.GONE
                btnAddDrive.visibility = View.GONE
            }
            else -> {
                btnBackFolder.visibility = View.GONE
                imgToolbarLogo.visibility = View.VISIBLE
                tvToolbarTitle.setText(R.string.app_name)
                tabLayout.visibility = View.VISIBLE
                btnAddDrive.visibility = if (activeTab == MainTab.DRIVES) View.VISIBLE else View.GONE
            }
        }
    }

    private fun refreshList() {
        val query = etSearch.text?.toString()?.trim()?.lowercase(Locale.US).orEmpty()

        // Inside a drive browser (filesystem, SAF tree, or MediaStore volume)
        if (activeDrive != null) {
            val dirs = currentBrowserEntries
                .filterIsInstance<BrowserEntry.Directory>()
                .filter { query.isEmpty() || it.name.lowercase(Locale.US).contains(query) }
                .sortedBy { it.name.lowercase(Locale.US) }
            val vids = sortVideos(
                currentBrowserEntries
                    .filterIsInstance<BrowserEntry.Video>()
                    .map { it.item }
                    .filter { query.isEmpty() || it.displayName.lowercase(Locale.US).contains(query) }
            ).map { BrowserEntry.Video(it) }
            val combined = dirs + vids
            recyclerView.adapter = browserAdapter
            browserAdapter.submitList(combined)
            showEmpty(combined.isEmpty(), R.string.no_videos_found, showPerm = false, showAddDrive = (activeDrive?.type != DriveType.SAF_TREE))
            return
        }

        // Drives tab root
        if (activeTab == MainTab.DRIVES) {
            val filtered = detectedDrives.filter {
                query.isEmpty() || it.name.lowercase(Locale.US).contains(query) || it.subtitle.lowercase(Locale.US).contains(query)
            }
            recyclerView.adapter = driveAdapter
            driveAdapter.submitList(filtered)
            showEmpty(filtered.isEmpty(), R.string.no_drives_found, showPerm = false, showAddDrive = true)
            return
        }

        // Videos / Folders tabs require media permission
        if (!hasVideoPermission() && allVideos.isEmpty()) {
            progressBar.visibility = View.GONE
            showEmpty(true, R.string.permission_desc, showPerm = true, showAddDrive = true)
            return
        }

        if (activeTab == MainTab.FOLDERS && activeFolder == null) {
            val folders = allVideos
                .filter { query.isEmpty() || it.folderName.lowercase(Locale.US).contains(query) }
                .groupBy { it.folderName }
                .map { (name, list) ->
                    FolderItem(name, list.size, list.sumOf { it.sizeBytes })
                }
                .sortedBy { it.name.lowercase(Locale.US) }
            recyclerView.adapter = folderAdapter
            folderAdapter.submitList(folders)
            showEmpty(folders.isEmpty(), R.string.no_videos_found, showPerm = false, showAddDrive = false)
        } else {
            val base = allVideos.filter { item ->
                (activeFolder == null || item.folderName == activeFolder) &&
                    (query.isEmpty() || item.displayName.lowercase(Locale.US).contains(query) || item.folderName.lowercase(Locale.US).contains(query))
            }
            val sorted = sortVideos(base)
            recyclerView.adapter = videoAdapter
            videoAdapter.submitList(sorted)
            showEmpty(sorted.isEmpty(), R.string.no_videos_found, showPerm = false, showAddDrive = false)
        }
    }

    private fun sortVideos(list: List<VideoItem>): List<VideoItem> = when (sortOrder) {
        SortOrder.DATE_DESC -> list.sortedByDescending { it.dateModifiedSec }
        SortOrder.NAME_ASC -> list.sortedBy { it.displayName.lowercase(Locale.US) }
        SortOrder.SIZE_DESC -> list.sortedByDescending { it.sizeBytes }
        SortOrder.DURATION_DESC -> list.sortedByDescending { it.durationMs }
    }

    private fun showEmpty(isEmpty: Boolean, messageRes: Int, showPerm: Boolean, showAddDrive: Boolean) {
        if (isEmpty) {
            recyclerView.visibility = View.GONE
            layoutEmpty.visibility = View.VISIBLE
            tvEmptyMessage.setText(messageRes)
            btnPermission.visibility = if (showPerm) View.VISIBLE else View.GONE
            btnEmptyAddDrive.visibility = if (showAddDrive) View.VISIBLE else View.GONE
        } else {
            recyclerView.visibility = View.VISIBLE
            layoutEmpty.visibility = View.GONE
        }
    }

    private fun showSortDialog() {
        val orders = SortOrder.entries
        val labels = orders.map { it.label }.toTypedArray()
        val current = orders.indexOf(sortOrder).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.sort)
            .setSingleChoiceItems(labels, current) { dialog, which ->
                sortOrder = orders[which]
                prefs.setSortOrder(sortOrder)
                refreshList()
                dialog.dismiss()
            }
            .show()
    }

    private fun showDriveOptions(drive: DriveItem) {
        if (drive.type == DriveType.SAF_TREE && drive.treeUri != null) {
            AlertDialog.Builder(this)
                .setTitle(drive.name)
                .setItems(arrayOf("Browse drive", "Remove saved drive")) { _, which ->
                    when (which) {
                        0 -> openDrive(drive)
                        1 -> {
                            AlertDialog.Builder(this)
                                .setTitle("Remove drive?")
                                .setMessage("Remove “${drive.name}” from the Drives list? Your files will not be deleted.")
                                .setPositiveButton("Remove") { _, _ ->
                                    prefs.removeSavedDrive(drive.treeUri.toString())
                                    runCatching {
                                        contentResolver.releasePersistableUriPermission(
                                            drive.treeUri,
                                            Intent.FLAG_GRANT_READ_URI_PERMISSION
                                        )
                                    }
                                    loadDrives(refreshUi = true)
                                }
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                }
                .show()
        } else {
            AlertDialog.Builder(this)
                .setTitle(drive.name)
                .setMessage(buildString {
                    append(drive.subtitle)
                    if (!drive.rootPath.isNullOrBlank()) append("\nPath: ${drive.rootPath}")
                })
                .setPositiveButton("Browse") { _, _ -> openDrive(drive) }
                .setNegativeButton("Close", null)
                .show()
        }
    }

    private fun showVideoOptions(item: VideoItem, playlist: List<VideoItem>) {
        val options = arrayOf("Play from start", "Video details", "Share")
        AlertDialog.Builder(this)
            .setTitle(item.displayName)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        val idx = playlist.indexOfFirst { it.uri == item.uri }.coerceAtLeast(0)
                        launchPlayer(item.uri, item.displayName, item.path, playlist, idx, forceStartZero = true)
                    }
                    1 -> {
                        val details = buildString {
                            append("Folder: ${item.folderName}\n")
                            append("Format: ${VideoExtensions.extensionOf(item.displayName)}\n")
                            if (item.durationMs > 0L) append("Duration: ${FormatUtils.formatDuration(item.durationMs)}\n")
                            append("Size: ${FormatUtils.formatSize(item.sizeBytes)}\n")
                            if (item.width > 0 && item.height > 0) append("Resolution: ${item.width}×${item.height}\n")
                            if (item.path.isNotBlank()) append("Path: ${item.path}")
                            else append("URI: ${item.uri}")
                        }
                        AlertDialog.Builder(this)
                            .setTitle("Video details")
                            .setMessage(details)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                    2 -> {
                        val share = Intent(Intent.ACTION_SEND).apply {
                            type = "video/*"
                            putExtra(Intent.EXTRA_STREAM, item.uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(Intent.createChooser(share, "Share video"))
                    }
                }
            }
            .show()
    }

    private fun launchPlayer(
        uri: Uri,
        title: String,
        sourcePath: String,
        playlist: List<VideoItem>,
        index: Int,
        forceStartZero: Boolean
    ) {
        val intent = Intent(this, PlayerActivity::class.java).apply {
            action = Intent.ACTION_VIEW
            setDataAndType(uri, "video/*")
            clipData = ClipData.newRawUri("video", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            putExtra(PlayerActivity.EXTRA_TITLE, title)
            if (sourcePath.isNotBlank()) {
                putExtra(PlayerActivity.EXTRA_SOURCE_PATH, sourcePath)
            }
            putExtra(PlayerActivity.EXTRA_FORCE_START_ZERO, forceStartZero)
            if (playlist.isNotEmpty() && playlist.size <= 300) {
                putStringArrayListExtra(
                    PlayerActivity.EXTRA_PLAYLIST_URIS,
                    ArrayList(playlist.map { it.uri.toString() })
                )
                putStringArrayListExtra(
                    PlayerActivity.EXTRA_PLAYLIST_TITLES,
                    ArrayList(playlist.map { it.displayName })
                )
                putStringArrayListExtra(
                    PlayerActivity.EXTRA_PLAYLIST_PATHS,
                    ArrayList(playlist.map { it.path })
                )
                putExtra(PlayerActivity.EXTRA_PLAYLIST_INDEX, index)
            }
        }
        startActivity(intent)
    }
}
