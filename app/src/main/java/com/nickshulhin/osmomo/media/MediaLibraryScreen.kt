package com.nickshulhin.osmomo.media

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nickshulhin.osmomo.osmosis.core.CameraFile
import com.nickshulhin.osmomo.ui.AboutIconButton
import com.nickshulhin.osmomo.ui.OsmomoAboutDialog
import com.nickshulhin.osmomo.ui.OsmomoSpinner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

data class MediaLibraryUiState(
    val loading: Boolean = false,
    val files: List<CameraFile> = emptyList(),
    val status: String = "Opening camera library…",
    val error: String? = null,
    val loadingMore: Boolean = false,
    val moreAvailable: Boolean = false,
    val downloading: Boolean = false,
    val downloadMessage: String = "",
    val downloadProgress: Float? = null,
) {
    val hasFiles: Boolean get() = files.isNotEmpty()
}

data class MediaLibraryActions(
    val onClose: () -> Unit,
    val onRefresh: () -> Unit,
    val onLoadMore: () -> Unit,
    val onDownload: (List<CameraFile>) -> Unit,
    val onDelete: (List<CameraFile>) -> Unit,
)

private object MediaColors {
    val Primary = Color(0xFFFFFFFF)
    val Secondary = Color(0xFFAAAAAA)
    val Accent = Color(0xFFFF0000)
    val Surface = Color(0xFF181818)
    val Panel = Color(0xFF212121)
    val Border = Primary.copy(alpha = 0.16f)
    val Danger = Color(0xFFFF5252)
}

@Composable
fun MediaLibraryScreen(
    state: MediaLibraryUiState,
    loadThumbnail: (CameraFile, (Bitmap?) -> Unit) -> Unit,
    loadFullImage: (CameraFile, (Bitmap?) -> Unit) -> Unit,
    videoUrl: (CameraFile) -> String,
    actions: MediaLibraryActions,
    modifier: Modifier = Modifier,
) {
    var selected by remember { mutableStateOf(setOf<String>()) }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<List<CameraFile>?>(null) }
    var showAbout by remember { mutableStateOf(false) }

    val visibleFiles = state.files
    val selectedFiles = remember(state.files, selected) {
        state.files.filter { it.path in selected }
    }
    val previewFile = previewPath?.let { path -> state.files.firstOrNull { it.path == path } }

    BackHandler(enabled = previewFile != null) { previewPath = null }
    BackHandler(enabled = pendingDelete != null) { pendingDelete = null }

    Box(modifier.fillMaxSize().background(Color.Black).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxSize()) {
            // Header
            Row(
                Modifier.fillMaxWidth().background(MediaColors.Surface)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Media Library", color = MediaColors.Primary, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        state.downloadMessage.ifBlank { state.status },
                        color = MediaColors.Secondary,
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                AboutIconButton(onClick = { showAbout = true })
                Spacer(Modifier.width(8.dp))
                MediaButton("Refresh", enabled = !state.loading && !state.downloading) { actions.onRefresh() }
                Spacer(Modifier.width(8.dp))
                MediaButton("Close", onClick = actions.onClose)
            }

            if (state.downloading) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp)) {
                    if (state.downloadProgress != null) {
                        LinearProgressIndicator(
                            progress = { state.downloadProgress },
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = MediaColors.Accent,
                            trackColor = MediaColors.Panel,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(4.dp),
                            color = MediaColors.Accent,
                            trackColor = MediaColors.Panel,
                        )
                    }
                }
            }

            // Selection actions
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val allVisibleSelected = visibleFiles.isNotEmpty() && visibleFiles.all { it.path in selected }
                MediaButton(
                    if (allVisibleSelected) "Clear" else "Select all",
                    enabled = visibleFiles.isNotEmpty() && !state.downloading,
                ) {
                    selected = if (allVisibleSelected) emptySet() else visibleFiles.map { it.path }.toSet()
                }
                MediaButton(
                    "Download (${selectedFiles.size})",
                    enabled = selectedFiles.isNotEmpty() && !state.downloading,
                ) { actions.onDownload(selectedFiles) }
                MediaButton(
                    "Delete (${selectedFiles.count { it.deletable }})",
                    enabled = selectedFiles.any { it.deletable } && !state.downloading,
                    danger = true,
                ) { pendingDelete = selectedFiles }
            }

            // Content
            when {
                state.error != null && !state.hasFiles -> Box(
                    Modifier.fillMaxSize().padding(24.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(state.error, color = MediaColors.Danger, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            MediaButton("Retry") { actions.onRefresh() }
                            MediaButton("Close", onClick = actions.onClose)
                        }
                    }
                }

                state.loading && !state.hasFiles -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OsmomoSpinner(size = 36.dp, strokeWidth = 3.dp)
                        Text(state.status, color = MediaColors.Secondary, fontSize = 12.sp)
                    }
                }

                visibleFiles.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "No media found on the camera",
                        color = MediaColors.Secondary,
                        fontSize = 13.sp,
                    )
                }

                else -> LazyVerticalGrid(
                    columns = GridCells.Adaptive(132.dp),
                    modifier = Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(visibleFiles, key = { it.path }) { file ->
                        MediaCell(
                            file = file,
                            selected = file.path in selected,
                            loadThumbnail = loadThumbnail,
                            onOpen = { previewPath = file.path },
                            onToggleSelect = {
                                selected = if (file.path in selected) selected - file.path else selected + file.path
                            },
                        )
                    }
                    if (state.moreAvailable || state.loadingMore) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Box(Modifier.fillMaxWidth().padding(14.dp), contentAlignment = Alignment.Center) {
                                if (state.loadingMore) {
                                    OsmomoSpinner(size = 26.dp, strokeWidth = 2.5.dp)
                                } else {
                                    MediaButton("Load older files") { actions.onLoadMore() }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Full-screen preview
        if (previewFile != null) {
            val previewIndex = state.files.indexOfFirst { it.path == previewFile.path }
            key(previewFile.path) {
                MediaPreviewOverlay(
                    file = previewFile,
                    downloading = state.downloading,
                    downloadMessage = state.downloadMessage,
                    downloadProgress = state.downloadProgress,
                    loadFullImage = loadFullImage,
                    videoUrl = videoUrl,
                    onClose = { previewPath = null },
                    onDownload = { actions.onDownload(listOf(previewFile)) },
                    onDelete = { pendingDelete = listOf(previewFile) },
                    onPrevious = if (previewIndex > 0) {
                        { previewPath = state.files[previewIndex - 1].path }
                    } else null,
                    onNext = if (previewIndex >= 0 && previewIndex < state.files.lastIndex) {
                        { previewPath = state.files[previewIndex + 1].path }
                    } else null,
                )
            }
        }

        if (showAbout) {
            OsmomoAboutDialog(onDismiss = { showAbout = false })
        }

        // Delete confirmation
        pendingDelete?.let { files ->
            val deletable = files.filter { it.deletable }
            val skipped = files.size - deletable.size
            AlertDialog(
                onDismissRequest = { pendingDelete = null },
                containerColor = MediaColors.Panel,
                titleContentColor = MediaColors.Primary,
                textContentColor = MediaColors.Secondary,
                title = { Text("Delete from camera?") },
                text = {
                    Text(
                        buildString {
                            append("Permanently delete ${deletable.size} file(s) from the camera?\n")
                            append(deletable.take(5).joinToString("\n") { it.name })
                            if (deletable.size > 5) append("\n…and ${deletable.size - 5} more")
                            if (skipped > 0) append("\n\n$skipped selected file(s) have no delete handle and will be skipped.")
                        },
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        val paths = deletable.map { it.path }.toSet()
                        pendingDelete = null
                        selected = selected - paths
                        actions.onDelete(deletable)
                    }) { Text("Delete", color = MediaColors.Danger) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun MediaCell(
    file: CameraFile,
    selected: Boolean,
    loadThumbnail: (CameraFile, (Bitmap?) -> Unit) -> Unit,
    onOpen: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    var bitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file.path) {
        loadThumbnail(file) { bitmap = it }
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).background(MediaColors.Surface)
            .border(if (selected) 2.dp else 0.5.dp, if (selected) MediaColors.Accent else MediaColors.Border)
            .clickable(onClick = onOpen),
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(if (file.isVideo) "▶" else "▧", color = MediaColors.Secondary, fontSize = 22.sp)
                Text(file.ext, color = MediaColors.Secondary, fontSize = 9.sp)
            }
        }
        // Selection toggle
        Box(
            Modifier.align(Alignment.TopStart).padding(5.dp).size(22.dp).clip(CircleShape)
                .background(if (selected) MediaColors.Accent else Color.Black.copy(alpha = 0.55f))
                .border(1.dp, MediaColors.Primary.copy(alpha = 0.5f), CircleShape)
                .clickable(onClick = onToggleSelect),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (selected) "✓" else "", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        // Media type badge (top-right)
        Text(
            if (file.isVideo) "▶ VIDEO" else "▧ PHOTO",
            color = Color.White,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (file.isVideo) MediaColors.Accent else Color.Black.copy(alpha = 0.65f))
                .border(0.75.dp, MediaColors.Primary.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
                .padding(horizontal = 6.dp, vertical = 3.dp),
        )
        // Bottom info
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = 0.58f))
                .padding(horizontal = 4.dp, vertical = 3.dp),
        ) {
            Text(
                file.name,
                color = MediaColors.Primary,
                fontSize = 8.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val meta = mediaMeta(file)
            if (meta.isNotBlank()) {
                Text(meta, color = MediaColors.Secondary, fontSize = 8.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun MediaPreviewOverlay(
    file: CameraFile,
    downloading: Boolean,
    downloadMessage: String,
    downloadProgress: Float?,
    loadFullImage: (CameraFile, (Bitmap?) -> Unit) -> Unit,
    videoUrl: (CameraFile) -> String,
    onClose: () -> Unit,
    onDownload: () -> Unit,
    onDelete: () -> Unit,
    onPrevious: (() -> Unit)?,
    onNext: (() -> Unit)?,
) {
    var videoView by remember(file.path) { mutableStateOf<VideoView?>(null) }
    var videoPreparing by remember(file.path) { mutableStateOf(file.isVideo) }
    var videoError by remember(file.path) { mutableStateOf(false) }
    var videoPlaying by remember(file.path) { mutableStateOf(false) }
    var videoDurationMs by remember(file.path) { mutableLongStateOf(0L) }
    var videoPositionMs by remember(file.path) { mutableLongStateOf(0L) }
    var sliderPosition by remember(file.path) { mutableFloatStateOf(0f) }
    var seeking by remember(file.path) { mutableStateOf(false) }
    var videoBuffering by remember(file.path) { mutableStateOf(false) }
    var seekLoading by remember(file.path) { mutableStateOf(false) }
    var seekStartedAt by remember(file.path) { mutableLongStateOf(0L) }
    var swipeDrag by remember(file.path) { mutableFloatStateOf(0f) }
    val swipeThresholdPx = with(LocalDensity.current) { 64.dp.toPx() }
    val scope = rememberCoroutineScope()

    DisposableEffect(file.path) {
        onDispose { runCatching { videoView?.stopPlayback() } }
    }
    LaunchedEffect(file.path, videoView) {
        while (true) {
            val vv = videoView
            if (file.isVideo && vv != null && !videoPreparing && !videoError) {
                val duration = runCatching { vv.duration }.getOrDefault(0)
                if (duration > 0) videoDurationMs = duration.toLong()
                val position = runCatching { vv.currentPosition }.getOrDefault(0)
                if (!seeking) {
                    videoPositionMs = position.toLong()
                    sliderPosition = position.toFloat()
                }
                if (seekLoading) {
                    val elapsed = System.currentTimeMillis() - seekStartedAt
                    if ((!videoBuffering && elapsed > 350 && abs(position - sliderPosition.toInt()) < 120) || elapsed > 6000) {
                        seekLoading = false
                    }
                }
                videoPlaying = runCatching { vv.isPlaying }.getOrDefault(videoPlaying)
            }
            delay(250)
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Column(Modifier.fillMaxSize()) {
            // Preview surface area
            Box(
                Modifier.weight(1f).fillMaxWidth()
                    .pointerInput(file.path) {
                        detectHorizontalDragGestures(
                            onDragStart = { swipeDrag = 0f },
                            onDragCancel = { swipeDrag = 0f },
                            onDragEnd = {
                                if (swipeDrag <= -swipeThresholdPx) onNext?.invoke()
                                else if (swipeDrag >= swipeThresholdPx) onPrevious?.invoke()
                                swipeDrag = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
                                swipeDrag += dragAmount
                                change.consume()
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                if (file.isVideo) {
                    val url = remember(file.path) { videoUrl(file) }
                    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        val videoAspect = 16f / 9f
                        val boundsAspect = maxWidth.value / maxHeight.value.coerceAtLeast(1f)
                        val videoHeight = if (boundsAspect > videoAspect) maxHeight else maxWidth / videoAspect
                        val videoWidth = if (boundsAspect > videoAspect) maxHeight * videoAspect else maxWidth
                        Box(Modifier.size(videoWidth, videoHeight)) {
                            AndroidView(
                                factory = { ctx ->
                                    VideoView(ctx).apply {
                                        videoView = this
                                        setOnErrorListener { _, _, _ ->
                                            videoError = true
                                            videoPreparing = false
                                            videoPlaying = false
                                            videoBuffering = false
                                            seekLoading = false
                                            true
                                        }
                                        setOnInfoListener { _, what, _ ->
                                            when (what) {
                                                MediaPlayer.MEDIA_INFO_BUFFERING_START -> videoBuffering = true
                                                MediaPlayer.MEDIA_INFO_BUFFERING_END,
                                                MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> {
                                                    videoBuffering = false
                                                    seekLoading = false
                                                }
                                            }
                                            true
                                        }
                                        setVideoPath(url)
                                        setOnPreparedListener {
                                            it.isLooping = false
                                            videoPreparing = false
                                            videoBuffering = false
                                            videoPlaying = true
                                            start()
                                        }
                                        setOnCompletionListener {
                                            videoPlaying = false
                                            videoBuffering = false
                                            seekLoading = false
                                            videoPositionMs = 0L
                                            sliderPosition = 0f
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize(),
                            )

                            if (videoError) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    PreviewLoadingPill("Video preview unavailable — download it to view", showSpinner = false)
                                }
                            } else {
                                VideoPlaybackOverlay(
                                    playing = videoPlaying,
                                    positionMs = videoPositionMs,
                                    durationMs = videoDurationMs,
                                    sliderPosition = sliderPosition,
                                    onTogglePlay = {
                                        val vv = videoView ?: return@VideoPlaybackOverlay
                                        if (vv.isPlaying) {
                                            vv.pause()
                                            videoPlaying = false
                                        } else {
                                            if (videoDurationMs > 0 && videoPositionMs >= videoDurationMs - 100) {
                                                vv.seekTo(0)
                                            }
                                            vv.start()
                                            videoPlaying = true
                                        }
                                    },
                                    onSeekChange = { value ->
                                        seeking = true
                                        sliderPosition = value
                                        videoPositionMs = value.toLong()
                                    },
                                    onSeekFinished = {
                                        seeking = false
                                        seekStartedAt = System.currentTimeMillis()
                                        seekLoading = true
                                        val target = sliderPosition.toInt()
                                        // Let Compose render the loading indicator before asking the player to seek.
                                        scope.launch {
                                            delay(60)
                                            videoView?.seekTo(target)
                                        }
                                    },
                                    modifier = Modifier.align(Alignment.BottomCenter),
                                )
                                if (videoPreparing || videoBuffering || seekLoading) {
                                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                        PreviewLoadingPill(
                                            when {
                                                videoPreparing -> "Loading video…"
                                                seekLoading -> "Seeking…"
                                                else -> "Buffering…"
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else if (file.isImage) {
                    var bitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
                    var done by remember(file.path) { mutableStateOf(false) }
                    LaunchedEffect(file.path) {
                        loadFullImage(file) { bitmap = it; done = true }
                    }
                    val bmp = bitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = file.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().padding(8.dp),
                        )
                    } else if (!done) {
                        PreviewLoadingPill("Loading photo…")
                    } else {
                        PreviewLoadingPill("Image preview unavailable", showSpinner = false)
                    }
                } else {
                    Text("No preview for ${file.ext}", color = MediaColors.Secondary, fontSize = 12.sp)
                }
            }

            // Clean, spacious file details + actions panel
            Column(
                Modifier.fillMaxWidth().background(MediaColors.Surface)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MediaTypeBadge(file)
                    Text(
                        file.name,
                        color = MediaColors.Primary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
                val details = listOfNotNull(
                    mediaMeta(file).takeIf { it.isNotBlank() },
                    file.resolution,
                    file.dateTaken.takeIf { it.isNotBlank() },
                ).joinToString("  ·  ")
                if (details.isNotBlank()) {
                    Text(details, color = MediaColors.Secondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (downloading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(downloadMessage.ifBlank { "Downloading…" }, color = MediaColors.Secondary, fontSize = 11.sp)
                        if (downloadProgress != null) {
                            LinearProgressIndicator(
                                progress = { downloadProgress },
                                modifier = Modifier.weight(1f).height(4.dp),
                                color = MediaColors.Accent,
                                trackColor = MediaColors.Panel,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.weight(1f).height(4.dp),
                                color = MediaColors.Accent,
                                trackColor = MediaColors.Panel,
                            )
                        }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MediaButton("Download", enabled = !downloading, primary = true) { onDownload() }
                    if (file.deletable) MediaButton("Delete", enabled = !downloading, danger = true) { onDelete() }
                    Spacer(Modifier.weight(1f))
                    MediaButton("Close", onClick = onClose)
                }
            }
        }
    }
}

@Composable
private fun VideoPlaybackOverlay(
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    sliderPosition: Float,
    onTogglePlay: () -> Unit,
    onSeekChange: (Float) -> Unit,
    onSeekFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f))))
            .padding(start = 10.dp, end = 10.dp, top = 28.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(38.dp).clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.55f))
                .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape)
                .clickable(onClick = onTogglePlay),
            contentAlignment = Alignment.Center,
        ) {
            PlayPauseIcon(playing = playing, modifier = Modifier.size(18.dp))
        }
        Text(formatTime(positionMs), color = Color.White, fontSize = 10.sp)
        Slider(
            value = sliderPosition.coerceIn(0f, durationMs.coerceAtLeast(1L).toFloat()),
            onValueChange = onSeekChange,
            onValueChangeFinished = onSeekFinished,
            valueRange = 0f..durationMs.coerceAtLeast(1L).toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = MediaColors.Accent,
                activeTrackColor = MediaColors.Accent,
                inactiveTrackColor = Color.White.copy(alpha = 0.35f),
            ),
            modifier = Modifier.weight(1f).height(28.dp),
        )
        Text(formatTime(durationMs), color = Color.White, fontSize = 10.sp)
    }
}

@Composable
private fun PlayPauseIcon(playing: Boolean, modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier) {
        if (playing) {
            val barWidth = size.width * 0.28f
            val barHeight = size.height * 0.86f
            val top = (size.height - barHeight) / 2f
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(0f, top),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth * 0.18f),
            )
            drawRoundRect(
                color = Color.White,
                topLeft = Offset(size.width - barWidth, top),
                size = androidx.compose.ui.geometry.Size(barWidth, barHeight),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth * 0.18f),
            )
        } else {
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(size.width * 0.18f, size.height * 0.08f)
                lineTo(size.width * 0.92f, size.height * 0.5f)
                lineTo(size.width * 0.18f, size.height * 0.92f)
                close()
            }
            drawPath(path, Color.White)
        }
    }
}

@Composable
private fun PreviewLoadingPill(label: String, showSpinner: Boolean = true) {
    Row(
        Modifier.clip(RoundedCornerShape(18.dp)).background(Color.Black.copy(alpha = 0.78f)).padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (showSpinner) OsmomoSpinner(size = 22.dp, strokeWidth = 2.5.dp)
        Text(label, color = if (showSpinner) Color.White else MediaColors.Danger, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MediaTypeBadge(file: CameraFile) {
    Text(
        if (file.isVideo) "▶ VIDEO" else "▧ PHOTO",
        color = Color.White,
        fontSize = 9.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(10.dp))
            .background(if (file.isVideo) MediaColors.Accent else MediaColors.Panel)
            .border(0.75.dp, MediaColors.Primary.copy(alpha = 0.28f), RoundedCornerShape(10.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
    )
}

private fun formatTime(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val seconds = totalSeconds % 60
    val minutes = (totalSeconds / 60) % 60
    val hours = totalSeconds / 3600
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
}

@Composable
private fun MediaButton(
    label: String,
    enabled: Boolean = true,
    danger: Boolean = false,
    primary: Boolean = false,
    onClick: () -> Unit,
) {
    Text(
        label,
        color = when {
            !enabled -> MediaColors.Primary.copy(alpha = 0.35f)
            danger -> MediaColors.Danger
            else -> MediaColors.Primary
        },
        fontSize = 11.sp,
        fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(14.dp))
            .background(if (primary && enabled) MediaColors.Accent else MediaColors.Panel)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    )
}

private fun mediaMeta(file: CameraFile): String = buildString {
    if (file.isVideo && file.durationSec > 0) {
        val s = file.durationSec
        append("%d:%02d".format(s / 60, s % 60))
    }
    if (file.sizeBytes > 0) {
        if (isNotEmpty()) append(" · ")
        append(fmtSize(file.sizeBytes))
    }
    if (isEmpty() && file.resLabel != null) append(file.resLabel)
}

private fun fmtSize(bytes: Long): String = when {
    bytes >= 1_000_000_000 -> "%.1fGB".format(bytes / 1e9)
    bytes >= 1_000_000 -> "%.0fMB".format(bytes / 1e6)
    bytes >= 1_000 -> "%.0fKB".format(bytes / 1e3)
    else -> "${bytes}B"
}
