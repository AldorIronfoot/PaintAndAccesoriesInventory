package com.aldorironfoot.paintaccesoriesinventory.camera

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureRequest
import android.os.Build
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.lifecycle.ProcessCameraProvider

internal const val TAG = "ScannerCamera"

/** Which camera API can actually reach a given lens. */
internal enum class LensAccess {
    /** Enumerated by CameraX, so the well-tested CameraX path handles it. */
    CAMERA_X,

    /**
     * Absent from `CameraManager.getCameraIdList()`, so CameraX cannot see it at all -- CameraX
     * builds its camera list from that same list and offers no way to inject an extra ID. Reachable
     * only by passing the raw ID to `CameraManager.openCamera`, which several OEMs permit even
     * though they leave the lens out of the public list. This is how the dedicated macro module gets
     * used on devices that hide it.
     */
    CAMERA2_DIRECT
}

/**
 * A back-facing lens the app could use, together with the focus capabilities that decide whether it
 * is a better choice than the others for reading a barcode held a few centimetres away.
 *
 * [logicalCameraId] is always the top-level camera ID that gets opened. [physicalCameraId] is
 * non-null only when the lens we want is a physical sub-camera *nested inside* that logical camera,
 * in which case streams get routed to it rather than a different camera being opened.
 */
internal data class ScannerLens(
    val logicalCameraId: String,
    val physicalCameraId: String?,
    val access: LensAccess,
    /**
     * Closest focus distance in dioptres (1/metres), or 0f for a fixed-focus lens. Higher means the
     * lens can focus *closer*, so this is the primary "is this the macro lens?" signal: a macro
     * module typically reports 30-40 (3.3cm-2.5cm) against a main sensor's 8-12 (12.5cm-8cm).
     */
    val minFocusDistanceDiopters: Float,
    val supportsMacroAfMode: Boolean,
    val focalLengthMm: Float?,
    val sensorOrientation: Int
) {
    /** True when [minFocusDistanceDiopters] is usable for manual (fixed-distance) focus control. */
    val supportsManualFocus: Boolean get() = minFocusDistanceDiopters > 0f

    /** Closest focus distance in centimetres, or null for a fixed-focus lens. */
    val minFocusCm: Float? get() = if (supportsManualFocus) 100f / minFocusDistanceDiopters else null

    /** Short human-readable summary, for the debug overlay and logcat. */
    fun describe(): String = buildString {
        append("cam ").append(logicalCameraId)
        physicalCameraId?.let { append("/phys ").append(it) }
        if (access == LensAccess.CAMERA2_DIRECT) append(" (cam2)")
        focalLengthMm?.let { append(" · ").append("%.1f".format(it)).append("mm") }
        minFocusCm?.let { append(" · min ").append("%.1f".format(it)).append("cm") }
            ?: append(" · fixed focus")
    }
}

/** The lenses the scanner can switch between, closest-focusing one first. */
internal data class ScannerLensChoices(
    /** Closest-focusing lens available. Used by default -- this is the "macro" option. */
    val macro: ScannerLens,
    /**
     * The ordinary main camera, offered as the alternative. Null when the macro lens *is* the main
     * camera, in which case there is nothing to toggle between.
     */
    val main: ScannerLens?
) {
    val canToggle: Boolean get() = main != null
}

/**
 * Works out which back lens focuses closest, across both what CameraX can enumerate and any lens the
 * vendor has left out of the public camera list.
 *
 * The hidden-lens search is what makes a real macro module usable. Phones advertised with a "macro"
 * lens implement it as a physically separate short-focal-length module, and vendors frequently do
 * not list that module in `getCameraIdList()` -- their own camera app switches to it internally. It
 * is nonetheless often openable by raw ID, so it is worth looking for rather than settling for a main
 * sensor that cannot focus nearer than ~10cm.
 *
 * Returns null when no back camera is available at all.
 */
@OptIn(ExperimentalCamera2Interop::class)
internal fun resolveScannerLenses(context: Context, cameraProvider: ProcessCameraProvider): ScannerLensChoices? {
    val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

    val cameraXBackInfos = try {
        cameraProvider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
    } catch (exc: Exception) {
        Log.w(TAG, "Could not enumerate CameraX cameras", exc)
        emptyList()
    }
    val cameraXIds = cameraXBackInfos.mapNotNull { cameraIdOf(it) }

    // Every lens CameraX can bind: each back camera, plus physical sub-cameras nested inside it.
    val cameraXCandidates = cameraXIds.flatMap { logicalId ->
        val self = lensFor(cameraManager, logicalId, null, LensAccess.CAMERA_X)
        val nested = physicalCameraIdsOf(cameraManager, logicalId).mapNotNull { physicalId ->
            lensFor(cameraManager, logicalId, physicalId, LensAccess.CAMERA_X)
        }
        listOfNotNull(self) + nested
    }

    val hiddenCandidates = discoverHiddenBackLenses(cameraManager, cameraXIds)

    logLensDiagnostics(cameraXIds, cameraXCandidates, hiddenCandidates)

    val allCandidates = cameraXCandidates + hiddenCandidates
    if (allCandidates.isEmpty()) {
        Log.e(TAG, "No usable back lens found")
        return null
    }

    // Closest-focusing lens wins. Ties break towards one advertising macro autofocus, then towards
    // the simplest access path -- taking on the hidden-camera route or a sub-camera route is only
    // worth it when it actually buys focus range.
    val ranking = compareBy<ScannerLens> { it.minFocusDistanceDiopters }
        .thenBy { if (it.supportsMacroAfMode) 1 else 0 }
        .thenBy { if (it.access == LensAccess.CAMERA_X) 1 else 0 }
        .thenBy { if (it.physicalCameraId == null) 1 else 0 }

    val macro = allCandidates.maxWith(ranking)

    // The fallback/alternative is always a plain CameraX lens when one exists, so toggling away from
    // macro lands on the best-tested path.
    val main = cameraXCandidates
        .filter { it.physicalCameraId == null }
        .minByOrNull { it.logicalCameraId.toIntOrNull() ?: Int.MAX_VALUE }
        ?.takeIf { it != macro }

    Log.i(TAG, "Scanner lens: ${macro.describe()}${main?.let { "; alternative: ${it.describe()}" } ?: "; no alternative"}")
    return ScannerLensChoices(macro = macro, main = main)
}

/**
 * Looks for back-facing cameras that exist but are missing from `getCameraIdList()`.
 *
 * Probes plain numeric IDs since that is what essentially every HAL uses, and reads characteristics
 * only -- no camera is opened here, so this is cheap and cannot disturb a running session. A
 * candidate has to be back-facing, has to advertise BACKWARD_COMPATIBLE (which excludes depth-only
 * and genuinely restricted system cameras that could never stream ordinary frames anyway), and has
 * to actually focus closer than nothing.
 *
 * Whether such a lens can really be *opened* is not knowable without trying, so callers treat a
 * hidden lens as a preference and fall back if opening it fails.
 */
private fun discoverHiddenBackLenses(cameraManager: CameraManager?, visibleIds: List<String>): List<ScannerLens> {
    if (cameraManager == null) return emptyList()
    val known = visibleIds.toSet()
    val hidden = mutableListOf<ScannerLens>()

    for (i in 0..HIGHEST_PROBED_CAMERA_ID) {
        val id = i.toString()
        if (id in known) continue
        val chars = characteristicsOf(cameraManager, id) ?: continue
        if (chars.get(CameraCharacteristics.LENS_FACING) != CameraCharacteristics.LENS_FACING_BACK) continue
        if (!isBackwardCompatible(chars)) continue
        // A logical multi-camera hidden from the public list is the vendor's own grouping; opening it
        // tends to fail with the physical members it wraps, and it buys nothing over its members.
        if (isLogicalMultiCamera(chars)) continue
        if (minFocusDistanceOf(chars) <= 0f) continue

        hidden += ScannerLens(
            logicalCameraId = id,
            physicalCameraId = null,
            access = LensAccess.CAMERA2_DIRECT,
            minFocusDistanceDiopters = minFocusDistanceOf(chars),
            supportsMacroAfMode = supportsMacroAfMode(chars),
            focalLengthMm = focalLengthOf(chars),
            sensorOrientation = sensorOrientationOf(chars)
        )
    }
    return hidden
}

/**
 * Highest camera ID probed when looking for hidden lenses. Vendors number physical modules from 0
 * upwards, so a small ceiling covers every real device while keeping the scan trivial.
 */
private const val HIGHEST_PROBED_CAMERA_ID = 15

private fun lensFor(
    cameraManager: CameraManager?,
    logicalId: String,
    physicalId: String?,
    access: LensAccess
): ScannerLens? {
    val chars = characteristicsOf(cameraManager, physicalId ?: logicalId) ?: return null
    return ScannerLens(
        logicalCameraId = logicalId,
        physicalCameraId = physicalId,
        access = access,
        minFocusDistanceDiopters = minFocusDistanceOf(chars),
        supportsMacroAfMode = supportsMacroAfMode(chars),
        focalLengthMm = focalLengthOf(chars),
        sensorOrientation = sensorOrientationOf(chars)
    )
}

@OptIn(ExperimentalCamera2Interop::class)
private fun cameraIdOf(info: CameraInfo): String? = try {
    Camera2CameraInfo.from(info).cameraId
} catch (exc: Exception) {
    Log.w(TAG, "Could not read the Camera2 ID for $info", exc)
    null
}

private fun characteristicsOf(cameraManager: CameraManager?, id: String): CameraCharacteristics? = try {
    cameraManager?.getCameraCharacteristics(id)
} catch (exc: Exception) {
    // Expected for IDs that don't exist, and for anything the app may not query.
    null
}

/** 0 (or absent) means a fixed-focus lens, which is indistinguishable from "not reported". */
private fun minFocusDistanceOf(chars: CameraCharacteristics): Float =
    chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE)?.takeIf { it > 0f } ?: 0f

private fun supportsMacroAfMode(chars: CameraCharacteristics): Boolean =
    chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
        ?.contains(CaptureRequest.CONTROL_AF_MODE_MACRO) == true

private fun focalLengthOf(chars: CameraCharacteristics): Float? =
    chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()

private fun sensorOrientationOf(chars: CameraCharacteristics): Int =
    chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90

private fun isBackwardCompatible(chars: CameraCharacteristics): Boolean =
    chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_BACKWARD_COMPATIBLE) == true

private fun isLogicalMultiCamera(chars: CameraCharacteristics): Boolean =
    chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)
        ?.contains(CameraMetadata.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA) == true

/**
 * Physical sub-camera IDs nested inside logical camera [id]. `getPhysicalCameraIds()` is API 28+;
 * below that the logical-multi-camera concept doesn't exist in the public API, so there is nothing to
 * report and the plain single-camera paths are the only ones available.
 */
private fun physicalCameraIdsOf(cameraManager: CameraManager?, id: String): Set<String> {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptySet()
    return try {
        cameraManager?.getCameraCharacteristics(id)?.physicalCameraIds ?: emptySet()
    } catch (exc: Exception) {
        emptySet()
    }
}

/**
 * Logs what the app can see versus what the hardware has, which is the most useful thing to check
 * when close-up scanning is soft on a specific phone. View it with `adb logcat -s ScannerCamera`
 * while opening the Check Paint screen.
 */
private fun logLensDiagnostics(
    cameraXIds: List<String>,
    cameraXCandidates: List<ScannerLens>,
    hiddenCandidates: List<ScannerLens>
) {
    Log.i(TAG, "Back cameras CameraX can bind: $cameraXIds")
    for (lens in cameraXCandidates) {
        Log.i(TAG, "  CameraX lens: ${lens.describe()}")
    }
    if (hiddenCandidates.isEmpty()) {
        Log.i(TAG, "  No hidden back lenses found outside the public camera list")
    } else {
        for (lens in hiddenCandidates) {
            Log.i(TAG, "  Hidden lens (not in getCameraIdList): ${lens.describe()}")
        }
    }
}
