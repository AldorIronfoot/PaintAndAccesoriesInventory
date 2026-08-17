package com.aldorironfoot.paintaccesoriesinventory.camera

/**
 * Fractions of the lens's closest focus distance (in dioptres) that the sweep steps through, near to
 * far. 1.0 is the closest the lens can focus; 0.42 is roughly 2.4x that distance. Barcodes get held
 * anywhere in that band, and a lens whose continuous autofocus won't lock onto a low-contrast label
 * a few centimetres away will still resolve it sharply at one of these fixed positions.
 */
private val SWEEP_FRACTIONS = floatArrayOf(1.0f, 0.65f, 0.42f)

/**
 * How long plain continuous autofocus gets to succeed on its own before the assist watches it.
 *
 * Kept short because the assist is now gated on autofocus actually failing, so starting to watch
 * early costs nothing: on a scene the camera can focus, this elapses and the assist simply rests.
 * Waiting longer only delays the rescue in the one case that needs it.
 */
internal const val IDLE_BEFORE_ASSIST_MS = 700L

/** How long each assist step is held -- long enough for a few frames to reach the decoder. */
internal const val ASSIST_STEP_HOLD_MS = 450L

/** How often the resting assist re-checks the autofocus state. Costs nothing; touches nothing. */
internal const val FOCUS_POLL_MS = 250L

/**
 * Consecutive polls reporting settled-but-unfocused before the assist steps in. Two polls of
 * hysteresis stops a momentary miss during normal autofocus hunting from triggering a sweep, while
 * still stepping in within half a second when focus has genuinely failed -- which is where nearly
 * all of the perceived scanning delay comes from.
 */
internal const val UNFOCUSED_POLLS_BEFORE_ASSIST = 2

/**
 * Drives focus for close-range barcode scanning, over whichever camera backend is running.
 *
 * The strategy, in order of preference:
 *  1. Leave the camera's own continuous autofocus alone and let it lock. It usually does, and
 *     nothing beats it for responsiveness when it works. This is why the controller starts out
 *     *passive*: an earlier version of this screen pinned the focus distance to the lens's minimum
 *     for the whole session, so anything not held at exactly that distance was blurry.
 *  2. If autofocus settles *without* a lock, re-trigger a pass aimed at the middle of the frame,
 *     where the guide window tells the user to hold the barcode.
 *  3. If that still doesn't do it, walk a few fixed near-range focus distances. This is what rescues
 *     the genuinely-close case, where continuous autofocus has nothing to lock onto.
 *
 * Steps 2 and 3 are gated on [focusState] rather than simply on "nothing has decoded recently".
 * That distinction matters: sweeping focus distances visibly breathes the image, so an assist that
 * fires whenever no barcode is in view makes the preview pulse every couple of seconds for no
 * reason. Reacting to autofocus actually failing keeps it silent unless it has something to fix.
 *
 * [reset] returns control to step 1 and is called on every successful decode, so the next item held
 * up to the camera starts from the fast path again.
 */
internal class ScannerFocusController(private val handle: ScannerCameraHandle) {

    /** Latest autofocus state of the running camera. */
    val focusState: FocusState get() = handle.focusState

    /**
     * Number of distinct assist steps in one cycle: one autofocus nudge, plus one per swept focus
     * distance when the lens supports manual focus at all.
     */
    val assistStepCount: Int = if (handle.lens.supportsManualFocus) SWEEP_FRACTIONS.size + 1 else 1

    /** Hands focus back to continuous autofocus, dropping any manual override. */
    fun reset() {
        handle.setManualFocusDistance(null)
    }

    /**
     * Runs assist step [index] of an ever-incrementing sequence: step 0 nudges autofocus, and the
     * steps after it walk [SWEEP_FRACTIONS] before cycling back round to another nudge.
     */
    fun assistStep(index: Int) {
        val position = index % assistStepCount
        if (position == 0) {
            // Any manual distance left over from a previous sweep step would override the keys the
            // autofocus request is about to set, making the nudge silently do nothing -- focusAt
            // clears it first.
            handle.focusAt(0.5f, 0.5f)
        } else {
            stepSweep(SWEEP_FRACTIONS[position - 1])
        }
    }

    /** Pins focus to [fraction] of the lens's closest focus distance. */
    private fun stepSweep(fraction: Float) {
        val lens = handle.lens
        if (!lens.supportsManualFocus) return
        // Clamped to 1 dioptre (1m) so a lens reporting an unusually small minimum can't be driven to
        // focus somewhere useless for a hand-held barcode.
        val diopters = (lens.minFocusDistanceDiopters * fraction).coerceAtLeast(1f)
        handle.setManualFocusDistance(diopters)
    }

    /** Tap-to-focus at a point normalised to 0..1 across the preview. */
    fun focusAt(nx: Float, ny: Float) {
        handle.focusAt(nx, ny)
    }
}
