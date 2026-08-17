package com.aldorironfoot.paintaccesoriesinventory.camera

import android.media.Image
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlin.math.hypot

/**
 * How many decodes of the same value are required before it is accepted.
 *
 * EAN and UPC symbols carry a check digit, but Code 39 and ITF do not, and a partially-occluded or
 * motion-blurred frame can decode to a plausible-but-wrong value. Asking to see the same string
 * twice removes essentially all of that risk -- worth it when the result silently changes stock
 * counts.
 */
private const val REQUIRED_MATCHING_DECODES = 2

/**
 * How long a part-confirmed value stays valid while waiting for its second sighting.
 *
 * The two decodes deliberately need not be on *consecutive* frames. A small barcode on a curved
 * surface -- a 17ml paint bottle, say -- decodes only intermittently, perhaps one frame in three, so
 * demanding two in a row means the count resets almost every time and the scan appears to hang
 * indefinitely. Allowing a gap keeps the misread protection while letting a marginal symbol confirm
 * as soon as it has genuinely been read twice.
 */
private const val CONFIRMATION_WINDOW_MS = 1_500L

/**
 * Confirmation window used just after the user taps the barcode.
 *
 * A tap says "this one, now", so the two sightings are given longer to pair up. What a tap
 * deliberately does *not* do is waive confirmation entirely. An earlier version accepted the first
 * decode after a tap, and testing immediately produced `6566531709507` where the label read
 * `8429551709507` -- a misread sharing the last seven digits. Both pass the EAN-13 check digit, so
 * nothing downstream would have caught it, and the wrong code would have gone silently into stock.
 * Seeing the same value twice is cheap; a corrupted inventory row is not.
 */
private const val TAP_CONFIRMATION_WINDOW_MS = 4_000L

/** How long a tap keeps [TAP_CONFIRMATION_WINDOW_MS] in force. */
private const val TAP_BOOST_MS = 5_000L

/**
 * Formats worth looking for. Restricting the set makes each frame meaningfully cheaper than the
 * scan-everything default -- which matters given how large the frames are -- and stops unrelated
 * symbologies printed on packaging from being picked up instead of the product code.
 */
private val SCANNED_FORMATS = intArrayOf(
    Barcode.FORMAT_EAN_13,
    Barcode.FORMAT_EAN_8,
    Barcode.FORMAT_UPC_A,
    Barcode.FORMAT_UPC_E,
    Barcode.FORMAT_CODE_128,
    Barcode.FORMAT_CODE_39,
    Barcode.FORMAT_CODE_93,
    Barcode.FORMAT_ITF,
    Barcode.FORMAT_CODABAR
)

/** Builds the ML Kit client used by [BarcodeDecoder]. */
internal fun buildBarcodeScanner(): BarcodeScanner = BarcodeScanning.getClient(
    BarcodeScannerOptions.Builder()
        .setBarcodeFormats(SCANNED_FORMATS.first(), *SCANNED_FORMATS.drop(1).toIntArray())
        .build()
)

/**
 * Decodes barcodes from camera frames, accepting a value only once it has been seen
 * [REQUIRED_CONSECUTIVE_DECODES] times in a row.
 *
 * Deliberately independent of which camera API produced the frame: the scanner runs on CameraX for
 * most devices but on raw Camera2 when the closest-focusing lens is one CameraX cannot see, and both
 * paths funnel through [decode] here rather than duplicating the confirmation and ranking logic.
 *
 * [scanningEnabled] and [onBarcodeAccepted] are read through lambdas rather than captured by value
 * because a decoder outlives any single composition -- it is created once and must always see the
 * current values, not the ones from when the camera was started.
 */
internal class BarcodeDecoder(
    private val scanner: BarcodeScanner,
    private val scanningEnabled: () -> Boolean,
    private val onBarcodeAccepted: (String) -> Unit,
    /**
     * Reports whether a barcode has been seen but not yet confirmed, so the screen can say so.
     * Without it the wait for a second sighting is indistinguishable from the camera doing nothing.
     */
    private val onConfirmingChanged: (Boolean) -> Unit = {}
) {
    private var pendingValue: String? = null
    private var pendingCount = 0
    private var pendingLastSeenMs = 0L
    private var confirming = false

    @Volatile
    private var boostUntilMs = 0L

    /**
     * True while ML Kit is working on a frame. The Camera2 path checks this to drop incoming frames
     * instead of queueing them, matching what CameraX's STRATEGY_KEEP_ONLY_LATEST does for the other
     * path -- a queue would only feed the decoder progressively staler views of the product.
     */
    @Volatile
    var isBusy: Boolean = false
        private set

    /**
     * Decodes [image], which must remain open until [onComplete] runs. [rotationDegrees] is the
     * clockwise rotation needed to make the frame upright.
     */
    fun decode(image: Image, rotationDegrees: Int, onComplete: () -> Unit) {
        if (!scanningEnabled()) {
            // Drop the streak too: whatever was half-confirmed before the popup opened is stale by
            // the time scanning resumes.
            resetStreak()
            onComplete()
            return
        }

        isBusy = true
        // ML Kit reports bounding boxes in the *upright* coordinate space, so a quarter turn (the
        // norm for a portrait preview) swaps width and height relative to the buffer's own.
        val quarterTurned = rotationDegrees == 90 || rotationDegrees == 270
        val uprightWidth = if (quarterTurned) image.height else image.width
        val uprightHeight = if (quarterTurned) image.width else image.height

        scanner.process(InputImage.fromMediaImage(image, rotationDegrees))
            .addOnSuccessListener { barcodes -> onDecoded(barcodes, uprightWidth, uprightHeight) }
            .addOnFailureListener { exc -> Log.e(TAG, "Barcode scanning failed", exc) }
            .addOnCompleteListener {
                isBusy = false
                onComplete()
            }
    }

    /**
     * Gives the barcode the user just tapped a longer window to confirm itself in, for
     * [TAP_BOOST_MS]. Paired with the focus pass the tap also triggers, this is what makes a small
     * or curved symbol resolve quickly without lowering the bar for accepting it.
     */
    fun boostConfirmationWindow() {
        boostUntilMs = SystemClock.elapsedRealtime() + TAP_BOOST_MS
    }

    private fun onDecoded(barcodes: List<Barcode>, uprightWidth: Int, uprightHeight: Int) {
        val now = SystemClock.elapsedRealtime()
        val window = if (now < boostUntilMs) TAP_CONFIRMATION_WINDOW_MS else CONFIRMATION_WINDOW_MS

        val value = pickBestBarcode(barcodes, uprightWidth, uprightHeight)
        if (value == null) {
            // A frame without the symbol is normal for a small or curved barcode, so a miss alone
            // doesn't invalidate what was already seen -- only going quiet for a whole window does.
            if (now - pendingLastSeenMs > window) resetStreak()
            return
        }

        if (value == pendingValue && now - pendingLastSeenMs <= window) {
            pendingCount++
        } else {
            pendingValue = value
            pendingCount = 1
        }
        pendingLastSeenMs = now
        setConfirming(true)

        if (pendingCount >= REQUIRED_MATCHING_DECODES) {
            resetStreak()
            boostUntilMs = 0L
            // Logged because "did it read the code, or read the wrong one?" is otherwise impossible
            // to answer from the outside -- the popup that follows looks the same either way.
            Log.i(TAG, "Accepted barcode $value")
            onBarcodeAccepted(value)
        }
    }

    private fun resetStreak() {
        pendingValue = null
        pendingCount = 0
        pendingLastSeenMs = 0L
        setConfirming(false)
    }

    private fun setConfirming(value: Boolean) {
        if (value == confirming) return
        confirming = value
        onConfirmingChanged(value)
    }
}

/**
 * Adapts [BarcodeDecoder] to CameraX's analyzer interface. CameraX already serialises calls on the
 * analysis executor and drops stale frames itself, so this only has to unwrap and close the proxy.
 */
internal class CameraXBarcodeAnalyzer(private val decoder: BarcodeDecoder) : ImageAnalysis.Analyzer {
    @OptIn(ExperimentalGetImage::class)
    override fun analyze(imageProxy: ImageProxy) {
        val mediaImage = imageProxy.image
        if (mediaImage == null) {
            imageProxy.close()
            return
        }
        decoder.decode(mediaImage, imageProxy.imageInfo.rotationDegrees) { imageProxy.close() }
    }
}

/**
 * Picks the barcode the user most likely meant: the one nearest the centre of the frame, which is
 * where the guide window tells them to hold it. This matters on a shelf, where a neighbouring
 * product's code is often in frame too -- taking whichever barcode ML Kit happened to list first
 * could silently scan the wrong item.
 */
private fun pickBestBarcode(barcodes: List<Barcode>, imageWidth: Int, imageHeight: Int): String? {
    val usable = barcodes.filter { !it.rawValue.isNullOrBlank() }
    if (usable.size <= 1) return usable.firstOrNull()?.rawValue

    val centreX = imageWidth / 2f
    val centreY = imageHeight / 2f
    return usable.minByOrNull { barcode ->
        val box = barcode.boundingBox
        // No bounding box means no way to judge position; rank it last rather than dropping it.
        if (box == null) Float.MAX_VALUE
        else hypot(box.exactCenterX() - centreX, box.exactCenterY() - centreY)
    }?.rawValue
}
