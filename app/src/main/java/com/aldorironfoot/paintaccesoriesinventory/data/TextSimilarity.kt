package com.aldorironfoot.paintaccesoriesinventory.data

import java.text.Normalizer

/**
 * The string-comparison primitives [CatalogMatcher] scores with, kept apart from it so the
 * scoring rules read as rules and these read as arithmetic.
 *
 * Nothing here knows about paint. Everything is deterministic and locale-independent: the same
 * CSV scores identically on every phone, which is the property that makes a confidence
 * percentage worth showing the user at all.
 */
object TextSimilarity {

    /**
     * Lowercases, strips accents, and reduces every run of punctuation/whitespace to a single
     * space -- so "Mr. Hobby", "MR HOBBY" and "mr-hobby" all land on "mr hobby".
     *
     * Punctuation has to go rather than be kept, because it is exactly what differs between a
     * catalogue's spelling of a code and a person's: "A.MIG-0123" typed out by hand is
     * "AMIG 0123" as often as not.
     */
    fun normalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val out = StringBuilder(decomposed.length)
        var gap = false
        for (c in decomposed) {
            // NFD split "é" into "e" + a combining acute; dropping the marks is what makes
            // "Phtalo" and "Phtaló" the same word.
            if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
            if (c.isLetterOrDigit()) {
                if (gap && out.isNotEmpty()) out.append(' ')
                gap = false
                out.append(c.lowercaseChar())
            } else {
                gap = true
            }
        }
        return out.toString()
    }

    /** [normalize]d and split on spaces. "XF-57 Buff" -> ["xf", "57", "buff"]. */
    fun tokens(raw: String): List<String> =
        normalize(raw).split(' ').filter { it.isNotEmpty() }

    /** [normalize]d with the spaces removed too. "XF-57 Buff" -> "xf57buff". */
    fun squash(raw: String): String = normalize(raw).replace(" ", "")

    /**
     * Sørensen-Dice over the two token multisets: 2 x shared / total.
     *
     * Word-level rather than character-level so word *order* doesn't matter -- "Blue Marine"
     * and "Marine Blue" score 1.0, and they are the same paint often enough that they should.
     * A multiset, not a set, so a repeated word can only be paid for once.
     */
    fun diceCoefficient(a: List<String>, b: List<String>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val unclaimed = b.toMutableList()
        var shared = 0
        for (token in a) if (unclaimed.remove(token)) shared++
        return 2.0 * shared / (a.size + b.size)
    }

    /**
     * 1 - (edit distance / length of the longer string), so 1.0 is identical and 0.0 is
     * nothing in common.
     *
     * This is the half of the score that survives a typo: "Macrage Blue" shares only "blue"
     * with "Macragge Blue" and so scores poorly on [diceCoefficient], but is one deletion away
     * character for character.
     */
    fun levenshteinRatio(a: String, b: String): Double {
        val longer = maxOf(a.length, b.length)
        if (longer == 0) return 1.0
        // The distance is at least the difference in length, so the ratio is at most
        // 1 - diff/longer. Past this gap the result cannot reach even 0.4 and so cannot change
        // which candidate wins -- skip the O(n*m) walk rather than compute a number we'd
        // round away.
        if (kotlin.math.abs(a.length - b.length) > 0.6 * longer) return 0.0
        return 1.0 - levenshtein(a, b).toDouble() / longer
    }

    /** Two-row Levenshtein: the full matrix is never needed, only the row above. */
    private fun levenshtein(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)
        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(previous[j] + 1, current[j - 1] + 1, substitution)
            }
            val swap = previous
            previous = current
            current = swap
        }
        return previous[b.length]
    }
}
