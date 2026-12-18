package com.nickshulhin.osmomo.ui.publicsafe

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.nickshulhin.osmomo.JoystickView
import com.nickshulhin.osmomo.ui.AboutIconButton
import com.nickshulhin.osmomo.ui.OsmomoAboutDialog
import com.nickshulhin.osmomo.ui.OsmomoSpinner
import com.nickshulhin.osmomo.Pocket3CameraPolicy
import com.nickshulhin.osmomo.Pocket3CameraShootingMode
import com.nickshulhin.osmomo.Pocket3FrameRate
import com.nickshulhin.osmomo.Pocket3PreviewView
import com.nickshulhin.osmomo.Pocket3VideoOutput
import com.nickshulhin.osmomo.Pocket3VideoResolution
import com.nickshulhin.osmomo.Pocket3VideoStatus
import kotlin.math.roundToInt

internal val KAZE_ESSENTIAL_CONTROLS = listOf("MODE", "GIMBAL", "FLIP", "MEDIA", "ZOOM", "QUALITY")

data class KazeCameraActions(
    val onConnect: () -> Unit,
    val onDisconnect: () -> Unit,
    val onOpenMediaLibrary: () -> Unit,
    val onRecordToggle: () -> Unit,
    val onShootPhoto: () -> Unit,
    val onSelfieForward: () -> Unit,
    val onJoystick: (pitch: Int, yaw: Int, active: Boolean) -> Unit,
    val onSetShootingMode: (Pocket3CameraShootingMode) -> Unit,
    val onSetZoom: (Double) -> Unit,
    val onSetVideoFormat: (Pocket3VideoResolution, Pocket3FrameRate) -> Unit,
)

enum class KazeVideoOverlayKind { NONE, DISCONNECTED, STARTING, ERROR }
data class KazeVideoOverlay(val kind: KazeVideoOverlayKind, val title: String, val detail: String)

internal fun kazeVideoOverlay(connected: Boolean, status: Pocket3VideoStatus): KazeVideoOverlay = when {
    !connected -> KazeVideoOverlay(KazeVideoOverlayKind.DISCONNECTED, "NO CAMERA CONNECTED", "Connect a camera to start direct preview")
    status == Pocket3VideoStatus.ERROR -> KazeVideoOverlay(KazeVideoOverlayKind.ERROR, "DIRECT VIDEO ERROR", "Reconnect the camera")
    status == Pocket3VideoStatus.DECODING -> KazeVideoOverlay(KazeVideoOverlayKind.NONE, "", "")
    else -> KazeVideoOverlay(KazeVideoOverlayKind.STARTING, "STARTING PREVIEW", "Waiting for video…")
}

/** YouTube-style palette: black surfaces with a single red accent. */
private object KazeChrome {
    val Primary = Color(0xFFFFFFFF)
    val Secondary = Color(0xFFAAAAAA)
    val Disabled = Color(0xFF5F5F5F)
    val Surface = Color(0xFF212121)
    val Panel = Color(0xF2181818)
    val Control = Color(0xFF303030)
    val Border = Color(0xFF3F3F3F)
    val Connected = Color(0xFF4CAF50)
    val Accent = Color(0xFFFF0000)
}

@Composable
fun KazeCameraScreen(
    state: KazeCameraUiState,
    videoOutput: Pocket3VideoOutput,
    actions: KazeCameraActions,
    modifier: Modifier = Modifier,
    isPictureInPictureMode: Boolean = false,
) {
    var showConnection by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showAbout by remember { mutableStateOf(false) }

    BackHandler(enabled = showQuality) { showQuality = false }
    BackHandler(enabled = showAbout) { showAbout = false }

    MaterialTheme(colorScheme = kazeDarkColorScheme) {
        CompositionLocalProvider(LocalContentColor provides KazeChrome.Primary) {
            BoxWithConstraints(modifier.fillMaxSize().background(Color.Black)) {
                val landscape = maxWidth > maxHeight
                val captureAspect = kazePreviewCaptureAspect(state.sensorAspectRatio, state.selectedResolution)
                val previewFill = kazePreviewAspectFill(landscape, false, captureAspect)

                if (
                    state.connectionPhase != KazeConnectionPhase.DISCONNECTED &&
                    state.connectionPhase != KazeConnectionPhase.DISCONNECTING
                ) {
                    AndroidView(
                        factory = { Pocket3PreviewView(it, videoOutput) },
                        update = {
                            it.setPresentation(
                                sourceWidth = state.videoWidth,
                                sourceHeight = state.videoHeight,
                                captureAspect = captureAspect,
                                fillDisplay = previewFill,
                            )
                        },
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (!isPictureInPictureMode) {
                    if (!state.connected && state.connectionPhase != KazeConnectionPhase.CONNECTING) {
                        DisconnectedOverlay(state, actions, onAbout = { showAbout = true })
                    }
                    if (!state.connected && state.connectionPhase == KazeConnectionPhase.CONNECTING) {
                        ConnectingOverlay()
                    }
                    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
                        if (state.connected) {
                            TopBar(
                                state = state,
                                onConnectionClick = { showConnection = !showConnection },
                                onFlip = actions.onSelfieForward,
                                onOpenMedia = actions.onOpenMediaLibrary,
                                onAbout = { showAbout = true },
                                modifier = Modifier.align(Alignment.TopCenter)
                                    .fillMaxWidth()
                                    .padding(horizontal = if (landscape) 24.dp else 14.dp)
                                    .padding(top = 6.dp),
                            )
                        }

                        if (state.connected) {
                            val videoOverlay = kazeVideoOverlay(true, state.videoStatus)
                            if (videoOverlay.kind == KazeVideoOverlayKind.STARTING ||
                                videoOverlay.kind == KazeVideoOverlayKind.ERROR
                            ) {
                                StatusPill(
                                    videoOverlay.title,
                                    videoOverlay.kind == KazeVideoOverlayKind.ERROR,
                                    showSpinner = videoOverlay.kind == KazeVideoOverlayKind.STARTING,
                                    modifier = Modifier.align(Alignment.Center),
                                )
                            }

                            Row(
                                modifier = Modifier.align(Alignment.TopStart)
                                    .padding(start = if (landscape) 26.dp else 16.dp, top = 56.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (state.shootingModeValue != Pocket3CameraShootingMode.PHOTO) {
                                    QualityPill(state = state, onClick = { showQuality = true })
                                }
                                MetricsPill(state)
                            }

                            VerticalZoomSlider(
                                state = state,
                                onSetZoom = actions.onSetZoom,
                                modifier = Modifier.align(Alignment.CenterEnd)
                                    .padding(end = if (landscape) 24.dp else 12.dp),
                            )

                            GimbalJoystick(
                                state = state,
                                onJoystick = actions.onJoystick,
                                modifier = Modifier.align(Alignment.BottomEnd)
                                    .padding(end = if (landscape) 26.dp else 16.dp, bottom = 18.dp),
                            )

                            Column(
                                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                ShootingModeSwitch(state, actions)
                                CaptureButton(
                                    state = state,
                                    onClick = {
                                        if (state.shootingModeValue == Pocket3CameraShootingMode.PHOTO) {
                                            actions.onShootPhoto()
                                        } else {
                                            actions.onRecordToggle()
                                        }
                                    },
                                )
                            }

                            if (showConnection) {
                                ConnectionPanel(
                                    state = state,
                                    onDisconnect = {
                                        showConnection = false
                                        actions.onDisconnect()
                                    },
                                    onClose = { showConnection = false },
                                    modifier = Modifier.align(Alignment.TopStart)
                                        .padding(
                                            start = if (landscape) 24.dp else 14.dp,
                                            top = if (state.shootingModeValue == Pocket3CameraShootingMode.PHOTO) 58.dp else 104.dp,
                                        ),
                                )
                            }
                        }

                        if (showQuality) {
                            QualityPanel(
                                state = state,
                                onApply = { resolution, frameRate ->
                                    actions.onSetVideoFormat(resolution, frameRate)
                                    showQuality = false
                                },
                                onClose = { showQuality = false },
                                modifier = Modifier.align(Alignment.Center),
                            )
                        }
                    }
                }
                if (showAbout) {
                    OsmomoAboutDialog(onDismiss = { showAbout = false })
                }
            }
        }
    }
}

@Composable
private fun ConnectingOverlay() {
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OsmomoSpinner(size = 42.dp, strokeWidth = 3.dp)
            Text("Connecting to camera…", color = KazeChrome.Primary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun DisconnectedOverlay(
    state: KazeCameraUiState,
    actions: KazeCameraActions,
    onAbout: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier.align(Alignment.TopEnd)
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(14.dp),
        ) {
            AboutIconButton(onClick = onAbout)
        }
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                Modifier.size(58.dp).background(KazeChrome.Surface, CircleShape)
                    .border(1.dp, KazeChrome.Border, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("▶", color = KazeChrome.Accent, fontSize = 24.sp)
            }
            Text("Osmomo", color = KazeChrome.Primary, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                state.connectionDetail.takeUnless { it == "Disconnected" } ?: "Connect your Osmo camera to start",
                color = KazeChrome.Secondary,
                fontSize = 12.sp,
            )
            if (state.connectionPhase == KazeConnectionPhase.DISCONNECTING) {
                Text("Disconnecting…", color = KazeChrome.Secondary, fontSize = 12.sp)
            } else {
                Text(
                    "Connect Camera",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clip(RoundedCornerShape(24.dp))
                        .background(KazeChrome.Accent)
                        .clickable(onClick = actions.onConnect)
                        .padding(horizontal = 26.dp, vertical = 12.dp),
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    state: KazeCameraUiState,
    onConnectionClick: () -> Unit,
    onFlip: () -> Unit,
    onOpenMedia: () -> Unit,
    onAbout: () -> Unit,
    modifier: Modifier,
) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.clip(RoundedCornerShape(22.dp))
                .background(KazeChrome.Surface)
                .clickable(enabled = state.connected || state.connectionPhase == KazeConnectionPhase.CONNECTING, onClick = onConnectionClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            Box(Modifier.size(8.dp).background(KazeChrome.Connected, CircleShape))
            Text(
                when {
                    state.connected -> state.connectedCameraDisplayName ?: "Pocket 3"
                    state.connectionPhase == KazeConnectionPhase.CONNECTING -> "Connecting…"
                    else -> "Connect"
                },
                color = KazeChrome.Primary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            if (state.connected) Text("⌄", color = KazeChrome.Secondary, fontSize = 12.sp)
        }

        Spacer(Modifier.weight(1f))

        if (state.connected) {
            AboutIconButton(onClick = onAbout)
            Spacer(Modifier.width(8.dp))
            TopActionButton("⟲", "Flip", enabled = true, accent = false, onClick = onFlip)
            Spacer(Modifier.width(8.dp))
            TopActionButton("▦", "Media", enabled = true, accent = true, onClick = onOpenMedia)
        }
    }
}

@Composable
private fun TopActionButton(
    symbol: String,
    label: String,
    enabled: Boolean,
    accent: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.clip(RoundedCornerShape(22.dp))
            .background(if (accent) KazeChrome.Accent else KazeChrome.Surface)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(symbol, color = if (enabled) Color.White else KazeChrome.Disabled, fontSize = 15.sp)
        Text(label, color = if (enabled) Color.White else KazeChrome.Disabled, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MetricsPill(state: KazeCameraUiState) {
    val battery = state.batterySummary.takeUnless { it == "—" }?.let { "BAT $it" }
    val storage = state.storageSummary.takeUnless { it == "—" }?.let { "$it left" }
    val text = listOfNotNull(battery, storage).joinToString("  ·  ").ifEmpty { "—" }
    Text(
        text,
        color = KazeChrome.Primary,
        fontSize = 10.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(18.dp))
            .background(KazeChrome.Surface)
            .border(0.75.dp, KazeChrome.Border, RoundedCornerShape(18.dp))
            .padding(horizontal = 11.dp, vertical = 6.dp),
    )
}

@Composable
private fun QualityPill(
    state: KazeCameraUiState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = state.formatSummary.substringBefore(" • ").takeUnless { it == "—" } ?: "Quality"
    Row(
        modifier.clip(RoundedCornerShape(18.dp))
            .background(KazeChrome.Surface)
            .border(0.75.dp, KazeChrome.Border, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("HD", color = KazeChrome.Accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Text(label, color = KazeChrome.Primary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Text("▾", color = KazeChrome.Secondary, fontSize = 10.sp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QualityPanel(
    state: KazeCameraUiState,
    onApply: (Pocket3VideoResolution, Pocket3FrameRate) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    val resolutions = state.resolutionOptions
        .ifEmpty { Pocket3CameraPolicy.normalVideoResolutions(state.sensorAspectRatio) }
        .ifEmpty { listOf(Pocket3VideoResolution.P1080, Pocket3VideoResolution.P2_7K, Pocket3VideoResolution.P4K) }
    val frameRates = state.frameRateOptions.ifEmpty { Pocket3CameraPolicy.normalVideoFrameRates() }
    var resolution by remember { mutableStateOf(state.selectedResolution ?: resolutions.first()) }
    var frameRate by remember { mutableStateOf(state.selectedFrameRate ?: frameRates.firstOrNull { it == Pocket3FrameRate.FPS_30 } ?: frameRates.first()) }

    Surface(
        modifier.width(320.dp),
        color = KazeChrome.Panel,
        contentColor = KazeChrome.Primary,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, KazeChrome.Border),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Video Quality", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                Text("×", Modifier.clickable(onClick = onClose).padding(horizontal = 6.dp), color = KazeChrome.Secondary, fontSize = 20.sp)
            }
            Text("RESOLUTION", color = KazeChrome.Secondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                resolutions.forEach { option ->
                    SelectChip(option.displayName, option == resolution) { resolution = option }
                }
            }
            Text("FRAME RATE", color = KazeChrome.Secondary, fontSize = 9.sp, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                frameRates.forEach { option ->
                    SelectChip(option.displayName, option == frameRate) { frameRate = option }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "Apply",
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(18.dp))
                        .background(KazeChrome.Accent)
                        .clickable { onApply(resolution, frameRate) }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }
        }
    }
}

@Composable
private fun SelectChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = if (selected) Color.White else KazeChrome.Primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (selected) KazeChrome.Accent else KazeChrome.Control)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp),
    )
}

@Composable
private fun VerticalZoomSlider(
    state: KazeCameraUiState,
    onSetZoom: (Double) -> Unit,
    modifier: Modifier,
) {
    val photoMode = state.shootingModeValue == Pocket3CameraShootingMode.PHOTO
    val maxZoom = (if (photoMode) 4f else Pocket3CameraPolicy.videoZoomMax(state.selectedResolution)).coerceAtLeast(1f)
    val readback = (state.zoomFactor ?: 1f).coerceIn(1f, maxZoom)
    var sliderValue by remember { mutableFloatStateOf(readback) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(readback, maxZoom, dragging) {
        if (!dragging) sliderValue = readback
    }
    val enabled = state.connected
    val display = if (sliderValue.roundToInt().toFloat() == sliderValue || kotlin.math.abs(sliderValue - sliderValue.roundToInt()) < 0.05f) {
        "${sliderValue.roundToInt()}×"
    } else {
        "%.1f×".format(sliderValue)
    }

    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.4f).width(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            display,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.clip(RoundedCornerShape(14.dp))
                .background(KazeChrome.Panel)
                .padding(horizontal = 9.dp, vertical = 5.dp),
        )
        Box(
            Modifier.width(36.dp).height(158.dp)
                .background(KazeChrome.Panel, RoundedCornerShape(18.dp))
                .border(1.dp, KazeChrome.Border, RoundedCornerShape(18.dp))
                .pointerInput(enabled, maxZoom) {
                    if (!enabled || maxZoom <= 1f) return@pointerInput
                    awaitEachGesture {
                        fun update(y: Float) {
                            val padding = 16f
                            val usable = (size.height - padding * 2).coerceAtLeast(1f)
                            val fraction = (1f - (y - padding) / usable).coerceIn(0f, 1f)
                            sliderValue = 1f + fraction * (maxZoom - 1f)
                        }
                        val down = awaitFirstDown(requireUnconsumed = false)
                        dragging = true
                        update(down.position.y)
                        down.consume()
                        drag(down.id) { change ->
                            update(change.position.y)
                            change.consume()
                        }
                        dragging = false
                        onSetZoom(sliderValue.toDouble())
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val x = size.width / 2f
                val top = 16.dp.toPx()
                val bottom = size.height - 16.dp.toPx()
                val fraction = if (maxZoom > 1f) ((sliderValue - 1f) / (maxZoom - 1f)).coerceIn(0f, 1f) else 0f
                val knobY = bottom - fraction * (bottom - top)
                drawLine(KazeChrome.Border, Offset(x, top), Offset(x, bottom), strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawLine(KazeChrome.Accent, Offset(x, knobY), Offset(x, bottom), strokeWidth = 3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
                drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(x, knobY))
                drawCircle(KazeChrome.Accent, radius = 5.dp.toPx(), center = Offset(x, knobY))
            }
        }
    }
}

@Composable
private fun ShootingModeSwitch(state: KazeCameraUiState, actions: KazeCameraActions) {
    val photo = state.shootingModeValue == Pocket3CameraShootingMode.PHOTO
    val video = state.shootingModeValue == Pocket3CameraShootingMode.VIDEO
    val enabled = state.connected && state.recording != true && !state.recordTransitioning
    Row(
        Modifier.clip(RoundedCornerShape(24.dp))
            .background(KazeChrome.Surface)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        ModeOption("VIDEO", video, enabled) { actions.onSetShootingMode(Pocket3CameraShootingMode.VIDEO) }
        ModeOption("PHOTO", photo, enabled) { actions.onSetShootingMode(Pocket3CameraShootingMode.PHOTO) }
    }
}

@Composable
private fun ModeOption(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Text(
        label,
        color = when {
            !enabled && !selected -> KazeChrome.Disabled
            selected -> Color.White
            else -> KazeChrome.Secondary
        },
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(20.dp))
            .background(if (selected) KazeChrome.Accent else Color.Transparent)
            .clickable(enabled = enabled && !selected, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
    )
}

@Composable
private fun CaptureButton(state: KazeCameraUiState, onClick: () -> Unit) {
    val photoMode = state.shootingModeValue == Pocket3CameraShootingMode.PHOTO
    val recording = state.recording == true && !photoMode
    val enabled = if (photoMode) state.connected else state.connected && state.canToggleRecording
    Box(
        Modifier.size(70.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(60.dp)) {
            drawCircle(Color.White.copy(alpha = if (enabled) 0.95f else 0.40f), style = Stroke(width = 3.2.dp.toPx()))
        }
        Box(
            Modifier.size(if (recording) 30.dp else 46.dp).background(
                (if (photoMode) Color.White else KazeChrome.Accent).copy(alpha = if (enabled) 1f else 0.5f),
                if (recording) RoundedCornerShape(7.dp) else CircleShape,
            ),
        )
    }
}

@Composable
private fun GimbalJoystick(
    state: KazeCameraUiState,
    onJoystick: (Int, Int, Boolean) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    Box(modifier.size(108.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(100.dp)
                .background(KazeChrome.Panel, CircleShape)
                .border(0.75.dp, KazeChrome.Border, CircleShape),
        )
        AndroidView(
            factory = {
                JoystickView(context).apply { this.onJoystick = onJoystick }
            },
            update = { view ->
                view.isEnabled = state.connected
                if (view.responseMode != state.joystickMode) view.setResponseMode(state.joystickMode)
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun ConnectionPanel(
    state: KazeCameraUiState,
    onDisconnect: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier,
) {
    Surface(
        modifier.width(230.dp),
        color = KazeChrome.Panel,
        contentColor = KazeChrome.Primary,
        shape = RoundedCornerShape(17.dp),
        border = BorderStroke(1.dp, KazeChrome.Border),
    ) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Camera", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("×", Modifier.clickable(onClick = onClose).padding(horizontal = 4.dp), color = KazeChrome.Secondary, fontSize = 16.sp)
            }
            Text(state.connectedCameraDisplayName ?: "Pocket 3", fontSize = 11.sp, color = KazeChrome.Primary)
            Text(state.connectionDetail, fontSize = 9.sp, color = KazeChrome.Secondary, maxLines = 2)
            Text(
                "Disconnect",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(12.dp))
                    .background(KazeChrome.Accent)
                    .clickable(onClick = onDisconnect)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun StatusPill(label: String, error: Boolean, showSpinner: Boolean = false, modifier: Modifier) {
    Row(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).background(KazeChrome.Panel)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (showSpinner) OsmomoSpinner(size = 14.dp, strokeWidth = 2.dp)
        Text(
            label,
            color = if (error) Color(0xFFFF6B6B) else KazeChrome.Primary,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private val kazeDarkColorScheme @Composable get() = androidx.compose.material3.darkColorScheme(
    primary = KazeChrome.Accent, onPrimary = Color.White, secondary = KazeChrome.Secondary,
    onSecondary = Color.Black, surface = KazeChrome.Panel, onSurface = KazeChrome.Primary,
    background = Color.Black, onBackground = KazeChrome.Primary, error = Color(0xFFFF5252), onError = Color.White,
)
