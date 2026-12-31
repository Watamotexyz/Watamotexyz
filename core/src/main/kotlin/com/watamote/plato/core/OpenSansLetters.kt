package com.watamote.plato.core

/** Bold letters of the font of Plato, on [COLUMNS] columns: see [OpenSans]. */
internal object OpenSansLetters {
    const val COLUMNS = 16

    /** From A to Z. The game cuts the left end of "J". */
    val CAPITALS = arrayOf(
        ".....1effe...........5ffff5..........bfeefa.........1ff9afe1........6ff55ff5........bff11ffa.......1ffb..bff1..." +
            "...7ff6..6ff6......cffdccdffc.....2ffffffffff2....8ffcaaaacff7....dff3....3ffc...3ffd......eff3..8ff9......9ff8.",
        "..3fffffec92......3fffffffff4.....3ffd778effb.....3ffc...4ffd.....3ffc...5ffb.....3ffd778eff5.....3fffffffe5...." +
            "..3fffddefff5.....3ffc...6ffe1....3ffc....eff3....3ffc...1fff2....3ffd778dffd.....3fffffffff4.....3ffffffd92....",
        ".....18cffda5.......3dffffffe......1dffd769e8......8ffb....11......dff3...........1ffe............3ffc.........." +
            "..3ffc............2ffd.............eff2............9ffa............2effc768b9.......5fffffffa........39dffda4...",
        "..cffffec92.......cffffffff8......cff877bfff8.....cff3...5fff2....cff3....bff7....cff3....6ffb....cff3....4ffc.." +
            "..cff3....5ffc....cff3....6ffa....cff3....bff7....cff3...7ffe1....cff878cfff6.....cffffffff7......cffffec82.....",
        "...1ffffffff.......1ffffffff.......1ffe77777.......1ffe............1ffe............1ffe77775.......1fffffffa...." +
            "...1fffeeee9.......1ffe............1ffe............1ffe............1ffe77777.......1ffffffff.......1ffffffff....",
        "...1ffffffff.......1ffffffff.......1ffe77776.......1ffd............1ffd............1ffd............1fffeeee9...." +
            "...1fffffff9.......1ffe77774.......1ffd............1ffd............1ffd............1ffd............1ffc.........",
        ".....28cefec82......5efffffff4.....4fffd867bc......dffa...........4ffd............7ff8............9ff6..adddd7.." +
            "..9ff6..cffff8....8ff7..78aff8....5ffb....4ff8....1eff5...4ff8.....7fffa66aff8......9ffffffff8.......5beffeb83..",
        "..bff4....4ffb....bff4....4ffb....bff4....4ffb....bff4....4ffb....bff4....4ffb....bff977779ffb....bffffffffffb.." +
            "..bfffeeeefffb....bff4....4ffb....bff4....4ffb....bff4....4ffb....bff4....4ffb....bff4....4ffb....bff4....4ffb..",
        "......8ff7............8ff7............8ff7............8ff7............8ff7............8ff7............8ff7......" +
            "......8ff7............8ff7............8ff7............8ff7............8ff7............8ff7............8ff7......",
        ".......7fc.............8fc.............8fc.............8fc.............8fc.............8fc.............8fc......" +
            ".......8fc.............8fc.............7fc.............8fc............1cfa............cff4............dd6.......",
        "..aff5...2eff4....aff5..1cff6.....aff5..aff9......aff5.8ffc.......aff54ffe2.......aff7eff4........affeffe1......" +
            "..affffff8........affd6fff3.......aff5.8ffb.......aff5.1dff6......aff5..4ffe2.....aff5...affa.....aff5...2eff5..",
        "...5ff9............5ffa............5ffa............5ffa............5ffa............5ffa............5ffa........." +
            "...5ffa............5ffa............5ffa............5ffa............5ffc777772......5ffffffff5......5ffffffff5...",
        "8fffa......bfff78fffe1....2ffff78ffff5....6ffff78fecf9....bfcff78ff8fe...1ff7ff78ff4ff3..6fe4ff78ff2df8..bf94ff7" +
            "8ff29fd.1ff45ff78ff24ff25fe.5ff78ff2.ef7af9.5ff78ff2.afcff4.5ff78ff2.5fffe..5ff78ff2.1fffa..5ff78ff2..bff5..5ff7",
        ".3fffc.....7ff3..3ffff6....7ff3..3ffffe1...7ff3..3ffdff8...7ff3..3ff6eff2..7ff3..3ff67ffb..7ff3..3ff6.dff5.7ff3." +
            ".3ff7.5ffd.7ff3..3ff7..bff76ff3..3ff7..3ffe7ff3..3ff7...8ffeff3..3ff7...1effff3..3ff7....6ffff3..3ff7.....dfff3.",
        "....3adffda3.......7ffffffff7.....5fffa66afff5....dff7....7ffc...3ffd......eff2..6ffa......aff5..7ff8......9ff6." +
            ".7ff8......9ff6..6ffa......aff5..3ffd......eff2...dff7....8ffc....5fffb77bfff4.....7ffffffff7.......3adffd93....",
        "...dffffec71.......dfffffffc1......dff879eff7......dff2..5ffb......dff2..3ffc......dff2..6ffb......dff87afff6..." +
            "...dfffffffa.......dfffffc6........dff21...........dff2............dff2............dff2............dff2.........",
        "....18dffd81.......1dffffffd1......aff5..5ff9.....1ff8....9fe1....4ff4....4ff3....5ff3....3ff4....4ff3....4ff4.." +
            "..2ff6....6ff2.....dfc1..1dfd......5ffd88dff5.......6effffe6.........157cfd2............2efd1............3ffb...",
        "..9ffffed92.......9fffffffe3......9ffa78dffc......9ff6..1fff1.....9ff6...eff1.....9ff6..5ffd......9ffdcefff4...." +
            "..9ffffffd4.......9ffc9ffd1.......9ff6.7ff8.......9ff6..cff4......9ff6..3ffd1.....9ff6...9ff9.....9ff6...1eff4..",
        ".....5befeb61.......7fffffff2......1fff868db.......4ff9....1.......3ffc1............dffd5...........4efffd4....." +
            ".....2bffff7...........3bfff2............aff5......32....7ff5......7fb868eff2......7fffffff8.......28cefeb5.....",
        "..4ffffffffff4....4ffffffffff4....2777bffb7772........8ff7............8ff7............8ff7............8ff7......" +
            "......8ff7............8ff7............8ff7............8ff7............8ff7............8ff7............8ff7......",
        "..aff4....4ffa....aff4....4ffa....aff4....4ffa....aff4....4ffa....aff4....4ffa....aff4....4ffa....aff4....4ffa.." +
            "..aff4....4ffa....aff4....4ffa....aff6....6ffa....7ffb....bff7....2effc77bffe1.....5ffffffff5.......39dffd92....",
        ".3ffc......cff3...dff2....2ffd....8ff6....7ff8....3ffb....bff3.....dff1..1ffd......8ff5..5ff8......3ffa..aff2..." +
            "....cfe.1efc........7ff45ff7........2ff89ff2.........cfccfc..........7ffff7..........2ffff2...........cffc......",
        "f8....8ff8....8ffc....cffc....cfff1..1ffff1..1ffff4..4ffff5..4ffff7..8fccf8..7ffffb..cf99fc..bffcfe.1ff66ff1.efc" +
            "8ff35ff22ff53ff84ff69fd..df96ff51ff9cf9..9fc9ff1.cfcef5..5fecfc..8ffff2..2ffff8..4fffd....dfff4..1fff9....9fff1.",
        ".1dff5....4ffd....4ffd1...dff4.....aff8..7ff9......1eff21efe1.......5ffb9ff5.........bffffb..........2fffe2....." +
            ".....5ffff3.........1efeffc.........9ff69ff8.......4ffc.1eff3.....1dff3..6ffd1....9ff9....cff8...3ffe1....3fff3.",
        "..cff5....5ffc....5ffd....cff5.....cff5..5ffc......4ffd..cff3.......bff55ffa........3ffddff2.........9ffff9....." +
            ".....2fffe1...........9ff8............7ff7............7ff7............7ff7............7ff7............7ff7......",
        "..1ffffffffff1....1ffffffffff1.....777777cff9...........4ffd1..........1dff3...........aff8...........5ffc......" +
            ".....2eff3...........bff7...........6ffb...........3efe2...........cffb7777771....4ffffffffff3....4ffffffffff3.."
    ).map(OpenSans::picture)

    /** From a to z; "i" and "j" are without their dot. */
    val SMALL = arrayOf(
        "....5adefeb6.......9ffffffffc1.....3ffecbefff8......74...2effd............afff.......47899dfff.....7efffffffff.." +
            "..6ffffb98dfff....dffe3...afff...1fffb....cfff....fffd...6ffff....cfffdadfffff....4ffffffe4fff.....3befd92.8bb..",
        "...aff1............aff1............aff1............aff1143.........aff6effd3.......afffeeffd.......aff9.1bff5..." +
            "...aff2..4ff8......aff1..2ff9......aff1..3ff9......aff4..6ff7......affc34dff3......afeeffffb.......8d73cfe91....",
        ".....29dffec71......6ffffffff3.....4fffffeffc......cfff81.275.....2fffc...........5fff7...........6fff5........." +
            "..6fff5...........5fff7...........3fffc............dfff81.16d......6fffffffff.......9ffffffff........4adffda4...",
        ".........1ff9............1ff9............1ff9.........3411ff9.......3dfff7ff9.......dffeefff9......5ffb1.8ff9..." +
            "...8ff4..1ff9......9ff2...ef9......9ff2...ef9......7ff5..1ff9......4ffd43bff9.......bffffdef9.......19efb27c8...",
        "....18cffda3.......3efffffff7.....1efffbaefff4....8fff4..1cffc....dffc....6fff1..1fffc8888afff3..3ffffffffffff3." +
            ".3ffffeeeeeeee3..2fff9............effd............8fff9....165....1dfffebbdff7.....2dffffffff7.......6beffeb61..",
        "......3befd7..........dffff6.........3ffb341.........4ff7...........5dffffc.........cfffffc..........4ff71......" +
            ".....4ff7............4ff7............4ff7............4ff7............4ff7............4ff7............4ff7.......",
        ".....8dfedcca.......9fe9bffd7......1ff8..df9.......1ff6..cfa........dfb.2ff8........4effffc1........3ec985......" +
            "....afa3332.........6ffffffb1......1afeddeff8......afa....bfa......cf8...1df8......8ffcbcffd1.......7cefec71....",
        "...aff1............aff1............aff1............aff1.331........aff4effe6.......affefffff3......affc2.9ff8..." +
            "...aff4..3ff9......aff2..2ff9......aff1..2ff9......aff1..2ff9......aff1..2ff9......aff1..2ff9......aff1..2ff9...",
        "......dffd............dffd............dffd............dffd............dffd............dffd............dffd......" +
            "......dffd............dffd............dffd............dffd............dffd............dffd............dffd......",
        ".......1ff9............1ff9............1ff9............1ff9............1ff9............1ff9............1ff9....." +
            ".......1ff9............1ff9............1ff9............1ff9..........227ff8..........9ffff3..........8efc5......",
        "...efc.............efc.............efc.............efc....11.......efc..1cff4......efc..bff5.......efb.aff6....." +
            "...efb8ff7.........efdffe1.........efffffa.........efe4aff6........efc.1dfe3.......efc..4ffc1......efc...8ff9...",
        "......5ff5............5ff5............5ff5............5ff5............5ff5............5ff5............5ff5......" +
            "......5ff5............5ff5............5ff5............5ff5............5ff5............5ff5............5ff5......",
        "6.5befd91.18dfecc7ffffffd3dfffffffffffffffffffffff8119ffffd414effc...1ffff4...8ff7....dfff....5ff5....dffd....5f" +
            "f5....dffd....5ff5....dffd....5ff5....dffd....5ff5....dffd....5ff5....dffd....5ff5....dffd....5ff5....dffd....5f",
        ".4bb7.4aefea3....6ffd6fffffff4...6fffffffffffd...6ffff9215ffff3..6fffd....9fff4..6fff8....7fff5..6fff6....6fff5." +
            ".6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5.",
        "....39dffd92.......7ffffffff6.....5ffffffffff4....dfff6..6fffd...4fff9....9fff4..7fff5....5fff7..8fff3....3fff8." +
            ".8fff3....3fff8..7fff5....5fff7..3fff9....9fff4...dfff6..6fffd....4ffffffffff5.....6ffffffff7.......29dffd93....",
        "...6c92bfe91.......7ffdffffa.......7ffb22cff2......7ff4..5ff5......7ff2..3ff7......7ff2..3ff7......7ff5..6ff5..." +
            "...7ffc44dff1......7ffeffff8.......7ff4aed7........7ff2............7ff2............7ff2............7ff2.........",
        ".....8efb3ac6.......9ffffeff7......2ffd33bff7......5ff6..2ff7......7ff3...ff7......7ff3...ff7......5ff6..2ff7..." +
            "...2ffd32aff7.......9ffffdff7........8dea3ff7............2ff7............2ff7............2ff7............2ff7...",
        "...5bb5.2aef5......7ffa2efff5......7ffedffff3......7fffffb882......7ffff4..........7fff8...........7fff4........" +
            "...7fff4...........7fff4...........7fff4...........7fff4...........7fff4...........7fff4...........7fff4........",
        "....29dffeb72......5ffffffffc......dfffcbdff6.....1fff9...381.....1fffe4...........cffffc61........2dfffffe6...." +
            "....18efffff6.........17efffe...........1cfff1....193....afff1....1ffebacfffb.....1ffffffffe3......6bdffec81....",
        "......8f9.............ef9............7ffc887........cffffffc........bdffecc9.........7ff9............7ff9......." +
            ".....7ff9............7ff9............7ff9............7ff9............5fff98a.........1effffe..........3befd9....",
        ".6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5..6fff6....6fff5." +
            ".6fff6....7fff5..6fff6....9fff5..5fff9....dfff5..3fffe412affff5...dfffffffffff5...4fffffff5dff5....3aefea3.7bb3.",
        "2fffd......dfff2.bfff3....3fffb..5fff8....8fff5...effd....dffe....9fff3..3fff9....3fff8..8fff3.....cffd..dffc..." +
            "...7fff33fff7......1fff88fff1.......affbcffa........4ffdeff4.........dffffd..........8ffff8..........2ffff2.....",
        "f3...2ffff4...2ff7...6ffff8...6ffb...affffb...afff1..efccff1..efff4.3ff99ff4.3ffff8.7ff55ff8.7ffffc.bff22ffb.bff" +
            "fff.efd..dff.efffff4ffa..aff5ffffff9ff7..6ff9fffbffdff3..3ffdffb7ffffe....effff72ffffb....cffff3.dfff8....8fffd.",
        ".bfff8....9fffb..2efff3..3fffe1...7fffb..cfff6.....cfff57fffb......2fffeeffe2.......7ffffff6.........cffffb....." +
            "....1effffd1........affffff9.......5fffcdfff4.....1efff34fffd1....afff8..9fff9...5fffd1..1efff4.1efff5....6fffd1",
        "...dfe1...efd......7ff5..4ff8......1ffa..9ff2.......afe1.efb........4ff54ff6.........dfa9fe1.........7fedf9....." +
            ".....1ffff4...........affd............5ff8............8ff2.........126efb..........7fffe2..........6fea2........",
        "..2ffffffffff5....2ffffffffff5....1eeeeeeffff3..........7fff9..........3fffc1.........1dffe2..........afff6....." +
            ".....6fffa..........2effd1.........1dfff3..........9fff6..........5ffffeeeeee7....8ffffffffff8....8ffffffffff8.."
    ).map(OpenSans::picture)
}
