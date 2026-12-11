package com.aldorironfoot.paintaccesoriesinventory.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.AddItemEvent
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.AddWishlistItemViewModel
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.PaintSource

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWishlistItemScreen(
    navController: NavController,
    viewModel: AddWishlistItemViewModel = viewModel()
) {
    val source by viewModel.source.collectAsState()
    val query by viewModel.query.collectAsState()
    val catalogResults by viewModel.catalogResults.collectAsState()
    val inventoryResults by viewModel.inventoryResults.collectAsState()
    val context = LocalContext.current
    var showManualDialog by remember { mutableStateOf(false) }

    // Resolved in composable scope; the collector below isn't.
    val addedTemplate = stringResource(R.string.wishlist_added_toast)
    val alreadyTemplate = stringResource(R.string.wishlist_already_on_list_toast)
    val nameRequired = stringResource(R.string.wishlist_name_required_toast)

    // The user stays on this screen to add several paints in a row, so each add confirms with
    // a toast rather than navigating away.
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            val message = when (event) {
                is AddItemEvent.Added -> String.format(addedTemplate, event.name)
                is AddItemEvent.AlreadyOnList -> String.format(alreadyTemplate, event.name)
                AddItemEvent.NameRequired -> nameRequired
            }
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.wishlist_add_paint_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showManualDialog = true }) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = stringResource(R.string.wishlist_add_manually)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp)
        ) {
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                PaintSource.entries.forEachIndexed { index, entry ->
                    SegmentedButton(
                        selected = source == entry,
                        onClick = { viewModel.onSourceChange(entry) },
                        shape = SegmentedButtonDefaults.itemShape(index, PaintSource.entries.size)
                    ) {
                        Text(
                            stringResource(
                                when (entry) {
                                    PaintSource.CATALOG -> R.string.wishlist_source_catalog
                                    PaintSource.INVENTORY -> R.string.wishlist_source_inventory
                                }
                            )
                        )
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = viewModel::onQueryChange,
                label = { Text(stringResource(R.string.wishlist_search_label)) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp)
            )

            val isEmpty = when (source) {
                PaintSource.CATALOG -> catalogResults.isEmpty()
                PaintSource.INVENTORY -> inventoryResults.isEmpty()
            }
            if (isEmpty) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Text(
                        text = stringResource(
                            when (source) {
                                PaintSource.CATALOG -> R.string.wishlist_no_catalog_matches
                                PaintSource.INVENTORY -> R.string.wishlist_no_inventory_matches
                            }
                        ),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    when (source) {
                        PaintSource.CATALOG -> items(catalogResults, key = { it.barcode }) { product ->
                            PaintRow(
                                title = product.name,
                                subtitle = listOf(product.brand, product.description)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                onAdd = { viewModel.addFromCatalog(product) }
                            )
                        }

                        PaintSource.INVENTORY -> items(inventoryResults, key = { it.internalId }) { item ->
                            PaintRow(
                                title = item.name,
                                subtitle = listOf(item.brand, item.description)
                                    .filter { it.isNotBlank() }.joinToString(" · "),
                                onAdd = { viewModel.addFromInventory(item) }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showManualDialog) {
        ManualPaintDialog(
            onDismiss = { showManualDialog = false },
            onConfirm = { brand, name, description, barcode ->
                showManualDialog = false
                viewModel.addManual(brand = brand, name = name, description = description, barcode = barcode)
            }
        )
    }
}

@Composable
private fun PaintRow(title: String, subtitle: String, onAdd: () -> Unit) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge)
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onAdd) {
                Icon(
                    Icons.Default.Add,
                    contentDescription = stringResource(R.string.cd_add_paint_named, title)
                )
            }
        }
        HorizontalDivider()
    }
}

/**
 * Hand-entry, for whatever the bundled catalogue doesn't reach — a new release, a bottle with
 * no barcode, a brand that isn't in the CSV yet. Only the name is required: someone jotting down "that bright turquoise" in
 * the middle of a recipe shouldn't be stopped to fill in a form.
 */
@Composable
private fun ManualPaintDialog(
    onDismiss: () -> Unit,
    onConfirm: (brand: String, name: String, description: String, barcode: String) -> Unit
) {
    var brand by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var barcode by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.wishlist_add_manually)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.label_name)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = brand,
                    onValueChange = { brand = it },
                    label = { Text(stringResource(R.string.label_brand)) },
                    placeholder = { Text(stringResource(R.string.wishlist_brand_placeholder)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text(stringResource(R.string.label_description)) },
                    singleLine = true
                )
                OutlinedTextField(
                    value = barcode,
                    onValueChange = { barcode = it },
                    label = { Text(stringResource(R.string.wishlist_barcode_optional)) },
                    singleLine = true
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(brand, name, description, barcode) },
                enabled = name.isNotBlank()
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Preview(showBackground = true)
@Composable
private fun AddWishlistItemScreenPreview() {
    PaintAccesoriesInventoryTheme {
        AddWishlistItemScreen(rememberNavController())
    }
}
