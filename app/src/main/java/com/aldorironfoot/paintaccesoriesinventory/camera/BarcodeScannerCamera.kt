package com.aldorironfoot.paintaccesoriesinventory.camera

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.util.concurrent.Executors

/**
 * How many times opening the hidden lens is attempted before giving up on it.
 *
 * Generous on purpose. On this class of hardware the lenses share a resource budget -- opening the
 * macro camera while the main one is still held fails with "Too many users" -- and releasing a
 * camera is asynchronous, so a switch between backends legitimately needs a moment before the new
 * one can open. Giving up early would drop the user onto the main lens for the rest of the session.
 */
private const val CAMERA2_OPEN_ATTEMPTS = 6

private const val CAMERA2_RETRY_DELAY_MS = 500L

/**
 * How long the "reading the barcode" message stays up after detection lapses.
 *
 * A marginal symbol is detected only intermittently, so the underlying flag flickers frame to frame.
 * Without this the message would strobe -- worse than not showing it -- and in the fast case it would
 * flash too briefly to read at all.
 */
private const val MIN_CONFIRMING_VISIBLE_MS = 700L

/**
 * Observable camera state the hosting screen needs in order to draw its controls: whether a torch is
 * available, the current zoom, which lens is in use, and whether another lens can be switched to.
 *
 * Created with [rememberBarcodeScannerState] and filled in by [BarcodeScannerCamera].
 */
internal class BarcodeScannerState {
    internal var handle: ScannerCameraHandle? by mutableStateOf(null)

    /** Both lenses the user can switch between, once resolved. */
    internal var choices: ScannerLensChoices? by mutableStateOf(null)

    /** The lens currently requested. Changing it restarts the camera on the other lens. */
    internal var selectedLens: ScannerLens? by mutableStateOf(null)

    var torchEnabled: Boolean by mutableStateOf(false)
        private set

    var zoomRatio: Float by mutableFloatStateOf(1f)
        private set

    /**
     * True once focus assist has cycled for a while without decoding anything.
     *
     * Worth surfacing because the likely cause is physical rather than software: the item is being
     * held nearer than the lens can focus.
     */
    var scanStalled: Boolean by mutableStateOf(false)
        internal set

    /**
     * True while a barcode has been read once and is waiting on a second, matching read. Surfaced so
     * the user can tell "working on it" apart from "seeing nothing".
     */
    var isConfirming: Boolean by mutableStateOf(false)
        internal set

    /** The lens actually running, which is what the debug readout should show. */
    val lens: ScannerLens? get() = handle?.lens

    val isReady: Boolean get() = handle != null

    val hasTorch: Boolean get() = handle?.hasTorch == true

    /** True when there is a second lens worth offering a switch to. */
    val canSwitchLens: Boolean get() = choices?.canToggle == true

    /** True when the closest-focusing lens is the one in use. */
    val isUsingMacroLens: Boolean get() = choices?.macro == selectedLens

    private val maxZoomRatio: Float get() = handle?.maxZoomRatio ?: 1f
    private val minZoomRatio: Float get() = handle?.minZoomRatio ?: 1f

    /** True when the lens offers enough zoom range to be worth exposing a control for. */
    val canZoom: Boolean get() = maxZoomRatio > minZoomRatio * 1.1f

    fun toggleTorch() {
        val camera = handle ?: return
        val next = !torchEnabled
        torchEnabled = next
        camera.setTorch(next)
    }

    /** Switches between the closest-focusing lens and the ordinary main one. */
    fun toggleLens() {
        val options = choices ?: return
        val main = options.main ?: return
        selectedLens = if (selectedLens == options.macro) main else options.macro
    }

    /** Multiplies the current zoom by [factor], clamped to what the lens supports. */
    fun scaleZoom(factor: Float) = setZoom(zoomRatio * factor)

    fun setZoom(ratio: Float) {
        val camera = handle ?: return
        val clamped = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        zoomRatio = clamped
        camera.setZoomRatio(clamped)
    }

    /** Called whenever a camera stops, so stale controls don't linger across a lens switch. */
    internal fun onCameraStopped() {
        handle = null
        torchEnabled = false
        zoomRatio = 1f
        scanStalled = false
        isConfirming = false
    }
}

@Composable
internal fun rememberBarcodeScannerState(): BarcodeScannerState = remember { BarcodeScannerState() }

/**
 * Camera preview wired up for reading barcodes at close range.
 *
 * Picks the closest-focusing back lens the device has, which on many phones is a dedicated macro
 * module the vendor leaves out of the public camera list. When that is the case the preview runs on
 * raw Camera2, because CameraX cannot bind a camera it cannot enumerate; otherwise it runs on
 * CameraX, which handles far more device quirks and is the better default wherever it can see the
 * lens we want. Either way the same decoder, focus assist and controls apply -- see
 * [ScannerCameraHandle].
 *
 * Pinch to zoom and tap to focus are handled here, over the preview.
 */
@Composable
internal fun BarcodeScannerCamera(
    state: BarcodeScannerState,
    scanningEnabled: Boolean,
    onBarcodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    onFocusTap: (Offset) -> Unit = {}
) {
    val context = LocalContext.current
    val scanner = remember { buildBarcodeScanner() }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }

    // The decoder outlives every recomposition, so it reads these through rememberUpdatedState
    // rather than capturing the values it was created with.
    val scanningEnabledState = rememberUpdatedState(scanningEnabled)
    val onBarcodeScannedState = rememberUpdatedState(onBarcodeScanned)

    var focusController by remember { mutableStateOf<ScannerFocusController?>(null) }

    // Raw detection flag from the decoder, debounced into state.isConfirming below.
    var rawConfirming by remember { mutableStateOf(false) }

    // Bumped on every accepted barcode and every tap, restarting the focus assist loop so the next
    // item held up to the camera isn't met with a stale mid-sweep focus position.
    var assistGeneration by remember { mutableIntStateOf(0) }
    // How long the assist loop waits before intervening. Longer after a tap, so a deliberate
    // tap-to-focus isn't immediately overridden by the sweep.
    var assistInitialDelayMs by remember { mutableLongStateOf(IDLE_BEFORE_ASSIST_MS) }

    val decoder = remember {
        BarcodeDecoder(
            scanner = scanner,
            scanningEnabled = { scanningEnabledState.value },
            onBarcodeAccepted = { barcode ->
                // Hop to the main thread: this fires on a camera thread but touches Compose state.
                mainExecutor.execute {
                    assistInitialDelayMs = IDLE_BEFORE_ASSIST_MS
                    assistGeneration++
                    onBarcodeScannedState.value(barcode)
                }
            },
            onConfirmingChanged = { confirming ->
                mainExecutor.execute { rawConfirming = confirming }
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { scanner.close() }
    }

    // Resolve the available lenses once, then default to the closest-focusing one.
    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val provider = try {
                cameraProviderFuture.get()
            } catch (exc: Exception) {
                Log.e(TAG, "Camera provider unavailable", exc)
                return@addListener
            }
            val resolved = resolveScannerLenses(context, provider)
            if (resolved == null) {
                Log.e(TAG, "No back-facing camera available")
                return@addListener
            }
            state.choices = resolved
            state.selectedLens = resolved.macro
        }, mainExecutor)
    }

    val selected = state.selectedLens

    Box(modifier = modifier) {
        when (selected?.access) {
            null -> Unit

            LensAccess.CAMERA_X -> CameraXScannerPreview(
                lens = selected,
                decoder = decoder,
                onHandle = { state.handle = it },
                onStopped = { state.onCameraStopped() }
            )

            LensAccess.CAMERA2_DIRECT -> Camera2ScannerPreview(
                lens = selected,
                decoder = decoder,
                onHandle = { state.handle = it },
                onStopped = { state.onCameraStopped() },
                onUnavailable = {
                    // The lens looked reachable from its characteristics but wouldn't actually open
                    // or stream. Drop to the ordinary CameraX lens rather than showing a dead
                    // preview -- this is the safety net for devices that merely *look* like this one.
                    //
                    // The lens choices are deliberately left intact: the commonest cause is another
                    // client still releasing the camera, which is transient, so the toggle has to
                    // stay available for the user to go back to macro.
                    Log.w(TAG, "Hidden lens ${selected.describe()} unusable; falling back to CameraX")
                    state.choices?.main?.let { state.selectedLens = it }
                }
            )
        }

        // Gestures sit on a sibling overlay so Compose owns the whole touch stream, rather than the
        // preview View intercepting part of it.
        Box(
            modifier = Modifier
                .fillMaxSize()
                // Two separate detectors: a pinch needs two pointers and a tap needs one, so they
                // never contend for the same event stream.
                .pointerInput(state) {
                    detectTransformGestures(panZoomLock = true) { _, _, zoom, _ ->
                        if (zoom != 1f) state.scaleZoom(zoom)
                    }
                }
                .pointerInput(focusController) {
                    detectTapGestures { offset ->
                        val controller = focusController ?: return@detectTapGestures
                        if (size.width <= 0 || size.height <= 0) return@detectTapGestures
                        // A tap means "this one, now": focus exactly where the user pointed, and give
                        // that symbol longer to confirm itself. Confirmation is not waived -- a
                        // single frame is demonstrably not trustworthy enough to write to stock.
                        controller.focusAt(offset.x / size.width, offset.y / size.height)
                        decoder.boostConfirmationWindow()
                        onFocusTap(offset)
                        assistInitialDelayMs = TAP_AUTO_CANCEL_SECONDS * 1_000
                        assistGeneration++
                    }
                }
        )
    }

    // Show the "reading" message immediately, but let it linger briefly once detection lapses so a
    // barcode that decodes intermittently doesn't make it strobe.
    LaunchedEffect(rawConfirming) {
        if (rawConfirming) {
            state.isConfirming = true
        } else {
            delay(MIN_CONFIRMING_VISIBLE_MS)
            state.isConfirming = false
        }
    }

    // Rebuild the focus controller whenever the running camera changes.
    val handle = state.handle
    LaunchedEffect(handle) {
        focusController = handle?.let { ScannerFocusController(it) }
    }

    // Focus assist. Restarts whenever a barcode is accepted, the user taps, or scanning is paused.
    LaunchedEffect(focusController, scanningEnabled, assistGeneration) {
        val controller = focusController ?: return@LaunchedEffect
        controller.reset()
        state.scanStalled = false
        if (!scanningEnabled) return@LaunchedEffect

        // Give the camera's own continuous autofocus first crack -- when it works it is faster and
        // smoother than anything below, and for a barcode held at a workable distance it usually
        // does, in which case the assist below never touches the lens at all.
        delay(assistInitialDelayMs)

        var unfocusedPolls = 0
        var cyclesRun = 0
        while (true) {
            // Resting: just watch autofocus. Issuing no camera commands here is the whole point --
            // sweeping focus distances breathes the image, and doing that while the scene is already
            // sharp is what made the preview appear to pulse.
            if (controller.focusState == FocusState.FOCUSED || controller.focusState == FocusState.SCANNING) {
                unfocusedPolls = 0
                cyclesRun = 0
                state.scanStalled = false
            } else {
                unfocusedPolls++
            }
            if (unfocusedPolls < UNFOCUSED_POLLS_BEFORE_ASSIST) {
                delay(FOCUS_POLL_MS)
                continue
            }

            // Autofocus has given up, so intervene: one nudge plus a walk across the lens's near
            // range, then hand control back and go quiet again rather than sweeping indefinitely.
            unfocusedPolls = 0
            Log.i(TAG, "Focus assist engaging (autofocus reported ${controller.focusState})")
            for (step in 0 until controller.assistStepCount) {
                controller.assistStep(step)
                delay(ASSIST_STEP_HOLD_MS)
            }
            controller.reset()
            cyclesRun++
            // Two full sweeps have covered the lens's whole near range without a decode, so the
            // barcode is very likely outside it rather than merely mis-focused.
            if (cyclesRun >= 2) state.scanStalled = true
            delay(FOCUS_POLL_MS)
        }
    }
}

/** Preview and analysis running on CameraX -- the default path wherever it can see the lens. */
@OptIn(ExperimentalCamera2Interop::class)
@Composable
private fun CameraXScannerPreview(
    lens: ScannerLens,
    decoder: BarcodeDecoder,
    onHandle: (ScannerCameraHandle) -> Unit,
    onStopped: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember { PreviewView(context) }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val analyzer = remember(decoder) { CameraXBarcodeAnalyzer(decoder) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val afStateTracker = remember { AfStateTracker() }

    AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

    DisposableEffect(lens) {
        Log.i(TAG, "CameraX preview starting for ${lens.describe()}")
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val provider = try {
                cameraProviderFuture.get()
            } catch (exc: Exception) {
                Log.e(TAG, "Camera provider unavailable", exc)
                return@addListener
            }

            // Binding a specific camera ID or physical sub-camera can fail: CameraX only validates an
            // unusual combination when you actually try it. Falling back to the plain default back
            // camera keeps scanning working rather than leaving a dead preview.
            val bound = bindCameraX(provider, lifecycleOwner, previewView, lens, analysisExecutor, analyzer, afStateTracker)
                ?: run {
                    Log.w(TAG, "Binding ${lens.describe()} failed; falling back to the default back camera")
                    bindCameraX(
                        provider, lifecycleOwner, previewView, lens, analysisExecutor, analyzer, afStateTracker,
                        useDefaultSelector = true
                    )
                }
                ?: return@addListener

            onHandle(CameraXScannerHandle(bound.first, previewView, bound.second, afStateTracker))
        }, mainExecutor)

        onDispose {
            ProcessCameraProvider.getInstance(context).let { future ->
                try {
                    future.get().unbindAll()
                } catch (exc: Exception) {
                    Log.w(TAG, "Could not unbind CameraX use cases", exc)
                }
            }
            analysisExecutor.shutdown()
            onStopped()
        }
    }
}

/**
 * Preview and analysis running on raw Camera2, used only to reach a lens CameraX cannot enumerate.
 */
@Composable
private fun Camera2ScannerPreview(
    lens: ScannerLens,
    decoder: BarcodeDecoder,
    onHandle: (ScannerCameraHandle) -> Unit,
    onStopped: () -> Unit,
    onUnavailable: () -> Unit
) {
    val context = LocalContext.current
    val textureView = remember { TextureView(context) }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val retryHandler = remember { Handler(Looper.getMainLooper()) }
    val onUnavailableState = rememberUpdatedState(onUnavailable)
    val onHandleState = rememberUpdatedState(onHandle)

    // Opening a camera the instant another client has released it often fails once and then works.
    // Re-keying the effect on this restarts the whole session cleanly rather than trying to patch up
    // a half-open one.
    var attempt by remember(lens) { mutableIntStateOf(0) }

    AndroidView(factory = { textureView }, modifier = Modifier.fillMaxSize())

    DisposableEffect(lens, attempt) {
        Log.i(TAG, "Camera2 preview starting for ${lens.describe()} (attempt ${attempt + 1})")
        var session: Camera2ScannerSession? = null

        fun onSessionFailed() {
            if (attempt < CAMERA2_OPEN_ATTEMPTS - 1) {
                Log.w(TAG, "Camera2 attempt ${attempt + 1} on ${lens.describe()} failed; retrying")
                retryHandler.postDelayed({ attempt++ }, CAMERA2_RETRY_DELAY_MS)
            } else {
                onUnavailableState.value()
            }
        }

        fun startSession() {
            session = Camera2ScannerSession(
                context = context,
                lens = lens,
                textureView = textureView,
                decoder = decoder,
                displayRotationDegrees = { textureView.display.rotationDegrees() },
                onReady = { handle -> mainExecutor.execute { onHandleState.value(handle) } },
                onFailed = { mainExecutor.execute { onSessionFailed() } }
            ).also { it.start() }
        }

        // The preview transform depends on the view's measured size, which can change after the
        // session starts (and is not final when the surface first becomes available), so re-apply it
        // on every layout pass rather than only once.
        val layoutListener = android.view.View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            session?.updatePreviewTransform()
        }
        textureView.addOnLayoutChangeListener(layoutListener)

        // The camera can only be configured once the SurfaceTexture exists.
        if (textureView.isAvailable) {
            startSession()
        } else {
            textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    startSession()
                }

                override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                    session?.updatePreviewTransform()
                }

                override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean = true

                override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) = Unit
            }
        }

        onDispose {
            retryHandler.removeCallbacksAndMessages(null)
            textureView.removeOnLayoutChangeListener(layoutListener)
            session?.close()
            session = null
            textureView.surfaceTextureListener = null
            onStopped()
        }
    }
}

/**
 * Builds and binds the CameraX preview and analysis use cases for [lens]. Returns the bound camera
 * and the lens it ended up on, or null if binding threw.
 */
@OptIn(ExperimentalCamera2Interop::class)
private fun bindCameraX(
    cameraProvider: ProcessCameraProvider,
    lifecycleOwner: LifecycleOwner,
    previewView: PreviewView,
    lens: ScannerLens,
    analysisExecutor: java.util.concurrent.Executor,
    analyzer: androidx.camera.core.ImageAnalysis.Analyzer,
    afStateTracker: AfStateTracker,
    useDefaultSelector: Boolean = false
): Pair<androidx.camera.core.Camera, ScannerLens>? {
    val cameraSelector = if (useDefaultSelector) {
        CameraSelector.DEFAULT_BACK_CAMERA
    } else {
        CameraSelector.Builder()
            .requireLensFacing(CameraSelector.LENS_FACING_BACK)
            .addCameraFilter { cameraInfos ->
                cameraInfos.filter { info ->
                    Camera2CameraInfo.from(info).cameraId == lens.logicalCameraId
                }.toMutableList()
            }
            .build()
    }

    val physicalCameraId = if (useDefaultSelector) null else lens.physicalCameraId
    val preview = buildPreview(previewView, physicalCameraId, afStateTracker)
    val imageAnalysis = buildImageAnalysis(physicalCameraId).also { it.setAnalyzer(analysisExecutor, analyzer) }

    return try {
        cameraProvider.unbindAll()
        val camera = cameraProvider.bindToLifecycle(lifecycleOwner, cameraSelector, preview, imageAnalysis)
        Log.i(
            TAG,
            "Bound CameraX to ${lens.describe()}" +
                (if (useDefaultSelector) " (default-selector fallback)" else "") +
                ", analysis resolution=${imageAnalysis.resolutionInfo?.resolution}"
        )
        camera to if (useDefaultSelector) lens.copy(physicalCameraId = null) else lens
    } catch (exc: Exception) {
        Log.e(TAG, "Use case binding failed for ${lens.describe()}", exc)
        null
    }
}

/** Display rotation as clockwise degrees, for the sensor-orientation maths. */
private fun android.view.Display?.rotationDegrees(): Int = when (this?.rotation) {
    Surface.ROTATION_90 -> 90
    Surface.ROTATION_180 -> 180
    Surface.ROTATION_270 -> 270
    else -> 0
}
