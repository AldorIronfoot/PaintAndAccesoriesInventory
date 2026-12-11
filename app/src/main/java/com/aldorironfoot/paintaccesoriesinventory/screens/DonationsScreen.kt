package com.aldorironfoot.paintaccesoriesinventory.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme

@Composable
fun DonationsScreen(navController: NavController) {
    InfoScreenScaffold(titleRes = R.string.donations_title, navController = navController) {
        Text(
            text = stringResource(R.string.donations_body),
            style = MaterialTheme.typography.bodyLarge
        )
        ExternalLinkButton(
            labelRes = R.string.donations_paypal_button,
            url = stringResource(R.string.donations_paypal_url),
            icon = Icons.Default.Favorite
        )
    }
}

@Preview(showBackground = true)
@Composable
fun DonationsScreenPreview() {
    PaintAccesoriesInventoryTheme {
        DonationsScreen(rememberNavController())
    }
}
