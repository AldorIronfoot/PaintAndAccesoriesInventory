package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogEntry
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import kotlinx.coroutines.launch

class CheckPaintViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as PaintInventoryApp).itemRepository

    suspend fun findByBarcode(barcode: String): ItemEntity? = repository.getItemByBarcode(barcode)

    /** Pre-fills brand/color/name for a scanned barcode from the (not-yet-implemented) catalog. */
    fun lookupCatalog(barcode: String): CatalogEntry? = CatalogLookup.lookup(barcode)

    /**
     * Called after the user confirms "yes, add it" for a barcode that had quantity 0
     * (or wasn't in the table at all). If a row for this barcode already exists, it's
     * updated in place (no duplicate barcodes); otherwise a new row is inserted with
     * quantity 1, since the whole point of this flow is "I now have one of these".
     */
    fun addOrRestockItem(
        barcode: String,
        brand: String,
        description: String,
        name: String,
        existing: ItemEntity?,
        onDone: () -> Unit = {}
    ) {
        viewModelScope.launch {
            if (existing != null) {
                repository.updateItem(
                    existing.copy(brand = brand, description = description, name = name, quantity = existing.quantity + 1)
                )
            } else {
                repository.insertItem(
                    ItemEntity(barcode = barcode, brand = brand, description = description, name = name, quantity = 1)
                )
            }
            onDone()
        }
    }

    /** Quick "+1" from the "already in stock" popup -- bumps quantity without opening the edit form. */
    fun incrementQuantity(item: ItemEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            repository.updateItem(item.copy(quantity = item.quantity + 1))
            onDone()
        }
    }
}
