package com.aldorironfoot.paintaccesoriesinventory.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogProduct
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.CsvEvent
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.FilterField
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.InventoryViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InventoryScreen(
    navController: NavController,
    viewModel: InventoryViewModel = viewModel()
) {
    val items by viewModel.items.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val filters by viewModel.filters.collectAsState()
    val catalogQuery by viewModel.catalogQuery.collectAsState()
    val catalogResults by viewModel.catalogResults.collectAsState()
    val importPreview by viewModel.importPreview.collectAsState()
    val importInProgress by viewModel.importInProgress.collectAsState()
    val context = LocalContext.current

    var showFilterPanel by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }

    // SAF pickers: the user chooses where the export goes / which file to import, so no
    // storage permission is needed for either direction.
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv"),
        onResult = { uri -> uri?.let(viewModel::exportCsv) }
    )
    val importLauncher = rememberLauncherForActivityResult(
        // GetContent (rather than OpenDocument's exact mime match) because a lot of file
        // providers mislabel .csv as text/plain or application/octet-stream.
        contract = ActivityResultContracts.GetContent(),
        onResult = { uri -> uri?.let(viewModel::importCsv) }
    )

    // Resolved here (composable scope, via stringResource) rather than with
    // context.getString(...) inside the collect lambda below, which isn't composable scope --
    // the %d/%s placeholders are filled in per-event with String.format below instead.
    val exportSuccessTemplate = stringResource(R.string.toast_export_success)
    val exportFailureTemplate = stringResource(R.string.toast_export_failure)
    val importSuccessTemplate = stringResource(R.string.toast_import_success)
    val importSuccessSkippedTemplate = stringResource(R.string.toast_import_success_skipped)
    val importFailureTemplate = stringResource(R.string.toast_import_failure)
    val importEmptyMessage = stringResource(R.string.toast_import_empty)

    LaunchedEffect(Unit) {
        viewModel.csvEvents.collect { event ->
            val message = when (event) {
                is CsvEvent.ImportEmpty -> importEmptyMessage
                is CsvEvent.ExportSuccess -> String.format(exportSuccessTemplate, event.count)
                is CsvEvent.ExportFailure -> String.format(exportFailureTemplate, event.message)
                is CsvEvent.ImportSuccess -> if (event.skipped > 0) {
                    String.format(importSuccessSkippedTemplate, event.added, event.updated, event.skipped)
                } else {
                    String.format(importSuccessTemplate, event.added, event.updated)
                }
                is CsvEvent.ImportFailure -> String.format(importFailureTemplate, event.message)
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_add_item))
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.inventory_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { importLauncher.launch("*/*") },
                    // Reading and matching a few hundred rows takes a moment; a second tap
                    // meanwhile would stage a second import over the top of the first.
                    enabled = !importInProgress
                ) {
                    Icon(Icons.Default.FileUpload, contentDescription = stringResource(R.string.cd_import_csv))
                }
                IconButton(onClick = { exportLauncher.launch("paint_inventory.csv") }) {
                    Icon(Icons.Default.FileDownload, contentDescription = stringResource(R.string.cd_export_csv))
                }
            }

            // Search (matches by name) + filter menu (brand / description / name)
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = viewModel::onSearchQueryChange,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(stringResource(R.string.inventory_search_placeholder)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true
                )
                Spacer(modifier = Modifier.width(8.dp))
                Box {
                    IconButton(onClick = { showFilterPanel = true }) {
                        Icon(Icons.Default.FilterList, contentDescription = stringResource(R.string.cd_filters))
                    }
                    FilterPanel(
                        expanded = showFilterPanel,
                        onDismiss = { showFilterPanel = false },
                        onAddFilter = { field, value -> viewModel.addFilter(field, value) }
                    )
                }
            }

            if (filters.isNotEmpty()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    filters.forEach { filter ->
                        Spacer(modifier = Modifier.width(4.dp))
                        FilterChip(
                            selected = true,
                            onClick = { viewModel.removeFilter(filter) },
                            label = {
                                Text(
                                    stringResource(
                                        R.string.filter_chip_label,
                                        filter.field.displayName(),
                                        filter.value
                                    )
                                )
                            },
                            trailingIcon = {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_remove_filter))
                            }
                        )
                    }
                }
            }

            if (importInProgress) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                Text(
                    text = stringResource(R.string.import_matching_progress),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Table header
            Row(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                Text(stringResource(R.string.label_brand), modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.label_name), modifier = Modifier.weight(1.2f), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.label_description), modifier = Modifier.weight(0.8f), fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.label_qty_short), modifier = Modifier.weight(0.5f), fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.width(48.dp))
            }
            HorizontalDivider()

            if (items.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.no_items_found), style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(items, key = { it.internalId }) { item ->
                        InventoryRow(item = item, onSave = viewModel::updateItem)
                        HorizontalDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = { navController.popBackStack() },
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                Text(stringResource(R.string.action_back))
            }
        }
    }

    if (showAddDialog) {
        AddItemDialog(
            catalogQuery = catalogQuery,
            catalogResults = catalogResults,
            onCatalogQueryChange = viewModel::onCatalogQueryChange,
            onDismiss = {
                showAddDialog = false
                // Leaving the query behind would greet the next open with a stale search.
                viewModel.onCatalogQueryChange("")
            },
            onConfirm = { barcode, brand, description, name, quantity ->
                viewModel.addItem(barcode, brand, description, name, quantity)
                showAddDialog = false
                viewModel.onCatalogQueryChange("")
            }
        )
    }

    importPreview?.let { preview ->
        ImportPreviewDialog(
            preview = preview,
            onSetIncluded = viewModel::setCandidateIncluded,
            onSetMatch = viewModel::setCandidateMatch,
            onSetQuantity = viewModel::setCandidateQuantity,
            onSearchCatalog = viewModel::searchCatalogProducts,
            onConfirm = viewModel::confirmImport,
            onCancel = viewModel::cancelImport
        )
    }
}

/** Localized label for a filter field, used both in the segmented picker and the filter chips. */
@Composable
private fun FilterField.displayName(): String = when (this) {
    FilterField.NAME -> stringResource(R.string.label_name)
    FilterField.BRAND -> stringResource(R.string.label_brand)
    FilterField.DESCRIPTION -> stringResource(R.string.label_description)
}

/** Floating panel (anchored under the filter icon) to add a brand/color/name filter chip. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FilterPanel(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onAddFilter: (FilterField, String) -> Unit
) {
    var field by remember { mutableStateOf(FilterField.BRAND) }
    var value by remember { mutableStateOf("") }

    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(12.dp).width(240.dp)) {
            Text(stringResource(R.string.filter_add), style = MaterialTheme.typography.titleSmall)
            Spacer(modifier = Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow {
                FilterField.entries.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = field == option,
                        onClick = { field = option },
                        shape = SegmentedButtonDefaults.itemShape(index, FilterField.entries.size)
                    ) {
                        Text(option.displayName())
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(stringResource(R.string.label_value)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End) {
                Button(
                    onClick = {
                        onAddFilter(field, value)
                        value = ""
                        onDismiss()
                    },
                    enabled = value.isNotBlank()
                ) {
                    Text(stringResource(R.string.filter_add))
                }
            }
        }
    }
}

/** One inventory row, with a pencil icon that opens a floating menu to edit name/description/quantity. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InventoryRow(item: ItemEntity, onSave: (ItemEntity) -> Unit) {
    var menuExpanded by remember { mutableStateOf(false) }
    var editName by remember(item.internalId) { mutableStateOf(item.name) }
    var editDescription by remember(item.internalId) { mutableStateOf(item.description) }
    var editQuantity by remember(item.internalId) { mutableStateOf(item.quantity.toString()) }

    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(item.brand, modifier = Modifier.weight(1f))
        Text(item.name, modifier = Modifier.weight(1.2f))
        Text(item.description, modifier = Modifier.weight(0.8f))
        Text(item.quantity.toString(), modifier = Modifier.weight(0.5f))
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.cd_edit_item, item.name))
            }
            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                Column(modifier = Modifier.padding(12.dp).width(220.dp)) {
                    Text(stringResource(R.string.update_item_title), style = MaterialTheme.typography.titleSmall)
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editName,
                        onValueChange = { editName = it },
                        label = { Text(stringResource(R.string.label_name)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editDescription,
                        onValueChange = { editDescription = it },
                        label = { Text(stringResource(R.string.label_description)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = editQuantity,
                        onValueChange = { newValue -> if (newValue.all { it.isDigit() }) editQuantity = newValue },
                        label = { Text(stringResource(R.string.label_quantity)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.End
                    ) {
                        TextButton(onClick = { menuExpanded = false }) {
                            Text(stringResource(R.string.action_cancel))
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Button(onClick = {
                            onSave(
                                item.copy(
                                    name = editName.trim(),
                                    description = editDescription.trim(),
                                    quantity = editQuantity.toIntOrNull() ?: item.quantity
                                )
                            )
                            menuExpanded = false
                        }) {
                            Text(stringResource(R.string.action_save))
                        }
                    }
                }
            }
        }
    }
}

/**
 * Which half of the add form is showing.
 *
 * [CATALOG] is a shortcut, not a replacement: it fills the same fields [MANUAL] exposes and
 * then hands over to it, so hand entry stays reachable for the brands and one-offs the bundled
 * catalogue doesn't cover.
 */
private enum class AddItemMode { CATALOG, MANUAL }

@Composable
private fun AddItemDialog(
    catalogQuery: String,
    catalogResults: List<CatalogProduct>,
    onCatalogQueryChange: (String) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: (barcode: String, brand: String, description: String, name: String, quantity: Int) -> Unit
) {
    var mode by remember { mutableStateOf(AddItemMode.CATALOG) }
    var barcode by remember { mutableStateOf("") }
    var brand by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var quantity by remember { mutableStateOf("1") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.add_item_dialog_title)) },
        text = {
            Column {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AddItemMode.entries.forEachIndexed { index, entry ->
                        SegmentedButton(
                            selected = mode == entry,
                            onClick = { mode = entry },
                            shape = SegmentedButtonDefaults.itemShape(index, AddItemMode.entries.size)
                        ) {
                            Text(
                                stringResource(
                                    when (entry) {
                                        AddItemMode.CATALOG -> R.string.add_item_source_catalog
                                        AddItemMode.MANUAL -> R.string.add_item_source_manual
                                    }
                                )
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))

                if (mode == AddItemMode.CATALOG) {
                    OutlinedTextField(
                        value = catalogQuery,
                        onValueChange = onCatalogQueryChange,
                        label = { Text(stringResource(R.string.add_item_catalog_search_label)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    if (catalogResults.isEmpty()) {
                        Text(
                            text = stringResource(R.string.add_item_no_catalog_matches),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        // Bounded: a LazyColumn inside an AlertDialog has no height of its own
                        // to measure against, and would otherwise try to grow past the screen.
                        LazyColumn(modifier = Modifier.heightIn(max = 260.dp)) {
                            items(catalogResults, key = { it.barcode }) { product ->
                                CatalogPickRow(product) {
                                    // Fill the form and hand over to it rather than saving
                                    // outright: quantity still needs a value, and the user may
                                    // want to correct the catalogue's wording first.
                                    barcode = product.barcode
                                    brand = product.brand
                                    name = product.name
                                    description = product.description
                                    mode = AddItemMode.MANUAL
                                }
                            }
                        }
                    }
                } else {
                    OutlinedTextField(value = barcode, onValueChange = { barcode = it }, label = { Text(stringResource(R.string.label_barcode)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = brand, onValueChange = { brand = it }, label = { Text(stringResource(R.string.label_brand)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.label_name)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(value = description, onValueChange = { description = it }, label = { Text(stringResource(R.string.label_description)) }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = quantity,
                        onValueChange = { newValue -> if (newValue.all { it.isDigit() }) quantity = newValue },
                        label = { Text(stringResource(R.string.label_quantity)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(barcode.trim(), brand.trim(), description.trim(), name.trim(), quantity.toIntOrNull() ?: 0)
                },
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
 * One catalogue row in the add-item picker.
 *
 * The barcode is shown, and shown prominently, because here it is the thing being chosen: a
 * paint can carry several EANs and only the one printed on the bottle in hand is the right
 * one to store, since that is what a later scan of that bottle will produce. This is the exact
 * opposite of the wish list, which never uses the barcode and so collapses those rows away.
 */
@Composable
private fun CatalogPickRow(product: CatalogProduct, onPick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onPick)
            .padding(vertical = 8.dp)
    ) {
        Text(text = product.name, style = MaterialTheme.typography.bodyLarge)
        val subtitle = listOf(product.brand, product.description)
            .filter { it.isNotBlank() }
            .joinToString(" · ")
        if (subtitle.isNotBlank()) {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = product.barcode,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider()
    }
}
