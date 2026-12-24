package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.net.Uri
import android.provider.Settings
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Brightness6
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.example.KazisTubeApp
import com.example.media.MediaExtractorEngine
import com.example.util.UrlAndFormatUtils
import kotlinx.coroutines.delay

data class PlayerLaunchRequest(
    val title: String,
    val uri: String,
    val refererUrl: String = "",
    val mimeType: String = "",
    val isLocalFile: Boolean = false,
    val isAudioOnly: Boolean = false,
    val downloadOptionAvailable: Boolean = false,
    val sourceLabel: String = "",
)

private val SPEED_OPTIONS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

/**
 * Pure math helpers for player gestures and seeking (unit-tested without Android UI).
 */
internal object PlayerGestureMath {
    const val MIN_BRIGHTNESS = 0.05f
    const val MAX_BRIGHTNESS = 1.0f

    fun adjustBrightness(current: Float, verticalDeltaPx: Float, containerHeightPx: Float): Float {
        val height = containerHeightPx.coerceAtLeast(400f)
        val delta = -verticalDeltaPx / height * 1.4f
        return (current + delta).coerceIn(MIN_BRIGHTNESS, MAX_BRIGHTNESS)
    }

    fun adjustVolume(current: Float, verticalDeltaPx: Float, containerHeightPx: Float): Float {
        val height = containerHeightPx.coerceAtLeast(400f)
        val delta = -verticalDeltaPx / height * 1.4f
        return (current + delta).coerceIn(0f, 1f)
    }

    fun volumeFractionToStep(fraction: Float, maxVolume: Int): Int {
        val safeMax = maxVolume.coerceAtLeast(1)
        return (fraction.coerceIn(0f, 1f) * safeMax).toInt().coerceIn(0, safeMax)
    }

    fun clampSeek(currentMs: Long, deltaMs: Long, durationMs: Long): Long {
        return (currentMs + deltaMs).coerceIn(0L, durationMs.coerceAtLeast(0L))
    }

    fun nextToggleMute(isMuted: Boolean, currentVolume: Float, lastNonZeroVolume: Float): Float {
        return if (isMuted || currentVolume <= 0f) {
            lastNonZeroVolume.coerceIn(0.2f, 1f)
        } else {
            0f
        }
    }
}

/**
 * Unified KazisTube internal media player powered by AndroidX Media3 ExoPlayer.
 * Supports progressive MP4/WebM/MKV/audio, HLS (.m3u8), MPEG-DASH (.mpd), MediaStore/SAF
 * content URIs, and local files. Includes:
 * - Clean header with NO video title/filename (back, favorite, info, share, delete / download, rotate, lock)
 * - Previous / Next queue navigation & end-of-video auto-advance
 * - Play/Pause, 10s rewind/forward (buttons + double-tap), seek bar, duration, speed, repeat/loop
 * - Window brightness & media volume vertical swipe gestures + quick sliders + mute/unmute
 * - Working landscape/portrait fullscreen with immersive bars & clean restore on exit
 */
@OptIn(UnstableApi::class)
@Composable
fun KazisMediaPlayerScreen(
    request: PlayerLaunchRequest,
    onClose: () -> Unit,
    onDownloadClick: (() -> Unit)? = null,
    isFavorite: Boolean? = null,
    onToggleFavorite: (() -> Unit)? = null,
    onShowInfo: (() -> Unit)? = null,
    onShare: (() -> Unit)? = null,
    onDelete: (() -> Unit)? = null,
    canSkipPrevious: Boolean = false,
    canSkipNext: Boolean = false,
    onSkipPrevious: (() -> Unit)? = null,
    onSkipNext: (() -> Unit)? = null,
    allowExternalOpenFallback: Boolean = true,
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val localView = LocalView.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVolume = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }

    val exoPlayer = remember(request.uri, request.refererUrl) {
        buildKazisExoPlayer(context, request.refererUrl).apply {
            setMediaItem(MediaItem.fromUri(Uri.parse(request.uri)))
            prepare()
            playWhenReady = true
        }
    }

    var isPlaying by remember(request.uri) { mutableStateOf(true) }
    var isBuffering by remember(request.uri) { mutableStateOf(true) }
    var positionMs by remember(request.uri) { mutableLongStateOf(0L) }
    var durationMs by remember(request.uri) { mutableLongStateOf(0L) }
    var errorMessage by remember(request.uri) { mutableStateOf<String?>(null) }

    var controlsVisible by remember { mutableStateOf(true) }
    var isLocked by remember { mutableStateOf(false) }
    var playbackSpeed by remember { mutableFloatStateOf(1.0f) }
    var repeatOne by remember { mutableStateOf(false) }
    var showSpeedMenu by remember { mutableStateOf(false) }
    var showSliders by remember { mutableStateOf(false) }
    var isLandscape by remember { mutableStateOf(false) }

    var volumeFraction by remember {
        mutableFloatStateOf(
            audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume.toFloat()
        )
    }
    var lastNonZeroVolume by remember { mutableFloatStateOf(volumeFraction.coerceAtLeast(0.5f)) }
    var isMuted by remember { mutableStateOf(volumeFraction == 0f) }

    var brightnessFraction by remember {
        val winBrightness = activity?.window?.attributes?.screenBrightness ?: -1f
        val initial = if (winBrightness >= 0f) {
            winBrightness.coerceIn(PlayerGestureMath.MIN_BRIGHTNESS, PlayerGestureMath.MAX_BRIGHTNESS)
        } else {
            val sys = runCatching {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
            }.getOrDefault(0.5f)
            sys.coerceIn(PlayerGestureMath.MIN_BRIGHTNESS, PlayerGestureMath.MAX_BRIGHTNESS)
        }
        mutableFloatStateOf(initial)
    }
    var activeHudLabel by remember { mutableStateOf<String?>(null) }
    var activeHudValue by remember { mutableFloatStateOf(0f) }
    var activeHudIcon by remember { mutableIntStateOf(0) } // 1 = brightness, 2 = volume, 3 = seek
    var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    // Remember original brightness and orientation so we restore cleanly on exit
    val originalBrightness = remember {
        activity?.window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    }
    val originalOrientation = remember {
        activity?.requestedOrientation ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    // Apply immersive system bar hiding while in landscape fullscreen
    LaunchedEffect(isLandscape) {
        activity?.window?.let { window ->
            val controller = WindowCompat.getInsetsController(window, localView)
            if (isLandscape) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activity?.window?.let { win ->
                val lp = win.attributes
                lp.screenBrightness = originalBrightness
                win.attributes = lp
                WindowCompat.getInsetsController(win, localView).show(WindowInsetsCompat.Type.systemBars())
            }
            activity?.requestedOrientation = originalOrientation
        }
    }

    LaunchedEffect(exoPlayer, repeatOne, playbackSpeed) {
        exoPlayer.repeatMode = if (repeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
        exoPlayer.playbackParameters = PlaybackParameters(playbackSpeed)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
            }

            override fun onPlaybackStateChanged(state: Int) {
                isBuffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    errorMessage = null
                    durationMs = exoPlayer.duration.coerceAtLeast(0L)
                } else if (state == Player.STATE_ENDED && !repeatOne && canSkipNext && onSkipNext != null) {
                    onSkipNext()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                isBuffering = false
                errorMessage = when (error.errorCode) {
                    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                        "Stream rejected by server (HTTP error). Try refreshing the source page or checking session access."
                    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                        "Network connection failed while loading this video."
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                    PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ->
                        "This video container or file is corrupted or unsupported by ExoPlayer."
                    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                    PlaybackException.ERROR_CODE_DECODING_FAILED ->
                        "This device lacks a decoder for the video's codec."
                    PlaybackException.ERROR_CODE_DRM_CONTENT_ERROR,
                    PlaybackException.ERROR_CODE_DRM_UNSPECIFIED ->
                        "This stream is DRM-protected and cannot be played outside its authorized player."
                    else -> error.localizedMessage ?: "Playback failed (${error.errorCodeName})."
                }
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Progress polling while player is active
    LaunchedEffect(exoPlayer) {
        while (true) {
            positionMs = exoPlayer.currentPosition.coerceAtLeast(0L)
            durationMs = exoPlayer.duration.coerceAtLeast(0L)
            delay(350L)
        }
    }

    // Auto-hide controls after 4s while playing
    LaunchedEffect(controlsVisible, lastInteractionMs, isPlaying, isLocked, showSliders) {
        if (controlsVisible && isPlaying && !isLocked && !showSliders) {
            delay(4000L)
            if (System.currentTimeMillis() - lastInteractionMs >= 3800L) {
                controlsVisible = false
            }
        }
    }

    // Auto-dismiss HUD pill
    LaunchedEffect(activeHudLabel, lastInteractionMs) {
        if (activeHudLabel != null) {
            delay(1100L)
            activeHudLabel = null
        }
    }

    fun applyWindowBrightness(fraction: Float) {
        val clamped = fraction.coerceIn(PlayerGestureMath.MIN_BRIGHTNESS, PlayerGestureMath.MAX_BRIGHTNESS)
        brightnessFraction = clamped
        activity?.window?.let { win ->
            val lp = win.attributes
            lp.screenBrightness = clamped
            win.attributes = lp
        }
        activeHudIcon = 1
        activeHudValue = clamped
        activeHudLabel = "Brightness ${(clamped * 100).toInt()}%"
        lastInteractionMs = System.currentTimeMillis()
    }

    fun applyMediaVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        volumeFraction = clamped
        if (clamped > 0f) {
            lastNonZeroVolume = clamped
            isMuted = false
        } else {
            isMuted = true
        }
        val targetStep = PlayerGestureMath.volumeFractionToStep(clamped, maxVolume)
        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, targetStep, 0)
        exoPlayer.volume = if (clamped == 0f) 0f else 1f
        activeHudIcon = 2
        activeHudValue = clamped
        activeHudLabel = if (clamped == 0f) "Muted" else "Volume ${(clamped * 100).toInt()}%"
        lastInteractionMs = System.currentTimeMillis()
    }

    fun toggleMute() {
        val next = PlayerGestureMath.nextToggleMute(isMuted, volumeFraction, lastNonZeroVolume)
        if (next == 0f && volumeFraction > 0f) lastNonZeroVolume = volumeFraction.coerceAtLeast(0.2f)
        applyMediaVolume(next)
    }

    fun seekBy(deltaMs: Long) {
        val target = PlayerGestureMath.clampSeek(exoPlayer.currentPosition, deltaMs, durationMs)
        exoPlayer.seekTo(target)
        positionMs = target
        activeHudIcon = 3
        activeHudValue = if (durationMs > 0) target.toFloat() / durationMs else 0f
        activeHudLabel = if (deltaMs > 0) "+10s" else "-10s"
        lastInteractionMs = System.currentTimeMillis()
    }

    fun setFullscreenLandscape(enterLandscape: Boolean) {
        isLandscape = enterLandscape
        activity?.requestedOrientation = if (enterLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            originalOrientation
        }
        lastInteractionMs = System.currentTimeMillis()
    }

    fun toggleFullscreenOrientation() {
        setFullscreenLandscape(!isLandscape)
    }

    fun toggleManualPortraitLandscape() {
        val enterLandscape = !isLandscape
        isLandscape = enterLandscape
        activity?.requestedOrientation = if (enterLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        lastInteractionMs = System.currentTimeMillis()
    }

    BackHandler {
        if (isLandscape) {
            setFullscreenLandscape(false)
        } else {
            onClose()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(isLocked) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        lastInteractionMs = System.currentTimeMillis()
                    },
                    onDoubleTap = { offset ->
                        if (!isLocked) {
                            if (offset.x < size.width / 2f) seekBy(-10_000L) else seekBy(10_000L)
                        }
                    },
                )
            }
            .pointerInput(isLocked) {
                if (isLocked) return@pointerInput
                detectVerticalDragGestures { change, dragAmount ->
                    val isLeftSide = change.position.x < size.width / 2f
                    if (isLeftSide) {
                        applyWindowBrightness(
                            PlayerGestureMath.adjustBrightness(brightnessFraction, dragAmount, size.height.toFloat())
                        )
                    } else {
                        applyMediaVolume(
                            PlayerGestureMath.adjustVolume(volumeFraction, dragAmount, size.height.toFloat())
                        )
                    }
                }
            },
    ) {
        // Media3 PlayerView surface (handles aspect ratio, HDR/SDR, HLS, DASH, subtitles)
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
                    keepScreenOn = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { view -> view.player = exoPlayer },
            modifier = Modifier.fillMaxSize(),
        )

        // Buffering Indicator
        if (isBuffering && errorMessage == null) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.align(Alignment.Center).size(48.dp),
            )
        }

        // Gesture HUD Pill (Brightness / Volume / Seek)
        AnimatedVisibility(
            visible = activeHudLabel != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = Color(0xCC09090D),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = when (activeHudIcon) {
                            1 -> Icons.Rounded.Brightness6
                            2 -> if (isMuted || activeHudValue == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp
                            else -> if (activeHudLabel?.startsWith("+") == true) Icons.Rounded.Forward10 else Icons.Rounded.Replay10
                        },
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp),
                    )
                    Text(activeHudLabel.orEmpty(), style = MaterialTheme.typography.titleSmall, color = Color.White)
                    if (activeHudIcon == 1 || activeHudIcon == 2) {
                        LinearProgressIndicator(
                            progress = { activeHudValue },
                            modifier = Modifier.width(120.dp).height(4.dp).clip(RoundedCornerShape(999.dp)),
                            color = MaterialTheme.colorScheme.primary,
                            trackColor = Color.White.copy(alpha = 0.24f),
                        )
                    }
                }
            }
        }

        // Error overlay with Retry & External Open fallback
        errorMessage?.let { err ->
            Surface(
                color = Color(0xEE09090D),
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier.fillMaxSize().padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(52.dp))
                    Spacer(Modifier.height(14.dp))
                    Text("Cannot Play Video", style = MaterialTheme.typography.headlineSmall, color = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Text(err, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFD9D5EA))
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Button(onClick = {
                            errorMessage = null
                            isBuffering = true
                            exoPlayer.prepare()
                            exoPlayer.playWhenReady = true
                        }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                        if (allowExternalOpenFallback) {
                            OutlinedButton(onClick = {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(request.uri), request.mimeType.ifBlank { "video/*" })
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                            }) {
                                Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("External App")
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(onClick = onClose) { Text("Close") }
                }
            }
        }

        // Unlocked / Locked Overlay Controls
        AnimatedVisibility(
            visible = controlsVisible && errorMessage == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // Top Gradient Bar — deliberately contains NO video title or filename
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                        .padding(horizontal = 4.dp, vertical = 12.dp)
                        .align(Alignment.TopCenter),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!isLocked) {
                        IconButton(onClick = onClose, modifier = Modifier.testTag("player_close_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", tint = Color.White)
                        }
                        Spacer(Modifier.weight(1f))
                        if (onToggleFavorite != null && isFavorite != null) {
                            IconButton(
                                onClick = {
                                    onToggleFavorite()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                modifier = Modifier.testTag("player_favorite_button"),
                            ) {
                                Icon(
                                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Favorite",
                                    tint = if (isFavorite) Color(0xFFF43F5E) else Color.White,
                                )
                            }
                        }
                        if (onShowInfo != null) {
                            IconButton(
                                onClick = {
                                    onShowInfo()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                modifier = Modifier.testTag("player_info_button"),
                            ) {
                                Icon(Icons.Rounded.Info, contentDescription = "Information", tint = Color.White)
                            }
                        }
                        if (onShare != null) {
                            IconButton(
                                onClick = {
                                    onShare()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                modifier = Modifier.testTag("player_share_button"),
                            ) {
                                Icon(Icons.Rounded.Share, contentDescription = "Share", tint = Color.White)
                            }
                        }
                        if (onDelete != null) {
                            IconButton(
                                onClick = {
                                    onDelete()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                modifier = Modifier.testTag("player_delete_button"),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = Color.White)
                            }
                        }
                        if (onDownloadClick != null && request.downloadOptionAvailable) {
                            IconButton(
                                onClick = onDownloadClick,
                                modifier = Modifier.testTag("player_download_button"),
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = "Download video", tint = Color.White)
                            }
                        }
                        IconButton(
                            onClick = { toggleManualPortraitLandscape() },
                            modifier = Modifier.testTag("player_rotate_button"),
                        ) {
                            Icon(
                                Icons.Rounded.ScreenRotation,
                                contentDescription = if (isLandscape) "Rotate to portrait" else "Rotate to landscape",
                                tint = Color.White,
                            )
                        }
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    IconButton(
                        onClick = {
                            isLocked = !isLocked
                            lastInteractionMs = System.currentTimeMillis()
                        },
                        modifier = Modifier.testTag("player_lock_button"),
                    ) {
                        Icon(
                            if (isLocked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = if (isLocked) "Unlock controls" else "Lock controls",
                            tint = if (isLocked) MaterialTheme.colorScheme.primary else Color.White,
                        )
                    }
                }

                if (!isLocked) {
                    // Center Transport Controls (Prev, -10s, Play/Pause, +10s, Next)
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onSkipPrevious != null) {
                            IconButton(
                                onClick = {
                                    onSkipPrevious()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                enabled = canSkipPrevious,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x66000000))
                                    .testTag("player_previous_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous video",
                                    tint = if (canSkipPrevious) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = Color(0x77000000),
                            modifier = Modifier.size(52.dp).clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { seekBy(-10_000L) },
                            ).testTag("player_rewind_10"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Replay10, contentDescription = "Rewind 10 seconds", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.92f),
                            modifier = Modifier.size(68.dp).clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                            ).testTag("player_play_pause"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pause" else "Play",
                                    tint = Color.White,
                                    modifier = Modifier.size(36.dp),
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = Color(0x77000000),
                            modifier = Modifier.size(52.dp).clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { seekBy(10_000L) },
                            ).testTag("player_forward_10"),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Rounded.Forward10, contentDescription = "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(28.dp))
                            }
                        }

                        if (onSkipNext != null) {
                            IconButton(
                                onClick = {
                                    onSkipNext()
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                                enabled = canSkipNext,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(Color(0x66000000))
                                    .testTag("player_next_button"),
                            ) {
                                Icon(
                                    Icons.Rounded.SkipNext,
                                    contentDescription = "Next video",
                                    tint = if (canSkipNext) Color.White else Color.White.copy(alpha = 0.35f),
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                        }
                    }

                    // Bottom Scrubber + Sliders + Repeat + Speed + Mute + Fullscreen
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE0000000))))
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .align(Alignment.BottomCenter),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        AnimatedVisibility(visible = showSliders) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = Color(0xCC12111A),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(Icons.Rounded.Brightness6, contentDescription = "Brightness", tint = Color.White, modifier = Modifier.size(18.dp))
                                        Slider(
                                            value = brightnessFraction,
                                            onValueChange = { applyWindowBrightness(it) },
                                            valueRange = 0.05f..1f,
                                            modifier = Modifier.weight(1f).testTag("player_brightness_slider"),
                                        )
                                        Text("${(brightnessFraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Icon(
                                            if (isMuted || volumeFraction == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                            contentDescription = "Volume",
                                            tint = Color.White,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Slider(
                                            value = volumeFraction,
                                            onValueChange = { applyMediaVolume(it) },
                                            valueRange = 0f..1f,
                                            modifier = Modifier.weight(1f).testTag("player_volume_slider"),
                                        )
                                        Text("${(volumeFraction * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = Color.White)
                                    }
                                }
                            }
                        }

                        Slider(
                            value = if (durationMs > 0) positionMs.toFloat().coerceIn(0f, durationMs.toFloat()) else 0f,
                            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
                            onValueChange = { pos ->
                                positionMs = pos.toLong()
                                lastInteractionMs = System.currentTimeMillis()
                            },
                            onValueChangeFinished = {
                                exoPlayer.seekTo(positionMs)
                                lastInteractionMs = System.currentTimeMillis()
                            },
                            colors = SliderDefaults.colors(
                                thumbColor = MaterialTheme.colorScheme.primary,
                                activeTrackColor = MaterialTheme.colorScheme.primary,
                                inactiveTrackColor = Color.White.copy(alpha = 0.28f),
                            ),
                            modifier = Modifier.fillMaxWidth().testTag("player_seek_bar"),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val cur = UrlAndFormatUtils.formatDuration(positionMs / 1000.0) ?: "0:00"
                            val tot = UrlAndFormatUtils.formatDuration(durationMs / 1000.0) ?: "--:--"
                            Text("$cur / $tot", style = MaterialTheme.typography.labelMedium, color = Color.White)

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        showSliders = !showSliders
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.testTag("player_brightness_volume_button"),
                                ) {
                                    Icon(
                                        Icons.Rounded.Brightness6,
                                        contentDescription = "Brightness and volume controls",
                                        tint = if (showSliders) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(
                                    onClick = { toggleMute() },
                                    modifier = Modifier.testTag("player_mute_button"),
                                ) {
                                    Icon(
                                        if (isMuted || volumeFraction == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                                        contentDescription = if (isMuted) "Unmute" else "Mute",
                                        tint = if (isMuted) MaterialTheme.colorScheme.error else Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        repeatOne = !repeatOne
                                        lastInteractionMs = System.currentTimeMillis()
                                    },
                                    modifier = Modifier.testTag("player_repeat_button"),
                                ) {
                                    Icon(
                                        if (repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                        contentDescription = if (repeatOne) "Repeat one enabled" else "Repeat off",
                                        tint = if (repeatOne) MaterialTheme.colorScheme.primary else Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                Box {
                                    IconButton(
                                        onClick = { showSpeedMenu = true },
                                        modifier = Modifier.testTag("player_speed_button"),
                                    ) {
                                        Icon(Icons.Rounded.Speed, contentDescription = "Playback speed", tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                    DropdownMenu(expanded = showSpeedMenu, onDismissRequest = { showSpeedMenu = false }) {
                                        SPEED_OPTIONS.forEach { spd ->
                                            DropdownMenuItem(
                                                text = { Text(if (spd == playbackSpeed) "✓ ${spd}×" else "${spd}×") },
                                                onClick = {
                                                    playbackSpeed = spd
                                                    exoPlayer.playbackParameters = PlaybackParameters(spd)
                                                    showSpeedMenu = false
                                                    lastInteractionMs = System.currentTimeMillis()
                                                },
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = { toggleFullscreenOrientation() },
                                    modifier = Modifier.testTag("player_fullscreen_button"),
                                ) {
                                    Icon(
                                        if (isLandscape) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = if (isLandscape) "Exit landscape fullscreen" else "Enter landscape fullscreen",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact Media3 ExoPlayer inline viewer used in Private Store previews.
 */
@OptIn(UnstableApi::class)
@Composable
fun KazisMedia3InlinePlayer(
    uri: Uri,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val player = remember(uri) {
        buildKazisExoPlayer(context, "").apply {
            setMediaItem(MediaItem.fromUri(uri))
            prepare()
            playWhenReady = true
        }
    }
    var playbackError by remember { mutableStateOf<String?>(null) }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                playbackError = error.localizedMessage ?: "Unsupported or unreadable media file."
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }

    Box(modifier = modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    this.player = player
                    useController = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        playbackError?.let { err ->
            Surface(color = Color(0xCC09090D), shape = RoundedCornerShape(12.dp), modifier = Modifier.padding(16.dp)) {
                Text(err, style = MaterialTheme.typography.bodySmall, color = Color.White, modifier = Modifier.padding(12.dp))
            }
        }
    }
}

@OptIn(UnstableApi::class)
private fun buildKazisExoPlayer(context: Context, refererUrl: String): ExoPlayer {
    val app = context.applicationContext as? KazisTubeApp
    val client = app?.extractorEngine?.okHttpClient ?: MediaExtractorEngine.defaultHttpClient()
    val httpFactory = OkHttpDataSource.Factory(client).apply {
        setUserAgent(MediaExtractorEngine.USER_AGENT)
        if (refererUrl.isNotBlank() && UrlAndFormatUtils.isSafeWebUrl(refererUrl)) {
            val headers = mutableMapOf("Referer" to refererUrl, "Accept-Language" to "en-US,en;q=0.9")
            app?.extractorEngine?.buildOriginHeader(refererUrl)?.let { headers["Origin"] = it }
            setDefaultRequestProperties(headers)
        }
    }
    val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
    return ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSourceFactory))
        .build()
}
