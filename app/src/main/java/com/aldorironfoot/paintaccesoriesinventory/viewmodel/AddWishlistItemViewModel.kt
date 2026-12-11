package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.AddOutcome
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogProduct
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistItemSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Which pool of paints the picker is showing. Hand-entry is a dialog, not a third pool. */
enum class PaintSource { CATALOG, INVENTORY }

/** Feedback for one attempt to put a paint on the list. */
sealed class AddItemEvent {
    data class Added(val name: String) : AddItemEvent()
    data class AlreadyOnList(val name: String) : AddItemEvent()
    data object NameRequired : AddItemEvent()
}

class AddWishlistItemViewModel(
    application: Application,
    savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {

    private val app = application as PaintInventoryApp
    private val wishlistId: Long = savedStateHandle.get<Long>(WISHLIST_ID_ARG) ?: 0L

    private val _source = MutableStateFlow(PaintSource.CATALOG)
    val source: StateFlow<PaintSource> = _source

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query

    /** Catalogue matches for the current query, one row per paint rather than per barcode --
     *  a wish list never uses the barcode, so a paint carrying four EANs must not show up four
     *  times. Searching a few thousand in-memory rows is cheap, but it runs off the main
     *  thread anyway since it happens per keystroke. */
    val catalogResults: StateFlow<List<CatalogProduct>> = _query
        .map { CatalogLookup.search(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The user's own stock, matched on name, brand or barcode. */
    val inventoryResults: StateFlow<List<ItemEntity>> =
        combine(app.itemRepository.getAllItems(), _query) { items, query ->
            val terms = query.trim().split(' ', '\t').filter { it.isNotEmpty() }
            if (terms.isEmpty()) items else items.filter { item ->
                terms.all { term ->
                    item.name.contains(term, ignoreCase = true) ||
                        item.brand.contains(term, ignoreCase = true) ||
                        item.barcode.contains(term, ignoreCase = true)
                }
            }
        }.flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _events = MutableSharedFlow<AddItemEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<AddItemEvent> = _events

    fun onSourceChange(source: PaintSource) {
        _source.value = source
    }

    fun onQueryChange(query: String) {
        _query.value = query
    }

    fun addFromCatalog(product: CatalogProduct) = add(
        barcode = product.barcode,
        brand = product.brand,
        name = product.name,
        description = product.description,
        source = WishlistItemSource.CATALOG
    )

    fun addFromInventory(item: ItemEntity) = add(
        barcode = item.barcode,
        brand = item.brand,
        name = item.name,
        description = item.description,
        source = WishlistItemSource.INVENTORY
    )

    fun addManual(brand: String, name: String, description: String, barcode: String) = add(
        barcode = barcode,
        brand = brand,
        name = name,
        description = description,
        source = WishlistItemSource.MANUAL
    )

    private fun add(
        barcode: String?,
        brand: String,
        name: String,
        description: String,
        source: WishlistItemSource
    ) {
        viewModelScope.launch {
            val outcome = app.wishlistRepository.addItem(
                wishlistId = wishlistId,
                barcode = barcode,
                brand = brand,
                name = name,
                description = description,
                source = source
            )
            _events.tryEmit(
                when (outcome) {
                    AddOutcome.ADDED -> AddItemEvent.Added(name.trim())
                    AddOutcome.ALREADY_ON_LIST -> AddItemEvent.AlreadyOnList(name.trim())
                    AddOutcome.INVALID -> AddItemEvent.NameRequired
                }
            )
        }
    }
}
