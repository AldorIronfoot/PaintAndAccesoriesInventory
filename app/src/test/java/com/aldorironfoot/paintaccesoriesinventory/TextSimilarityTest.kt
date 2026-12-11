package com.aldorironfoot.paintaccesoriesinventory

import com.aldorironfoot.paintaccesoriesinventory.data.TextSimilarity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The arithmetic the import's confidence percentage is built out of. Pinned here because the
 * percentage is shown to the user as a number, and a silent change to any of this would move
 * every row's score without anything else failing.
 */
class TextSimilarityTest {

    @Test
    fun `normalize folds case, accents and punctuation`() {
        assertEquals("mr hobby", TextSimilarity.normalize("Mr. Hobby"))
        assertEquals("mr hobby", TextSimilarity.normalize("MR-HOBBY"))
        assertEquals("a mig 0123", TextSimilarity.normalize("A.MIG-0123"))
        assertEquals("phtalo verde", TextSimilarity.normalize("Phtálo  Verdé"))
    }

    @Test
    fun `normalize leaves nothing but the words`() {
        assertEquals("", TextSimilarity.normalize("  --  "))
        assertEquals("xf 57", TextSimilarity.normalize(" XF-57 "))
    }

    @Test
    fun `squash removes the spaces normalize leaves`() {
        assertEquals("xf57buff", TextSimilarity.squash("XF-57 Buff"))
        assertEquals("70870", TextSimilarity.squash("70.870"))
    }

    @Test
    fun `dice ignores word order`() {
        // "Blue Marine" and "Marine Blue" turn up as each other often enough in hand-kept
        // lists that word order must not cost anything.
        assertEquals(
            1.0,
            TextSimilarity.diceCoefficient(listOf("blue", "marine"), listOf("marine", "blue")),
            0.0001
        )
    }

    @Test
    fun `dice pays for a repeated word only once`() {
        assertEquals(
            2.0 * 1 / 3,
            TextSimilarity.diceCoefficient(listOf("blue", "blue"), listOf("blue")),
            0.0001
        )
    }

    @Test
    fun `dice is zero when nothing is shared`() {
        assertEquals(0.0, TextSimilarity.diceCoefficient(listOf("red"), listOf("blue")), 0.0001)
        assertEquals(0.0, TextSimilarity.diceCoefficient(emptyList(), listOf("blue")), 0.0001)
    }

    @Test
    fun `levenshtein ratio survives a typo`() {
        // One deletion, measured against the longer of the two (twelve characters). This is
        // the signal that keeps "Macrage Blue" in the review tier instead of unmatched.
        assertEquals(11.0 / 12.0, TextSimilarity.levenshteinRatio("macrageblue", "macraggeblue"), 0.0001)
    }

    @Test
    fun `levenshtein ratio is one for identical strings and zero for wildly different lengths`() {
        assertEquals(1.0, TextSimilarity.levenshteinRatio("buff", "buff"), 0.0001)
        assertEquals(1.0, TextSimilarity.levenshteinRatio("", ""), 0.0001)
        // The length-gap shortcut: too far apart to ever matter, so it is not even computed.
        assertEquals(0.0, TextSimilarity.levenshteinRatio("red", "transparentacrylicinkmagenta"), 0.0001)
    }

    @Test
    fun `levenshtein ratio falls as edits pile up`() {
        val close = TextSimilarity.levenshteinRatio("darkflesh", "darkflesh")
        val further = TextSimilarity.levenshteinRatio("darkflesh", "dwarfflesh")
        assertTrue("an edited string must score below an identical one", further < close)
    }
}
