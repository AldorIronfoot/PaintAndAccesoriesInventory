package com.aldorironfoot.paintaccesoriesinventory.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Email
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.compose.rememberNavController
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.ui.theme.PaintAccesoriesInventoryTheme

private data class FaqEntry(
    @param:StringRes val question: Int,
    @param:StringRes val answer: Int,
    /** Answer takes a single %1$s, filled with the catalogue's brand list at render time. */
    val takesBrandList: Boolean = false
)

// Order is the order they appear on screen. Add a pair here and to all three
// strings.xml files to add a question.
private val FAQ_ENTRIES = listOf(
    FaqEntry(R.string.faq_q_brands, R.string.faq_a_brands, takesBrandList = true),
    FaqEntry(R.string.faq_q_other_brands, R.string.faq_a_other_brands),
    FaqEntry(R.string.faq_q_slow, R.string.faq_a_slow)
)

/**
 * The questions and the "tell me what's broken" invitation on one screen.
 *
 * These were two separate destinations (FAQ, Feedback) until they were merged: both are short,
 * and they answer the same impulse a beat apart — someone whose question is not in the list
 * below is exactly the person who should be writing to me, and making them back out to a menu
 * to find that out lost most of them. The contact buttons sit under the answers for that
 * reason, not merely to save a menu row.
 */
@Composable
fun HelpScreen(navController: NavController) {
    val brandList = catalogBrandList()
    InfoScreenScaffold(titleRes = R.string.help_title, navController = navController) {
        Text(
            text = stringResource(R.string.help_faq_heading),
            style = MaterialTheme.typography.titleLarge
        )
        FAQ_ENTRIES.forEach { entry ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(entry.question),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = if (entry.takesBrandList) {
                        stringResource(entry.answer, brandList)
                    } else {
                        stringResource(entry.answer)
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        }

        HorizontalDivider()

        Text(
            text = stringResource(R.string.help_suggestions_heading),
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            text = stringResource(R.string.feedback_body),
            style = MaterialTheme.typography.bodyMedium
        )
        // ig.me/m opens the message thread directly in the Instagram app, and falls back to
        // the web version of it in a browser when the app isn't installed.
        ExternalLinkButton(
            labelRes = R.string.feedback_instagram_button,
            url = stringResource(R.string.feedback_instagram_url),
            icon = Icons.AutoMirrored.Filled.Send
        )
        EmailLinkButton(
            labelRes = R.string.feedback_email_button,
            address = stringResource(R.string.feedback_email_address),
            subjectRes = R.string.feedback_email_subject,
            icon = Icons.Default.Email
        )
        Text(
            text = stringResource(
                R.string.feedback_contact_details,
                stringResource(R.string.feedback_instagram_handle),
                stringResource(R.string.feedback_email_address)
            ),
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Preview(showBackground = true)
@Composable
fun HelpScreenPreview() {
    PaintAccesoriesInventoryTheme {
        HelpScreen(rememberNavController())
    }
}
