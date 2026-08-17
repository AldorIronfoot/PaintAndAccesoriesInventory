package com.aldorironfoot.paintaccesoriesinventory.data

/**
 * Minimal RFC 4180-ish CSV line parsing/formatting: quoted fields, embedded commas, and a
 * doubled `""` as an escaped quote. Shared by [CatalogLookup] (reading the bundled product
 * catalogs) and [ItemCsv] (inventory import/export) so both handle the same edge cases --
 * e.g. StandardPaintCatalog.csv has at least one field with a comma inside quotes that a
 * naive `line.split(",")` would misparse. Not a general-purpose CSV library.
 */
internal object CsvUtil {

    fun parseLine(line: String): List<String> {
        val fields = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                inQuotes && c == '"' && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++ // consume both quotes of the escaped pair
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    fields.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        fields.add(current.toString())
        return fields
    }

    private fun formatField(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    fun formatLine(fields: List<String>): String = fields.joinToString(",") { formatField(it) }
}
