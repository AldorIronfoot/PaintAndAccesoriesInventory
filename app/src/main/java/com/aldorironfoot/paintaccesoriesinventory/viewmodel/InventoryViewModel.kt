package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.ItemCsv
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.IOException

/** Which column an extra filter chip is matched against. */
enum class FilterField { NAME, BRAND, DESCRIPTION }

data class ItemFilter(val field: FilterField, val value: String)

/** One-shot outcome of an import/export run, for the screen to show as a toast/snackbar. */
sealed class CsvEvent {
    data class ExportSuccess(val count: Int) : CsvEvent()
    data class ExportFailure(val message: String) : CsvEvent()
    data class ImportSuccess(val added: Int, val updated: Int, val skipped: Int) : CsvEvent()
    data class ImportFailure(val message: String) : CsvEvent()
}

class InventoryViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = (application as PaintInventoryApp).itemRepository

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery

    private val _filters = MutableStateFlow<List<ItemFilter>>(emptyList())
    val filters: StateFlow<List<ItemFilter>> = _filters

    /**
     * Live, filtered view of the table: the search box always matches against name,
     * and any added filter chips (brand/description/name) narrow it further (AND'ed together).
     */
    val items: StateFlow<List<ItemEntity>> = combine(
        repository.getAllItems(),
        _searchQuery,
        _filters
    ) { allItems, query, activeFilters ->
        allItems.filter { item ->
            val matchesSearch = query.isBlank() || item.name.contains(query, ignoreCase = true)
            val matchesFilters = activeFilters.all { filter ->
                val fieldValue = when (filter.field) {
                    FilterField.NAME -> item.name
                    FilterField.BRAND -> item.brand
                    FilterField.DESCRIPTION -> item.description
                }
                fieldValue.contains(filter.value, ignoreCase = true)
            }
            matchesSearch && matchesFilters
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptyList()
    )

    fun onSearchQueryChange(query: String) {
        _searchQuery.value = query
    }

    fun addFilter(field: FilterField, value: String) {
        if (value.isBlank()) return
        _filters.value = _filters.value + ItemFilter(field, value.trim())
    }

    fun removeFilter(filter: ItemFilter) {
        _filters.value = _filters.value - filter
    }

    fun addItem(barcode: String, brand: String, description: String, name: String, quantity: Int) {
        viewModelScope.launch {
            repository.insertItem(
                ItemEntity(
                    barcode = barcode,
                    brand = brand,
                    description = description,
                    name = name,
                    quantity = quantity
                )
            )
        }
    }

    fun updateItem(item: ItemEntity) {
        viewModelScope.launch {
            repository.updateItem(item)
        }
    }

    private val _csvEvents = MutableSharedFlow<CsvEvent>(extraBufferCapacity = 1)
    val csvEvents: SharedFlow<CsvEvent> = _csvEvents

    /** Writes the whole "items" table out to [uri] (already chosen by the user via SAF). */
    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val items = repository.getAllItemsOnce()
                val csvText = ItemCsv.export(items)
                val resolver = getApplication<Application>().contentResolver
                resolver.openOutputStream(uri)?.use { out ->
                    out.write(csvText.toByteArray(Charsets.UTF_8))
                } ?: throw IOException("openOutputStream returned null")
                _csvEvents.tryEmit(CsvEvent.ExportSuccess(items.size))
            } catch (exc: Exception) {
                _csvEvents.tryEmit(CsvEvent.ExportFailure(exc.message ?: exc.javaClass.simpleName))
            }
        }
    }

    /**
     * Reads [uri] (already chosen by the user via SAF) as a CSV export and merges it into the
     * "items" table -- existing barcodes are overwritten, new ones inserted. See
     * [com.aldorironfoot.paintaccesoriesinventory.data.ItemRepository.importItems].
     */
    fun importCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                val resolver = getApplication<Application>().contentResolver
                val text = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IOException("openInputStream returned null")
                val parsed = ItemCsv.parse(text)
                val summary = repository.importItems(parsed.rows, parsed.skippedLines)
                _csvEvents.tryEmit(
                    CsvEvent.ImportSuccess(added = summary.added, updated = summary.updated, skipped = summary.skippedLines)
                )
            } catch (exc: Exception) {
                _csvEvents.tryEmit(CsvEvent.ImportFailure(exc.message ?: exc.javaClass.simpleName))
            }
        }
    }
}
