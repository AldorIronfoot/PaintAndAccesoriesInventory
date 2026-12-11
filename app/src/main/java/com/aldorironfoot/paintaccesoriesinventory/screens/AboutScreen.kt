package com.aldorironfoot.paintaccesoriesinventory.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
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
fun AboutScreen(navController: NavController) {
    InfoScreenScaffold(titleRes = R.string.about_title, navController = navController) {
        Text(
            // Paint count and brand list come from the bundled catalogue, not from the copy --
            // see catalogBrandList(). Swapping the CSV updates this paragraph by itself.
            text = stringResource(R.string.about_body, catalogPaintCount(), catalogBrandList()),
            style = MaterialTheme.typography.bodyLarge
        )
        ExternalLinkButton(
            labelRes = R.string.about_instagram_button,
            url = stringResource(R.string.about_instagram_url),
            icon = Icons.AutoMirrored.Filled.OpenInNew
        )
    }
}

@Preview(showBackground = true)
@Composable
fun AboutScreenPreview() {
    PaintAccesoriesInventoryTheme {
        AboutScreen(rememberNavController())
    }
}
