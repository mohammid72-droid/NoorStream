package com.noorstream.iptv.ui

import android.app.PictureInPictureParams
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Rational
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.SeekBar
import android.widget.Toast
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.noorstream.iptv.NoorStreamApp
import com.noorstream.iptv.R
import com.noorstream.iptv.data.PlaylistRepository
import com.noorstream.iptv.data.model.PlaylistType
import com.noorstream.iptv.data.model.StreamItem
import com.noorstream.iptv.data.model.StreamType
import com.noorstream.iptv.databinding.ActivityPlayerBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

@OptIn(UnstableApi::class)
class PlayerActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPlayerBinding
    private lateinit var repo: PlaylistRepository
    private lateinit var audioManager: AudioManager

    private var player: ExoPlayer? = null
    private var currentStream: StreamItem? = null
    private var controlsVisible = true
    private var isLocked = false
    private var isSeeking = false
    private var retryCount = 0
    private var triedTsFallback = false
    private var aspectModeIndex = 0
    private val aspectModes = intArrayOf(
        AspectRatioFrameLayout.RESIZE_MODE_FIT,
        AspectRatioFrameLayout.RESIZE_MODE_FILL,
        AspectRatioFrameLayout.RESIZE_MODE_ZOOM
    )

    private val handler = Handler(Looper.getMainLooper())
    private val hideControlsRunnable = Runnable { setControlsVisible(false) }
    private val hideHudRunnable = Runnable { binding.tvGestureHud.visibility = View.GONE }
    private val progressRunnable = object : Runnable {
        override fun run() {
            updateProgress()
            handler.postDelayed(this, 500)
        }
    }

    private lateinit var gestureDetector: GestureDetector
    private var dragStartBrightness = -1f
    private var dragStartVolume = -1
    private var dragAxis = 0 // 0=none, 1=brightness, 2=volume

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityPlayerBinding.inflate(layoutInflater)
        setContentView(binding.root)

        repo = PlaylistRepository(this)
        audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        enableImmersiveMode()
        setupControls()
        setupGestures()

        val initial = PlaybackQueue.current()
        if (initial == null) {
            finish()
            return
        }
        playStream(initial)
    }

    override fun onStart() {
        super.onStart()
        handler.post(progressRunnable)
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(progressRunnable)
        savePlaybackPosition()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode) {
            return
        }
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        savePlaybackPosition()
        handler.removeCallbacksAndMessages(null)
        releasePlayer()
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (isInPictureInPictureMode) {
            binding.controlsOverlay.visibility = View.GONE
            binding.btnUnlock.visibility = View.GONE
        } else {
            setControlsVisible(true)
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun setupControls() {
        binding.btnBack.setOnClickListener { finish() }
        binding.btnPlayPause.setOnClickListener {
            val p = player ?: return@setOnClickListener
            if (p.isPlaying) p.pause() else p.play()
            resetHideTimer()
        }
        binding.btnPrev.setOnClickListener {
            savePlaybackPosition()
            PlaybackQueue.previous()?.let { playStream(it) }
        }
        binding.btnNext.setOnClickListener {
            savePlaybackPosition()
            PlaybackQueue.next()?.let { playStream(it) }
        }
        binding.btnRetry.setOnClickListener {
            retryCount = 0
            currentStream?.let { startPlaybackUrl(it, it.streamUrl) }
        }
        binding.btnFavorite.setOnClickListener { toggleFavorite() }
        binding.btnTracks.setOnClickListener { showTrackSelector() }
        binding.btnAspect.setOnClickListener { cycleAspectMode() }
        binding.btnPip.setOnClickListener { enterPipMode() }
        binding.btnPip.visibility =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) View.VISIBLE else View.GONE

        binding.btnLock.setOnClickListener {
            isLocked = true
            binding.controlsOverlay.visibility = View.GONE
            binding.btnUnlock.visibility = View.VISIBLE
            showHud(getString(R.string.player_locked))
        }
        binding.btnUnlock.setOnClickListener {
            isLocked = false
            binding.btnUnlock.visibility = View.GONE
            setControlsVisible(true)
            showHud(getString(R.string.player_unlocked))
        }

        binding.seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    binding.tvPosition.text = formatTime(progress.toLong())
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                isSeeking = true
                handler.removeCallbacks(hideControlsRunnable)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                isSeeking = false
                player?.seekTo(seekBar?.progress?.toLong() ?: 0L)
                resetHideTimer()
            }
        })
    }

    private fun setupGestures() {
        gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (isLocked) {
                        binding.btnUnlock.visibility =
                            if (binding.btnUnlock.visibility == View.VISIBLE) View.GONE else View.VISIBLE
                    } else {
                        setControlsVisible(!controlsVisible)
                    }
                    return true
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (isLocked) return false
                    val p = player ?: return false
                    val isLive = currentStream?.type == StreamType.LIVE
                    if (!isLive && p.isCurrentMediaItemSeekable) {
                        val delta = if (e.x < binding.playerRoot.width / 2f) -10_000L else 10_000L
                        val target = (p.currentPosition + delta).coerceIn(0L, p.duration.coerceAtLeast(0L))
                        p.seekTo(target)
                        showHud(if (delta > 0) "+10s" else "-10s")
                    } else {
                        if (p.isPlaying) p.pause() else p.play()
                    }
                    return true
                }
            }
        )

        binding.playerRoot.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)
            if (!isLocked) handleSwipeGesture(event)
            true
        }
    }

    private var touchStartY = 0f
    private var touchStartX = 0f

    private fun handleSwipeGesture(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchStartX = event.x
                touchStartY = event.y
                dragAxis = 0
                dragStartBrightness = window.attributes.screenBrightness.takeIf { it >= 0f } ?: 0.5f
                dragStartVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            }

            MotionEvent.ACTION_MOVE -> {
                val dy = touchStartY - event.y
                val dx = event.x - touchStartX
                if (dragAxis == 0 && abs(dy) > 36 && abs(dy) > abs(dx) * 1.5f) {
                    dragAxis = if (touchStartX < binding.playerRoot.width / 2f) 1 else 2
                }
                val height = binding.playerRoot.height.coerceAtLeast(1).toFloat()
                val fraction = dy / (height * 0.6f)
                if (dragAxis == 1) {
                    val newBrightness = (dragStartBrightness + fraction).coerceIn(0.05f, 1f)
                    val lp = window.attributes
                    lp.screenBrightness = newBrightness
                    window.attributes = lp
                    showHud(getString(R.string.player_brightness, (newBrightness * 100).toInt()))
                } else if (dragAxis == 2) {
                    val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                    val newVol = (dragStartVolume + (fraction * maxVol).toInt()).coerceIn(0, maxVol)
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, newVol, 0)
                    showHud(getString(R.string.player_volume, (newVol * 100) / maxVol))
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragAxis = 0
            }
        }
    }

    private fun playStream(item: StreamItem) {
        currentStream = item
        retryCount = 0
        triedTsFallback = false

        val isLive = item.type == StreamType.LIVE
        binding.tvTitle.text = item.name
        binding.tvLiveBadge.visibility = if (isLive) View.VISIBLE else View.GONE
        binding.seekContainer.visibility = if (isLive) View.GONE else View.VISIBLE
        binding.tvEpgNow.visibility = View.GONE
        binding.errorContainer.visibility = View.GONE
        updateFavoriteIcon(item.isFavorite)

        val hasQueue = PlaybackQueue.items.size > 1
        binding.btnPrev.visibility = if (hasQueue) View.VISIBLE else View.INVISIBLE
        binding.btnNext.visibility = if (hasQueue) View.VISIBLE else View.INVISIBLE

        startPlaybackUrl(item, item.streamUrl)
        setControlsVisible(true)

        // Record play & load short EPG in background for Xtream live channels
        lifecycleScope.launch(Dispatchers.IO) {
            val savedPos = if (!isLive) {
                repo.db.getLastPosition(item.playlistId, item.streamId, item.type)
            } else 0L
            repo.db.recordPlayed(item.playlistId, item.streamId, item.type, savedPos)

            if (!isLive && savedPos > 5000L) {
                withContext(Dispatchers.Main) {
                    player?.seekTo(savedPos)
                }
            }

            if (isLive) {
                val pl = repo.db.getPlaylist(item.playlistId)
                if (pl != null && pl.type == PlaylistType.XTREAM) {
                    val epg = repo.createXtreamClient().fetchShortEpg(pl, item.streamId, 1)
                    val first = epg.firstOrNull()
                    if (first != null && currentStream?.streamId == item.streamId) {
                        withContext(Dispatchers.Main) {
                            binding.tvEpgNow.text = first.title
                            binding.tvEpgNow.visibility = View.VISIBLE
                        }
                    }
                }
            }
        }
    }

    private fun startPlaybackUrl(item: StreamItem, url: String) {
        releasePlayer()
        binding.bufferingIndicator.visibility = View.VISIBLE
        binding.errorContainer.visibility = View.GONE

        val ua = item.userAgent.ifBlank { repo.prefs.defaultUserAgent }
        val headers = HashMap<String, String>()
        if (item.referrer.isNotBlank()) headers["Referer"] = item.referrer

        val httpFactory = OkHttpDataSource.Factory(NoorStreamApp.getHttpClient(this))
            .setUserAgent(ua)
            .setDefaultRequestProperties(headers)
        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)

        val (minBuf, maxBuf, startBuf, rebuf) = when (repo.prefs.bufferProfile) {
            "low" -> intArrayOf(5_000, 15_000, 800, 1_500)
            "high" -> intArrayOf(30_000, 90_000, 4_000, 6_000)
            else -> intArrayOf(15_000, 50_000, 2_000, 3_500)
        }

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(minBuf, maxBuf, startBuf, rebuf)
            .build()

        val renderersFactory = DefaultRenderersFactory(this)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(
                if (repo.prefs.hardwareDecoder) DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF
                else DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER
            )

        val exo = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
            .setLoadControl(loadControl)
            .build()

        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                binding.bufferingIndicator.visibility =
                    if (playbackState == Player.STATE_BUFFERING) View.VISIBLE else View.GONE
                if (playbackState == Player.STATE_READY) {
                    retryCount = 0
                    binding.errorContainer.visibility = View.GONE
                    val isVod = item.type != StreamType.LIVE && exo.isCurrentMediaItemSeekable
                    binding.seekContainer.visibility = if (isVod) View.VISIBLE else View.GONE
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                binding.btnPlayPause.setImageResource(
                    if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                )
            }

            override fun onPlayerError(error: PlaybackException) {
                handlePlaybackError(item, url, error)
            }
        })

        player = exo
        binding.playerView.player = exo
        val mediaItem = MediaItem.fromUri(Uri.parse(url))
        exo.setMediaItem(mediaItem)
        exo.prepare()
        exo.playWhenReady = true
    }

    private fun handlePlaybackError(item: StreamItem, failedUrl: String, error: PlaybackException) {
        // Automatic fallback from .m3u8 -> .ts for Xtream live streams
        if (item.type == StreamType.LIVE && !triedTsFallback && failedUrl.endsWith(".m3u8", true)) {
            triedTsFallback = true
            val tsUrl = failedUrl.dropLast(5) + ".ts"
            showHud(getString(R.string.player_fallback_ts))
            startPlaybackUrl(item, tsUrl)
            return
        }

        if (retryCount < 2) {
            retryCount++
            showHud(getString(R.string.player_error))
            handler.postDelayed({
                if (!isFinishing && currentStream?.streamId == item.streamId) {
                    startPlaybackUrl(item, failedUrl)
                }
            }, 1500)
        } else {
            binding.bufferingIndicator.visibility = View.GONE
            binding.errorContainer.visibility = View.VISIBLE
            binding.tvErrorMessage.text =
                getString(R.string.player_error_fatal, error.localizedMessage ?: error.errorCodeName)
        }
    }

    private fun savePlaybackPosition() {
        val item = currentStream ?: return
        val p = player ?: return
        if (item.type == StreamType.LIVE) return
        val pos = p.currentPosition
        val dur = p.duration
        val savePos = if (dur > 0 && pos > dur - 10_000L) 0L else pos
        if (savePos > 0L || dur > 0L) {
            val appCtx = applicationContext
            Thread {
                runCatching {
                    PlaylistRepository(appCtx).db.recordPlayed(
                        item.playlistId,
                        item.streamId,
                        item.type,
                        savePos
                    )
                }
            }.start()
        }
    }

    private fun toggleFavorite() {
        val item = currentStream ?: return
        val newFav = !item.isFavorite
        currentStream = item.copy(isFavorite = newFav)
        PlaybackQueue.updateFavoriteAt(PlaybackQueue.currentIndex, newFav)
        updateFavoriteIcon(newFav)
        lifecycleScope.launch(Dispatchers.IO) {
            repo.db.setFavorite(item.playlistId, item.streamId, item.type, newFav)
        }
    }

    private fun updateFavoriteIcon(favorite: Boolean) {
        binding.btnFavorite.setImageResource(
            if (favorite) R.drawable.ic_star_filled else R.drawable.ic_star_outline
        )
        val tint = if (favorite) R.color.favorite_gold else android.R.color.white
        binding.btnFavorite.imageTintList =
            ColorStateList.valueOf(ContextCompat.getColor(this, tint))
    }

    private fun showTrackSelector() {
        val exo = player ?: return
        val options = ArrayList<String>()
        val actions = ArrayList<() -> Unit>()

        // Gather audio & subtitle groups
        fun collect(trackType: Int, prefix: String) {
            for (group in exo.currentTracks.groups) {
                if (group.type != trackType) continue
                for (i in 0 until group.length) {
                    if (!group.isTrackSupported(i)) continue
                    val fmt = group.getTrackFormat(i)
                    val label = listOfNotNull(
                        fmt.label?.takeIf { it.isNotBlank() },
                        fmt.language?.takeIf { it.isNotBlank() }?.uppercase(Locale.US),
                        if (trackType == C.TRACK_TYPE_AUDIO && fmt.channelCount > 0) "${fmt.channelCount}ch" else null
                    ).joinToString(" · ").ifBlank { "Track ${i + 1}" }
                    val selected = if (group.isTrackSelected(i)) " ✓" else ""
                    options.add("$prefix: $label$selected")
                    actions.add {
                        exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(trackType, false)
                            .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, i))
                            .build()
                    }
                }
            }
        }

        collect(C.TRACK_TYPE_AUDIO, getString(R.string.player_audio_tracks))
        collect(C.TRACK_TYPE_TEXT, getString(R.string.player_subtitles))

        // Option to disable subtitles
        val hasText = exo.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }
        if (hasText) {
            options.add("${getString(R.string.player_subtitles)}: ${getString(R.string.player_track_off)}")
            actions.add {
                exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
        }

        if (options.isEmpty()) {
            Toast.makeText(this, R.string.player_tracks_none, Toast.LENGTH_SHORT).show()
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.player_tracks)
            .setItems(options.toTypedArray()) { _, which -> actions[which]() }
            .show()
    }

    private fun cycleAspectMode() {
        aspectModeIndex = (aspectModeIndex + 1) % aspectModes.size
        binding.playerView.resizeMode = aspectModes[aspectModeIndex]
        val msgRes = when (aspectModeIndex) {
            0 -> R.string.player_aspect_fit
            1 -> R.string.player_aspect_fill
            else -> R.string.player_aspect_zoom
        }
        showHud(getString(msgRes))
        resetHideTimer()
    }

    private fun enterPipMode() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .build()
            enterPictureInPictureMode(params)
        }
    }

    private fun updateProgress() {
        val exo = player ?: return
        if (isSeeking || currentStream?.type == StreamType.LIVE) return
        val dur = exo.duration
        if (dur > 0) {
            binding.seekBar.max = dur.toInt()
            binding.seekBar.progress = exo.currentPosition.toInt()
            binding.tvPosition.text = formatTime(exo.currentPosition)
            binding.tvDuration.text = formatTime(dur)
        }
    }

    private fun setControlsVisible(visible: Boolean) {
        controlsVisible = visible
        binding.controlsOverlay.visibility = if (visible && !isLocked) View.VISIBLE else View.GONE
        if (visible && !isLocked) resetHideTimer() else handler.removeCallbacks(hideControlsRunnable)
    }

    private fun resetHideTimer() {
        handler.removeCallbacks(hideControlsRunnable)
        handler.postDelayed(hideControlsRunnable, 4000)
    }

    private fun showHud(text: String) {
        binding.tvGestureHud.text = text
        binding.tvGestureHud.visibility = View.VISIBLE
        handler.removeCallbacks(hideHudRunnable)
        handler.postDelayed(hideHudRunnable, 1200)
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Android TV D-pad remote shortcuts
        return when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (!controlsVisible && PlaybackQueue.items.size > 1) {
                    PlaybackQueue.next()?.let { playStream(it) }
                    true
                } else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (!controlsVisible && PlaybackQueue.items.size > 1) {
                    PlaybackQueue.previous()?.let { playStream(it) }
                    true
                } else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (!controlsVisible) {
                    setControlsVisible(true)
                    true
                } else super.onKeyDown(keyCode, event)
            }
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                player?.let { if (it.isPlaying) it.pause() else it.play() }
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun releasePlayer() {
        binding.playerView.player = null
        player?.release()
        player = null
    }

    private fun formatTime(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs)
        } else {
            String.format(Locale.US, "%02d:%02d", mins, secs)
        }
    }
}
