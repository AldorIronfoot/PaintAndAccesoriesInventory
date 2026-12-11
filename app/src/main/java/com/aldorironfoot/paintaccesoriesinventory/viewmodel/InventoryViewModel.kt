package com.aldorironfoot.paintaccesoriesinventory.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.aldorironfoot.paintaccesoriesinventory.PaintInventoryApp
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatcher
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogProduct
import com.aldorironfoot.paintaccesoriesinventory.data.ItemCsv
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import java.io.IOException

/** Which column an extra filter chip is matched against. */
enum class FilterField { NAME, BRAND, DESCRIPTION }

data class ItemFilter(val field: FilterField, val value: String)

/** One-shot outcome of an import/export run, for the screen to show as a toast/snackbar. */
sealed class CsvEvent {
    /** The file parsed but held nothing importable -- no rows, or no usable name column. */
    data object ImportEmpty : CsvEvent()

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

    private val _catalogQuery = MutableStateFlow("")
    val catalogQuery: StateFlow<String> = _catalogQuery

    /**
     * Catalogue matches for the add-item dialog. Deliberately [CatalogLookup.searchVariants]
     * and not [CatalogLookup.search]: the user is entering a bottle they are holding, so the
     * four EANs of a Tamiya XF-74 are four distinct choices here, and the one printed on their
     * bottle is the one that has to be stored -- it is what a future scan will produce.
     * Separate from [searchQuery], which filters the inventory list behind the dialog.
     */
    val catalogResults: StateFlow<List<CatalogProduct>> = _catalogQuery
        .map { CatalogLookup.searchVariants(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun onCatalogQueryChange(query: String) {
        _catalogQuery.value = query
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
     * The import the user is reviewing, or null when none is in flight. Nothing has been
     * written to the database while this is non-null -- [confirmImport] is what writes.
     */
    private val _importPreview = MutableStateFlow<ImportPreview?>(null)
    val importPreview: StateFlow<ImportPreview?> = _importPreview

    /** True while a chosen file is being read and matched, which is not instant. */
    private val _importInProgress = MutableStateFlow(false)
    val importInProgress: StateFlow<Boolean> = _importInProgress

    /**
     * Reads [uri] (already chosen by the user via SAF), matches every row against the
     * catalogue, and stages the result in [importPreview] for the user to check.
     *
     * Deliberately stops short of writing anything. The barcode is the inventory's identity
     * key and most imported files have none, so it has to be inferred from the brand and the
     * paint name -- a guess that is usually right and occasionally, confidently, wrong. The
     * preview is where that gets caught. See
     * [com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatcher].
     */
    fun importCsv(uri: Uri) {
        viewModelScope.launch {
            _importInProgress.value = true
            try {
                val resolver = getApplication<Application>().contentResolver
                val text = resolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: throw IOException("openInputStream returned null")
                val parsed = ItemCsv.parse(text)
                if (parsed.rows.isEmpty()) {
                    _csvEvents.tryEmit(CsvEvent.ImportEmpty)
                    return@launch
                }
                // Scoring a few hundred rows against a few thousand catalogue entries is real
                // work -- off the main thread, or the picker's dismissal animation stutters.
                val candidates = withContext(Dispatchers.Default) {
                    parsed.rows.map(::stageRow)
                }
                _importPreview.value = ImportPreview(candidates, parsed.skippedLines)
            } catch (exc: Exception) {
                _csvEvents.tryEmit(CsvEvent.ImportFailure(exc.message ?: exc.javaClass.simpleName))
            } finally {
                _importInProgress.value = false
            }
        }
    }

    /**
     * Picks the opening position for one row: the best suggestion if it is at least plausible,
     * otherwise nothing, in which case the row imports in the user's own words with no barcode.
     *
     * Every row starts included. The user asked to import their list; a row the catalogue
     * cannot place is still a paint they own, and dropping it silently would be the wrong
     * default. It is only the *barcode* that is left off.
     */
    private fun stageRow(row: ItemCsv.ParsedRow): ImportCandidate {
        val suggestions = CatalogMatcher.match(
            brand = row.brand,
            name = row.name,
            barcode = row.barcode,
            sku = row.sku
        )
        val best = suggestions.firstOrNull()?.takeIf { it.confidence >= CatalogMatcher.NEEDS_REVIEW }
        return ImportCandidate(
            row = row,
            suggestions = suggestions,
            chosen = best?.product,
            confidence = best?.confidence ?: 0,
            basis = best?.basis
        )
    }

    /** Includes or excludes one row from the import. */
    fun setCandidateIncluded(lineNumber: Int, include: Boolean) {
        updateCandidate(lineNumber) { it.copy(include = include) }
    }

    /**
     * Replaces a row's match with one the user picked, or with nothing when [product] is null
     * ("keep it as I wrote it"). Either way the row counts as reviewed from here on.
     */
    fun setCandidateMatch(lineNumber: Int, product: CatalogProduct?) {
        updateCandidate(lineNumber) { candidate ->
            candidate.copy(
                chosen = product,
                // A hand-picked match has no score left to report -- the user is the evidence.
                confidence = if (product == null) 0 else 100,
                basis = if (product == null) null else candidate.basis,
                matchedByHand = true
            )
        }
    }

    /**
     * Overrides the quantity for one row, for the cells a spreadsheet got wrong.
     *
     * Deliberately does not mark the row as settled by hand: how many pots the user owns says
     * nothing about whether the right paint was found, and treating it as a verdict on the
     * match would quietly promote an unchecked guess out of the review pile.
     */
    fun setCandidateQuantity(lineNumber: Int, quantity: Int) {
        if (quantity < 0) return
        updateCandidate(lineNumber) { it.copy(row = it.row.copy(quantity = quantity)) }
    }

    private fun updateCandidate(lineNumber: Int, transform: (ImportCandidate) -> ImportCandidate) {
        val preview = _importPreview.value ?: return
        _importPreview.value = preview.copy(
            candidates = preview.candidates.map { candidate ->
                if (candidate.row.lineNumber == lineNumber) transform(candidate) else candidate
            }
        )
    }

    /** Throws the staged import away without writing anything. */
    fun cancelImport() {
        _importPreview.value = null
    }

    /** Writes every included row of the staged import, then clears it. */
    fun confirmImport() {
        val preview = _importPreview.value ?: return
        viewModelScope.launch {
            try {
                val summary = repository.importItems(
                    items = preview.candidates.filter { it.include }.map { it.toItem() },
                    skippedLines = preview.skippedLines
                )
                _csvEvents.tryEmit(
                    CsvEvent.ImportSuccess(added = summary.added, updated = summary.updated, skipped = summary.skippedLines)
                )
            } catch (exc: Exception) {
                _csvEvents.tryEmit(CsvEvent.ImportFailure(exc.message ?: exc.javaClass.simpleName))
            } finally {
                _importPreview.value = null
            }
        }
    }

    /**
     * Catalogue matches for the "pick a different paint" search inside the preview.
     *
     * [CatalogLookup.search] and not [CatalogLookup.searchVariants]: the user is correcting
     * which *paint* a spreadsheet row means, with no bottle in hand, so a paint's four EANs
     * would be four identical-looking rows to choose blindly between.
     */
    fun searchCatalogProducts(query: String): List<CatalogProduct> = CatalogLookup.search(query, limit = 40)
}
