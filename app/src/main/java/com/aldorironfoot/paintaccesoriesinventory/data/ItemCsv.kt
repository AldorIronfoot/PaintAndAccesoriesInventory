package com.aldorironfoot.paintaccesoriesinventory.data

/**
 * CSV import/export for the "items" table itself -- a full backup/restore of the user's own
 * inventory, distinct from [CatalogLookup] (which reads a bundled, read-only product catalog
 * to pre-fill a single scanned item and never touches this table).
 *
 * Header/column order is this app's own format, not tied to any product catalog's layout:
 * barcode,brand,description,name,quantity
 */
object ItemCsv {

    private val HEADER = listOf("barcode", "brand", "description", "name", "quantity")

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

    /** One valid, parsed row from an imported CSV. */
    data class ParsedRow(
        val barcode: String,
        val brand: String,
        val description: String,
        val name: String,
        val quantity: Int
    )

    data class ParseResult(val rows: List<ParsedRow>, val skippedLines: Int)

    /**
     * Parses previously-exported (or hand-edited) CSV text back into rows. A row is skipped
     * (counted in [ParseResult.skippedLines], not thrown) if it's missing a barcode/name or
     * has a non-numeric quantity -- one bad row from a hand-edited file shouldn't fail the
     * whole import.
     */
    fun parse(text: String): ParseResult {
        val lines = text.lines().filter { it.isNotBlank() }
        if (lines.isEmpty()) return ParseResult(emptyList(), 0)

        val header = CsvUtil.parseLine(lines.first()).map { it.trim().lowercase() }
        val barcodeIdx = header.indexOf("barcode")
        val brandIdx = header.indexOf("brand")
        val descriptionIdx = header.indexOf("description")
        val nameIdx = header.indexOf("name")
        val quantityIdx = header.indexOf("quantity")

        // Without at least these three columns there's nothing usable to import -- treat
        // every data line as skipped rather than guessing at a column layout.
        if (barcodeIdx == -1 || nameIdx == -1 || quantityIdx == -1) {
            return ParseResult(emptyList(), lines.size - 1)
        }

        val rows = mutableListOf<ParsedRow>()
        var skipped = 0
        for (line in lines.drop(1)) {
            val fields = CsvUtil.parseLine(line)
            val barcode = fields.getOrNull(barcodeIdx)?.trim().orEmpty()
            val name = fields.getOrNull(nameIdx)?.trim().orEmpty()
            val quantity = fields.getOrNull(quantityIdx)?.trim()?.toIntOrNull()
            if (barcode.isEmpty() || name.isEmpty() || quantity == null) {
                skipped++
                continue
            }
            rows.add(
                ParsedRow(
                    barcode = barcode,
                    brand = fields.getOrNull(brandIdx)?.trim().orEmpty(),
                    description = fields.getOrNull(descriptionIdx)?.trim().orEmpty(),
                    name = name,
                    quantity = quantity
                )
            )
        }
        return ParseResult(rows, skipped)
    }
}
