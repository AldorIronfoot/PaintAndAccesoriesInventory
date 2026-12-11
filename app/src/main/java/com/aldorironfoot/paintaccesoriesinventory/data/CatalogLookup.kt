package com.aldorironfoot.paintaccesoriesinventory.data

import android.content.Context
import android.util.Log

/**
 * The auto-fillable product fields for a known barcode, sourced from an external catalog.
 * Any field the catalog doesn't have for a given barcode should be left null rather than "" ,
 * so the caller can tell "unknown" apart from "known to be blank".
 */
data class CatalogEntry(
    val brand: String? = null,
    val description: String? = null,
    val name: String? = null,
    /** The manufacturer's own code, e.g. "XF-57" or "AK11002". See [CatalogProduct.sku]. */
    val sku: String? = null,
    /** [name] without the leading [sku], e.g. "Buff". See [CatalogProduct.shortName]. */
    val shortName: String? = null
)

/**
 * A catalogue row, flattened for browsing and searching by name rather than by barcode.
 *
 * One paint routinely carries several EANs -- a Tamiya XF-74 has four, between re-registered
 * codes and region-specific ones -- so [barcodes] holds every code that resolves to this paint
 * and [barcode] is simply the first of them, kept as a stable identity for list keys.
 *
 * Which of the two a caller wants depends on what it is doing: picking a *paint* (a wish list,
 * where the barcode is never used) wants one row per paint, so use [CatalogLookup.search];
 * recording a *physical bottle* (the inventory add form) needs the specific code printed on
 * that bottle, so use [CatalogLookup.searchVariants].
 */
data class CatalogProduct(
    val barcode: String,
    val brand: String,
    val name: String,
    val description: String,
    val barcodes: List<String> = listOf(barcode),
    /**
     * The manufacturer's own code for this paint -- "XF-57", "70.870", "AK11002".
     *
     * Carried separately from [name] (which is the catalogue's "Full Name", code and colour
     * together) because [CatalogMatcher] treats the two as different kinds of evidence: within
     * a brand the code is a unique key, while the colour words are fuzzy. Blank if the
     * catalogue row had no code.
     */
    val sku: String = "",
    /** [name] with [sku] stripped off the front -- "Buff", "Medium Sea Grey". */
    val shortName: String = name
)

/**
 * Barcode -> product-info lookup, used to auto-populate brand/description/name when a
 * brand-new barcode (one not yet in the "items" table) is scanned. The same rows are also
 * searchable by name via [search], which is how paints get picked for a wish list without a
 * barcode to scan.
 *
 * Sourced from StandardPaintCatalog.csv, bundled as a plain asset at
 * app/src/main/assets/StandardPaintCatalog.csv (the standard Android assets location -- no
 * custom sourceSet needed). This is the *only* catalog this app reads. The two other files
 * that live alongside it in app/src/catalogs (AK_Interactive_Catalog.csv,
 * Vallejo_Catalog.csv) are intentionally left there, outside src/main entirely -- they are
 * not bundled into the app and nothing in this codebase parses or references them. If one
 * of them needs to be wired in later, it must be added as its own separate asset/load step,
 * not folded into this class's existing behavior.
 *
 * Column mapping:
 *   Barcode   -> map key
 *   Brand     -> CatalogEntry.brand
 *   Category  -> CatalogEntry.description
 *   Full Name -> CatalogEntry.name
 *
 *   Name          -> CatalogEntry.shortName
 *   SKU/AK Number -> CatalogEntry.sku
 *
 * "Full Name" remains what is *displayed*, being the more descriptive field ("AK11002
 * OFFWHITE" vs. just "OFFWHITE"); the two narrower columns are read only so [CatalogMatcher]
 * can weigh a manufacturer code against colour words separately when matching an imported
 * row that has no barcode. Columns are matched by header name, not position, purely so a
 * reordered StandardPaintCatalog.csv doesn't silently break this -- it is not an invitation
 * to point this loader at a different file.
 *
 * This is reference/product data, not user data, so it does NOT belong in the Room "items"
 * table -- it's a one-way input, used to pre-fill the add-item form and to offer choices when
 * building a wish list. It's loaded once into memory (a few hundred rows) rather than into
 * SQLite: that keeps catalog refreshes a matter of swapping a CSV file instead of a DB
 * migration, and keeps "items I own" and "products that exist" from ever being rows in the
 * same table. It also means a wish list has to copy the fields it needs -- see
 * [WishlistItemEntity] -- because these rows can be swapped out from under it.
 *
 * Note the catalogue is a few thousand rows, not a few hundred: the map is keyed by barcode,
 * and one paint often owns several, so [products] (one row per paint) and [variants] (one row
 * per barcode) are materially different lengths. Picking the wrong one is how the same paint
 * ends up listed four times.
 */
object CatalogLookup {

    private const val TAG = "CatalogLookup"
    private const val CATALOG_ASSET = "StandardPaintCatalog.csv"

    @Volatile
    private var catalog: Map<String, CatalogEntry>? = null

    /** One entry per barcode. Derived from [catalog], so the two can never disagree. */
    @Volatile
    private var variants: List<CatalogProduct> = emptyList()

    /** One entry per *paint*: [variants] collapsed so a paint with four EANs appears once. */
    @Volatile
    private var products: List<CatalogProduct> = emptyList()

    /**
     * Every barcode of a paint -> that paint's single [products] row.
     *
     * Derived from [products], so one of a paint's four EANs resolves to the same row as any
     * other. That is what lets a scan of the EAN printed on a bottle find an inventory row
     * that was imported carrying a *different* EAN of the same paint -- see
     * [ItemRepository.getItemByBarcode].
     */
    @Volatile
    private var productsByBarcode: Map<String, CatalogProduct> = emptyMap()

    /**
     * Loads the catalog from assets, if it hasn't been loaded yet. Call once from
     * Application.onCreate(); safe to call again (a no-op after the first successful call).
     */
    @Synchronized
    fun init(context: Context) {
        if (catalog != null) return
        val lines = try {
            context.applicationContext.assets.open(CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                reader.readLines()
            }
        } catch (exc: Exception) {
            Log.e(TAG, "Failed to load $CATALOG_ASSET -- barcode lookups will miss until this is fixed", exc)
            emptyList()
        }
        load(lines)
    }

    /**
     * Everything [init] does once the asset's lines are in hand.
     *
     * Split out so a unit test can feed in the real CSV from disk -- the matcher's scores are
     * only meaningful against the actual catalogue, and nothing else here needs a Context.
     */
    @Synchronized
    internal fun load(lines: List<String>) {
        catalog = parseCatalog(lines)
        variants = catalog.orEmpty()
            // A row with no name is useless in a picker, whatever else it has.
            .filter { (_, entry) -> !entry.name.isNullOrBlank() }
            .map { (barcode, entry) ->
                CatalogProduct(
                    barcode = barcode,
                    brand = entry.brand.orEmpty(),
                    name = entry.name.orEmpty(),
                    description = entry.description.orEmpty(),
                    sku = entry.sku.orEmpty(),
                    shortName = entry.shortName?.takeIf { it.isNotBlank() } ?: entry.name.orEmpty()
                )
            }
            // Barcode breaks ties so the "first" EAN of a paint is stable across loads, which
            // is what makes CatalogProduct.barcode usable as a LazyColumn key.
            .sortedWith(compareBy({ it.brand.lowercase() }, { it.name.lowercase() }, { it.barcode }))

        products = variants
            // Grouped on brand+name and deliberately NOT on description: the same Tamiya
            // lacquer is filed under both "LP (lacquer, 10ml)" and "LP - lacquer", and those
            // are one paint, not two. Including description would leave those still doubled.
            .groupBy { it.brand.lowercase() to it.name.lowercase() }
            .map { (_, group) -> group.first().copy(barcodes = group.map { it.barcode }) }
            .sortedWith(compareBy({ it.brand.lowercase() }, { it.name.lowercase() }))

        productsByBarcode = buildMap {
            for (product in products) {
                for (code in product.barcodes) put(code, product)
            }
        }
    }

    /** Null before [init] has run, or if the barcode isn't in the catalog. */
    fun lookup(barcode: String): CatalogEntry? = catalog?.get(barcode.trim())

    /**
     * The paint a barcode belongs to, rather than the barcode's own row -- so any one of a
     * paint's EANs returns the same [CatalogProduct], carrying all of them in
     * [CatalogProduct.barcodes]. Null before [init] has run, or for an unknown barcode.
     */
    fun productByBarcode(barcode: String): CatalogProduct? = productsByBarcode[barcode.trim()]

    /**
     * Every paint in the catalogue, one row each. Exposed for [CatalogMatcher], which has to
     * score an imported row against all of them rather than search for a substring. Empty
     * before [init] has run.
     */
    fun allProducts(): List<CatalogProduct> = products

    /**
     * The distinct brands the catalogue covers, alphabetical.
     *
     * The About and FAQ screens quote this rather than listing brands in their copy, so adding
     * a brand to the CSV updates that text on its own instead of leaving it quietly wrong --
     * which is exactly what happened to the old "Vallejo and AK for now" answer.
     *
     * Empty before [init] has run (notably in a @Preview).
     */
    fun brands(): List<String> =
        products.map { it.brand }.filter { it.isNotBlank() }.distinct().sortedBy { it.lowercase() }

    /**
     * How many distinct *paints* the catalogue holds.
     *
     * Deliberately [products] and not [variants]: one paint often owns several barcodes, so
     * quoting the barcode count would overstate the catalogue by the few hundred rows that
     * grouping collapses away. "4,834 paints" would simply be untrue.
     */
    fun productCount(): Int = products.size

    /**
     * Catalogue rows whose brand or name contains every whitespace-separated term in [query],
     * so "vallejo blue" narrows rather than widening the way a single `contains` would. A blank
     * query returns the head of the catalogue, so the picker has something to show before the
     * user types. Capped at [limit]: this feeds a list the user scrolls, and past a screenful
     * or two more results are noise.
     */
    fun search(query: String, limit: Int = 60): List<CatalogProduct> =
        search(products, query, limit, matchBarcode = false)

    /**
     * Like [search], but one row per barcode instead of one per paint, and the query is matched
     * against the barcode too so a partially typed code narrows the list.
     *
     * This is for the inventory add form specifically. There the user is recording a bottle in
     * their hand, and a paint's four EANs are four genuinely different things to record -- the
     * one on the bottle is the one that has to be stored, because that is what a later scan
     * will produce. Anywhere the barcode is *not* the point, [search] is the right call.
     */
    fun searchVariants(query: String, limit: Int = 60): List<CatalogProduct> =
        search(variants, query, limit, matchBarcode = true)

    private fun search(
        pool: List<CatalogProduct>,
        query: String,
        limit: Int,
        matchBarcode: Boolean
    ): List<CatalogProduct> {
        val terms = query.trim().split(' ', '\t').filter { it.isNotEmpty() }
        if (terms.isEmpty()) return pool.take(limit)
        return pool.asSequence()
            .filter { product ->
                terms.all { term ->
                    product.name.contains(term, ignoreCase = true) ||
                        product.brand.contains(term, ignoreCase = true) ||
                        (matchBarcode && product.barcode.contains(term))
                }
            }
            .take(limit)
            .toList()
    }

    private fun parseCatalog(lines: List<String>): Map<String, CatalogEntry> {
        if (lines.isEmpty()) return emptyMap()

        val header = CsvUtil.parseLine(lines.first()).map { it.trim() }
        val barcodeIdx = header.indexOfFirst { it.equals("Barcode", ignoreCase = true) }
        val brandIdx = header.indexOfFirst { it.equals("Brand", ignoreCase = true) }
        val categoryIdx = header.indexOfFirst { it.equals("Category", ignoreCase = true) }
        val fullNameIdx = header.indexOfFirst { it.equals("Full Name", ignoreCase = true) }
        val shortNameIdx = header.indexOfFirst { it.equals("Name", ignoreCase = true) }
        val skuIdx = header.indexOfFirst { it.equals("SKU/AK Number", ignoreCase = true) }

        if (barcodeIdx == -1) {
            Log.e(TAG, "$CATALOG_ASSET has no Barcode column -- refusing to load")
            return emptyMap()
        }

        val result = LinkedHashMap<String, CatalogEntry>()
        for (line in lines.drop(1)) {
            if (line.isBlank()) continue
            val fields = CsvUtil.parseLine(line)
            val barcode = fields.getOrNull(barcodeIdx)?.trim().orEmpty()
            if (barcode.isEmpty()) continue

            // A handful of barcodes in the source file are shared between an individual item
            // and a bundle/combo SKU -- last row wins rather than erroring the whole load out.
            result[barcode] = CatalogEntry(
                brand = fields.getOrNull(brandIdx)?.trim()?.takeIf { it.isNotEmpty() },
                description = fields.getOrNull(categoryIdx)?.trim()?.takeIf { it.isNotEmpty() },
                name = fields.getOrNull(fullNameIdx)?.trim()?.takeIf { it.isNotEmpty() },
                sku = fields.getOrNull(skuIdx)?.trim()?.takeIf { it.isNotEmpty() },
                shortName = fields.getOrNull(shortNameIdx)?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
        return result
    }
}
