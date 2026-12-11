package com.aldorironfoot.paintaccesoriesinventory.screens

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.navigation.NavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import java.text.NumberFormat

/**
 * Shared frame for the read-only screens behind the overflow menu: a title bar with a
 * back arrow over a scrolling column. They hold nothing but text and links, so the
 * padding and scroll behaviour live here rather than being repeated three times.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoScreenScaffold(
    @StringRes titleRes: Int,
    navController: NavController,
    content: @Composable ColumnScope.() -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(titleRes)) },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.action_back)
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            content = content
        )
    }
}

/**
 * The catalogue's brands as a readable list — "AK, AMMO … and Vallejo".
 *
 * Built from the bundled CSV rather than typed into the copy, so the About and FAQ text follows
 * the catalogue instead of drifting from it. The joining words are string resources because
 * "and"/"y"/"et" are not interchangeable.
 *
 * Blank in a @Preview, where CatalogLookup.init has never run.
 */
@Composable
fun catalogBrandList(): String {
    val separator = stringResource(R.string.list_separator)
    val lastSeparator = stringResource(R.string.list_last_separator)
    // Remembered because CatalogLookup.brands() walks and sorts every catalogue row: cheap
    // once, wasteful on every recomposition. Keyed on the separators so a locale change,
    // which is the only thing that alters the result, still rebuilds it.
    return remember(separator, lastSeparator) {
        val brands = CatalogLookup.brands()
        when (brands.size) {
            0 -> ""
            1 -> brands.first()
            else -> brands.dropLast(1).joinToString(separator) + lastSeparator + brands.last()
        }
    }
}

/**
 * How many distinct paints the catalogue holds, grouped for the reader's locale -- "4,249" in
 * English, "4.249" in Spanish. Formatted here rather than with a %d in the string so the
 * grouping is the locale's own.
 */
@Composable
fun catalogPaintCount(): String =
    remember { NumberFormat.getInstance().format(CatalogLookup.productCount()) }

/** Button that hands a URL to whichever app claims it — the browser, Instagram, PayPal. */
@Composable
fun ExternalLinkButton(
    @StringRes labelRes: Int,
    url: String,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    // Resolved in composable scope; the click lambda is not.
    val failureMessage = stringResource(R.string.link_open_failed)
    Button(
        onClick = { openExternalUrl(context, url, failureMessage) },
        modifier = modifier
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(labelRes))
    }
}

/**
 * Button that opens the device's mail app with the address and subject already filled in,
 * leaving the body for the sender to write.
 */
@Composable
fun EmailLinkButton(
    @StringRes labelRes: Int,
    address: String,
    @StringRes subjectRes: Int,
    icon: ImageVector,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val subject = stringResource(subjectRes)
    val failureMessage = stringResource(R.string.email_open_failed)
    Button(
        onClick = { openEmailDraft(context, address, subject, failureMessage) },
        modifier = modifier
    ) {
        Icon(icon, contentDescription = null)
        Spacer(Modifier.width(8.dp))
        Text(stringResource(labelRes))
    }
}

/**
 * ACTION_SENDTO is what mail apps register for, so it is tried first; a few only claim the
 * mailto scheme under ACTION_VIEW, hence the second attempt before giving up.
 *
 * The address goes through Uri.fromParts rather than string concatenation so it is never
 * double-encoded, and the subject travels as an extra so it needs no encoding at all.
 */
private fun openEmailDraft(
    context: Context,
    address: String,
    subject: String,
    failureMessage: String
) {
    val mailto = Uri.fromParts("mailto", address, null)
    for (action in listOf(Intent.ACTION_SENDTO, Intent.ACTION_VIEW)) {
        try {
            context.startActivity(Intent(action, mailto).putExtra(Intent.EXTRA_SUBJECT, subject))
            return
        } catch (_: ActivityNotFoundException) {
            // Fall through to the next action.
        }
    }
    Toast.makeText(context, failureMessage, Toast.LENGTH_LONG).show()
}

/** Also used by the wish list screen's "find this to buy" links. */
internal fun openExternalUrl(context: Context, url: String, failureMessage: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
    } catch (_: ActivityNotFoundException) {
        // A device with no browser and no app registered for the link — rare, but the
        // alternative is the whole app going down on a tap.
        Toast.makeText(context, failureMessage, Toast.LENGTH_LONG).show()
    }
}
