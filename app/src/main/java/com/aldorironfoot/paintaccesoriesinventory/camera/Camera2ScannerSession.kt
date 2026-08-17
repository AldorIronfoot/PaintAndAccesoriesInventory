package com.aldorironfoot.paintaccesoriesinventory.camera

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.params.MeteringRectangle
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Size
import android.view.Surface
import android.view.TextureView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Analysis sizes tried in order. The first is the sweet spot for barcode work (see
 * [ANALYSIS_TARGET_RESOLUTION] in CameraUseCases); the rest are progressively safer fallbacks for
 * devices that refuse to configure a preview plus a large YUV stream together. Only guaranteed
 * combinations survive on LIMITED-level hardware, and there is no way to know which without asking.
 */
private val ANALYSIS_SIZE_PREFERENCES = listOf(
    Size(2560, 1440),
    Size(1920, 1080),
    Size(1280, 720)
)

/** Preview stream stays modest: it is only ever shown on screen, never decoded. */
private val MAX_PREVIEW_SIZE = Size(1920, 1080)

/**
 * Runs the barcode scanner directly on Camera2, which is the only way to reach a lens the vendor has
 * left out of `getCameraIdList()`.
 *
 * This exists because CameraX -- which handles every other device fine -- builds its camera list
 * from that same public list and offers no supported way to add an ID to it. On phones whose macro
 * module is hidden, going through Camera2 is the difference between a 10cm and a 3cm minimum focus
 * distance, which is exactly the range small product barcodes get held at.
 *
 * Everything is driven from a dedicated background thread. [start] is safe to call once; call
 * [close] to release the camera.
 */
internal class Camera2ScannerSession(
    private val context: Context,
    override val lens: ScannerLens,
    private val textureView: TextureView,
    private val decoder: BarcodeDecoder,
    private val displayRotationDegrees: () -> Int,
    private val onReady: (ScannerCameraHandle) -> Unit,
    private val onFailed: (Throwable?) -> Unit
) : ScannerCameraHandle {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val characteristics: CameraCharacteristics = cameraManager.getCameraCharacteristics(lens.logicalCameraId)

    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var requestBuilder: CaptureRequest.Builder? = null

    /** Size of the *preview* buffer, which is what [updatePreviewTransform] has to reason about. */
    private var previewSize: Size? = null

    private var analysisSizeIndex = 0
    private var closed = false

    private val afStateTracker = AfStateTracker()

    override val focusState: FocusState
        // A pinned focus distance turns autofocus off, so any AF state reported during a sweep step
        // describes nothing meaningful.
        get() = if (manualFocusDiopters != null) FocusState.UNKNOWN else afStateTracker.focusState

    /** Current control state, re-applied whenever the repeating request is rebuilt. */
    private var torchOn = false
    private var zoom = 1f
    private var manualFocusDiopters: Float? = null

    override val hasTorch: Boolean
        get() = characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true

    override val minZoomRatio: Float get() = 1f

    override val maxZoomRatio: Float
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            characteristics.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)?.upper ?: 1f
        } else {
            characteristics.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f
        }

    // ---------------------------------------------------------------- lifecycle

    @SuppressLint("MissingPermission") // The screen only composes this after CAMERA is granted.
    fun start() {
        val backgroundThread = HandlerThread("Camera2Scanner").also { it.start() }
        thread = backgroundThread
        handler = Handler(backgroundThread.looper)

        try {
            cameraManager.openCamera(lens.logicalCameraId, deviceCallback, handler)
        } catch (exc: Exception) {
            Log.w(TAG, "Could not open camera ${lens.logicalCameraId} directly", exc)
            fail(exc)
        }
    }

    fun close() {
        if (closed) return
        closed = true
        try { session?.close() } catch (_: Exception) {}
        try { device?.close() } catch (_: Exception) {}
        try { reader?.close() } catch (_: Exception) {}
        session = null
        device = null
        reader = null
        requestBuilder = null
        thread?.quitSafely()
        thread = null
        handler = null
    }

    private fun fail(cause: Throwable?) {
        close()
        onFailed(cause)
    }

    private val deviceCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(camera: CameraDevice) {
            if (closed) {
                camera.close()
                return
            }
            device = camera
            configureSession()
        }

        override fun onDisconnected(camera: CameraDevice) {
            Log.w(TAG, "Camera ${lens.logicalCameraId} disconnected")
            camera.close()
            device = null
            fail(null)
        }

        override fun onError(camera: CameraDevice, error: Int) {
            Log.w(TAG, "Camera ${lens.logicalCameraId} error code=$error")
            camera.close()
            device = null
            fail(IllegalStateException("Camera error $error"))
        }
    }

    // ---------------------------------------------------------------- session setup

    @Suppress("DEPRECATION") // createCaptureSession(List, ...) is the only form available on API 24.
    private fun configureSession() {
        val camera = device ?: return
        val streamMap = characteristics.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        if (streamMap == null) {
            fail(IllegalStateException("No stream configuration map"))
            return
        }

        val analysisSize = chooseAnalysisSize(streamMap.getOutputSizes(ImageFormat.YUV_420_888).orEmpty().toList())
        if (analysisSize == null) {
            fail(IllegalStateException("No usable YUV size"))
            return
        }
        val chosenPreviewSize = choosePreviewSize(streamMap.getOutputSizes(SurfaceTexture::class.java).orEmpty().toList())
        previewSize = chosenPreviewSize

        val surfaceTexture = textureView.surfaceTexture
        if (surfaceTexture == null) {
            fail(IllegalStateException("Preview surface not ready"))
            return
        }
        surfaceTexture.setDefaultBufferSize(chosenPreviewSize.width, chosenPreviewSize.height)
        val previewSurface = Surface(surfaceTexture)

        val imageReader = ImageReader.newInstance(
            analysisSize.width,
            analysisSize.height,
            ImageFormat.YUV_420_888,
            // Two buffers: one being decoded, one being filled. Deeper queues only add latency, since
            // stale frames get dropped anyway.
            2
        ).also { it.setOnImageAvailableListener(::onFrame, handler) }
        reader = imageReader

        Log.i(TAG, "Camera2 session: preview=$chosenPreviewSize analysis=$analysisSize on ${lens.describe()}")

        try {
            camera.createCaptureSession(
                listOf(previewSurface, imageReader.surface),
                object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(configured: CameraCaptureSession) {
                        if (closed) {
                            configured.close()
                            return
                        }
                        session = configured
                        startRepeating(camera, previewSurface, imageReader.surface)
                    }

                    override fun onConfigureFailed(configured: CameraCaptureSession) {
                        // Almost always "this stream combination isn't supported"; retry smaller
                        // before giving up on the lens entirely.
                        Log.w(TAG, "Session configure failed at $analysisSize")
                        configured.close()
                        imageReader.close()
                        reader = null
                        analysisSizeIndex++
                        if (analysisSizeIndex < ANALYSIS_SIZE_PREFERENCES.size) {
                            configureSession()
                        } else {
                            fail(IllegalStateException("No workable stream combination"))
                        }
                    }
                },
                handler
            )
        } catch (exc: Exception) {
            Log.w(TAG, "createCaptureSession threw", exc)
            fail(exc)
        }
    }

    private fun startRepeating(camera: CameraDevice, previewSurface: Surface, analysisSurface: Surface) {
        try {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                addTarget(previewSurface)
                addTarget(analysisSurface)
            }
            requestBuilder = builder
            applyControls()
            textureView.post { updatePreviewTransform() }
            onReady(this)
        } catch (exc: Exception) {
            Log.w(TAG, "Could not start repeating request", exc)
            fail(exc)
        }
    }

    private fun chooseAnalysisSize(supported: List<Size>): Size? {
        if (supported.isEmpty()) return null
        val target = ANALYSIS_SIZE_PREFERENCES[analysisSizeIndex.coerceAtMost(ANALYSIS_SIZE_PREFERENCES.lastIndex)]
        val targetPixels = target.width.toLong() * target.height
        // Nearest by pixel count rather than "next size up": handing the decoder a full-sensor frame
        // costs several times the CPU for no gain, and sensors often jump straight there.
        return supported.minByOrNull { abs(it.width.toLong() * it.height - targetPixels) }
    }

    private fun choosePreviewSize(supported: List<Size>): Size {
        val usable = supported.filter {
            it.width <= MAX_PREVIEW_SIZE.width && it.height <= MAX_PREVIEW_SIZE.height
        }.ifEmpty { supported }
        return usable.maxByOrNull { it.width.toLong() * it.height } ?: MAX_PREVIEW_SIZE
    }

    // ---------------------------------------------------------------- frames

    private fun onFrame(imageReader: ImageReader) {
        val image = try {
            imageReader.acquireLatestImage()
        } catch (exc: Exception) {
            null
        } ?: return

        // Mirrors CameraX's KEEP_ONLY_LATEST: while the decoder is working, throw frames away rather
        // than queueing them, so it always resumes on a current view of the product.
        if (decoder.isBusy) {
            image.close()
            return
        }
        decoder.decode(image, uprightRotationDegrees()) { image.close() }
    }

    /**
     * Clockwise rotation needed to make a frame upright, which is what ML Kit expects and what the
     * preview transform undoes.
     */
    private fun uprightRotationDegrees(): Int =
        (lens.sensorOrientation - displayRotationDegrees() + 360) % 360

    // ---------------------------------------------------------------- controls

    override fun setTorch(enabled: Boolean) {
        torchOn = enabled
        applyControls()
    }

    override fun setZoomRatio(ratio: Float) {
        zoom = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        applyControls()
    }

    override fun setManualFocusDistance(diopters: Float?) {
        manualFocusDiopters = diopters
        applyControls()
    }

    override fun focusAt(nx: Float, ny: Float) {
        val builder = requestBuilder ?: return
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return

        manualFocusDiopters = null
        val region = meteringRectangle(nx, ny, activeArray)
        try {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_AUTO)
            builder.set(CaptureRequest.CONTROL_AF_REGIONS, arrayOf(region))
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, arrayOf(region))
            applyControls(afModeOverride = CaptureRequest.CONTROL_AF_MODE_AUTO)

            // A trigger is a one-shot capture, not part of the repeating request.
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            session?.capture(builder.build(), null, handler)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
        } catch (exc: Exception) {
            Log.w(TAG, "Camera2 focus request failed", exc)
        }
    }

    /**
     * Maps a normalised preview point to a sensor-space metering rectangle, undoing the sensor
     * orientation -- the preview is upright but the sensor array is not, so an unrotated mapping
     * would meter a point at right angles to the one the user touched.
     */
    private fun meteringRectangle(nx: Float, ny: Float, activeArray: Rect): MeteringRectangle {
        val rotation = uprightRotationDegrees()
        val (sx, sy) = when (rotation) {
            90 -> ny to (1f - nx)
            180 -> (1f - nx) to (1f - ny)
            270 -> (1f - ny) to nx
            else -> nx to ny
        }
        val cx = activeArray.left + sx * activeArray.width()
        val cy = activeArray.top + sy * activeArray.height()
        val halfW = activeArray.width() * METERING_REGION_SIZE / 2f
        val halfH = activeArray.height() * METERING_REGION_SIZE / 2f
        return MeteringRectangle(
            (cx - halfW).roundToInt().coerceIn(activeArray.left, activeArray.right - 1),
            (cy - halfH).roundToInt().coerceIn(activeArray.top, activeArray.bottom - 1),
            (halfW * 2).roundToInt().coerceAtLeast(1),
            (halfH * 2).roundToInt().coerceAtLeast(1),
            MeteringRectangle.METERING_WEIGHT_MAX
        )
    }

    /** Rebuilds and re-submits the repeating request from the current control state. */
    private fun applyControls(afModeOverride: Int? = null) {
        val builder = requestBuilder ?: return
        val activeSession = session ?: return

        val distance = manualFocusDiopters
        val afMode = afModeOverride ?: when {
            distance != null -> CaptureRequest.CONTROL_AF_MODE_OFF
            else -> CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
        }
        builder.set(CaptureRequest.CONTROL_AF_MODE, afMode)
        if (distance != null && afModeOverride == null) {
            builder.set(CaptureRequest.LENS_FOCUS_DISTANCE, distance)
        }

        builder.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (torchOn) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF
        )
        applyZoom(builder)

        try {
            activeSession.setRepeatingRequest(builder.build(), afStateTracker, handler)
        } catch (exc: Exception) {
            Log.w(TAG, "Could not update repeating request", exc)
        }
    }

    private fun applyZoom(builder: CaptureRequest.Builder) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, zoom)
            return
        }
        // Pre-API 30 there is no zoom ratio key: crop a centred rectangle out of the sensor instead.
        val activeArray = characteristics.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return
        val factor = zoom.coerceAtLeast(1f)
        val cropW = (activeArray.width() / factor).roundToInt()
        val cropH = (activeArray.height() / factor).roundToInt()
        val left = activeArray.left + (activeArray.width() - cropW) / 2
        val top = activeArray.top + (activeArray.height() - cropH) / 2
        builder.set(CaptureRequest.SCALER_CROP_REGION, Rect(left, top, left + cropW, top + cropH))
    }

    // ---------------------------------------------------------------- preview transform

    /**
     * Centre-crops the preview so it fills the view without distortion.
     *
     * Note what this deliberately does *not* do: rotate. A [TextureView] already presents the camera
     * buffer with the sensor's orientation applied, so the content arrives upright; rotating by the
     * sensor orientation on top of that -- as the classic Camera2 samples do -- turns a table leg
     * that should point down into one pointing left. What TextureView does *not* respect is the
     * aspect ratio: it stretches the buffer to the view bounds, squashing the image. So all that is
     * needed is to undo that stretch and scale the content up until it covers the view.
     *
     * Frames going to the decoder are a separate matter -- those come from an [ImageReader], which
     * hands over raw sensor-oriented buffers, so they still need [uprightRotationDegrees].
     */
    fun updatePreviewTransform() {
        val viewW = textureView.width
        val viewH = textureView.height
        val buffer = previewSize ?: return
        if (viewW <= 0 || viewH <= 0) return

        // Since the displayed content is already upright, a quarter-turn sensor means the buffer's
        // reported width and height are swapped relative to what is actually on screen.
        val quarterTurned = uprightRotationDegrees() % 180 == 90
        val contentW = (if (quarterTurned) buffer.height else buffer.width).toFloat()
        val contentH = (if (quarterTurned) buffer.width else buffer.height).toFloat()

        val matrix = Matrix()
        // View space back into content space, undoing TextureView's default fill-stretch.
        matrix.postScale(contentW / viewW, contentH / viewH)
        matrix.postTranslate(-contentW / 2f, -contentH / 2f)
        // Scale up until the content covers the view, preserving its aspect ratio.
        val scale = max(viewW / contentW, viewH / contentH)
        matrix.postScale(scale, scale)
        matrix.postTranslate(viewW / 2f, viewH / 2f)

        textureView.setTransform(matrix)
    }
}
