package com.aldorironfoot.paintaccesoriesinventory

import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistItemEntity
import com.aldorironfoot.paintaccesoriesinventory.data.WishlistItemSource
import com.aldorironfoot.paintaccesoriesinventory.viewmodel.WishlistDetailViewModel.Companion.owns
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Covers which inventory rows count as satisfying a wish list entry. The rules encode
 * decisions rather than mechanics -- barcode beats name, an empty pot doesn't count -- so they
 * are worth pinning down.
 */
class WishlistOwnershipTest {

    private fun owned(
        barcode: String = "8435568302358",
        brand: String = "AK",
        name: String = "AK11002 OFFWHITE",
        quantity: Int = 1
    ) = ItemEntity(
        barcode = barcode,
        brand = brand,
        description = "3GEN Standard",
        name = name,
        quantity = quantity
    )

    private fun wanted(
        barcode: String? = "8435568302358",
        brand: String = "AK",
        name: String = "AK11002 OFFWHITE",
        source: WishlistItemSource = WishlistItemSource.CATALOG
    ) = WishlistItemEntity(
        wishlistId = 1L,
        barcode = barcode,
        brand = brand,
        name = name,
        description = "",
        source = source
    )

    @Test
    fun `matching barcode counts as owned`() {
        assertTrue(owns(owned(), wanted()))
    }

    @Test
    fun `different barcode is not owned even when the name matches`() {
        // Two SKUs of the same colour -- a 17ml and a 60ml, say -- are not the same product.
        assertFalse(owns(owned(barcode = "1111111111111"), wanted(barcode = "2222222222222")))
    }

    @Test
    fun `zero quantity is not owned`() {
        // An empty pot is exactly what a shopping list should still be reminding you about.
        assertFalse(owns(owned(quantity = 0), wanted()))
    }

    @Test
    fun `hand-entered paint falls back to brand and name, ignoring case`() {
        val handEntered = wanted(barcode = null, brand = "Citadel", name = "Macragge Blue",
            source = WishlistItemSource.MANUAL)
        assertTrue(owns(owned(barcode = "", brand = "citadel", name = "macragge blue"), handEntered))
    }

    @Test
    fun `hand-entered paint does not match a different brand with the same name`() {
        val handEntered = wanted(barcode = null, brand = "Citadel", name = "Blue",
            source = WishlistItemSource.MANUAL)
        assertFalse(owns(owned(barcode = "", brand = "Vallejo", name = "Blue"), handEntered))
    }

    @Test
    fun `wish list entry without a barcode still matches an inventory item that has one`() {
        // Typed by hand, then the same paint gets scanned into the inventory later: the name
        // match is all there is to go on, and it should still count.
        val handEntered = wanted(barcode = null, brand = "AK", name = "AK11002 OFFWHITE",
            source = WishlistItemSource.MANUAL)
        assertTrue(owns(owned(barcode = "8435568302358"), handEntered))
    }
}
