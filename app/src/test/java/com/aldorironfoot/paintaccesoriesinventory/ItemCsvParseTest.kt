package com.aldorironfoot.paintaccesoriesinventory

import com.aldorironfoot.paintaccesoriesinventory.data.ItemCsv
import com.aldorironfoot.paintaccesoriesinventory.data.ItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What an imported CSV is allowed to look like.
 *
 * The rules here are a deliberate loosening: a file exported by this app still round-trips,
 * but the file people actually have is a spreadsheet they have kept by hand, with their own
 * column headings and no barcode anywhere in it. Only the paint name is required.
 */
class ItemCsvParseTest {

    @Test
    fun `an export round-trips`() {
        val items = listOf(
            ItemEntity(barcode = "8435568302358", brand = "AK", description = "3GEN Standard", name = "AK11002 OFFWHITE", quantity = 2),
            // The comma is the case a naive split would wreck.
            ItemEntity(barcode = "4950344951420", brand = "Tamiya", description = "XF (acrylic flat, 10ml)", name = "XF-57 Buff", quantity = 1)
        )
        val parsed = ItemCsv.parse(ItemCsv.export(items))
        assertEquals(0, parsed.skippedLines)
        assertEquals(items.map { it.barcode }, parsed.rows.map { it.barcode })
        assertEquals(items.map { it.description }, parsed.rows.map { it.description })
        assertEquals(items.map { it.quantity }, parsed.rows.map { it.quantity })
    }

    @Test
    fun `a file with no barcode column imports fine`() {
        val parsed = ItemCsv.parse(
            """
            Brand,Name,Qty
            Citadel,Macragge Blue,2
            Vallejo,Medium Sea Grey,1
            """.trimIndent()
        )
        assertEquals(0, parsed.skippedLines)
        assertEquals(2, parsed.rows.size)
        assertTrue(parsed.rows.all { it.barcode.isEmpty() })
        assertEquals("Macragge Blue", parsed.rows[0].name)
        assertEquals(2, parsed.rows[0].quantity)
    }

    @Test
    fun `headings are matched however they are written`() {
        val parsed = ItemCsv.parse(
            """
            MARCA,Pintura,Cantidad,Código de barras
            Citadel,Macragge Blue,3,8435568302358
            """.trimIndent()
        )
        assertEquals(1, parsed.rows.size)
        with(parsed.rows.single()) {
            assertEquals("Citadel", brand)
            assertEquals("Macragge Blue", name)
            assertEquals(3, quantity)
            assertEquals("8435568302358", barcode)
        }
    }

    @Test
    fun `a missing or blank quantity means one`() {
        val parsed = ItemCsv.parse(
            """
            Brand,Name
            Citadel,Macragge Blue
            """.trimIndent()
        )
        assertEquals(1, parsed.rows.single().quantity)

        val blank = ItemCsv.parse(
            """
            Brand,Name,Qty
            Citadel,Macragge Blue,
            """.trimIndent()
        )
        assertEquals(1, blank.rows.single().quantity)
    }

    @Test
    fun `a nameless row or an unreadable quantity is skipped, not fatal`() {
        val parsed = ItemCsv.parse(
            """
            Brand,Name,Qty
            Citadel,Macragge Blue,2
            Citadel,,4
            Citadel,Nuln Oil,lots
            Citadel,Abaddon Black,1
            """.trimIndent()
        )
        assertEquals(2, parsed.rows.size)
        assertEquals(2, parsed.skippedLines)
    }

    @Test
    fun `a sku column is kept for the matcher`() {
        val parsed = ItemCsv.parse(
            """
            Brand,Code,Name,Qty
            Tamiya,XF-57,Buff,1
            """.trimIndent()
        )
        assertEquals("XF-57", parsed.rows.single().sku)
    }

    @Test
    fun `unknown columns are ignored rather than shifting the others`() {
        val parsed = ItemCsv.parse(
            """
            Shelf,Brand,Notes,Name,Qty
            Top,Citadel,nearly empty,Macragge Blue,1
            """.trimIndent()
        )
        with(parsed.rows.single()) {
            assertEquals("Citadel", brand)
            assertEquals("Macragge Blue", name)
        }
    }

    @Test
    fun `line numbers are the ones the user's editor shows`() {
        val parsed = ItemCsv.parse(
            """
            Brand,Name
            Citadel,Macragge Blue
            Citadel,Nuln Oil
            """.trimIndent()
        )
        assertEquals(listOf(2, 3), parsed.rows.map { it.lineNumber })
    }

    @Test
    fun `a file with no name column yields nothing but counts what it refused`() {
        val parsed = ItemCsv.parse(
            """
            Shelf,Notes
            Top,nearly empty
            Bottom,full
            """.trimIndent()
        )
        assertTrue(parsed.rows.isEmpty())
        assertEquals(2, parsed.skippedLines)
    }

    @Test
    fun `an empty file is not an error`() {
        assertEquals(0, ItemCsv.parse("").rows.size)
        assertEquals(0, ItemCsv.parse("   \n  \n").skippedLines)
    }
}
