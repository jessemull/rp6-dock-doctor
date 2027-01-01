package com.odininputmirror.protocol

/**
 * Which controller sits in each player's seat, by its `/dev/input/eventN` path; null for an empty
 * seat. The `arrange` command asks for one and the heartbeat's `players` line reports one, in the same
 * form.
 */
data class PlayerSeats(
    /** Players 1 to 4, in order. */
    val paths: List<String?>,
    /** Nobody plays Player 1 through the daemon: a controller in that seat is left to Android. */
    val playerOnePaused: Boolean = false,
) {
    init {
        require(paths.size == PLAYERS) { "${paths.size} seats, not $PLAYERS" }
    }

    val wire: String
        get() = (listOf(if (playerOnePaused) PAUSE else FORWARD) + paths.map { it ?: EMPTY }).joinToString(" ")

    companion object {
        const val PLAYERS = 4
        private const val FORWARD = "forward"
        private const val PAUSE = "pause"
        private const val EMPTY = "-"

        /** Null when [text] is not a seating. */
        fun decode(text: String): PlayerSeats? {
            val words = text.split(' ')
            if (words.size != PLAYERS + 1 || words[0] !in setOf(FORWARD, PAUSE)) return null
            return PlayerSeats(words.drop(1).map { word -> word.takeIf { it != EMPTY } }, words[0] == PAUSE)
        }
    }
}
