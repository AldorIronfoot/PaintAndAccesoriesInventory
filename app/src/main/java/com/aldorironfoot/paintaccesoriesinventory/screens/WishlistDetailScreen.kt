package com.aldorironfoot.paintaccesoriesinventory.screens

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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.Routes
import com.aldorironfoot.paintaccesoriesinventory.data.StoreLinks
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistItemSource
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WishlistDetailViewModel
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WishlistRow

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WishlistDetailScreen(
    navController: NavController,
    wishlistId: Long,
    viewModel: WishlistDetailViewModel = viewModel()
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current

    val storeDomain = stringResource(R.string.store_search_domain)
    val affiliateTag = stringResource(R.string.store_affiliate_tag)
    val linkFailure = stringResource(R.string.link_open_failed)

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = state.name.ifBlank { stringResource(R.string.wishlists_title) },
                            style = MaterialTheme.typography.titleLarge
                        )
                        if (state.rows.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.wishlist_still_needed, state.stillNeeded, state.rows.size),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                },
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
            FloatingActionButton(onClick = { navController.navigate(Routes.wishlistAdd(wishlistId)) }) {
                Icon(Icons.Default.Add, contentDescription = stringResource(R.string.cd_add_paint_to_wishlist))
            }
        }
    ) { innerPadding ->
        if (state.rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stringResource(R.string.wishlist_empty),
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
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(vertical = 12.dp)
            ) {
                items(state.rows, key = { it.item.wishlistItemId }) { row ->
                    WishlistItemCard(
                        row = row,
                        onBuy = {
                            openExternalUrl(
                                context,
                                StoreLinks.searchUrl(
                                    domain = storeDomain,
                                    affiliateTag = affiliateTag,
                                    brand = row.item.brand,
                                    name = row.item.name
                                ),
                                linkFailure
                            )
                        },
                        onRemove = { viewModel.removeItem(row.item) }
                    )
                }
                if (StoreLinks.isAffiliate(affiliateTag)) {
                    // Only shown when the links actually earn a commission — with no tag
                    // configured there is nothing to disclose.
                    item {
                        Text(
                            text = stringResource(R.string.store_affiliate_disclosure),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 8.dp, bottom = 24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WishlistItemCard(
    row: WishlistRow,
    onBuy: () -> Unit,
    onRemove: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = row.item.name,
                    style = MaterialTheme.typography.titleSmall,
                    // Struck through when it's already in stock: the list reads as a shopping
                    // list, so what's handled should look handled.
                    textDecoration = if (row.owned) TextDecoration.LineThrough else null
                )
                val subtitle = listOf(row.item.brand, row.item.description)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (row.owned) {
                        Icon(
                            Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier.padding(end = 2.dp)
                        )
                        Text(
                            text = stringResource(R.string.wishlist_in_stock),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    if (row.item.source == WishlistItemSource.MANUAL) {
                        Text(
                            text = stringResource(R.string.wishlist_source_manual),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (!row.owned) {
                IconButton(onClick = onBuy) {
                    Icon(
                        Icons.Default.ShoppingCart,
                        contentDescription = stringResource(R.string.cd_find_to_buy, row.item.name)
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Default.Delete,
                    contentDescription = stringResource(R.string.cd_remove_from_wishlist, row.item.name)
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun WishlistDetailScreenPreview() {
    PaintAccesoriesInventoryTheme {
        WishlistDetailScreen(rememberNavController(), wishlistId = 1L)
    }
}
