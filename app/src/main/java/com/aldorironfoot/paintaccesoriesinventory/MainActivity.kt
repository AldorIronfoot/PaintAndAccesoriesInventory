package com.aldorironfoot.paintaccesoriesinventory

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.aldorironfoot.paintaccesoriesinventory.screens.AboutScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.AddWishlistItemScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.CheckPaintScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.DonationsScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.HelpScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.InventoryScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.WishlistDetailScreen
import com.aldorironfoot.paintaccesoriesinventory.screens.WishlistsScreen
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WISHLIST_ID_ARG

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            PaintAccesoriesInventoryTheme {
                AppNavigation()
            }
        }
    }
}

@Composable
fun AppNavigation() {
    val navController = rememberNavController()

    NavHost(navController = navController, startDestination = Routes.HOME) {
        composable(Routes.HOME) {
            MainScreen(navController)
        }
        composable(Routes.CHECK_PAINT) {
            CheckPaintScreen(navController)
        }
        composable(Routes.INVENTORY) {
            InventoryScreen(navController)
        }
        composable(Routes.ABOUT) {
            AboutScreen(navController)
        }
        composable(Routes.HELP) {
            HelpScreen(navController)
        }
        composable(Routes.DONATIONS) {
            DonationsScreen(navController)
        }
        composable(Routes.WISHLISTS) {
            WishlistsScreen(navController)
        }
        // The id is declared as a Long so it arrives in the destination's SavedStateHandle as
        // one, which is what the wish list view models read it back as.
        composable(
            route = Routes.WISHLIST_PATTERN,
            arguments = listOf(navArgument(WISHLIST_ID_ARG) { type = NavType.LongType })
        ) { entry ->
            WishlistDetailScreen(
                navController = navController,
                wishlistId = entry.arguments?.getLong(WISHLIST_ID_ARG) ?: 0L
            )
        }
        composable(
            route = Routes.WISHLIST_ADD_PATTERN,
            arguments = listOf(navArgument(WISHLIST_ID_ARG) { type = NavType.LongType })
        ) {
            AddWishlistItemScreen(navController)
        }
    }
}

/** The overflow menu entries, in the order they are listed. */
private val OVERFLOW_ITEMS = listOf(
    R.string.menu_about to Routes.ABOUT,
    R.string.menu_help to Routes.HELP,
    R.string.menu_donations to Routes.DONATIONS
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(navController: NavController) {
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        topBar = {
            // No title: the screen already leads with a headline, so the bar exists only
            // to host the overflow menu.
            TopAppBar(
                title = {},
                actions = {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            Icons.Default.MoreVert,
                            contentDescription = stringResource(R.string.cd_more_options)
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        OVERFLOW_ITEMS.forEach { (labelRes, route) ->
                            DropdownMenuItem(
                                text = { Text(stringResource(labelRes)) },
                                onClick = {
                                    menuExpanded = false
                                    navController.navigate(route)
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = stringResource(R.string.home_title),
                style = MaterialTheme.typography.headlineLarge,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(bottom = 48.dp)
            )

            Button(
                onClick = { navController.navigate(Routes.CHECK_PAINT) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_check_paint_button),
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = { navController.navigate(Routes.INVENTORY) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_check_inventory_button),
                    style = MaterialTheme.typography.bodyLarge
                )
            }

            Spacer(modifier = Modifier.height(20.dp))

            Button(
                onClick = { navController.navigate(Routes.WISHLISTS) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(64.dp)
            ) {
                Text(
                    text = stringResource(R.string.home_wishlists_button),
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
fun MainScreenPreview() {
    PaintAccesoriesInventoryTheme {
        MainScreen(rememberNavController())
    }
}
