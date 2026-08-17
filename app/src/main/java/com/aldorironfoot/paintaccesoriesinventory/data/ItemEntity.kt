package com.aldorironfoot.paintaccesoriesinventory.data

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * A single inventory item (one paint or accessory SKU).
 *
 * Note: SQLite (and therefore Room) does not enforce VARCHAR length limits at the
 * database level -- the (200)/(100)/(50)/(100) sizes from the spec are treated here
 * as documentation/UI-validation targets, not hard DB constraints.
 */
@Entity(tableName = "items")
data class ItemEntity(
    @PrimaryKey(autoGenerate = true)
    val internalId: Long = 0L,
    val barcode: String,
    val brand: String,
    val description: String,
    val name: String,
    val quantity: Int
)
