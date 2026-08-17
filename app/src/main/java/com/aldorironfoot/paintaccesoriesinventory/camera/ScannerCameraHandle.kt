package com.aldorironfoot.paintaccesoriesinventory.camera

import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.FocusMeteringAction
import androidx.camera.view.PreviewView
import java.util.concurrent.TimeUnit

/** How long a tap-to-focus override holds before the camera returns to its normal behaviour. */
internal const val TAP_AUTO_CANCEL_SECONDS = 3L

/**
 * Metering region size as a fraction of the frame, for tap-to-focus and the centre re-focus.
 * Smaller than CameraX's 0.15 default so it targets the barcode rather than its surroundings.
 */
internal const val METERING_REGION_SIZE = 0.1f

/** What the camera's autofocus is currently doing, as far as the capture results reveal. */
internal enum class FocusState {
    /** Autofocus reports a good lock, so the scene is sharp and nothing should be touched. */
    FOCUSED,

    /** Autofocus is mid-search. Leave it alone; interfering now just restarts its work. */
    SCANNING,

    /** Autofocus has settled *without* a lock -- the one case where intervening actually helps. */
    UNFOCUSED,

    /** No autofocus state reported (fixed-focus lens, or a manual focus override is in force). */
    UNKNOWN
}

/**
 * Watches capture results for the autofocus state.
 *
 * This is what lets the focus assist stay quiet. Without it the assist has to sweep blind on the
 * off-chance the image is soft, and on a macro lens each change of focus distance visibly breathes
 * -- the preview appears to pulse in and out every couple of seconds even when it was already sharp.
 */
internal class AfStateTracker : CameraCaptureSession.CaptureCallback() {
    @Volatile
    private var afState: Int? = null

    val focusState: FocusState
        get() = when (afState) {
            CaptureResult.CONTROL_AF_STATE_FOCUSED_LOCKED,
            CaptureResult.CONTROL_AF_STATE_PASSIVE_FOCUSED -> FocusState.FOCUSED

            CaptureResult.CONTROL_AF_STATE_PASSIVE_SCAN,
            CaptureResult.CONTROL_AF_STATE_ACTIVE_SCAN -> FocusState.SCANNING

            CaptureResult.CONTROL_AF_STATE_NOT_FOCUSED_LOCKED,
            CaptureResult.CONTROL_AF_STATE_PASSIVE_UNFOCUSED -> FocusState.UNFOCUSED

            else -> FocusState.UNKNOWN
        }

    override fun onCaptureCompleted(
        session: CameraCaptureSession,
        request: CaptureRequest,
        result: TotalCaptureResult
    ) {
        afState = result.get(CaptureResult.CONTROL_AF_STATE)
    }
}

/**
 * Everything the scanner UI and focus assist need from a running camera, regardless of which API is
 * driving it.
 *
 * The scanner runs on CameraX normally, but has to drop to raw Camera2 when the closest-focusing
 * lens is one CameraX cannot enumerate. Rather than fork the focus assist, torch and zoom logic
 * across both, they are expressed once against this interface.
 */
internal interface ScannerCameraHandle {
    val lens: ScannerLens
    val hasTorch: Boolean
    val minZoomRatio: Float
    val maxZoomRatio: Float

    /** Latest autofocus state, used by the focus assist to decide whether to intervene at all. */
    val focusState: FocusState

    fun setTorch(enabled: Boolean)

    fun setZoomRatio(ratio: Float)

    /**
     * Pins focus at [diopters], or hands control back to continuous autofocus when it is null.
     */
    fun setManualFocusDistance(diopters: Float?)

    /**
     * Runs a one-shot autofocus and exposure pass centred on ([nx], [ny]), each normalised to 0..1
     * across the preview.
     */
    fun focusAt(nx: Float, ny: Float)
}

/**
 * [ScannerCameraHandle] backed by CameraX. Focus overrides go through [Camera2CameraControl], which
 * layers correctly with CameraX's own focus control -- unlike options baked into a use case at build
 * time, which would fight tap-to-focus over the same AF keys.
 */
@OptIn(ExperimentalCamera2Interop::class)
internal class CameraXScannerHandle(
    private val camera: Camera,
    private val previewView: PreviewView,
    override val lens: ScannerLens,
    private val afStateTracker: AfStateTracker
) : ScannerCameraHandle {

    private val camera2Control = Camera2CameraControl.from(camera.cameraControl)

    override val focusState: FocusState get() = afStateTracker.focusState

    override val hasTorch: Boolean get() = camera.cameraInfo.hasFlashUnit()
    override val minZoomRatio: Float get() = camera.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
    override val maxZoomRatio: Float get() = camera.cameraInfo.zoomState.value?.maxZoomRatio ?: 1f

    override fun setTorch(enabled: Boolean) {
        camera.cameraControl.enableTorch(enabled)
    }

    override fun setZoomRatio(ratio: Float) {
        camera.cameraControl.setZoomRatio(ratio)
    }

    override fun setManualFocusDistance(diopters: Float?) {
        try {
            if (diopters == null) {
                camera2Control.clearCaptureRequestOptions()
            } else {
                camera2Control.setCaptureRequestOptions(
                    CaptureRequestOptions.Builder()
                        .setCaptureRequestOption(CaptureRequest.CONTROL_AF_MODE, CaptureRequest.CONTROL_AF_MODE_OFF)
                        .setCaptureRequestOption(CaptureRequest.LENS_FOCUS_DISTANCE, diopters)
                        .build()
                )
            }
        } catch (exc: Exception) {
            Log.w(TAG, "Could not set manual focus distance $diopters", exc)
        }
    }

    override fun focusAt(nx: Float, ny: Float) {
        if (previewView.width <= 0 || previewView.height <= 0) return
        // Any pinned focus distance would override the keys startFocusAndMetering is about to set,
        // making the request silently do nothing.
        setManualFocusDistance(null)
        try {
            val point = previewView.meteringPointFactory.createPoint(
                nx * previewView.width,
                ny * previewView.height,
                METERING_REGION_SIZE
            )
            camera.cameraControl.startFocusAndMetering(
                FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
                    .setAutoCancelDuration(TAP_AUTO_CANCEL_SECONDS, TimeUnit.SECONDS)
                    .build()
            )
        } catch (exc: Exception) {
            Log.w(TAG, "Focus request failed", exc)
        }
    }
}
