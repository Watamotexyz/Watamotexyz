package com.watamote.plato.core

/**
 * The outlines of the usual pieces in their squares, as [ChessDetector.look] sees them: how much each
 * part is covered, from 0 to f.
 */
internal object ChessPieces {
    /** From the pawn to the king. The dark edge of a white piece does not show on a dark square: there it is thinner. */
    val OUTLINES: List<List<FloatArray>> = run {
        val usual = listOf(
            // pawn
            ".............................11.................effe1..............efffff.............3ffffffa......" +
                "......9ffffffd............3ffffffb.............ffffff.............2ffffff8............1ffffff1.....1" +
                ".......dfffff..............ffffff1...........5effffffe6..........affffffffd..........effffffffe....." +
                "....ffffffffffff.......2ffffffffffff8.....3ffffffffffffff7....8ffffffffffffffb.....67766656666667...",
            // knight
            "........a..................7fe.................efff9..............fffffff8...........fffffffff9....." +
                "....fffffffffff1.......8fffffffffffa.......ffffffffffffe.......fff646fffffff.......2c...9ffffffe...." +
                ".......9fffffffb..........effffffff2.........afffffffff..........5ffffffffc.........5ffffffffff9...." +
                "...affffffffffffd......ffffffffffffff.....3ffffffffffffff5....6fffffeffffffff6.....33222322333333...",
            // bishop
            ".........dd1................3ff7................6fe8...............2ffff...............fffff........" +
                "......cfffffaa...........1ffffffff2..........affffffffb..........fffffffffe..........ffffffffff....." +
                ".....ffffffffff..........ffffffffff..........bffffffffe..........2ffffffff3..........6ffffffffb....." +
                ".....6ffffffffb........2affffffffffb3.....4ffffffffffffff4....7ffffffffffffff7....167666566655555...",
            // rook
            "............................1..21.............52166115...........9fdbffacf8..........affffffff9....." +
                ".....bffffffffa..........cffffffffd..........7ffffffff7...........cffffffc............dffffffe......" +
                "......efffffff............ffffffff...........4ffffffff5..........cffffffffb..........fffffffffd....." +
                "....fffffffffffe.......4ffffffffffff6......fffffffffffffe5....4fffffeefffffffa.....22222111111111...",
            // queen
            ".........................2cd4...ae9..........dffe..afff4......22.ffff..ffffd.2...6ffbffff..ffffffff." +
                "1ffffffff..ffffffffb2ffffffff92fffffffff.dffffffffaffffffff...efffffffffffffff.....ffffffffffffffc.." +
                "...ffffffffffffff...1..cffffffffffffd....1..ffffffffffff6...11..cfffffffffff....1...8fffffffffff...." +
                "11..ffffffffffff....11.5efffffffffff3...224ffffffffffffff8..224fffeeeefffefffb..21134333423234343...",
            // king
            "..........4..................ffa................effe...............2ffff4...........9dffffffffff1..." +
                "...dfffffffffffff4....ffffffffffffffff2..bffffffffffffffffe..ffffffffffffffffff..ffffffffffffffffff." +
                ".ffffffffffffffffff..ffffffffffffffffff..4ffffffffffffffff7...8fffffffffffffff.....cfffffffffffff..." +
                "....ffffffffffff.......2fffffffffffe4......ffffffffffffff4....2ffffffffffffff7.......11..111122....."
        ).map(::parse)
        val thin = mapOf(
            // pawn
            Chess.PAWN to "................................................2cc5...............5ffffa..............ffffff......." +
                ".......ffffff2.............dfffff..............2ffff6..............7ffffb..............1ffff2......." +
                ".......2ffff2..............9ffff9.............4ffffff4............effffffe...........1ffffffff2....." +
                "....1effffffffe4........5ffffffffff8.......8ffffffffffffc......abcdeeeeeeedcc.......................",
            // knight
            Chess.KNIGHT to "........2...................f7.................8ff62..............dfffffc............8fffffffd......" +
                "....4fffffffff6.........ffffffffffe........affdcbffffff2.......6f8...6fffff2.............ffffff1...." +
                "........cfffffe...........1dffffff6...........ffffffff2...........dffffffd...........9ffffffffc....." +
                "....ffffffffffff2......2ffffffffffff6......affffffffffffe......9bbceeeddddccc.......................",
            // bishop
            Chess.BISHOP to ".........48..................ef..................ee.................cffc...............8fff6........" +
                ".......ffff8..............efffffbf............ffffffff6..........6ffffffffe..........efffffffff....." +
                ".....affffffffe..........2ffffffff9...........efffffff............5ffffff8............effffffe......" +
                "......6ffffff6...........6ffffffffa........8effffffffffed......accdeeeeeeeecc.......................",
            // rook
            Chess.ROOK to "..............................................2..44..3...........1f81ff81f2...........ffffffff1....." +
                "......ffffffff............ffffffff2...........9ffffff9.............ffffff1.............ffffff3......" +
                "......2ffffff4............3ffffff6............dffffffd............efffffff...........1fffffffe2....." +
                "....2ffffffffff4........6ffffffffffa.......affffffffffffe......bbcceeeeeeedcc.......................",
            // king
            Chess.KING to ".............................ee..................ef.................affe............6fffffffafc6...." +
                "...ffffffffffffff.....ffffffffffffffff...4ffffffffffffffffb..9ffffffffffffffffe..8ffffffffffffffffe." +
                ".6ffffffffffffffffb..1ffffffffffffffff2...8ffffffffffffffd.....ffffffffffffff.......efffffffffff...." +
                "....3ffffffffff3........4ffffffffff4.......efffffffffffff......cdefffffffffef......................."
        ).mapValues { parse(it.value) }
        // On other boards it shows a bit.
        usual.mapIndexed { i, outline -> thin[i + 1]?.let { t -> listOf(outline, t, FloatArray(t.size) { (outline[it] + t[it]) / 2 }) } ?: listOf(outline) }
    }

    private fun parse(cells: String) = FloatArray(cells.length) { (if (cells[it] == '.') 0 else cells[it].digitToInt(16)) / 15f }
}
