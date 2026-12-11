package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistItemEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Route argument name, shared by the nav graph and the SavedStateHandle lookup below. */
const val WISHLIST_ID_ARG = "wishlistId"

/** A wish list entry plus whether the user already has it in stock. */
data class WishlistRow(val item: WishlistItemEntity, val owned: Boolean)

data class WishlistDetailState(
    val name: String = "",
    val rows: List<WishlistRow> = emptyList(),
    val exists: Boolean = true
) {
    val stillNeeded: Int get() = rows.count { !it.owned }
}

class WishlistDetailViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val app = application as PaintInventoryApp
    private val wishlistId: Long = savedStateHandle.get<Long>(WISHLIST_ID_ARG) ?: 0L

    val state: StateFlow<WishlistDetailState> = combine(
        app.wishlistRepository.getWishlist(wishlistId),
        app.wishlistRepository.getItems(wishlistId),
        app.itemRepository.getAllItems()
    ) { wishlist, items, inventory ->
        WishlistDetailState(
            name = wishlist?.name.orEmpty(),
            rows = items.map { WishlistRow(item = it, owned = inventory.any { own -> owns(own, it) }) },
            // The wish list can go missing under us: deleting it pops back to the list screen,
            // but the flow emits the empty state first.
            exists = wishlist != null
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = WishlistDetailState()
    )

    fun removeItem(item: WishlistItemEntity) {
        viewModelScope.launch { app.wishlistRepository.deleteItem(item) }
    }

    companion object {
        /**
         * Whether an inventory row satisfies a wish list entry. Barcode is the only identifier
         * that survives a rename, so it wins when both sides have one; hand-entered paints have
         * no barcode, so those fall back to brand and name.
         *
         * Quantity zero counts as not owned on purpose: an empty pot is exactly the thing a
         * shopping list should still be reminding you to buy.
         */
        fun owns(inventoryItem: ItemEntity, wishlistItem: WishlistItemEntity): Boolean {
            if (inventoryItem.quantity <= 0) return false
            val wanted = wishlistItem.barcode
            if (!wanted.isNullOrBlank() && inventoryItem.barcode.isNotBlank()) {
                return inventoryItem.barcode.trim() == wanted.trim()
            }
            return inventoryItem.name.equals(wishlistItem.name, ignoreCase = true) &&
                inventoryItem.brand.equals(wishlistItem.brand, ignoreCase = true)
        }
    }
}
