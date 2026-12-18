package com.nickshulhin.osmomo

import android.Manifest
import android.app.AlertDialog
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.net.LinkProperties
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.graphics.Color
import android.util.Log
import android.util.Rational
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.ViewModelProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nickshulhin.osmomo.ui.publicsafe.KazeCameraActions
import com.nickshulhin.osmomo.ui.publicsafe.KazeCameraPresentation
import com.nickshulhin.osmomo.ui.publicsafe.KazeCameraScreen
import com.nickshulhin.osmomo.ui.publicsafe.KazeCameraUiState
import com.nickshulhin.osmomo.ui.publicsafe.KazeConnectionPhase
import com.nickshulhin.osmomo.ui.publicsafe.kazePreviewCaptureAspect
import com.nickshulhin.osmomo.osmosis.core.CameraFile
import com.nickshulhin.osmomo.input.release.AndroidGameControllerManager
import com.nickshulhin.osmomo.input.release.AndroidGameControllerState
import com.nickshulhin.osmomo.media.MediaLibraryActions
import com.nickshulhin.osmomo.media.MediaLibraryManager
import com.nickshulhin.osmomo.media.MediaLibraryScreen
import com.nickshulhin.osmomo.media.MediaLibraryUiState

class MainActivity : ComponentActivity(), Pocket3ConnectionManager.Listener {
    companion object {
        const val LOG_TAG = "Osmomo"
        private const val REQ_CONNECTION_PERMS = 2001
    }

    private val main = Handler(Looper.getMainLooper())

    private lateinit var pocketOwner: PocketSessionViewModel
    private val worker get() = pocketOwner.worker
    private val connection get() = pocketOwner.connection
    private val session get() = pocketOwner.session
    private var joystickMode = JoystickResponseMode.LINEAR
    private var kazeUiState by mutableStateOf(KazeCameraUiState())
    private var connectionPhase: KazeConnectionPhase
        get() = pocketOwner.connectionPhase
        set(value) { pocketOwner.connectionPhase = value }
    private var connectionDetail: String
        get() = pocketOwner.connectionDetail
        set(value) { pocketOwner.connectionDetail = value }
    private var joystickWasActive = false
    private lateinit var gameController: AndroidGameControllerManager
    private var gameControllerState by mutableStateOf(AndroidGameControllerState())
    private var manualInputOwner: ManualInputOwner? = null
    private var capturedCenter: GimbalTelemetry?
        get() = pocketOwner.capturedCenter
        set(value) { pocketOwner.capturedCenter = value }
    private var pairingDialog: AlertDialog? = null
    private var showingKazeUi = true
    private val pictureInPictureSupported by lazy {
        packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    private var pictureInPictureActive by mutableStateOf(false)
    private var lastPictureInPictureConfig: PictureInPictureConfig? = null
    private lateinit var mediaManager: MediaLibraryManager
    private var mediaLibraryOpen by mutableStateOf(false)
    private var mediaState by mutableStateOf(MediaLibraryUiState())
    private var mediaWasConnected = false

    private enum class ManualInputOwner { TOUCH, GAMEPAD }

    private data class PictureInPictureConfig(
        val automaticEnabled: Boolean,
        val eligible: Boolean,
        val aspectNumerator: Int,
        val aspectDenominator: Int,
    )

    private val telemetryUiTicker = object : Runnable {
        override fun run() {
            renderKazePresentation()
            main.postDelayed(this, 250)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pocketOwner = ViewModelProvider(this)[PocketSessionViewModel::class.java]
        pocketOwner.attach(this)
        mediaManager = MediaLibraryManager(applicationContext, ::appendLog, object : MediaLibraryManager.Listener {
            override fun onMediaLoading() {
                mediaState = mediaState.copy(loading = true, loadingMore = false, error = null, status = "Opening camera library…")
            }

            override fun onMediaFiles(files: List<CameraFile>, append: Boolean, moreAvailable: Boolean) {
                val merged = if (append) {
                    (mediaState.files + files).distinctBy { it.path }
                } else files
                mediaState = mediaState.copy(
                    loading = false,
                    loadingMore = false,
                    files = merged,
                    moreAvailable = moreAvailable,
                    error = null,
                )
            }

            override fun onMediaStatus(message: String) {
                mediaState = mediaState.copy(status = message)
            }

            override fun onMediaError(message: String) {
                mediaState = mediaState.copy(
                    loading = false,
                    loadingMore = false,
                    error = message,
                    status = message,
                )
            }

            override fun onMediaDeleted(paths: Set<String>, status: Int) {
                if (status == 0 && paths.isNotEmpty()) {
                    mediaState = mediaState.copy(files = mediaState.files.filterNot { it.path in paths })
                }
            }

            override fun onMediaDownloadState(active: Boolean, message: String, progress: Float?) {
                mediaState = mediaState.copy(
                    downloading = active,
                    downloadMessage = message,
                    downloadProgress = progress,
                )
            }

            override fun onMediaDownloadComplete(saved: Int, skipped: Int, failed: Int) {
                mediaState = mediaState.copy(
                    status = "Download complete: $saved saved, $skipped skipped, $failed failed",
                    downloadMessage = "",
                )
            }
        })
        pictureInPictureActive = isInPictureInPictureMode
        gameController = AndroidGameControllerManager(
            context = this,
            responseModeProvider = { joystickMode },
            onJoystick = ::onGamepadJoystickChanged,
            onRecenter = ::recenter,
            onNeutral = ::neutral,
            onCaptureCenter = ::captureCenter,
            onSmoothReturn = ::smoothRecenter,
            onLog = ::appendLog,
        ).also { manager ->
            manager.onStateChanged = { state -> gameControllerState = state }
            manager.start()
        }
        showKazeUi()
        setStatus(connectionDetail)
        appendLog(
            if (savedInstanceState == null) "Activity created; Pocket session owner attached"
            else "Activity recreated/configuration changed; Pocket session retained"
        )
        appendLog("Osmomo started")
        main.post(telemetryUiTicker)
    }

    private fun showKazeUi() {
        showingKazeUi = true
        if (!pictureInPictureActive) configureKazeWindow()
        setContent {
            BackHandler(enabled = mediaLibraryOpen) { closeMediaLibrary() }
            if (mediaLibraryOpen) {
                MediaLibraryScreen(
                    state = mediaState,
                    loadThumbnail = mediaManager::loadThumbnail,
                    loadFullImage = mediaManager::loadFullImage,
                    videoUrl = mediaManager::fullImageUrl,
                    actions = MediaLibraryActions(
                        onClose = ::closeMediaLibrary,
                        onRefresh = { mediaManager.refresh() },
                        onLoadMore = {
                            mediaState = mediaState.copy(loadingMore = true)
                            mediaManager.loadMore()
                        },
                        onDownload = { files -> mediaManager.downloadFiles(files) },
                        onDelete = { files -> mediaManager.deleteFiles(files) },
                    ),
                )
            } else {
                KazeCameraScreen(
                    state = kazeUiState,
                    videoOutput = session.videoOutput,
                    isPictureInPictureMode = pictureInPictureActive,
                    actions = KazeCameraActions(
                        onConnect = ::ensurePermissionsAndConnect,
                        onDisconnect = ::disconnectFromPocket,
                        onOpenMediaLibrary = ::openMediaLibrary,
                        onRecordToggle = {
                            session.cameraState().recording?.let { session.camera.setRecording(!it) }
                        },
                        onShootPhoto = {
                            session.camera.shootPhoto()
                            setStatus("Photo captured")
                        },
                        onSelfieForward = {
                            runCatching { session.toggleSelfieForward() }
                                .onSuccess { setStatus("Camera flip requested") }
                                .onFailure { setStatus("Flip failed: ${it.message}") }
                        },
                        onJoystick = ::onJoystickChanged,
                        onSetShootingMode = { mode ->
                            session.camera.setShootingMode(mode)
                            setStatus("Switching to ${mode.displayName}…")
                        },
                        onSetZoom = { factor ->
                            runCatching { session.camera.setZoom(factor) }
                                .onSuccess { setStatus("Zoom %.1fx".format(factor)) }
                                .onFailure { setStatus("Zoom failed: ${it.message}") }
                        },
                        onSetVideoFormat = { resolution, frameRate ->
                            session.camera.setVideoFormat(resolution, frameRate)
                            setStatus("Quality ${resolution.displayName} ${frameRate.displayName}")
                        },
                    ),
                )
            }
        }
        updatePictureInPictureParams(force = true)
    }

    private fun openMediaLibrary() {
        if (!session.connected || mediaLibraryOpen) return
        mediaWasConnected = true
        mediaLibraryOpen = true
        mediaState = MediaLibraryUiState(loading = true, status = "Reconnecting for camera library…")
        updatePictureInPictureParams(force = true)
        appendLog("Media Library: closing live session and opening fresh camera connection")
        worker.execute {
            session.disconnect()
            main.post {
                if (!mediaLibraryOpen) return@post
                // Release and rejoin the camera AP so the camera drops the live UDP session before
                // the media session handshakes and enters playback.
                connection.start()
            }
        }
    }

    private fun closeMediaLibrary() {
        if (!mediaLibraryOpen) return
        mediaLibraryOpen = false
        mediaState = MediaLibraryUiState()
        appendLog("Media Library: closing media session")
        mediaManager.close {
            if (mediaWasConnected) {
                reconnectAfterMediaLibrary()
            }
        }
    }

    private fun reconnectAfterMediaLibrary() {
        mediaWasConnected = false
        connectionPhase = KazeConnectionPhase.CONNECTING
        setStatus("Reopening camera session…")
        appendLog("Media Library: reopening fresh camera connection for live preview")
        connection.start()
    }

    private fun pictureInPictureConfig(): PictureInPictureConfig {
        val aspect = kazePreviewCaptureAspect(kazeUiState.sensorAspectRatio, kazeUiState.selectedResolution)
        val (numerator, denominator) = when {
            aspect < 0.8f -> 9 to 16
            aspect < 1.2f -> 1 to 1
            else -> 16 to 9
        }
        val video = session.videoOutput.state()
        val eligible = pictureInPictureSupported &&
            showingKazeUi &&
            !mediaLibraryOpen &&
            session.connected &&
            video.status == Pocket3VideoStatus.DECODING &&
            video.renderedFrames > 0
        return PictureInPictureConfig(
            automaticEnabled = true,
            eligible = eligible,
            aspectNumerator = numerator,
            aspectDenominator = denominator,
        )
    }

    private fun buildPictureInPictureParams(config: PictureInPictureConfig): PictureInPictureParams {
        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(config.aspectNumerator, config.aspectDenominator))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(config.automaticEnabled && config.eligible)
            builder.setSeamlessResizeEnabled(true)
        }
        return builder.build()
    }

    private fun updatePictureInPictureParams(force: Boolean = false) {
        if (!pictureInPictureSupported) return
        val config = pictureInPictureConfig()
        if (!force && config == lastPictureInPictureConfig) return
        setPictureInPictureParams(buildPictureInPictureParams(config))
        if (config != lastPictureInPictureConfig) {
            appendLog(
                "PiP: params automatic=${config.automaticEnabled} eligible=${config.eligible} " +
                    "aspect=${config.aspectNumerator}:${config.aspectDenominator}"
            )
        }
        lastPictureInPictureConfig = config
    }

    private fun shouldEnterPictureInPicture(): Boolean {
        val config = pictureInPictureConfig()
        return config.automaticEnabled && config.eligible
    }

    private fun configureKazeWindow() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.BLACK
        window.isStatusBarContrastEnforced = false
        window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
        }
    }

    // ---- Connection ---------------------------------------------------------------------------

    private fun requiredPermissions(): Array<String> {
        val out = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 31) {
            out += Manifest.permission.BLUETOOTH_SCAN
            out += Manifest.permission.BLUETOOTH_CONNECT
        } else {
            out += Manifest.permission.ACCESS_FINE_LOCATION
        }
        if (Build.VERSION.SDK_INT >= 33) {
            out += Manifest.permission.NEARBY_WIFI_DEVICES
        }
        return out.toTypedArray()
    }

    private fun ensurePermissionsAndConnect() {
        val missing = requiredPermissions().filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            appendLog("Requesting Android Bluetooth/Wi-Fi permissions")
            requestPermissions(missing.toTypedArray(), REQ_CONNECTION_PERMS)
            return
        }
        startConnection()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQ_CONNECTION_PERMS) return
        if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) {
            startConnection()
        } else {
            appendLog("Connection permission denied")
            setStatus("Bluetooth/Wi-Fi permission required")
        }
    }

    private fun startConnection() {
        connectionPhase = KazeConnectionPhase.CONNECTING
        capturedCenter = null
        pairingDialog?.dismiss()
        pairingDialog = null
        setStatus("Resetting previous session …")

        // Close the old UDP socket before releasing/rebinding Android's process network.
        worker.execute {
            session.disconnect()
            main.post { connection.start() }
        }
    }

    override fun onConnectionLog(message: String) = appendLog(message)

    override fun onConnectionState(message: String) = setStatus(message)

    override fun onPairingApprovalRequired() {
        if (isFinishing || isDestroyed) return
        pairingDialog?.dismiss()
        pairingDialog = AlertDialog.Builder(this)
            .setTitle("Approve Pocket 3 pairing")
            .setMessage("Look at the Pocket 3 screen and approve the connection request. The app will continue automatically.")
            .setPositiveButton("OK", null)
            .show()
        setStatus("Approve pairing on the Pocket 3 screen")
    }

    override fun onPocket3Network(network: Network, link: LinkProperties?) {
        appendLog("Connection manager handed the bound Pocket 3 Wi-Fi network to session")
        if (mediaLibraryOpen) {
            connectionPhase = KazeConnectionPhase.CONNECTED
            main.post {
                if (mediaLibraryOpen) mediaManager.open()
            }
            return
        }
        worker.execute {
            val ok = runCatching { session.connect() }
                .onFailure { appendLog("DATALINK ERROR: ${it.message}") }
                .getOrDefault(false)
            main.post {
                connectionPhase = if (ok) KazeConnectionPhase.CONNECTED else KazeConnectionPhase.DISCONNECTED
                setStatus(if (ok) "Connected — live preview + controls ready" else "Wi-Fi joined, but gimbal datalink failed")
            }
        }
    }

    private fun disconnectFromPocket() {
        appendLog("Explicit disconnect requested")
        if (mediaLibraryOpen) {
            mediaLibraryOpen = false
            mediaState = MediaLibraryUiState()
            mediaWasConnected = false
            mediaManager.close { }
        }
        connectionPhase = KazeConnectionPhase.DISCONNECTING
        renderKazePresentation()
        setStatus("Disconnecting safely …")
        worker.execute {
            session.disconnect()
            main.post {
                connection.teardown()
                connectionPhase = KazeConnectionPhase.DISCONNECTED
                setStatus("Disconnected")
            }
        }
    }

    override fun onPocket3NetworkLost() {
        connectionPhase = KazeConnectionPhase.DISCONNECTED
        if (mediaLibraryOpen) {
            mediaLibraryOpen = false
            mediaState = MediaLibraryUiState()
            mediaWasConnected = false
            mediaManager.close { }
        }
        appendLog("WiFi: network-loss callback reached app; stopping gimbal session")
        setStatus("Pocket 3 Wi-Fi lost")
        worker.execute { session.disconnect() }
    }

    override fun onConnectionFailed(message: String) {
        main.post {
            connectionPhase = KazeConnectionPhase.DISCONNECTED
            if (mediaLibraryOpen) {
                mediaState = mediaState.copy(
                    loading = false,
                    loadingMore = false,
                    error = message,
                    status = message,
                )
            }
            renderKazePresentation()
        }
    }

    // ---- Controls -----------------------------------------------------------------------------

    private fun onJoystickChanged(pitch: Int, yaw: Int, active: Boolean) {
        if (!session.connected) return

        if (active) {
            manualInputOwner = ManualInputOwner.TOUCH
            session.setJoystick(pitch, yaw)
            if (!joystickWasActive) {
                joystickWasActive = true
                appendLog("Virtual joystick engaged")
            }
            setStatus("Joystick active")
        } else {
            val ownedControl = manualInputOwner == ManualInputOwner.TOUCH
            if (ownedControl) {
                session.releaseJoystick()
                manualInputOwner = null
            }
            if (joystickWasActive) {
                appendLog(if (ownedControl) "Virtual joystick released -> neutral" else "Virtual joystick released; newer manual source retains control")
            }
            joystickWasActive = false
            setStatus(if (ownedControl) "Joystick released — neutral" else "Touch released — other manual input remains active")
        }
    }

    private fun onGamepadJoystickChanged(pitch: Int, yaw: Int, active: Boolean) {
        if (!session.connected) return
        if (active) {
            manualInputOwner = ManualInputOwner.GAMEPAD
            session.setJoystick(pitch, yaw)
            setStatus("Gamepad active")
        } else if (manualInputOwner == ManualInputOwner.GAMEPAD) {
            session.releaseJoystick()
            manualInputOwner = null
            setStatus("Gamepad released — neutral")
        }
    }

    private fun recenter() {
        session.releaseJoystick()
        joystickWasActive = false
        setStatus("RECENTER requested …")
        runCatching { session.recenter() }
            .onFailure {
                appendLog("RECENTER ERROR: ${it.message}")
                setStatus("RECENTER failed")
            }
    }

    private fun smoothRecenter() {
        session.releaseJoystick()
        joystickWasActive = false
        val c = capturedCenter
        if (c == null) {
            appendLog("SMOOTH RECENTER ERROR: capture the RECENTER position first")
            setStatus("Capture center before smooth recenter")
            return
        }
        setStatus("Smooth recenter running using captured center …")
        runCatching { session.smoothRecenter(c.pitchDeg, c.yawContinuousDeg) }
            .onFailure {
                appendLog("SMOOTH RECENTER ERROR: ${it.message}")
                setStatus("Smooth recenter could not start")
            }
    }

    private fun captureCenter() {
        val center = session.averageRecentTelemetry(800L)
        if (center == null) {
            appendLog("CENTER CAPTURE FAILED: no fresh 04/05 samples in the last 0.8 sec")
            setStatus("No fresh 04/05 telemetry to capture")
            return
        }
        capturedCenter = center
        appendLog(
            "CENTER CAPTURED from recent 04/05: pitch=${fmt(center.pitchDeg)}° " +
                "roll=${fmt(center.rollDeg)}° yaw=${fmt(center.yawDeg)}° " +
                "Ycont=${fmt(center.yawContinuousDeg)}°"
        )
        setStatus("Measured center captured")
    }

    private fun neutral() {
        if (::gameController.isInitialized) gameController.releaseActiveControl("neutral requested")
        manualInputOwner = null
        runCatching { session.neutral() }
            .onFailure { appendLog("NEUTRAL ERROR: ${it.message}") }
        joystickWasActive = false
        setStatus("Neutral / stop requested")
    }

    private fun evLabel(thirdStops: Int): String = "%+.1f EV".format(thirdStops / 3.0)

    private fun whiteBalanceLabel(value: Pocket3WhiteBalance): String = when (value) {
        Pocket3WhiteBalance.Auto -> "Auto"
        is Pocket3WhiteBalance.CustomKelvin -> "${value.kelvin}K"
    }

    private fun renderKazePresentation() {
        kazeUiState = KazeCameraPresentation.create(
            connectionPhase = connectionPhase,
            connectionDetail = connectionDetail,
            camera = session.cameraState(),
            video = session.videoOutput.state(),
            joystickMode = joystickMode,
            connectedCameraDisplayName = "Pocket 3",
            gimbalLocked = session.isGimbalLocked(),
        )
        updatePictureInPictureParams()
    }

    private fun setStatus(s: String) {
        main.post {
            connectionDetail = s
            renderKazePresentation()
        }
    }

    private fun appendLog(message: String) {
        Log.i(LOG_TAG, message)
    }

    private fun fmt(v: Double): String = "%+.1f".format(v)

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (::gameController.isInitialized && gameController.handleMotionEvent(event)) return true
        return super.dispatchGenericMotionEvent(event)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (::gameController.isInitialized && gameController.handleKeyEvent(event)) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onResume() {
        super.onResume()
        pictureInPictureActive = isInPictureInPictureMode
        if (showingKazeUi && !pictureInPictureActive) configureKazeWindow()
        updatePictureInPictureParams(force = true)
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Android 12+ uses the system's smoother auto-enter transition. Older supported
        // releases still need the explicit user-leave fallback.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S &&
            !isInPictureInPictureMode &&
            shouldEnterPictureInPicture()
        ) {
            val config = pictureInPictureConfig()
            val entered = enterPictureInPictureMode(buildPictureInPictureParams(config))
            appendLog("PiP: explicit auto-enter requested; entered=$entered")
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pictureInPictureActive = isInPictureInPictureMode
        appendLog("PiP: ${if (isInPictureInPictureMode) "entered" else "exited"}")
        if (!isInPictureInPictureMode && showingKazeUi) configureKazeWindow()
        updatePictureInPictureParams(force = true)
    }

    override fun onPause() {
        if (::gameController.isInitialized) gameController.releaseActiveControl("activity paused")
        if (manualInputOwner == ManualInputOwner.GAMEPAD) manualInputOwner = null
        appendLog("Activity onPause; Pocket session retained")
        super.onPause()
    }

    override fun onStop() {
        appendLog("Activity onStop; Pocket session retained")
        super.onStop()
    }

    override fun onDestroy() {
        appendLog("Activity onDestroy; changingConfiguration=$isChangingConfigurations finishing=$isFinishing")
        main.removeCallbacks(telemetryUiTicker)
        pairingDialog?.dismiss()
        pairingDialog = null
        if (::gameController.isInitialized) gameController.stop()
        if (::mediaManager.isInitialized) mediaManager.close { }
        pocketOwner.detach(this)
        super.onDestroy()
    }
}
