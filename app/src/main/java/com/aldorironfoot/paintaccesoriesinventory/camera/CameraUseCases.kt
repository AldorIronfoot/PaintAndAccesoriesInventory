package com.aldorironfoot.paintaccesoriesinventory.camera

import android.os.Build
import android.util.Size
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.PreviewView
import kotlin.math.abs

/**
 * Resolution requested for the analysis stream.
 *
 * This is the highest-leverage setting on this screen. CameraX defaults `ImageAnalysis` to roughly
 * VGA (640x480), which is nowhere near enough for a retail barcode: an EAN-13 symbol is 95 modules
 * across and ML Kit wants around 3 pixels per module to decode reliably, so a 3cm barcode filling a
 * fifth of the frame at 640px wide gives barely 1.3 pixels per module. It cannot be read at all,
 * however sharp the focus is. At 2560 across, the same shot yields around 5 pixels per module and
 * decodes on the first frame.
 *
 * Deliberately *not* "as high as possible": handing ML Kit a full-sensor frame costs several times
 * the CPU and battery for no decoding benefit, because those extra pixels land well past the point
 * where the symbol is already unambiguous. Somewhere around 3-4MP is the plateau.
 *
 * 4:3 is preferred by [resolutionSelectorNear] since it uses more of the sensor's height, giving the
 * user more room to miss the guide window with -- but only as a preference. Sensors often have a gap
 * in their 4:3 ladder (this project's test device jumps straight from 1.6MP to 8MP), and there,
 * landing on a 16:9 size near this pixel count beats both a too-small 4:3 one and a wasteful 8MP one.
 */
private val ANALYSIS_TARGET_RESOLUTION = Size(2560, 1440)

/**
 * Builds the analysis use case, requesting [ANALYSIS_TARGET_RESOLUTION] and dropping stale frames
 * rather than queueing them, so the decoder always works on what the camera is pointed at now.
 */
@OptIn(ExperimentalCamera2Interop::class)
internal fun buildImageAnalysis(physicalCameraId: String?): ImageAnalysis {
    val builder = ImageAnalysis.Builder()
        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
        .setResolutionSelector(resolutionSelectorNear(ANALYSIS_TARGET_RESOLUTION))
    if (physicalCameraId != null && supportsPhysicalCameraId()) {
        Camera2Interop.Extender(builder).setPhysicalCameraId(physicalCameraId)
    }
    return builder.build()
}

/**
 * Builds the preview use case, routed to the same physical sub-camera as the analysis stream.
 *
 * [afStateTracker] is attached as a session capture callback so the focus assist can read the real
 * autofocus state -- CameraX exposes no other way to see it.
 */
@OptIn(ExperimentalCamera2Interop::class)
internal fun buildPreview(
    previewView: PreviewView,
    physicalCameraId: String?,
    afStateTracker: AfStateTracker
): Preview {
    val builder = Preview.Builder()
    Camera2Interop.Extender(builder).setSessionCaptureCallback(afStateTracker)
    if (physicalCameraId != null && supportsPhysicalCameraId()) {
        Camera2Interop.Extender(builder).setPhysicalCameraId(physicalCameraId)
    }
    return builder.build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
}

/**
 * Selects the supported size closest to [target] in total pixel count.
 *
 * The explicit filter is what makes this predictable. Relying on
 * `FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER` alone reads as "about [target]" but really means "the
 * next size up", and on an 8MP sensor whose supported list jumps straight from ~2MP to 3264x2448
 * that silently hands the decoder full-resolution frames. Ranking candidates by how near their
 * pixel count is to the target picks the intended size whatever the device happens to offer.
 */
private fun resolutionSelectorNear(target: Size): ResolutionSelector {
    val targetPixels = target.width.toLong() * target.height
    return ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(
            ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
        )
        .setResolutionFilter { supportedSizes, _ ->
            supportedSizes.sortedBy { abs(it.width.toLong() * it.height - targetPixels) }
        }
        .build()
}

/**
 * `Camera2Interop.Extender.setPhysicalCameraId` is API 28+, which is also the floor for
 * `getPhysicalCameraIds()` -- the only thing that can produce an ID to pass to it.
 */
private fun supportsPhysicalCameraId(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
