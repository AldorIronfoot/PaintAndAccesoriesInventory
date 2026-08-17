package com.aldorironfoot.paintaccesoriesinventory.data

import kotlinx.coroutines.flow.Flow

/** Summary of a CSV import, for reporting back to the user. */
data class ImportSummary(val added: Int, val updated: Int, val skippedLines: Int)

class ItemRepository(private val itemDao: ItemDao) {

    fun getAllItems(): Flow<List<ItemEntity>> = itemDao.getAll()

    suspend fun getAllItemsOnce(): List<ItemEntity> = itemDao.getAllOnce()

    suspend fun getItemByBarcode(barcode: String): ItemEntity? = itemDao.getByBarcode(barcode)

    suspend fun insertItem(item: ItemEntity): Long = itemDao.insert(item)

    suspend fun updateItem(item: ItemEntity) = itemDao.update(item)

    /**
     * Imports parsed CSV rows: a barcode already in the table is updated in place (matching
     * the DB's own no-duplicate-barcodes rule), a new barcode is inserted. The CSV is treated
     * as authoritative for the rows it contains -- brand/description/name/quantity are
     * overwritten, not merged -- since this is meant for backup/restore, not a partial patch.
     */
    suspend fun importItems(rows: List<ItemCsv.ParsedRow>, skippedLines: Int): ImportSummary {
        var added = 0
        var updated = 0
        for (row in rows) {
            val existing = itemDao.getByBarcode(row.barcode)
            if (existing != null) {
                itemDao.update(
                    existing.copy(
                        brand = row.brand,
                        description = row.description,
                        name = row.name,
                        quantity = row.quantity
                    )
                )
                updated++
            } else {
                itemDao.insert(
                    ItemEntity(
                        barcode = row.barcode,
                        brand = row.brand,
                        description = row.description,
                        name = row.name,
                        quantity = row.quantity
                    )
                )
                added++
            }
        }
        return ImportSummary(added = added, updated = updated, skippedLines = skippedLines)
    }
}
