package dev.kern.shared.text

import org.junit.Assert.assertEquals
import org.junit.Test

class TextDifferenceTest {

    private fun common(old: String, new: String): String {
        val a = TextDifference.codePoints(old)
        val b = TextDifference.codePoints(new)
        val pairs = TextDifference.commonTokens(a, b)
        assertEquals("positions rise on both sides", pairs.sortedBy { it.first }, pairs.sortedBy { it.second })
        for ((i, j) in pairs) assertEquals(a[i], b[j])
        return pairs.joinToString("") { a[it.first] }
    }

    @Test
    fun codePoints_keepASurrogatePairWhole() {
        assertEquals(listOf("a", "😀", "b"), TextDifference.codePoints("a😀b"))
    }

    @Test
    fun commonTokens_findsWhatTwoSeparateEditsLeft() {
        assertEquals("the sat", common("the cat sat", "the dog sat").replace("  ", " "))
        assertEquals("one two three", common("one two three", "ONE one two, three!"))
        assertEquals("", common("abc", ""))
        assertEquals("", common("", "abc"))
    }
}
