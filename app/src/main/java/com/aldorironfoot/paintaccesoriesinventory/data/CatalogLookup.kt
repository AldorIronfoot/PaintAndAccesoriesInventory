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
    val name: String? = null
)

/**
 * Barcode -> product-info lookup, used to auto-populate brand/description/name when a
 * brand-new barcode (one not yet in the "items" table) is scanned.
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
 * ("Name" and "SKU/AK Number" columns are intentionally not used -- "Full Name" is the more
 * descriptive field, e.g. "AK11002 OFFWHITE" vs. just "OFFWHITE".) Columns are matched by
 * header name, not position, purely so a reordered StandardPaintCatalog.csv doesn't silently
 * break this -- it is not an invitation to point this loader at a different file.
 *
 * This is reference/product data, not user data, so it does NOT belong in the Room "items"
 * table -- it's a one-way input used only to pre-fill the add-item form. It's loaded once
 * into an in-memory map (a few hundred rows) rather than into SQLite: that keeps catalog
 * refreshes a matter of swapping a CSV file instead of a DB migration, and keeps
 * "items I own" and "products that exist" from ever being rows in the same table.
 */
object CatalogLookup {

    private const val TAG = "CatalogLookup"
    private const val CATALOG_ASSET = "StandardPaintCatalog.csv"

    @Volatile
    private var catalog: Map<String, CatalogEntry>? = null

    /**
     * Loads the catalog from assets, if it hasn't been loaded yet. Call once from
     * Application.onCreate(); safe to call again (a no-op after the first successful call).
     */
    @Synchronized
    fun init(context: Context) {
        if (catalog != null) return
        catalog = try {
            context.applicationContext.assets.open(CATALOG_ASSET).bufferedReader(Charsets.UTF_8).use { reader ->
                parseCatalog(reader.readLines())
            }
        } catch (exc: Exception) {
            Log.e(TAG, "Failed to load $CATALOG_ASSET -- barcode lookups will miss until this is fixed", exc)
            emptyMap()
        }
    }

    /** Null before [init] has run, or if the barcode isn't in the catalog. */
    fun lookup(barcode: String): CatalogEntry? = catalog?.get(barcode.trim())

    private fun parseCatalog(lines: List<String>): Map<String, CatalogEntry> {
        if (lines.isEmpty()) return emptyMap()

        val header = CsvUtil.parseLine(lines.first()).map { it.trim() }
        val barcodeIdx = header.indexOfFirst { it.equals("Barcode", ignoreCase = true) }
        val brandIdx = header.indexOfFirst { it.equals("Brand", ignoreCase = true) }
        val categoryIdx = header.indexOfFirst { it.equals("Category", ignoreCase = true) }
        val fullNameIdx = header.indexOfFirst { it.equals("Full Name", ignoreCase = true) }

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
                name = fields.getOrNull(fullNameIdx)?.trim()?.takeIf { it.isNotEmpty() }
            )
        }
        return result
    }
}
