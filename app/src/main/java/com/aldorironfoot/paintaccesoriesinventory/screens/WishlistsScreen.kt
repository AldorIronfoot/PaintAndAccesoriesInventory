package com.aldorironfoot.paintaccesoriesinventory.screens

import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.Routes
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistSummary
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WishlistEvent
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WishlistViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishlistsScreen(
    navController: NavController,
    viewModel: WishlistViewModel = viewModel()
) {
    val wishlists by viewModel.wishlists.collectAsState()
    var showCreateDialog by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<WishlistSummary?>(null) }
    var deleting by remember { mutableStateOf<WishlistSummary?>(null) }

    // Creating a list is always followed by wanting to fill it, so drop the user straight in.
    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            if (event is WishlistEvent.Created) {
                navController.navigate(Routes.wishlist(event.wishlistId))
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.wishlists_title)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
                        )
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showCreateDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_create_wishlist))
            }
        }
    ) { innerPadding ->
        if (wishlists.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.wishlists_empty),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(wishlists, key = { it.wishlistId }) { wishlist ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { navController.navigate(Routes.wishlist(wishlist.wishlistId)) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = wishlist.name,
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = pluralStringResource(
                                        R.plurals.wishlist_paint_count,
                                        wishlist.itemCount,
                                        wishlist.itemCount
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { renaming = wishlist }) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = stringResource(R.string.cd_rename_wishlist, wishlist.name)
                                )
                            }
                            IconButton(onClick = { deleting = wishlist }) {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = stringResource(R.string.cd_delete_wishlist, wishlist.name)
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        WishlistNameDialog(
            titleRes = R.string.wishlist_create_title,
            initialName = "",
            onDismiss = { showCreateDialog = false },
            onConfirm = { name ->
                showCreateDialog = false
                viewModel.createWishlist(name)
            }
        )
    }

    renaming?.let { target ->
        WishlistNameDialog(
            titleRes = R.string.wishlist_rename_title,
            initialName = target.name,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                viewModel.renameWishlist(target.wishlistId, name)
            }
        )
    }

    deleting?.let { target ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(stringResource(R.string.wishlist_delete_title)) },
            text = { Text(stringResource(R.string.wishlist_delete_message, target.name)) },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    viewModel.deleteWishlist(target.wishlistId)
                }) { Text(stringResource(R.string.action_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

/** Shared by create and rename: same single field, same validation. */
@Composable
private fun WishlistNameDialog(
    titleRes: Int,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(titleRes)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.wishlist_name_label)) },
                placeholder = { Text(stringResource(R.string.wishlist_name_placeholder)) },
                singleLine = true
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(name) },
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
private fun WishlistsScreenPreview() {
    PaintAccesoriesInventoryTheme {
        WishlistsScreen(rememberNavController())
    }
}
