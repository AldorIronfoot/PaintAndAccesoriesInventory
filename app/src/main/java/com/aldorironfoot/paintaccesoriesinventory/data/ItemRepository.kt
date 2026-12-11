package com.aldorironfoot.paintaccesoriesinventory.data

import kotlinx.coroutines.flow.Flow

/** Summary of a CSV import, for reporting back to the user. */
data class ImportSummary(val added: Int, val updated: Int, val skippedLines: Int)

class ItemRepository(private val itemDao: ItemDao) {

    fun getAllItems(): Flow<List<ItemEntity>> = itemDao.getAll()

    suspend fun getAllItemsOnce(): List<ItemEntity> = itemDao.getAllOnce()

    /**
     * The inventory row for a scanned barcode, falling back to the *paint* that barcode
     * belongs to when no row carries that exact code.
     *
     * The fallback is what makes a CSV import usable. A paint routinely carries several EANs
     * and an imported row was never scanned, so it holds whichever one the catalogue lists
     * first -- not necessarily the one printed on the bottle now being scanned. Without this,
     * importing a shelf and then scanning a bottle off that same shelf would answer "not in
     * stock", which is the one thing this app exists to get right.
     *
     * The catalogue is consulted only after the direct lookup misses, so a row that *was*
     * scanned in still resolves by its own barcode and nothing else changes.
     */
    suspend fun getItemByBarcode(barcode: String): ItemEntity? {
        itemDao.getByBarcode(barcode)?.let { return it }
        val product = CatalogLookup.productByBarcode(barcode) ?: return null
        product.barcodes.forEach { sibling ->
            itemDao.getByBarcode(sibling)?.let { return it }
        }
        // Last resort: an imported row the catalogue could not match to any barcode at all.
        return itemDao.getByBrandAndName(product.brand, product.name)
    }

    suspend fun insertItem(item: ItemEntity): Long = itemDao.insert(item)

    suspend fun updateItem(item: ItemEntity) = itemDao.update(item)

    /**
     * Writes the rows the user approved in the import preview into the "items" table.
     *
     * An item already in the table is updated in place and a new one is inserted. Identity is
     * the barcode where there is one (matching the DB's own no-duplicate-barcodes rule), and
     * brand+name where there isn't -- a row the catalogue could not match still must not
     * import twice, and an empty barcode would otherwise collide with every other unmatched
     * row in the file.
     *
     * The CSV is treated as authoritative for the rows it contains -- brand, description, name
     * and quantity are overwritten, not merged -- since this is a restore or a bulk load, not
     * a partial patch.
     */
    suspend fun importItems(items: List<ItemEntity>, skippedLines: Int): ImportSummary {
        var added = 0
        var updated = 0
        for (item in items) {
            val existing = if (item.barcode.isNotBlank()) {
                itemDao.getByBarcode(item.barcode)
            } else {
                itemDao.getByBrandAndName(item.brand, item.name)
            }
            if (existing != null) {
                itemDao.update(
                    existing.copy(
                        // A row that arrives with a barcode where the stored one had none is
                        // an upgrade, not a change of identity -- keep it. The reverse is not
                        // true, so an empty incoming barcode leaves the stored one alone.
                        barcode = item.barcode.ifBlank { existing.barcode },
                        brand = item.brand,
                        description = item.description,
                        name = item.name,
                        quantity = item.quantity
                    )
                )
                updated++
            } else {
                itemDao.insert(item)
                added++
            }
        }
        return ImportSummary(added = added, updated = updated, skippedLines = skippedLines)
    }
}
