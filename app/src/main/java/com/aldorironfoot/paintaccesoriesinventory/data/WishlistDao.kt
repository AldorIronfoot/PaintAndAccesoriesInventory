package com.aldorironfoot.paintaccesoriesinventory.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface WishlistDao {

    /** Live list of wish lists with their paint counts, for the wish list screen. */
    @Query(
        """
        SELECT w.wishlistId AS wishlistId, w.name AS name, w.createdAt AS createdAt,
               COUNT(i.wishlistItemId) AS itemCount
        FROM wishlists w
        LEFT JOIN wishlist_items i ON i.wishlistId = w.wishlistId
        GROUP BY w.wishlistId, w.name, w.createdAt
        ORDER BY w.name COLLATE NOCASE ASC
        """
    )
    fun getSummaries(): Flow<List<WishlistSummary>>

    @Query("SELECT * FROM wishlists WHERE wishlistId = :wishlistId")
    fun getById(wishlistId: Long): Flow<WishlistEntity?>

    @Query("SELECT * FROM wishlist_items WHERE wishlistId = :wishlistId ORDER BY brand COLLATE NOCASE ASC, name COLLATE NOCASE ASC")
    fun getItems(wishlistId: Long): Flow<List<WishlistItemEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertWishlist(wishlist: WishlistEntity): Long

    @Query("UPDATE wishlists SET name = :name WHERE wishlistId = :wishlistId")
    suspend fun renameWishlist(wishlistId: Long, name: String)

    /** wishlist_items rows cascade, so the entries go with it. */
    @Query("DELETE FROM wishlists WHERE wishlistId = :wishlistId")
    suspend fun deleteWishlist(wishlistId: Long)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertItem(item: WishlistItemEntity): Long

    @Delete
    suspend fun deleteItem(item: WishlistItemEntity)

    /**
     * Used to keep the same paint off a list twice. Matched on barcode when there is one,
     * because that is the only identifier that survives a rename; hand-entered paints have no
     * barcode, so those fall back to brand + name.
     */
    @Query(
        """
        SELECT COUNT(*) FROM wishlist_items
        WHERE wishlistId = :wishlistId
          AND ((:barcode IS NOT NULL AND barcode = :barcode)
               OR (:barcode IS NULL AND barcode IS NULL
                   AND brand = :brand COLLATE NOCASE AND name = :name COLLATE NOCASE))
        """
    )
    suspend fun countMatching(wishlistId: Long, barcode: String?, brand: String, name: String): Int
}
