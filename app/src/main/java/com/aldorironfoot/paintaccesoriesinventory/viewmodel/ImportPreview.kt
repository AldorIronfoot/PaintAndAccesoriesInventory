package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatch
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatcher
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogProduct
import com.aldorironfoot.paintaccesoriesinventory.data.ItemCsv
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.MatchBasis

/**
 * Which pile a candidate sits in. The order is the order the preview lists them in: the rows
 * that need a human are at the top, because the point of showing a preview at all is to spend
 * the user's attention on the dozen rows that are doubtful rather than the three hundred that
 * are not.
 */
enum class MatchTier { NEEDS_REVIEW, UNMATCHED, CONFIDENT }

/**
 * One row of an import, paired with the catalogue match it is currently set to use.
 *
 * [chosen] is what will actually be written; it starts as the best suggestion and the user may
 * replace it, or clear it to keep the row exactly as their file had it. [matchedByHand] records
 * that they settled the match themselves, which is what stops the preview going on asking about
 * a row already dealt with. It means the *match* specifically: correcting a quantity says
 * nothing about whether the right paint was found, so it does not set this.
 */
data class ImportCandidate(
    val row: ItemCsv.ParsedRow,
    val suggestions: List<CatalogMatch>,
    val chosen: CatalogProduct?,
    val confidence: Int,
    val basis: MatchBasis?,
    val include: Boolean = true,
    val matchedByHand: Boolean = false
) {
    val tier: MatchTier
        get() = when {
            // A row the user picked by hand is as good as certain, whatever the text scored.
            matchedByHand && chosen != null -> MatchTier.CONFIDENT
            chosen == null -> MatchTier.UNMATCHED
            confidence >= CatalogMatcher.CONFIDENT -> MatchTier.CONFIDENT
            else -> MatchTier.NEEDS_REVIEW
        }

    /** What this candidate would write to the "items" table if confirmed as it stands. */
    fun toItem(): ItemEntity = if (chosen != null) {
        // The catalogue's wording wins over the file's: it is what a scan, a wish list and
        // the rest of the inventory will spell the same paint as. The file's quantity is
        // kept, since the catalogue has no opinion on how many the user owns.
        ItemEntity(
            barcode = chosen.barcode,
            brand = chosen.brand,
            description = chosen.description,
            name = chosen.name,
            quantity = row.quantity
        )
    } else {
        ItemEntity(
            barcode = row.barcode,
            brand = row.brand,
            description = row.description,
            name = row.name,
            quantity = row.quantity
        )
    }
}

/**
 * A whole import, staged but not yet written. Nothing has touched the database at this point;
 * confirming is what does.
 */
data class ImportPreview(
    val candidates: List<ImportCandidate>,
    val skippedLines: Int
) {
    fun count(tier: MatchTier): Int = candidates.count { it.tier == tier }

    val includedCount: Int get() = candidates.count { it.include }
}
