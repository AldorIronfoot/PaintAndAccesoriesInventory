package com.aldorironfoot.paintaccesoriesinventory.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Landscape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.aldorironfoot.paintaccesoriesinventory.BuildConfig
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.camera.BarcodeScannerCamera
import com.aldorironfoot.paintaccesoriesinventory.camera.BarcodeScannerState
import com.aldorironfoot.paintaccesoriesinventory.camera.rememberBarcodeScannerState
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.CheckPaintViewModel
import kotlinx.coroutines.launch

/** How much of the preview's width the scan window spans. */
private const val SCAN_FRAME_WIDTH_FRACTION = 0.86f

/**
 * Width-to-height ratio of the scan window. Wider than an EAN-13's own ~1.4:1 so there is room to
 * miss slightly along the length of the symbol, which is the axis that actually matters -- a 1D
 * barcode only needs one clean scan line across its full width.
 */
private const val SCAN_FRAME_ASPECT = 1.7f

/** Ceiling on the window's height, so it stays a letterbox on short layouts. */
private const val SCAN_FRAME_MAX_HEIGHT_FRACTION = 0.45f

/** Drives which (if any) popup is currently showing over the camera preview. */
private sealed class ScanDialogState {
    data object None : ScanDialogState()
    data class AlreadyHave(val item: ItemEntity) : ScanDialogState()
    data class ConfirmAdd(val barcode: String, val existing: ItemEntity?) : ScanDialogState()
    data class AddItem(
        val barcode: String,
        val existing: ItemEntity?,
        val prefillBrand: String,
        val prefillDescription: String,
        val prefillName: String
    ) : ScanDialogState()
}

@Composable
fun CheckPaintScreen(
    navController: NavController,
    viewModel: CheckPaintViewModel = viewModel()
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // Resolved here (in composable scope, via stringResource) rather than with
    // context.getString(...) inside the onResult callback below, which isn't composable scope.
    val cameraPermissionRequiredMessage = stringResource(R.string.camera_permission_required_toast)

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.CAMERA
            ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { isGranted ->
            hasCameraPermission = isGranted
            if (!isGranted) {
                Toast.makeText(context, cameraPermissionRequiredMessage, Toast.LENGTH_SHORT).show()
            }
        }
    )

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val scannerState = rememberBarcodeScannerState()
    var dialogState by remember { mutableStateOf<ScanDialogState>(ScanDialogState.None) }
    // True while a scanned code is being looked up in the DB -- keeps the camera from
    // firing off a second lookup for the same/next frame before the first one resolves.
    var isLookingUp by remember { mutableStateOf(false) }

    // Tap-to-focus feedback: where the user last tapped, and a fading ring drawn there.
    // focusTapId is bumped on every tap (even repeat taps at the same spot) so the
    // LaunchedEffect below always restarts the fade-out animation.
    var focusTapPosition by remember { mutableStateOf<Offset?>(null) }
    var focusTapId by remember { mutableIntStateOf(0) }
    val focusIndicatorAlpha = remember { Animatable(0f) }
    LaunchedEffect(focusTapId) {
        if (focusTapPosition != null) {
            focusIndicatorAlpha.snapTo(1f)
            focusIndicatorAlpha.animateTo(0f, animationSpec = tween(durationMillis = 500))
        }
    }

    fun handleBarcodeScanned(barcode: String) {
        if (dialogState !is ScanDialogState.None || isLookingUp) return
        isLookingUp = true
        // Confirm the read the moment it lands: the user is looking at the product, not the screen,
        // so a buzz is what actually tells them they can stop holding it still.
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        coroutineScope.launch {
            val existing = viewModel.findByBarcode(barcode)
            dialogState = if (existing != null && existing.quantity >= 1) {
                ScanDialogState.AlreadyHave(existing)
            } else {
                // Not in the table at all, or present with quantity 0 -- either way,
                // "you don't currently have this" leads to the same "add it?" prompt.
                ScanDialogState.ConfirmAdd(barcode, existing)
            }
            isLookingUp = false
        }
    }

    Scaffold { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.check_paint_title),
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.padding(16.dp)
            )

            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize()
                ) {
                    BarcodeScannerCamera(
                        state = scannerState,
                        // Pause scanning while a popup is up or a lookup is in flight, so the
                        // same barcode scanned across many frames doesn't queue up more popups.
                        scanningEnabled = dialogState is ScanDialogState.None && !isLookingUp,
                        onBarcodeScanned = ::handleBarcodeScanned,
                        onFocusTap = { position ->
                            focusTapPosition = position
                            focusTapId++
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                    // "Reading it" takes priority over "you may be too close": once a barcode has
                    // actually been seen, proximity clearly isn't the problem any more.
                    val statusHint = when {
                        scannerState.isConfirming -> stringResource(R.string.scan_confirming_hint)
                        scannerState.scanStalled -> scannerState.lens?.minFocusCm
                            ?.let { stringResource(R.string.scan_too_close_hint, "%.0f".format(it)) }
                        else -> null
                    }
                    ScanFrameOverlay(
                        statusHint = statusHint,
                        modifier = Modifier.fillMaxSize()
                    )
                    FocusIndicator(
                        position = focusTapPosition,
                        alpha = focusIndicatorAlpha.value,
                        modifier = Modifier.fillMaxSize()
                    )
                    ScannerControls(
                        state = scannerState,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(stringResource(R.string.camera_permission_not_granted))
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Button(
                onClick = { navController.popBackStack() },
                modifier = Modifier.padding(bottom = 16.dp)
            ) {
                Text(stringResource(R.string.action_back))
            }
        }
    }

    when (val state = dialogState) {
        is ScanDialogState.None -> Unit

        is ScanDialogState.AlreadyHave -> {
            AlertDialog(
                onDismissRequest = { dialogState = ScanDialogState.None },
                title = { Text(stringResource(R.string.already_in_stock_title)) },
                text = {
                    Text(
                        pluralStringResource(
                            R.plurals.already_have_units,
                            state.item.quantity,
                            state.item.quantity
                        )
                    )
                },
                confirmButton = {
                    // Quick +1 without leaving this screen or opening the full edit form --
                    // handy while physically restocking a shelf.
                    Button(onClick = {
                        viewModel.incrementQuantity(state.item) {
                            dialogState = ScanDialogState.None
                        }
                    }) { Text(stringResource(R.string.increment_unit_button)) }
                },
                dismissButton = {
                    TextButton(onClick = { dialogState = ScanDialogState.None }) { Text(stringResource(R.string.action_ok)) }
                }
            )
        }

        is ScanDialogState.ConfirmAdd -> {
            AlertDialog(
                onDismissRequest = { dialogState = ScanDialogState.None },
                title = { Text(stringResource(R.string.not_in_stock_title)) },
                text = { Text(stringResource(R.string.not_in_stock_message)) },
                confirmButton = {
                    TextButton(onClick = {
                        // Future: brand/description/name would come pre-filled from an external
                        // barcode -> product catalog here; see CatalogLookup for the plan.
                        val catalogEntry = viewModel.lookupCatalog(state.barcode)
                        dialogState = ScanDialogState.AddItem(
                            barcode = state.barcode,
                            existing = state.existing,
                            prefillBrand = state.existing?.brand ?: catalogEntry?.brand.orEmpty(),
                            prefillDescription = state.existing?.description ?: catalogEntry?.description.orEmpty(),
                            prefillName = state.existing?.name ?: catalogEntry?.name.orEmpty()
                        )
                    }) { Text(stringResource(R.string.action_yes)) }
                },
                dismissButton = {
                    TextButton(onClick = { dialogState = ScanDialogState.None }) { Text(stringResource(R.string.action_no)) }
                }
            )
        }

        is ScanDialogState.AddItem -> {
            AddScannedItemDialog(
                barcode = state.barcode,
                initialBrand = state.prefillBrand,
                initialDescription = state.prefillDescription,
                initialName = state.prefillName,
                onDismiss = { dialogState = ScanDialogState.None },
                onConfirm = { brand, description, name ->
                    viewModel.addOrRestockItem(
                        barcode = state.barcode,
                        brand = brand,
                        description = description,
                        name = name,
                        existing = state.existing
                    ) {
                        dialogState = ScanDialogState.None
                    }
                }
            )
        }
    }
}

/** Add-item popup for a freshly scanned barcode: barcode is read-only, the rest is editable. */
@Composable
private fun AddScannedItemDialog(
    barcode: String,
    initialBrand: String,
    initialDescription: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (brand: String, description: String, name: String) -> Unit
) {
    var brand by remember { mutableStateOf(initialBrand) }
    var description by remember { mutableStateOf(initialDescription) }
    var name by remember { mutableStateOf(initialName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_new_item_dialog_title)) },
        text = {
            Column {
                OutlinedTextField(
                    value = barcode,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text(stringResource(R.string.label_barcode)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text(stringResource(R.string.label_brand)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.label_description)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.label_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(brand.trim(), description.trim(), name.trim()) },
                enabled = name.isNotBlank()
            ) {
                Text(stringResource(R.string.action_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

/**
 * Torch toggle, current zoom readout, and (in debug builds) which lens is in use.
 *
 * The torch earns its place at close range specifically: holding a phone a few centimetres from a
 * paint can means the phone itself shadows the label, and a barcode in shadow is a barcode the
 * decoder has to work much harder to find.
 */
@Composable
private fun ScannerControls(state: BarcodeScannerState, modifier: Modifier = Modifier) {
    if (!state.isReady) return
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (state.hasTorch) {
            FilledIconButton(
                onClick = { state.toggleTorch() },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (state.torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                    contentDescription = stringResource(
                        if (state.torchEnabled) R.string.cd_torch_off else R.string.cd_torch_on
                    )
                )
            }
        }
        // Only offered when the device actually has a second lens worth switching to. The macro lens
        // is the default; the main one is there for barcodes too big to fit at macro range, and for
        // working around glare on a glossy label.
        if (state.canSwitchLens) {
            FilledIconButton(
                onClick = { state.toggleLens() },
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White
                )
            ) {
                Icon(
                    imageVector = if (state.isUsingMacroLens) Icons.Filled.CenterFocusStrong else Icons.Filled.Landscape,
                    contentDescription = stringResource(
                        if (state.isUsingMacroLens) R.string.cd_lens_switch_to_main else R.string.cd_lens_switch_to_macro
                    )
                )
            }
        }
        if (state.canZoom && state.zoomRatio > 1.05f) {
            ScannerChip(text = stringResource(R.string.zoom_ratio_label, "%.1f".format(state.zoomRatio)))
        }
        // Debug-only: tells you at a glance whether the closest-focusing lens was actually picked,
        // which is the first thing to check if close-up scanning is soft on a new device.
        if (BuildConfig.DEBUG) {
            state.lens?.let { ScannerChip(text = it.describe()) }
        }
    }
}

@Composable
private fun ScannerChip(text: String) {
    Text(
        text = text,
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}

/**
 * Dimmed overlay with a clear "window" (plus hint labels) showing the user where to hold the
 * barcode. Purely a visual guide -- scanning still runs against the full frame, though when several
 * barcodes are visible the one nearest this window's centre is the one that wins.
 *
 * The window is a landscape rectangle rather than a square because that is the shape of the thing
 * being aimed at: an EAN-13 is roughly 37mm x 26mm, and held close enough to fill a square guide it
 * would overflow the sides long before it filled the height.
 */
@Composable
private fun ScanFrameOverlay(statusHint: String?, modifier: Modifier = Modifier) {
    Box(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                // BlendMode.Clear below needs an offscreen compositing layer to punch a
                // transparent hole -- without this it just blends black-on-black.
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            val frameWidth = size.width * SCAN_FRAME_WIDTH_FRACTION
            // Capped against the view height so the window keeps its shape on short or landscape
            // layouts instead of running off the screen.
            val frameHeight = (frameWidth / SCAN_FRAME_ASPECT)
                .coerceAtMost(size.height * SCAN_FRAME_MAX_HEIGHT_FRACTION)
            val frameSize = Size(frameWidth, frameHeight)
            val topLeft = Offset(
                x = (size.width - frameWidth) / 2f,
                y = (size.height - frameHeight) / 2f
            )
            val cornerRadius = CornerRadius(16.dp.toPx())

            drawRect(color = Color.Black.copy(alpha = 0.55f))
            drawRoundRect(
                color = Color.Transparent,
                topLeft = topLeft,
                size = frameSize,
                cornerRadius = cornerRadius,
                blendMode = BlendMode.Clear
            )
            drawRoundRect(
                color = Color.White,
                topLeft = topLeft,
                size = frameSize,
                cornerRadius = cornerRadius,
                style = Stroke(width = 3.dp.toPx())
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.scan_frame_hint),
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                text = stringResource(R.string.scan_gesture_hint),
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.labelSmall
            )
            if (statusHint != null) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = statusHint,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }
    }
}

/** Brief fading ring at the last tap-to-focus point, mirroring native camera apps. */
@Composable
private fun FocusIndicator(position: Offset?, alpha: Float, modifier: Modifier = Modifier) {
    if (position == null || alpha <= 0f) return
    Canvas(modifier = modifier) {
        drawCircle(
            color = Color.White.copy(alpha = alpha),
            radius = 28.dp.toPx(),
            center = position,
            style = Stroke(width = 2.dp.toPx())
        )
    }
}
