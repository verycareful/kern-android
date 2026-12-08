package dev.kern.shared.text

/** Finds what an edit left alone, so that a save changes only the rest. */
internal object TextDifference {

    /** [text] cut into its code points, so a surrogate pair is never split. */
    fun codePoints(text: String): List<String> {
        val out = ArrayList<String>(text.length)
        var i = 0
        while (i < text.length) {
            val width = Character.charCount(text.codePointAt(i))
            out.add(text.substring(i, i + width))
            i += width
        }
        return out
    }

    /** A longest common subsequence of [old] and [new], as pairs of positions in order. */
    fun commonTokens(old: List<String>, new: List<String>): List<Pair<Int, Int>> {
        val out = ArrayList<Pair<Int, Int>>()

        // Lengths of the common subsequences of old[a until b] with each prefix of new[c until d],
        // or with each suffix when reading backwards. Two rows keep the memory linear.
        fun lengths(a: Int, b: Int, c: Int, d: Int, backwards: Boolean): IntArray {
            var previous = IntArray(d - c + 1)
            var row = IntArray(d - c + 1)
            for (i in 0 until b - a) {
                val token = old[if (backwards) b - 1 - i else a + i]
                for (j in 1..d - c) {
                    row[j] = if (token == new[if (backwards) d - j else c + j - 1]) {
                        previous[j - 1] + 1
                    } else {
                        maxOf(previous[j], row[j - 1])
                    }
                }
                previous = row.also { row = previous }
            }
            return previous
        }

        fun solve(oldStart: Int, oldEnd: Int, newStart: Int, newEnd: Int) {
            var a = oldStart
            var b = oldEnd
            var c = newStart
            var d = newEnd
            while (a < b && c < d && old[a] == new[c]) out.add(a++ to c++)
            val tail = ArrayList<Pair<Int, Int>>()
            while (a < b && c < d && old[b - 1] == new[d - 1]) tail.add(--b to --d)
            if (b - a == 1) {
                (c until d).firstOrNull { new[it] == old[a] }?.let { out.add(a to it) }
            } else if (b - a > 1 && d > c) {
                val middle = (a + b) / 2
                val head = lengths(a, middle, c, d, backwards = false)
                val rest = lengths(middle, b, c, d, backwards = true)
                val split = (0..d - c).maxBy { head[it] + rest[d - c - it] }
                solve(a, middle, c, c + split)
                solve(middle, b, c + split, d)
            }
            out.addAll(tail.asReversed())
        }

        solve(0, old.size, 0, new.size)
        return out
    }
}
