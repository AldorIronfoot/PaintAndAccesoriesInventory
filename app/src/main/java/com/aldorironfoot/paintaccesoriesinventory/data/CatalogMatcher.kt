package com.aldorironfoot.paintaccesoriesinventory.data

import kotlin.math.roundToInt

/** What a [CatalogMatch] rests on, so the preview can say *why* it is confident. */
enum class MatchBasis {
    /** The row already carried a barcode the catalogue knows. Not a guess at all. */
    BARCODE,

    /** The manufacturer's own code was recognised -- within a brand, a unique key. */
    SKU,

    /** Colour words only. The fuzzy case, and the one the preview exists for. */
    NAME
}

/**
 * One candidate paint for an imported row, with how far it should be trusted.
 *
 * [confidence] is a percentage for the user's benefit, not a probability: it ranks candidates
 * and decides which tier a row lands in. See [CatalogMatcher] for how it is arrived at.
 */
data class CatalogMatch(
    val product: CatalogProduct,
    val confidence: Int,
    val basis: MatchBasis
)

/**
 * Resolves a brand + paint-name pair -- a row from somebody's own spreadsheet -- to a paint in
 * the bundled catalogue, scoring how far that resolution should be trusted.
 *
 * This exists because the barcode is the inventory's identity key but is the one field a
 * hand-kept list almost never has. Nobody writes 8435568302358 in a spreadsheet; they write
 * "AK" and "Offwhite". So an import has to work back from the words to the code, and it will
 * sometimes be wrong -- "Matt Black" is two different Army Painter paints and "Black" is
 * three different Vallejos. The score's job is to be *honest about which rows those are*, so
 * the preview can put them in front of the user instead of silently picking one.
 *
 * ## How the percentage is built
 *
 * Three signals, combined, then adjusted twice:
 *
 *  1. **The barcode**, if the row had one and the catalogue knows it. That is an identity, not
 *     a guess, so it short-circuits everything else at 100%.
 *  2. **The manufacturer's code** ([CatalogProduct.sku]) -- "XF-57", "70.870". Checked for as
 *     a whole token, or as the start of the name the way the catalogue itself writes it
 *     ("XF-57 Buff"). Within a brand this is a unique key across all 4,800-odd rows, so a hit
 *     floors the score at 0.60 and the colour words then push it up from there. A code with
 *     nothing after it to compare scores 0.90 rather than 0.60: an absent name is no evidence,
 *     and should not be punished like a contradicting one.
 *  3. **The colour words**, as 0.65 x [TextSimilarity.diceCoefficient] over word tokens +
 *     0.35 x [TextSimilarity.levenshteinRatio] over characters. Words carry most of the
 *     weight because word order and word choice are what people actually vary; characters
 *     carry the rest so a typo degrades the score instead of destroying it.
 *
 * Then:
 *
 *  - **The brand gates the search.** A recognised brand (directly or through [BRAND_ALIASES],
 *    which is why "Games Workshop" finds Citadel) narrows the pool to that brand and scores at
 *    face value. A *blank* brand searches everything at x0.80, since the same colour name
 *    exists under several brands. A brand that is present but unrecognised searches everything
 *    at x0.55 -- the row claims to be a paint this catalogue does not cover, and a good word
 *    match to some other brand's paint is probably a coincidence.
 *  - **Ambiguity is subtracted.** If a runner-up scores within 5% of the winner, the winner is
 *    cut to x0.75, or to x0.60 when two or more rivals are that close. A textual match that is
 *    equally good against three rows is not a confident match however perfect it looks, and
 *    this is the adjustment that drops those rows into the review tier where they belong.
 *
 * ## The tiers
 *
 * [CONFIDENT] and upwards is accepted on sight; [NEEDS_REVIEW] to [CONFIDENT] is accepted but
 * flagged; below [NEEDS_REVIEW] no catalogue row is attached and the item imports as typed.
 * These are thresholds on a heuristic, so the preview always lets the user overrule all three.
 */
object CatalogMatcher {

    /** At or above this, the match is taken as read. */
    const val CONFIDENT = 85

    /** At or above this (but below [CONFIDENT]), the match is used but flagged for a look. */
    const val NEEDS_REVIEW = 60

    /**
     * Names a person might reasonably write for a brand the catalogue files differently.
     *
     * Keys are [TextSimilarity.normalize]d, so "Mr. Hobby" and "mr hobby" both arrive here as
     * "mr hobby". Values are matched against the catalogue's own brand column the same way, so
     * this table does not have to be kept in step with the CSV's exact spelling -- only with
     * the fact that the brand exists in it.
     */
    private val BRAND_ALIASES: Map<String, String> = mapOf(
        "games workshop" to "citadel",
        "gw" to "citadel",
        "citadel colour" to "citadel",
        "citadel color" to "citadel",
        "the army painter" to "army painter",
        "tap" to "army painter",
        "warpaints" to "army painter",
        "ak interactive" to "ak",
        "akinteractive" to "ak",
        "ammo of mig" to "ammo",
        "ammo mig" to "ammo",
        "mig" to "ammo",
        "mig jimenez" to "ammo",
        "gsw" to "green stuff world",
        "mr hobby" to "mr. hobby",
        "mr color" to "mr. hobby",
        "gunze" to "mr. hobby",
        "gsi creos" to "mr. hobby",
        "scale 75" to "scale75",
        "duncan rhodes" to "two thin coats",
        "ttc" to "two thin coats",
        "acrylicos vallejo" to "vallejo"
    )

    /** A catalogue row with its normalised forms worked out once instead of per imported row. */
    private class Indexed(
        val product: CatalogProduct,
        val brandKey: String,
        val skuSquashed: String,
        val shortTokens: List<String>,
        val shortSquashed: String
    )

    @Volatile
    private var index: List<Indexed> = emptyList()

    @Volatile
    private var brandKeys: Map<String, String> = emptyMap()

    /**
     * Builds the normalised index, once, from whatever [CatalogLookup] has loaded.
     *
     * Rebuilt only if the catalogue's size changed under it, which in practice means "the
     * first call after CatalogLookup.init". Normalising 4,800 rows per imported row instead
     * would turn a 300-row import into a minute of work.
     */
    @Synchronized
    private fun ensureIndex(): List<Indexed> {
        val products = CatalogLookup.allProducts()
        if (index.size == products.size && products.isNotEmpty()) return index

        index = products.map { product ->
            Indexed(
                product = product,
                brandKey = TextSimilarity.normalize(product.brand),
                skuSquashed = TextSimilarity.squash(product.sku),
                shortTokens = TextSimilarity.tokens(product.shortName),
                shortSquashed = TextSimilarity.squash(product.shortName)
            )
        }
        // Normalised brand -> the catalogue's own spelling of it, so resolveBrand() can hand
        // back something fit to show the user rather than the squashed lookup key.
        brandKeys = index.asSequence()
            .filter { it.brandKey.isNotEmpty() }
            .associate { it.brandKey to it.product.brand }
        return index
    }

    /**
     * The catalogue's own spelling of [brand], or null if it covers no such brand. Exposed so
     * the preview can tell "we searched the whole catalogue because you left the brand blank"
     * apart from "we searched it because we have never heard of Revell".
     */
    fun resolveBrand(brand: String): String? {
        ensureIndex()
        val key = TextSimilarity.normalize(brand)
        if (key.isEmpty()) return null
        brandKeys[key]?.let { return it }
        return BRAND_ALIASES[key]?.let { alias -> brandKeys[TextSimilarity.normalize(alias)] }
    }

    /**
     * The best catalogue candidates for one imported row, best first and never more than
     * [limit] of them.
     *
     * [barcode] short-circuits the rest when the catalogue recognises it. [sku] is an optional
     * second place to look for a manufacturer code, for the spreadsheets that keep it in its
     * own column rather than folded into the name.
     *
     * Returns empty if the catalogue has not loaded, or if nothing scored above zero.
     */
    fun match(
        brand: String,
        name: String,
        barcode: String = "",
        sku: String = "",
        limit: Int = 5
    ): List<CatalogMatch> {
        val catalog = ensureIndex()
        if (catalog.isEmpty()) return emptyList()

        CatalogLookup.productByBarcode(barcode)?.let { known ->
            return listOf(CatalogMatch(known, 100, MatchBasis.BARCODE))
        }

        // The code can arrive in its own column or inside the name; either way it is the same
        // evidence, so they are searched as one piece of text.
        val haystack = listOf(sku, name).filter { it.isNotBlank() }.joinToString(" ")
        if (haystack.isBlank()) return emptyList()

        val resolvedBrand = resolveBrand(brand)
        val pool = if (resolvedBrand == null) catalog else {
            val key = TextSimilarity.normalize(resolvedBrand)
            catalog.filter { it.brandKey == key }
        }
        if (pool.isEmpty()) return emptyList()

        val userTokens = TextSimilarity.tokens(haystack)
        val userSquashed = TextSimilarity.squash(haystack)

        val scored = pool
            .map { candidate -> candidate to score(userTokens, userSquashed, candidate) }
            .filter { (_, scored) -> scored.value > 0.0 }
            .sortedByDescending { (_, scored) -> scored.value }
        if (scored.isEmpty()) return emptyList()

        val brandFactor = when {
            resolvedBrand != null -> 1.0
            brand.isBlank() -> 0.80
            else -> 0.55
        }

        val best = scored.first().second.value
        val rivals = scored.drop(1).count { (_, other) -> other.value >= 0.95 * best }
        val ambiguityFactor = when (rivals) {
            0 -> 1.0
            1 -> 0.75
            else -> 0.60
        }

        return scored.take(limit).map { (candidate, scored) ->
            CatalogMatch(
                product = candidate.product,
                confidence = percent(scored.value * brandFactor * ambiguityFactor),
                basis = scored.basis
            )
        }
    }

    private class Scored(val value: Double, val basis: MatchBasis)

    private fun score(userTokens: List<String>, userSquashed: String, candidate: Indexed): Scored {
        val sku = candidate.skuSquashed
        val skuAsToken = sku.isNotEmpty() && userTokens.any { TextSimilarity.squash(it) == sku }
        // "XF-57 Buff" normalises to tokens ["xf", "57", "buff"], so the code is not a token of
        // its own -- but it is still the start of the string, which is how the catalogue itself
        // writes it. Matching the squashed prefix catches both spellings.
        val skuAsPrefix = sku.isNotEmpty() && !skuAsToken && userSquashed.startsWith(sku)
        val skuHit = skuAsToken || skuAsPrefix

        val remainder = when {
            skuAsToken -> userTokens.filter { TextSimilarity.squash(it) != sku }
            skuAsPrefix -> dropPrefixTokens(userTokens, sku)
            else -> userTokens
        }

        // A code with no colour words after it: nothing to agree or disagree with. Scored high
        // because within a brand the code already identifies the paint on its own.
        if (skuHit && remainder.isEmpty()) return Scored(0.90, MatchBasis.SKU)

        val words = TextSimilarity.diceCoefficient(remainder, candidate.shortTokens)
        val characters = TextSimilarity.levenshteinRatio(
            remainder.joinToString("") { TextSimilarity.squash(it) },
            candidate.shortSquashed
        )
        val blended = 0.65 * words + 0.35 * characters

        return if (skuHit) {
            Scored(0.60 + 0.40 * blended, MatchBasis.SKU)
        } else {
            Scored(blended, MatchBasis.NAME)
        }
    }

    /** Drops however many leading tokens it took to spell [sku], leaving the colour words. */
    private fun dropPrefixTokens(tokens: List<String>, sku: String): List<String> {
        val consumed = StringBuilder()
        for ((i, token) in tokens.withIndex()) {
            consumed.append(TextSimilarity.squash(token))
            if (consumed.length >= sku.length) {
                return if (consumed.toString() == sku) tokens.drop(i + 1) else tokens
            }
        }
        return tokens
    }

    private fun percent(value: Double): Int = (value.coerceIn(0.0, 1.0) * 100).roundToInt()
}
