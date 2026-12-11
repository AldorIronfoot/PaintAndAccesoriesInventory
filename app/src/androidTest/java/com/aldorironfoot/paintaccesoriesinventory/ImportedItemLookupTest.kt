package com.aldorironfoot.paintaccesoriesinventory

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.aldorironfoot.paintaccesoriesinventory.data.AppDatabase
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.ItemRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Whether a paint imported from a CSV can still be found by scanning the bottle.
 *
 * This is the half of the import that a preview screenshot cannot show. An imported row was
 * never scanned, so it carries whichever EAN the catalogue happens to list first -- and a
 * paint routinely carries several. Roughly a third of a typical import stores an EAN that is
 * not the one printed on the bottle the user will later hold up to the camera. Without the
 * fallback in [ItemRepository.getItemByBarcode], every one of those would answer "not in
 * stock" the first time it was scanned, which is precisely the mistake this app exists to
 * prevent.
 *
 * Needs a device: it runs against real Room and the real bundled catalogue asset.
 */
@RunWith(AndroidJUnit4::class)
class ImportedItemLookupTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: ItemRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        CatalogLookup.init(context)
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = ItemRepository(database.itemDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    /** A paint the catalogue knows by more than one barcode, for the sibling-EAN cases. */
    private fun paintWithSeveralBarcodes() =
        CatalogLookup.allProducts().first { it.barcodes.size > 1 }

    @Test
    fun catalogue_really_does_list_paints_under_several_barcodes() {
        // Guards the premise of every other test here: if this ever stopped being true, the
        // fallback would be dead code rather than load-bearing.
        val multi = CatalogLookup.allProducts().count { it.barcodes.size > 1 }
        assertTrue("expected paints with several EANs, found $multi", multi > 0)
    }

    @Test
    fun a_row_stored_under_one_barcode_is_found_by_scanning_another() = runBlocking {
        val paint = paintWithSeveralBarcodes()
        val stored = paint.barcodes.first()
        val printedOnTheBottle = paint.barcodes.last()

        // Exactly what an import writes: the catalogue's first EAN, never scanned.
        repository.insertItem(
            ItemEntity(
                barcode = stored,
                brand = paint.brand,
                description = paint.description,
                name = paint.name,
                quantity = 2
            )
        )

        val found = repository.getItemByBarcode(printedOnTheBottle)
        assertNotNull("scanning a sibling EAN must still find the imported row", found)
        assertEquals(paint.name, found!!.name)
        assertEquals(2, found.quantity)
    }

    @Test
    fun a_row_with_no_barcode_at_all_is_found_by_scanning_the_paint() = runBlocking {
        val paint = CatalogLookup.allProducts().first()

        // What an unmatched row looks like, except that here the brand and name happen to
        // line up with a catalogue paint -- a row the matcher left alone but that is in fact
        // on the shelf.
        repository.insertItem(
            ItemEntity(
                barcode = "",
                brand = paint.brand,
                description = paint.description,
                name = paint.name,
                quantity = 1
            )
        )

        val found = repository.getItemByBarcode(paint.barcode)
        assertNotNull("a barcode-less imported row should still be reachable by a scan", found)
        assertEquals(paint.name, found!!.name)
    }

    @Test
    fun an_exact_stored_barcode_still_wins_without_consulting_the_catalogue() = runBlocking {
        // The fallback must not change what already worked: a row scanned in by hand keeps
        // resolving by its own code.
        repository.insertItem(
            ItemEntity(
                barcode = "9999999999999",
                brand = "Nowhere",
                description = "",
                name = "Not in any catalogue",
                quantity = 1
            )
        )

        val found = repository.getItemByBarcode("9999999999999")
        assertNotNull(found)
        assertEquals("Not in any catalogue", found!!.name)
    }

    @Test
    fun an_unknown_barcode_is_still_not_in_stock() = runBlocking {
        val paint = paintWithSeveralBarcodes()
        repository.insertItem(
            ItemEntity(
                barcode = paint.barcodes.first(),
                brand = paint.brand,
                description = paint.description,
                name = paint.name,
                quantity = 1
            )
        )

        // A barcode belonging to no catalogue paint and no stored row must stay a miss --
        // the fallback must not turn "I don't have this" into a false positive.
        assertNull(repository.getItemByBarcode("1234567890128"))
    }

    @Test
    fun importing_the_same_paint_twice_without_barcodes_does_not_duplicate_it() = runBlocking {
        val row = ItemEntity(
            barcode = "",
            brand = "Revell",
            description = "",
            name = "Aqua Color 36",
            quantity = 1
        )
        // Two unmatched rows from the same file: an empty barcode is not an identity, so
        // these must dedupe on brand+name rather than collide or double up.
        repository.importItems(listOf(row), skippedLines = 0)
        val summary = repository.importItems(listOf(row.copy(quantity = 5)), skippedLines = 0)

        assertEquals(0, summary.added)
        assertEquals(1, summary.updated)
        assertEquals(1, repository.getAllItemsOnce().size)
        assertEquals(5, repository.getAllItemsOnce().single().quantity)
    }

    @Test
    fun two_different_unmatched_rows_do_not_collide_on_their_empty_barcodes() = runBlocking {
        repository.importItems(
            listOf(
                ItemEntity(barcode = "", brand = "Revell", description = "", name = "Aqua Color 36", quantity = 1),
                ItemEntity(barcode = "", brand = "Humbrol", description = "", name = "Matt 33", quantity = 1)
            ),
            skippedLines = 0
        )
        // Before brand+name dedupe, the second row would have "found" the first by its empty
        // barcode and overwritten it, quietly losing one of the two.
        assertEquals(2, repository.getAllItemsOnce().size)
    }
}
