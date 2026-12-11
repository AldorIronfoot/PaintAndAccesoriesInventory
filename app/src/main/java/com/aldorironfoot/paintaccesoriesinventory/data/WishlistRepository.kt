package com.aldorironfoot.paintaccesoriesinventory.data

import kotlinx.coroutines.flow.Flow

/** Why an attempt to add a paint to a wish list didn't add anything. */
enum class AddOutcome { ADDED, ALREADY_ON_LIST, INVALID }

class WishlistRepository(private val wishlistDao: WishlistDao) {

    fun getSummaries(): Flow<List<WishlistSummary>> = wishlistDao.getSummaries()

    fun getWishlist(wishlistId: Long): Flow<WishlistEntity?> = wishlistDao.getById(wishlistId)

    fun getItems(wishlistId: Long): Flow<List<WishlistItemEntity>> = wishlistDao.getItems(wishlistId)

    /** Returns the new wish list's id, or null if the name was blank. */
    suspend fun createWishlist(name: String, createdAt: Long): Long? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return wishlistDao.insertWishlist(WishlistEntity(name = trimmed, createdAt = createdAt))
    }

    suspend fun renameWishlist(wishlistId: Long, name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        wishlistDao.renameWishlist(wishlistId, trimmed)
    }

    suspend fun deleteWishlist(wishlistId: Long) = wishlistDao.deleteWishlist(wishlistId)

    suspend fun deleteItem(item: WishlistItemEntity) = wishlistDao.deleteItem(item)

    /**
     * Adds a paint to a wish list, refusing an exact repeat. A paint needs a name to be worth
     * anything on a shopping list; brand and description are allowed to be blank, since a user
     * jotting down "that bright turquoise" mid-recipe shouldn't be blocked on filling a form.
     */
    suspend fun addItem(
        wishlistId: Long,
        barcode: String?,
        brand: String,
        name: String,
        description: String,
        source: WishlistItemSource
    ): AddOutcome {
        val cleanName = name.trim()
        if (cleanName.isEmpty()) return AddOutcome.INVALID
        val cleanBarcode = barcode?.trim()?.takeIf { it.isNotEmpty() }
        val cleanBrand = brand.trim()
        if (wishlistDao.countMatching(wishlistId, cleanBarcode, cleanBrand, cleanName) > 0) {
            return AddOutcome.ALREADY_ON_LIST
        }
        wishlistDao.insertItem(
            WishlistItemEntity(
                wishlistId = wishlistId,
                barcode = cleanBarcode,
                brand = cleanBrand,
                name = cleanName,
                description = description.trim(),
                source = source
            )
        )
        return AddOutcome.ADDED
    }
}
