package com.aldorironfoot.paintaccesoriesinventory.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.aldorironfoot.paintaccesoriesinventory.R
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatcher
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogProduct
import com.aldorironfoot.paintaccesoriesinventory.data.MatchBasis
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.ImportCandidate
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.ImportPreview
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.MatchTier

/**
 * The review step between choosing a CSV and writing it to the inventory.
 *
 * A full-screen [Dialog] rather than its own navigation destination: the staged import lives
 * in [com.aldorironfoot.paintaccesoriesinventory.viewmodel.InventoryViewModel], and a separate
 * destination would get its own instance of that view model and so its own empty preview.
 *
 * It opens on the rows that need attention. Three hundred confident matches are not worth a
 * person's time; the eleven doubtful ones are the entire point, so they are what the tab bar
 * lands on and what the confirm button counts down.
 */
@Composable
fun ImportPreviewDialog(
    preview: ImportPreview,
    onSetIncluded: (lineNumber: Int, include: Boolean) -> Unit,
    onSetMatch: (lineNumber: Int, product: CatalogProduct?) -> Unit,
    onSetQuantity: (lineNumber: Int, quantity: Int) -> Unit,
    onSearchCatalog: (String) -> List<CatalogProduct>,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    // Open on whichever pile actually needs a decision, falling back to the full list when
    // the whole file matched cleanly and there is nothing to decide.
    var tierFilter by remember {
        mutableStateOf(
            when {
                preview.count(MatchTier.NEEDS_REVIEW) > 0 -> MatchTier.NEEDS_REVIEW
                preview.count(MatchTier.UNMATCHED) > 0 -> MatchTier.UNMATCHED
                else -> null
            }
        )
    }
    var picking by remember { mutableStateOf<ImportCandidate?>(null) }

    val shown = preview.candidates.filter { tierFilter == null || it.tier == tierFilter }

    Dialog(
        onDismissRequest = onCancel,
        // The default dialog width is built for a question, not for three hundred rows with
        // a checkbox each.
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
                Text(
                    text = stringResource(R.string.import_preview_title),
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(top = 20.dp, bottom = 4.dp)
                )
                Text(
                    text = stringResource(
                        R.string.import_preview_subtitle,
                        preview.candidates.size,
                        preview.includedCount
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (preview.skippedLines > 0) {
                    Text(
                        text = stringResource(R.string.import_preview_skipped, preview.skippedLines),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    TierChip(
                        label = stringResource(R.string.import_filter_all, preview.candidates.size),
                        selected = tierFilter == null,
                        onClick = { tierFilter = null }
                    )
                    for (tier in MatchTier.entries) {
                        val count = preview.count(tier)
                        if (count == 0) continue
                        Spacer(modifier = Modifier.width(8.dp))
                        TierChip(
                            label = stringResource(tier.labelRes(), count),
                            selected = tierFilter == tier,
                            onClick = { tierFilter = tier }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider()

                if (shown.isEmpty()) {
                    Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text(
                            text = stringResource(R.string.import_preview_nothing_here),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(modifier = Modifier.weight(1f)) {
                        items(shown, key = { it.row.lineNumber }) { candidate ->
                            CandidateRow(
                                candidate = candidate,
                                onToggleInclude = { onSetIncluded(candidate.row.lineNumber, it) },
                                onChangeMatch = { picking = candidate },
                                onSetQuantity = { onSetQuantity(candidate.row.lineNumber, it) }
                            )
                            HorizontalDivider()
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onCancel) { Text(stringResource(R.string.action_cancel)) }
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(onClick = onConfirm, enabled = preview.includedCount > 0) {
                        Text(stringResource(R.string.import_preview_confirm, preview.includedCount))
                    }
                }
            }
        }
    }

    picking?.let { candidate ->
        MatchPickerDialog(
            candidate = candidate,
            onSearchCatalog = onSearchCatalog,
            onPick = { product ->
                onSetMatch(candidate.row.lineNumber, product)
                picking = null
            },
            onDismiss = { picking = null }
        )
    }
}

@Composable
private fun TierChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

private fun MatchTier.labelRes(): Int = when (this) {
    MatchTier.NEEDS_REVIEW -> R.string.import_filter_review
    MatchTier.UNMATCHED -> R.string.import_filter_unmatched
    MatchTier.CONFIDENT -> R.string.import_filter_confident
}

/**
 * One row of the preview: what the file said on top, what it is about to become underneath.
 *
 * Both halves are shown together on purpose. An import rewrites the user's own wording to the
 * catalogue's, and seeing "Macrage Blue" turn into "21-08 Macragge Blue" is what makes that
 * legible rather than mysterious.
 */
@Composable
private fun CandidateRow(
    candidate: ImportCandidate,
    onToggleInclude: (Boolean) -> Unit,
    onChangeMatch: () -> Unit,
    onSetQuantity: (Int) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Checkbox(checked = candidate.include, onCheckedChange = onToggleInclude)

        Column(modifier = Modifier.weight(1f).clickable(onClick = onChangeMatch)) {
            val source = listOf(candidate.row.brand, candidate.row.name)
                .filter { it.isNotBlank() }
                .joinToString(" · ")
            Text(
                text = stringResource(R.string.import_row_source, candidate.row.lineNumber, source),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))

            val chosen = candidate.chosen
            if (chosen == null) {
                Text(
                    text = stringResource(R.string.import_row_no_match),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error
                )
                Text(
                    text = stringResource(R.string.import_row_no_match_detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Text(
                    text = chosen.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val detail = listOf(chosen.brand, chosen.description)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = chosen.barcode,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(4.dp))
            ConfidenceBadge(candidate)
            Text(
                text = stringResource(R.string.import_row_change_hint),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
        }

        Spacer(modifier = Modifier.width(8.dp))
        QuantityField(quantity = candidate.row.quantity, onSetQuantity = onSetQuantity)
    }
}

/**
 * The trust percentage, as a number and as a bar.
 *
 * Shown even at 100% rather than only when doubtful: a user scrolling a long list needs to be
 * able to tell "this is certain" from "nobody has said anything about this one yet", and a
 * badge that appears only on bad rows makes the good ones look unexamined.
 */
@Composable
private fun ConfidenceBadge(candidate: ImportCandidate) {
    val tier = candidate.tier
    val colour = when (tier) {
        MatchTier.CONFIDENT -> Color(0xFF2E7D32)
        MatchTier.NEEDS_REVIEW -> Color(0xFFEF6C00)
        MatchTier.UNMATCHED -> MaterialTheme.colorScheme.error
    }
    val label = when {
        // "No match" first: choosing to keep a row as typed is still a row with no catalogue
        // entry behind it, and labelling that "picked by you" would read as reassurance.
        candidate.chosen == null -> stringResource(R.string.import_confidence_none)
        candidate.matchedByHand -> stringResource(R.string.import_confidence_manual)
        candidate.basis == MatchBasis.BARCODE ->
            stringResource(R.string.import_confidence_barcode, candidate.confidence)
        candidate.basis == MatchBasis.SKU ->
            stringResource(R.string.import_confidence_code, candidate.confidence)
        else -> stringResource(R.string.import_confidence_name, candidate.confidence)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = colour
        )
        Spacer(modifier = Modifier.width(8.dp))
        LinearProgressIndicator(
            progress = { candidate.confidence / 100f },
            modifier = Modifier.width(56.dp).height(4.dp),
            color = colour,
            trackColor = MaterialTheme.colorScheme.surfaceVariant,
            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round,
            gapSize = 0.dp,
            drawStopIndicator = {}
        )
    }
}

@Composable
private fun QuantityField(quantity: Int, onSetQuantity: (Int) -> Unit) {
    var text by remember(quantity) { mutableStateOf(quantity.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { new ->
            if (new.all { it.isDigit() } && new.length <= 4) {
                text = new
                new.toIntOrNull()?.let(onSetQuantity)
            }
        },
        label = { Text(stringResource(R.string.label_qty_short)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.width(84.dp)
    )
}

/**
 * The correction step: the matcher's runners-up first, then the whole catalogue to search.
 *
 * The runners-up are listed because the usual failure is not "nothing was found" but "the
 * second-best one was right" -- which is precisely the case the ambiguity penalty in
 * [CatalogMatcher] creates, and precisely the case a search box alone would make the user
 * retype their way back to.
 */
@Composable
private fun MatchPickerDialog(
    candidate: ImportCandidate,
    onSearchCatalog: (String) -> List<CatalogProduct>,
    onPick: (CatalogProduct?) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember {
        mutableStateOf(listOf(candidate.row.brand, candidate.row.name).filter { it.isNotBlank() }.joinToString(" "))
    }
    val suggestionIds = candidate.suggestions.map { it.product.barcode }.toSet()
    val results = remember(query) { onSearchCatalog(query).filterNot { it.barcode in suggestionIds } }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.import_picker_title)) },
        text = {
            Column {
                Text(
                    text = stringResource(
                        R.string.import_row_source,
                        candidate.row.lineNumber,
                        listOf(candidate.row.brand, candidate.row.name).filter { it.isNotBlank() }.joinToString(" · ")
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.wishlist_search_label)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))

                LazyColumn(modifier = Modifier.heightIn(max = 320.dp)) {
                    item {
                        Text(
                            text = stringResource(R.string.import_picker_keep_as_typed),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPick(null) }
                                .padding(vertical = 10.dp)
                        )
                        HorizontalDivider()
                    }
                    if (candidate.suggestions.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.import_picker_suggestions),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        items(candidate.suggestions, key = { it.product.barcode }) { match ->
                            PickerRow(
                                product = match.product,
                                trailing = stringResource(R.string.import_picker_score, match.confidence),
                                onPick = { onPick(match.product) }
                            )
                        }
                    }
                    if (results.isNotEmpty()) {
                        item {
                            Text(
                                text = stringResource(R.string.import_picker_catalogue),
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                        items(results, key = { it.barcode }) { product ->
                            PickerRow(product = product, trailing = null, onPick = { onPick(product) })
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
private fun PickerRow(product: CatalogProduct, trailing: String?, onPick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onPick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = product.name, style = MaterialTheme.typography.bodyMedium)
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
        }
        if (trailing != null) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
