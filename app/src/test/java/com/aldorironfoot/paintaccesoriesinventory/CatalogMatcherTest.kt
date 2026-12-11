package com.aldorironfoot.paintaccesoriesinventory

import com.aldorironfoot.paintaccesoriesinventory.data.CatalogLookup
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatch
import com.aldorironfoot.paintaccesoriesinventory.data.CatalogMatcher
import com.aldorironfoot.paintaccesoriesinventory.data.MatchBasis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

/**
 * Matching a brand + paint name back to a catalogue row, scored.
 *
 * Run against the real bundled catalogue rather than a handful of fixture rows: the whole
 * difficulty of this is that 4,800 real paints contain three different Vallejo "Black"s and
 * two Army Painter "Matt Black"s, and a fixture would quietly leave those out -- which are
 * exactly the rows the confidence percentage exists to flag.
 */
class CatalogMatcherTest {

    @Before
    fun loadCatalogue() {
        // Unit tests run with the module directory as the working directory; the fallback
        // covers a runner that uses the repository root instead.
        val asset = listOf(
            File("src/main/assets/StandardPaintCatalog.csv"),
            File("app/src/main/assets/StandardPaintCatalog.csv")
        ).firstOrNull { it.exists() }
        assertNotNull("bundled catalogue not found from ${File(".").absolutePath}", asset)
        CatalogLookup.load(asset!!.readLines())
    }

    private fun best(brand: String, name: String, sku: String = "", barcode: String = ""): CatalogMatch? =
        CatalogMatcher.match(brand = brand, name = name, barcode = barcode, sku = sku).firstOrNull()

    @Test
    fun `an exact brand and name is taken as read`() {
        val match = best("Citadel", "Macragge Blue")!!
        assertEquals("21-08 Macragge Blue", match.product.name)
        assertEquals(MatchBasis.NAME, match.basis)
        assertTrue("scored ${match.confidence}", match.confidence >= CatalogMatcher.CONFIDENT)
    }

    @Test
    fun `a known barcode short-circuits everything else`() {
        val anyProduct = CatalogLookup.allProducts().first { it.brand == "Citadel" }
        // The name is deliberately wrong: an identity beats a description of one.
        val match = best("Nonsense", "not a paint at all", barcode = anyProduct.barcode)!!
        assertEquals(anyProduct.name, match.product.name)
        assertEquals(MatchBasis.BARCODE, match.basis)
        assertEquals(100, match.confidence)
    }

    @Test
    fun `a brand alias finds the catalogue's own spelling`() {
        assertEquals("Citadel", CatalogMatcher.resolveBrand("Games Workshop"))
        assertEquals("Mr. Hobby", CatalogMatcher.resolveBrand("mr hobby"))
        assertEquals("Army Painter", CatalogMatcher.resolveBrand("The Army Painter"))
        assertNull(CatalogMatcher.resolveBrand("Revell"))
        assertNull(CatalogMatcher.resolveBrand(""))

        val match = best("Games Workshop", "Mephiston Red")!!
        assertEquals("21-03 Mephiston Red", match.product.name)
        assertTrue("scored ${match.confidence}", match.confidence >= CatalogMatcher.CONFIDENT)
    }

    @Test
    fun `a manufacturer code inside the name wins over a same-named paint`() {
        // "Buff" alone is both LP-75 and XF-57. The code settles it.
        val match = best("Tamiya", "XF-57 Buff")!!
        assertEquals("XF-57 Buff", match.product.name)
        assertEquals(MatchBasis.SKU, match.basis)
        assertTrue("scored ${match.confidence}", match.confidence >= CatalogMatcher.CONFIDENT)
    }

    @Test
    fun `a manufacturer code in its own column works as well as one in the name`() {
        val match = best("Tamiya", "Buff", sku = "XF-57")!!
        assertEquals("XF-57 Buff", match.product.name)
        assertEquals(MatchBasis.SKU, match.basis)
    }

    @Test
    fun `a code with no colour words still identifies the paint`() {
        // Nothing to agree with is not the same as disagreeing, so this must not be punished
        // down to the 0.60 floor a contradicted code would land on.
        val match = best("Vallejo", "70.870")!!
        assertEquals("70.870 Medium Sea Grey", match.product.name)
        assertEquals(MatchBasis.SKU, match.basis)
        assertTrue("scored ${match.confidence}", match.confidence >= CatalogMatcher.CONFIDENT)
    }

    @Test
    fun `an ambiguous name is flagged for review rather than guessed`() {
        // Army Painter sells two "Matt Black"s. Either may be the right one; neither is
        // confident, and the preview has to put this in front of the user.
        val match = best("Army Painter", "Matt Black")!!
        assertTrue("scored ${match.confidence}", match.confidence < CatalogMatcher.CONFIDENT)
        assertTrue("scored ${match.confidence}", match.confidence >= CatalogMatcher.NEEDS_REVIEW)
    }

    @Test
    fun `a three-way tie scores lower than a two-way one`() {
        val twoWay = best("Army Painter", "Matt Black")!!.confidence
        val threeWay = best("Vallejo", "Black")!!.confidence
        assertTrue("$threeWay should be below $twoWay", threeWay < twoWay)
    }

    @Test
    fun `a typo still finds the paint, with the doubt showing`() {
        val match = best("Citadel", "Macrage Blue")!!
        assertEquals("21-08 Macragge Blue", match.product.name)
        assertTrue("scored ${match.confidence}", match.confidence in CatalogMatcher.NEEDS_REVIEW until CatalogMatcher.CONFIDENT)
    }

    @Test
    fun `a brand the catalogue doesn't cover does not produce a confident match`() {
        val match = best("Revell", "Aqua Color 36")
        assertTrue(
            "a Revell paint should not match something else confidently",
            match == null || match.confidence < CatalogMatcher.NEEDS_REVIEW
        )
    }

    @Test
    fun `a bare colour word matches nothing confidently`() {
        val match = best("Citadel", "Blue")
        assertTrue(
            "\"Blue\" is not a paint name",
            match == null || match.confidence < CatalogMatcher.NEEDS_REVIEW
        )
    }

    @Test
    fun `a blank brand is penalised but still searches`() {
        val withBrand = best("Citadel", "Macragge Blue")!!
        val without = best("", "Macragge Blue")!!
        assertEquals(withBrand.product.name, without.product.name)
        assertTrue("${without.confidence} should sit below ${withBrand.confidence}", without.confidence < withBrand.confidence)
    }

    @Test
    fun `suggestions come back ranked, best first`() {
        val matches = CatalogMatcher.match(brand = "Citadel", name = "Macragge Blue", limit = 5)
        assertTrue(matches.size > 1)
        assertEquals(matches.map { it.confidence }.sortedDescending(), matches.map { it.confidence })
    }

    @Test
    fun `an empty name matches nothing`() {
        assertTrue(CatalogMatcher.match(brand = "Citadel", name = "").isEmpty())
    }

    @Test
    fun `every match carries at least one barcode`() {
        // The point of matching at all is to recover the identity key the file lacked, so a
        // match that cannot supply one would be worthless.
        val match = best("Citadel", "Abaddon Black")!!
        assertTrue(match.product.barcode.isNotBlank())
        assertTrue(match.product.barcodes.isNotEmpty())
    }
}
