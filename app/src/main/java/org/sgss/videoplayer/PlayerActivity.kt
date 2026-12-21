package org.sgss.videoplayer

import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.res.AssetFileDescriptor
import android.content.res.Configuration
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Rational
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.interfaces.IMedia
import org.videolan.libvlc.util.VLCVideoLayout
import java.io.File
import kotlin.math.abs

class PlayerActivity : AppCompatActivity(), MediaPlayer.EventListener {

    companion object {
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_SOURCE_PATH = "extra_source_path"
        const val EXTRA_PLAYLIST_URIS = "extra_playlist_uris"
        const val EXTRA_PLAYLIST_TITLES = "extra_playlist_titles"
        const val EXTRA_PLAYLIST_PATHS = "extra_playlist_paths"
        const val EXTRA_PLAYLIST_INDEX = "extra_playlist_index"
        const val EXTRA_FORCE_START_ZERO = "extra_force_start_zero"
    }

    private enum class SourceStrategy { PATH, PFD, AFD, URI }

    private data class PlaybackAttempt(
        val strategy: SourceStrategy,
        val useHwDecoder: Boolean
    )

    private lateinit var prefs: PlaybackPrefs
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null

    private var libVlc: LibVLC? = null
    private var mediaPlayer: MediaPlayer? = null
    private var currentPfd: ParcelFileDescriptor? = null
    private var currentAfd: AssetFileDescriptor? = null

    private lateinit var vlcVideoLayout: VLCVideoLayout
    private lateinit var gestureOverlay: View
    private lateinit var controlsOverlay: View
    private lateinit var tvGestureHud: TextView
    private lateinit var playerLoading: ProgressBar
    private lateinit var tvVideoTitle: TextView
    private lateinit var tvCurrentTime: TextView
    private lateinit var tvTotalTime: TextView
    private lateinit var seekBar: SeekBar
    private lateinit var btnPlayPause: ImageButton
    private lateinit var btnUnlock: ImageButton
    private lateinit var btnPrev: ImageButton
    private lateinit var btnNext: ImageButton
    private lateinit var btnPip: ImageButton

    private val playlistUris = mutableListOf<Uri>()
    private val playlistTitles = mutableListOf<String>()
    private val playlistPaths = mutableListOf<String>()
    private var currentIndex = 0
    private var currentUri: Uri? = null
    private var currentPath: String? = null
    private var currentTitle: String = "Video"
    private var pendingResumeMs: Long = 0L
    private var hasAppliedResume = false

    private var mediaGeneration = 0
    private var pendingAttempts: ArrayList<PlaybackAttempt> = arrayListOf()
    private var attemptIndex = 0

    private var controlsVisible = true
    private var isLocked = false
    private var isSeekingByUser = false
    private var currentSpeed = 1.0f
    private var isLandscapeLocked = false

    private val scaleModes = listOf(
        MediaPlayer.ScaleType.SURFACE_BEST_FIT to "Best Fit",
        MediaPlayer.ScaleType.SURFACE_FIT_SCREEN to "Fit Screen",
        MediaPlayer.ScaleType.SURFACE_FILL to "Fill",
        MediaPlayer.ScaleType.SURFACE_16_9 to "16:9",
        MediaPlayer.ScaleType.SURFACE_4_3 to "4:3",
        MediaPlayer.ScaleType.SURFACE_ORIGINAL to "Original"
    )
    private var scaleIndex = 0

    private val handler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable { setControlsVisible(false) }
    private val hideHudRunnable = Runnable { tvGestureHud.visibility = View.GONE }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                mediaPlayer?.pause()
            }
        }
    }

    private val subtitlePicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            var added = mediaPlayer?.addSlave(IMedia.Slave.Type.Subtitle, uri, true) == true
            if (!added) {
                // Fallback: copy subtitle to local cache so LibVLC can read it cleanly from disk
                val cachedSub = copySubtitleToCache(uri)
                if (cachedSub != null) {
                    added = mediaPlayer?.addSlave(IMedia.Slave.Type.Subtitle, Uri.fromFile(cachedSub), true) == true
                }
            }
            showHud(if (added) "Subtitle loaded" else "Could not load subtitle")
        }
    }

    private val audioFocusListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_LOSS, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> mediaPlayer?.pause()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_player)
        enterImmersiveMode()

        prefs = PlaybackPrefs(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        scaleIndex = prefs.getScaleOrdinal(0).coerceIn(0, scaleModes.lastIndex)

        vlcVideoLayout = findViewById(R.id.vlcVideoLayout)
        gestureOverlay = findViewById(R.id.gestureOverlay)
        controlsOverlay = findViewById(R.id.controlsOverlay)
        tvGestureHud = findViewById(R.id.tvGestureHud)
        playerLoading = findViewById(R.id.playerLoading)
        tvVideoTitle = findViewById(R.id.tvVideoTitle)
        tvCurrentTime = findViewById(R.id.tvCurrentTime)
        tvTotalTime = findViewById(R.id.tvTotalTime)
        seekBar = findViewById(R.id.seekBar)
        btnPlayPause = findViewById(R.id.btnPlayPause)
        btnUnlock = findViewById(R.id.btnUnlock)
        btnPrev = findViewById(R.id.btnPrev)
        btnNext = findViewById(R.id.btnNext)
        btnPip = findViewById(R.id.btnPip)

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            btnPip.visibility = View.GONE
        }

        initVlc()
        bindControls()
        setupGestures()
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(noisyReceiver, filter)
        }

        // Wait until VLCVideoLayout is laid out so surface attachment succeeds reliably on ChromeOS/Android
        vlcVideoLayout.post {
            if (!isFinishing && !isDestroyed) {
                handleIntent(intent)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        saveCurrentPosition()
        vlcVideoLayout.post {
            if (!isFinishing && !isDestroyed) {
                handleIntent(intent)
            }
        }
    }

    private fun initVlc() {
        // Clean, stable, 100% offline LibVLC configuration compatible with Android & ChromeOS (ARCVM)
        val args = arrayListOf(
            "--no-stats",
            "--no-metadata-network-access",
            "--audio-time-stretch",
            "--file-caching=1000"
        )
        libVlc = LibVLC(this, args)
        mediaPlayer = MediaPlayer(libVlc).apply {
            setEventListener(this@PlayerActivity)
            attachViews(vlcVideoLayout, null, true, false)
            videoScale = scaleModes[scaleIndex].first
        }
    }

    private fun ensureViewsAttached(mp: MediaPlayer) {
        runCatching {
            if (!mp.vlcVout.areViewsAttached()) {
                mp.attachViews(vlcVideoLayout, null, true, false)
            }
        }
    }

    private fun handleIntent(intent: Intent?) {
        val data = intent?.data ?: run {
            Toast.makeText(this, R.string.playback_error, Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        playlistUris.clear()
        playlistTitles.clear()
        playlistPaths.clear()

        val uris = intent.getStringArrayListExtra(EXTRA_PLAYLIST_URIS)
        val titles = intent.getStringArrayListExtra(EXTRA_PLAYLIST_TITLES)
        val paths = intent.getStringArrayListExtra(EXTRA_PLAYLIST_PATHS)

        if (!uris.isNullOrEmpty() && !titles.isNullOrEmpty() && uris.size == titles.size) {
            uris.forEach { playlistUris.add(Uri.parse(it)) }
            playlistTitles.addAll(titles)
            if (paths != null && paths.size == uris.size) {
                playlistPaths.addAll(paths)
            } else {
                repeat(uris.size) { playlistPaths.add("") }
            }
            currentIndex = intent.getIntExtra(EXTRA_PLAYLIST_INDEX, 0).coerceIn(0, playlistUris.lastIndex)
        } else {
            playlistUris.add(data)
            playlistTitles.add(intent.getStringExtra(EXTRA_TITLE) ?: resolveDisplayName(data))
            playlistPaths.add(intent.getStringExtra(EXTRA_SOURCE_PATH).orEmpty())
            currentIndex = 0
        }

        val forceZero = intent.getBooleanExtra(EXTRA_FORCE_START_ZERO, false)
        val startTitle = intent.getStringExtra(EXTRA_TITLE) ?: playlistTitles[currentIndex]
        val startPath = intent.getStringExtra(EXTRA_SOURCE_PATH)?.takeIf { it.isNotBlank() }
            ?: playlistPaths.getOrNull(currentIndex)?.takeIf { it.isNotBlank() }
        playMedia(playlistUris[currentIndex], startTitle, startPath, forceZero)
        updatePlaylistButtons()
    }

    private fun playMedia(uri: Uri, title: String, explicitPath: String?, forceStartZero: Boolean) {
        currentUri = uri
        currentTitle = title
        currentPath = resolveReadablePath(uri, explicitPath)
        tvVideoTitle.text = title
        playerLoading.visibility = View.VISIBLE
        hasAppliedResume = false
        pendingResumeMs = if (forceStartZero) 0L else prefs.getPosition(uri.toString())
        requestAudioFocus()

        // Build ordered source + decoder fallback chain to eliminate content:// and MediaCodec failures
        pendingAttempts = buildAttempts(uri, currentPath)
        attemptIndex = 0
        startCurrentAttempt()
        scheduleHideControls()
    }

    private fun buildAttempts(uri: Uri, readablePath: String?): ArrayList<PlaybackAttempt> {
        val list = ArrayList<PlaybackAttempt>()
        val hasReadablePath = !readablePath.isNullOrBlank()
        if (hasReadablePath) {
            list.add(PlaybackAttempt(SourceStrategy.PATH, useHwDecoder = true))
            list.add(PlaybackAttempt(SourceStrategy.PATH, useHwDecoder = false))
        }
        if (uri.scheme == "content") {
            list.add(PlaybackAttempt(SourceStrategy.PFD, useHwDecoder = true))
            list.add(PlaybackAttempt(SourceStrategy.PFD, useHwDecoder = false))
            list.add(PlaybackAttempt(SourceStrategy.AFD, useHwDecoder = true))
            list.add(PlaybackAttempt(SourceStrategy.AFD, useHwDecoder = false))
        }
        list.add(PlaybackAttempt(SourceStrategy.URI, useHwDecoder = true))
        list.add(PlaybackAttempt(SourceStrategy.URI, useHwDecoder = false))
        return list
    }

    private fun startCurrentAttempt() {
        val mp = mediaPlayer ?: return
        val vlc = libVlc ?: return
        val uri = currentUri ?: return
        if (isFinishing || isDestroyed || mp.isReleased) return

        mediaGeneration++
        val gen = mediaGeneration

        runCatching { mp.stop() }
        closeActiveDescriptors()

        if (attemptIndex >= pendingAttempts.size) {
            playerLoading.visibility = View.GONE
            val ext = VideoExtensions.extensionOf(currentTitle)
            Toast.makeText(
                this,
                "Could not play $ext video (${uri.scheme ?: "file"}).",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val attempt = pendingAttempts[attemptIndex]
        val media = createMediaForAttempt(vlc, uri, currentPath, attempt.strategy)
        if (media == null) {
            attemptIndex++
            startCurrentAttempt()
            return
        }

        media.apply {
            setHWDecoderEnabled(attempt.useHwDecoder, false)
            addOption(":file-caching=1000")
        }

        ensureViewsAttached(mp)
        mp.media = media
        media.release()
        runCatching { mp.rate = currentSpeed }
        runCatching { mp.videoScale = scaleModes[scaleIndex].first }
        playerLoading.visibility = View.VISIBLE

        runCatching { mp.play() }.onFailure {
            if (gen == mediaGeneration) {
                attemptIndex++
                handler.post { startCurrentAttempt() }
            }
        }
    }

    private fun createMediaForAttempt(
        vlc: LibVLC,
        uri: Uri,
        readablePath: String?,
        strategy: SourceStrategy
    ): Media? = runCatching {
        when (strategy) {
            SourceStrategy.PATH -> {
                val p = readablePath ?: return null
                Media(vlc, p)
            }
            SourceStrategy.PFD -> {
                val pfd = contentResolver.openFileDescriptor(uri, "r") ?: return null
                currentPfd = pfd
                Media(vlc, pfd.fileDescriptor)
            }
            SourceStrategy.AFD -> {
                val afd = contentResolver.openAssetFileDescriptor(uri, "r") ?: return null
                currentAfd = afd
                Media(vlc, afd)
            }
            SourceStrategy.URI -> {
                Media(vlc, uri)
            }
        }
    }.onFailure {
        closeActiveDescriptors()
    }.getOrNull()

    private fun resolveReadablePath(uri: Uri, explicitPath: String?): String? {
        if (!explicitPath.isNullOrBlank()) {
            val f = File(explicitPath)
            if (f.exists() && f.isFile && f.canRead()) return f.absolutePath
        }
        if (uri.scheme == "file") {
            val p = uri.path
            if (!p.isNullOrBlank()) {
                val f = File(p)
                if (f.exists() && f.isFile && f.canRead()) return f.absolutePath
            }
        }
        if (uri.scheme == "content" && uri.authority == MediaStore.AUTHORITY) {
            val queried = runCatching {
                contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull()
            if (!queried.isNullOrBlank()) {
                val f = File(queried)
                if (f.exists() && f.isFile && f.canRead()) return f.absolutePath
            }
        }
        return null
    }

    private fun closeActiveDescriptors() {
        runCatching { currentAfd?.close() }
        currentAfd = null
        runCatching { currentPfd?.close() }
        currentPfd = null
    }

    private fun copySubtitleToCache(uri: Uri): File? = runCatching {
        val name = resolveDisplayName(uri).replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(cacheDir, "ext_sub_$name")
        contentResolver.openInputStream(uri)?.use { input ->
            outFile.outputStream().use { output -> input.copyTo(output) }
        } ?: return null
        outFile
    }.getOrNull()

    private fun updatePlaylistButtons() {
        val hasMulti = playlistUris.size > 1
        btnPrev.visibility = if (hasMulti) View.VISIBLE else View.GONE
        btnNext.visibility = if (hasMulti) View.VISIBLE else View.GONE
        btnPrev.alpha = if (currentIndex > 0) 1f else 0.35f
        btnNext.alpha = if (currentIndex < playlistUris.lastIndex) 1f else 0.35f
    }

    private fun bindControls() {
        findViewById<ImageButton>(R.id.btnPlayerBack).setOnClickListener { finish() }
        btnPlayPause.setOnClickListener { togglePlayPause() }
        findViewById<ImageButton>(R.id.btnRewind).setOnClickListener { seekBy(-10_000L) }
        findViewById<ImageButton>(R.id.btnForward).setOnClickListener { seekBy(10_000L) }
        btnPrev.setOnClickListener {
            if (currentIndex > 0) {
                saveCurrentPosition()
                currentIndex--
                playMedia(
                    playlistUris[currentIndex],
                    playlistTitles[currentIndex],
                    playlistPaths.getOrNull(currentIndex),
                    false
                )
                updatePlaylistButtons()
            }
        }
        btnNext.setOnClickListener { playNext() }
        findViewById<ImageButton>(R.id.btnAudioTrack).setOnClickListener { showAudioTracksDialog() }
        findViewById<ImageButton>(R.id.btnSubtitles).setOnClickListener { showSubtitlesDialog() }
        findViewById<ImageButton>(R.id.btnSpeed).setOnClickListener { showSpeedDialog() }
        findViewById<ImageButton>(R.id.btnPip).setOnClickListener { enterPipMode() }
        findViewById<ImageButton>(R.id.btnLock).setOnClickListener { setLocked(true) }
        btnUnlock.setOnClickListener { setLocked(false) }
        findViewById<ImageButton>(R.id.btnAspect).setOnClickListener { cycleAspectRatio() }
        findViewById<ImageButton>(R.id.btnRotate).setOnClickListener { toggleOrientation() }

        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val len = mediaPlayer?.length ?: 0L
                    if (len > 0L) {
                        val target = (len * progress) / 1000L
                        tvCurrentTime.text = FormatUtils.formatDuration(target)
                    }
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                isSeekingByUser = true
                handler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                val len = mediaPlayer?.length ?: 0L
                val progress = sb?.progress ?: 0
                if (len > 0L) {
                    mediaPlayer?.time = (len * progress) / 1000L
                }
                isSeekingByUser = false
                scheduleHideControls()
            }
        })
    }

    private fun setupGestures() {
        var startX = 0f
        var startY = 0f
        var isVertical = false
        var isHorizontal = false
        var isLeftSide = false
        var initialVolume = 0
        var initialBrightness = 0.5f
        var initialTimeMs = 0L
        var targetSeekMs = 0L

        val detector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (isLocked) {
                    btnUnlock.visibility = if (btnUnlock.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                } else {
                    setControlsVisible(!controlsVisible)
                }
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                if (isLocked) return false
                if (e.x < gestureOverlay.width / 2f) {
                    seekBy(-10_000L)
                } else {
                    seekBy(10_000L)
                }
                return true
            }
        })

        gestureOverlay.setOnTouchListener { v, event ->
            detector.onTouchEvent(event)
            if (isLocked) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = event.x
                    startY = event.y
                    isVertical = false
                    isHorizontal = false
                    isLeftSide = startX < v.width / 2f
                    initialVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    initialBrightness = window.attributes.screenBrightness.let { if (it < 0f) 0.5f else it }
                    initialTimeMs = mediaPlayer?.time ?: 0L
                    targetSeekMs = initialTimeMs
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.x - startX
                    val dy = startY - event.y
                    val slop = 32f
                    if (!isVertical && !isHorizontal && (abs(dx) > slop || abs(dy) > slop)) {
                        if (abs(dy) > abs(dx)) isVertical = true else isHorizontal = true
                    }
                    if (isVertical && v.height > 0) {
                        val deltaFrac = dy / (v.height * 0.7f)
                        if (isLeftSide) {
                            val newB = (initialBrightness + deltaFrac).coerceIn(0.02f, 1.0f)
                            val lp = window.attributes
                            lp.screenBrightness = newB
                            window.attributes = lp
                            showHud("Brightness ${(newB * 100).toInt()}%")
                        } else {
                            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                            val newVol = (initialVolume + (deltaFrac * maxVol)).toInt().coerceIn(0, maxVol)
                            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                            val pct = (newVol * 100) / maxVol
                            showHud("Volume $pct%")
                        }
                    } else if (isHorizontal && v.width > 0) {
                        val len = mediaPlayer?.length ?: 0L
                        if (len > 0L) {
                            val deltaMs = ((dx / v.width) * 120_000L).toLong()
                            targetSeekMs = (initialTimeMs + deltaMs).coerceIn(0L, len)
                            val sign = if (deltaMs >= 0) "+" else "-"
                            showHud("${FormatUtils.formatDuration(targetSeekMs)} ($sign${abs(deltaMs) / 1000}s)")
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isHorizontal) {
                        mediaPlayer?.time = targetSeekMs
                    }
                }
            }
            true
        }
    }

    private fun togglePlayPause() {
        val mp = mediaPlayer ?: return
        if (mp.isPlaying) {
            mp.pause()
        } else {
            requestAudioFocus()
            mp.play()
        }
        scheduleHideControls()
    }

    private fun seekBy(deltaMs: Long) {
        val mp = mediaPlayer ?: return
        val len = mp.length
        if (len <= 0L) return
        val target = (mp.time + deltaMs).coerceIn(0L, len)
        mp.time = target
        val sign = if (deltaMs >= 0) "+" else "-"
        showHud("$sign${abs(deltaMs) / 1000}s • ${FormatUtils.formatDuration(target)}")
        scheduleHideControls()
    }

    private fun playNext() {
        if (currentIndex < playlistUris.lastIndex) {
            saveCurrentPosition()
            currentIndex++
            playMedia(
                playlistUris[currentIndex],
                playlistTitles[currentIndex],
                playlistPaths.getOrNull(currentIndex),
                false
            )
            updatePlaylistButtons()
        }
    }

    private fun cycleAspectRatio() {
        scaleIndex = (scaleIndex + 1) % scaleModes.size
        prefs.setScaleOrdinal(scaleIndex)
        runCatching { mediaPlayer?.videoScale = scaleModes[scaleIndex].first }
        showHud(scaleModes[scaleIndex].second)
        scheduleHideControls()
    }

    private fun toggleOrientation() {
        isLandscapeLocked = !isLandscapeLocked
        requestedOrientation = if (isLandscapeLocked) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        scheduleHideControls()
    }

    private fun setLocked(locked: Boolean) {
        isLocked = locked
        if (locked) {
            controlsOverlay.visibility = View.GONE
            btnUnlock.visibility = View.VISIBLE
            handler.removeCallbacks(hideControlsRunnable)
        } else {
            btnUnlock.visibility = View.GONE
            setControlsVisible(true)
        }
    }

    private fun showAudioTracksDialog() {
        val mp = mediaPlayer ?: return
        val tracks = mp.audioTracks ?: emptyArray()
        if (tracks.isEmpty()) {
            showHud("No audio tracks")
            return
        }
        val currentId = mp.audioTrack
        val labels = tracks.map { it.name ?: "Track ${it.id}" }.toTypedArray()
        val checked = tracks.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.audio_track)
            .setSingleChoiceItems(labels, checked) { d, which ->
                mp.audioTrack = tracks[which].id
                showHud("Audio: ${labels[which]}")
                d.dismiss()
            }
            .show()
    }

    private fun showSubtitlesDialog() {
        val mp = mediaPlayer ?: return
        val tracks = mp.spuTracks ?: emptyArray()
        val labels = mutableListOf<String>()
        val ids = mutableListOf<Int>()
        labels.add(getString(R.string.disable))
        ids.add(-1)
        tracks.filter { it.id != -1 }.forEach {
            labels.add(it.name ?: "Subtitle ${it.id}")
            ids.add(it.id)
        }
        labels.add(getString(R.string.load_subtitle_file))
        val checked = ids.indexOf(mp.spuTrack).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.subtitles)
            .setSingleChoiceItems(labels.toTypedArray(), checked) { d, which ->
                if (which == labels.lastIndex) {
                    subtitlePicker.launch(arrayOf("application/x-subrip", "text/vtt", "text/plain", "*/*"))
                } else {
                    mp.spuTrack = ids[which]
                    showHud("Subtitles: ${labels[which]}")
                }
                d.dismiss()
            }
            .show()
    }

    private fun showSpeedDialog() {
        val speeds = floatArrayOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)
        val labels = speeds.map { "${it}x" }.toTypedArray()
        val checked = speeds.indexOfFirst { abs(it - currentSpeed) < 0.01f }.coerceAtLeast(2)
        AlertDialog.Builder(this)
            .setTitle(R.string.playback_speed)
            .setSingleChoiceItems(labels, checked) { d, which ->
                currentSpeed = speeds[which]
                runCatching { mediaPlayer?.rate = currentSpeed }
                showHud("Speed ${labels[which]}")
                d.dismiss()
            }
            .show()
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            setControlsVisible(false)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            controlsOverlay.visibility = View.GONE
            btnUnlock.visibility = View.GONE
        } else {
            setControlsVisible(true)
        }
    }

    private fun setControlsVisible(visible: Boolean) {
        controlsVisible = visible
        controlsOverlay.visibility = if (visible && !isLocked) View.VISIBLE else View.GONE
        if (visible && mediaPlayer?.isPlaying == true) {
            scheduleHideControls()
        } else {
            handler.removeCallbacks(hideControlsRunnable)
        }
    }

    private fun scheduleHideControls() {
        handler.removeCallbacks(hideControlsRunnable)
        if (mediaPlayer?.isPlaying == true && !isSeekingByUser && !isLocked) {
            handler.postDelayed(hideControlsRunnable, 3500L)
        }
    }

    private fun showHud(text: String) {
        tvGestureHud.text = text
        tvGestureHud.visibility = View.VISIBLE
        handler.removeCallbacks(hideHudRunnable)
        handler.postDelayed(hideHudRunnable, 1200L)
    }

    override fun onEvent(event: MediaPlayer.Event) {
        val gen = mediaGeneration
        runOnUiThread {
            if (isFinishing || isDestroyed || gen != mediaGeneration) return@runOnUiThread
            when (event.type) {
                MediaPlayer.Event.Opening, MediaPlayer.Event.Buffering -> {
                    if (event.type == MediaPlayer.Event.Opening || event.buffering < 100f) {
                        playerLoading.visibility = View.VISIBLE
                    } else {
                        playerLoading.visibility = View.GONE
                    }
                }
                MediaPlayer.Event.Playing -> {
                    playerLoading.visibility = View.GONE
                    btnPlayPause.setImageResource(R.drawable.ic_pause)
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    if (!hasAppliedResume && pendingResumeMs > 0L) {
                        hasAppliedResume = true
                        mediaPlayer?.time = pendingResumeMs
                    }
                    scheduleHideControls()
                }
                MediaPlayer.Event.Paused -> {
                    btnPlayPause.setImageResource(R.drawable.ic_play)
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    handler.removeCallbacks(hideControlsRunnable)
                }
                MediaPlayer.Event.TimeChanged -> {
                    if (!isSeekingByUser) {
                        val time = event.timeChanged
                        val len = mediaPlayer?.length ?: 0L
                        tvCurrentTime.text = FormatUtils.formatDuration(time)
                        if (len > 0L) {
                            tvTotalTime.text = FormatUtils.formatDuration(len)
                            seekBar.max = 1000
                            seekBar.progress = ((time * 1000L) / len).toInt().coerceIn(0, 1000)
                        }
                    }
                }
                MediaPlayer.Event.LengthChanged -> {
                    tvTotalTime.text = FormatUtils.formatDuration(event.lengthChanged)
                }
                MediaPlayer.Event.EndReached -> {
                    val uri = currentUri
                    if (uri != null) prefs.savePosition(uri.toString(), 0L, 1L)
                    if (currentIndex < playlistUris.lastIndex) {
                        playNext()
                    } else {
                        finish()
                    }
                }
                MediaPlayer.Event.EncounteredError -> {
                    if (attemptIndex + 1 < pendingAttempts.size) {
                        attemptIndex++
                        handler.post {
                            if (!isFinishing && !isDestroyed && gen == mediaGeneration) {
                                startCurrentAttempt()
                            }
                        }
                    } else {
                        playerLoading.visibility = View.GONE
                        val ext = VideoExtensions.extensionOf(currentTitle)
                        Toast.makeText(
                            this,
                            "Could not play $ext video (${currentUri?.scheme ?: "file"}).",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            }
        }
    }

    private fun saveCurrentPosition() {
        val uri = currentUri ?: return
        val mp = mediaPlayer ?: return
        if (mp.isReleased) return
        val pos = mp.time
        val len = mp.length
        if (pos >= 0L && len > 0L) {
            prefs.savePosition(uri.toString(), pos, len)
        }
    }

    private fun requestAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build()
                )
                .setOnAudioFocusChangeListener(audioFocusListener)
                .build()
            focusRequest = req
            audioManager.requestAudioFocus(req)
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(audioFocusListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    private fun abandonAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(audioFocusListener)
        }
    }

    private fun enterImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun resolveDisplayName(uri: Uri): String {
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "Video"
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "Video"
    }

    override fun onPause() {
        saveCurrentPosition()
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N || !isInPictureInPictureMode) {
            mediaPlayer?.pause()
        }
        super.onPause()
    }

    override fun onDestroy() {
        mediaGeneration++
        handler.removeCallbacksAndMessages(null)
        runCatching { unregisterReceiver(noisyReceiver) }
        saveCurrentPosition()
        abandonAudioFocus()
        mediaPlayer?.apply {
            setEventListener(null)
            runCatching { stop() }
            runCatching { detachViews() }
            runCatching { release() }
        }
        mediaPlayer = null
        closeActiveDescriptors()
        libVlc?.release()
        libVlc = null
        super.onDestroy()
    }
}
