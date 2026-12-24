package cl.erz.sailer.page

/** How a conversation's messages hang from each other, in the order they're listed. */
object Thread {
    /**
     * For each message, the levels whose line goes on below it: those where
     * another reply to the same message is still to come. Level 1 answers the
     * conversation itself.
     */
    fun openLevels(depths: List<Int>): List<Set<Int>> {
        val result = MutableList(depths.size) { emptySet<Int>() }
        var open = emptySet<Int>()
        for (i in depths.indices.reversed()) {
            result[i] = open.filterTo(mutableSetOf()) { it <= depths[i] }
            // Seen from above, this one is a reply still to come at its level, and closes the deeper ones.
            open = result[i] + depths[i]
        }
        return result
    }

    /** How many messages after [at] answer it, directly or not. */
    fun replies(depths: List<Int>, at: Int): Int = depths.drop(at + 1).takeWhile { it > depths[at] }.size
}
