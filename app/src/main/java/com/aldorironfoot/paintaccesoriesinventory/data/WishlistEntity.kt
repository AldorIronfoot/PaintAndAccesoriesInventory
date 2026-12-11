package com.aldorironfoot.paintaccesoriesinventory.data

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.TypeConverter

/**
 * A named wish list — in practice a paint recipe: "Ultramarines scheme", "Rust weathering".
 */
@Entity(tableName = "wishlists")
data class WishlistEntity(
    @PrimaryKey(autoGenerate = true)
    val wishlistId: Long = 0L,
    val name: String,
    val createdAt: Long
)

/** Where a wish list entry came from. Shown as a badge, and it tells the user which entries
 *  they typed by hand (and so might have misspelled) versus which came from the catalogue. */
enum class WishlistItemSource { CATALOG, INVENTORY, MANUAL }

class WishlistConverters {
    @TypeConverter
    fun fromSource(source: WishlistItemSource): String = source.name

    @TypeConverter
    fun toSource(value: String): WishlistItemSource =
        // An unrecognised value can only come from a hand-edited database, and treating it as
        // hand-entered is the harmless reading.
        runCatching { WishlistItemSource.valueOf(value) }.getOrDefault(WishlistItemSource.MANUAL)
}

/**
 * One paint on a wish list.
 *
 * This deliberately copies brand/name/description rather than pointing at a catalogue row or
 * an inventory row. A wish list is a record of what the user wanted at the time: it must
 * survive the catalogue CSV being swapped, and it must not change or vanish because an
 * inventory item was edited or deleted.
 *
 * [barcode] is null for hand-entered paints — manual entry exists for whatever the bundled
 * catalogue doesn't reach (a new release, a bottle with no barcode, a paint decanted into
 * something else), and the user may not have the product in hand to scan.
 */
@Entity(
    tableName = "wishlist_items",
    foreignKeys = [
        ForeignKey(
            entity = WishlistEntity::class,
            parentColumns = ["wishlistId"],
            childColumns = ["wishlistId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("wishlistId")]
)
data class WishlistItemEntity(
    @PrimaryKey(autoGenerate = true)
    val wishlistItemId: Long = 0L,
    val wishlistId: Long,
    val barcode: String?,
    val brand: String,
    val name: String,
    val description: String,
    val source: WishlistItemSource
)

/** A wish list plus how many paints are on it, for the list screen. */
data class WishlistSummary(
    val wishlistId: Long,
    val name: String,
    val createdAt: Long,
    val itemCount: Int
)
