package com.aldorironfoot.paintaccesoriesinventory.data

/**
 * CSV import/export for the "items" table itself -- a full backup/restore of the user's own
 * inventory, distinct from [CatalogLookup] (which reads a bundled, read-only product catalog
 * to pre-fill a single scanned item and never touches this table).
 *
 * Export writes this app's own format, not tied to any product catalog's layout:
 * barcode,brand,description,name,quantity
 *
 * Import reads rather more than it writes. A file produced by [export] round-trips exactly,
 * but the common case is somebody's own spreadsheet -- a list they have kept by hand for
 * years, with a brand and a colour and no barcode anywhere in it, under whatever column
 * headings they happened to choose. So only the name is required, headings are matched
 * against [HEADER_ALIASES], and the barcode is worked out afterwards by [CatalogMatcher]
 * rather than demanded up front.
 */
object ItemCsv {

    private val HEADER = listOf("barcode", "brand", "description", "name", "quantity")

    /**
     * What a column may be called, by the field it feeds. Compared after
     * [TextSimilarity.normalize], so "Código de barras", "CODIGO DE BARRAS" and "codigo-de
     * barras" are all the same heading, and so are "Qty" and "qty.".
     *
     * Covers the app's own three locales plus the English a hobby spreadsheet tends to use.
     * An unrecognised heading is simply ignored, which is why a stray "Notes" or "Shelf"
     * column does no harm.
     */
    private val HEADER_ALIASES: Map<String, List<String>> = mapOf(
        // Already normalised: "EAN-13" arrives here as "ean 13", not "ean13".
        "barcode" to listOf("barcode", "bar code", "ean", "ean 13", "upc", "gtin", "codigo de barras", "code barres", "code a barres"),
        "sku" to listOf("sku", "code", "ref", "reference", "codigo", "referencia", "numero", "item number", "product code"),
        "brand" to listOf("brand", "manufacturer", "marca", "fabricante", "marque"),
        "name" to listOf("name", "paint", "colour", "color", "paint name", "full name", "nombre", "pintura", "nom", "peinture"),
        "description" to listOf("description", "category", "range", "type", "descripcion", "categoria", "gama", "categorie"),
        "quantity" to listOf("quantity", "qty", "units", "count", "stock", "cantidad", "unidades", "quantite")
    )

    fun export(items: List<ItemEntity>): String = buildString {
        appendLine(CsvUtil.formatLine(HEADER))
        for (item in items) {
            appendLine(
                CsvUtil.formatLine(
                    listOf(item.barcode, item.brand, item.description, item.name, item.quantity.toString())
                )
            )
        }
    }

    /**
     * One valid, parsed row from an imported CSV, exactly as the file had it -- no catalogue
     * lookup has happened yet.
     *
     * [barcode] and [sku] are routinely empty: that is the whole reason [CatalogMatcher]
     * exists. [lineNumber] is 1-based and counts the header, so it is the line number the
     * user's own spreadsheet or text editor shows -- which is what makes "row 148 looks
     * wrong" actionable.
     */
    data class ParsedRow(
        val barcode: String,
        val sku: String,
        val brand: String,
        val description: String,
        val name: String,
        val quantity: Int,
        val lineNumber: Int
    )

    data class ParseResult(val rows: List<ParsedRow>, val skippedLines: Int)

    /**
     * Parses imported CSV text into rows.
     *
     * A row is skipped (counted in [ParseResult.skippedLines], not thrown) only if it has no
     * name, or if its quantity cell holds something that isn't a number -- one bad row from a
     * hand-edited file shouldn't fail the whole import. A *missing* or blank quantity is not a
     * bad row: it means one, which is what "I own this paint" nearly always means.
     */
    fun parse(text: String): ParseResult {
        val lines = text.lines()
        val firstContent = lines.indexOfFirst { it.isNotBlank() }
        if (firstContent == -1) return ParseResult(emptyList(), 0)

        val header = CsvUtil.parseLine(lines[firstContent]).map { TextSimilarity.normalize(it) }
        val columns = HEADER_ALIASES.mapValues { (_, aliases) ->
            header.indexOfFirst { heading -> heading.isNotEmpty() && heading in aliases }
        }
        val nameIdx = columns.getValue("name")
        val quantityIdx = columns.getValue("quantity")

        // The name is the one field nothing can be reconstructed from, so without it there is
        // nothing usable to import -- treat every data line as skipped rather than guessing at
        // a column layout.
        if (nameIdx == -1) {
            return ParseResult(emptyList(), lines.drop(firstContent + 1).count { it.isNotBlank() })
        }

        val rows = mutableListOf<ParsedRow>()
        var skipped = 0
        for ((offset, line) in lines.withIndex()) {
            if (offset <= firstContent || line.isBlank()) continue
            val fields = CsvUtil.parseLine(line)
            fun field(key: String): String {
                val idx = columns.getValue(key)
                return if (idx == -1) "" else fields.getOrNull(idx)?.trim().orEmpty()
            }

            val name = field("name")
            val rawQuantity = if (quantityIdx == -1) "" else fields.getOrNull(quantityIdx)?.trim().orEmpty()
            val quantity = if (rawQuantity.isEmpty()) 1 else rawQuantity.toIntOrNull()
            if (name.isEmpty() || quantity == null) {
                skipped++
                continue
            }
            rows.add(
                ParsedRow(
                    barcode = field("barcode"),
                    sku = field("sku"),
                    brand = field("brand"),
                    description = field("description"),
                    name = name,
                    quantity = quantity,
                    lineNumber = offset + 1
                )
            )
        }
        return ParseResult(rows, skipped)
    }
}
