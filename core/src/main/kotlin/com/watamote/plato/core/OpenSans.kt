package com.watamote.plato.core

/** The characters of the font of Plato, as [Ink.cells] sees them once their height fills the [Ink.ROWS]. */
internal object OpenSans {
    /** What stands for "$" after the ten digits of [BOLD]. */
    const val DOLLAR = 10

    val REGULAR = arrayOf(
        "..4cfeb3...4fc66ce2..cd...1da.1f7....7f14f3....4f46f1....2f67f1....1f6" +
            "7f1....1f66f1....2f64f3....4f41f6....7f1.bc...1db..3eb56cf3...3bfeb3..",
        ".....6f8.....1aef8....3dd3f8....3b1.f8........f8........f8........f8.." +
            "......f8........f8........f8........f8........f8........f8........f8..",
        ".18dfeb4..2ee867df4..61...1eb........be........bd.......1f8.......ae2." +
            ".....7f5......6f7......6f7......6f7......6f7......5fc77777738ffffffff8",
        ".29dfec5..2fd756bf6..4.....cd........9f........cd......19f4...5ddfc3.." +
            "..3779dd5........af2.......4f6.......4f61......af27c8556bf8.39dffeb5..",
        ".....1df.......9ef......4f9f.....1d87f.....ac.7f....5f3.7f...1e7..7f.." +
            ".ac...7f..6e2...7f..edaaaacfaabbbbbbdfbb......7f........7f........7f..",
        ".8ffffff6..9d777772..bb........ca........d9........eb9a961...ccbacfe3." +
            "......3ed........7f4.......4f5.......6f31.....1cd.5c8557de4.29dffd92..",
        "...3aefe5...6fc7553..3f8.......bd.......1f7.......4f439a93..6f8ea9cf6." +
            "6fc1...af16f4....3f55f3....1f62f6....3f5.bd1...8f1.2ec659f7...2aefc6..",
        "affffffffa57777778f8.......8f2......1e9.......7f3.......db.......6f4.." +
            ".....cc.......4f6.......be.......3f7.......af1......2f9.......8f3.....",
        "..6cffc6...7f955af8..ea....ae..f7....8f..cc....cb..3ec43cd2...2effc1.." +
            ".2cd7afb2.1dc1..2dd16f3....4f57f1....1f65f5....6f4.ce7448fa..18dffc7..",
        "..6cfea2...7f956ce2.2f8...1db.6f3....6f27f1....3f56f3....4f62f9...1cf6" +
            ".7fc89e8f6..49a834f4.......8f1.......db.......9f3..4557cf6...6efea3..."
    ).map(::picture)

    val SEMI_BOLD = arrayOf(
        "..4cffb4...5ffddff4..df8..8fc.3fe1..1ef36fc....cf68fa....af89f9....9f9" +
            "9f9....9f98fa....af86fc....cf63fe1..1ef3.cf8..8fd..4ffddff5...4bffc4..",
        ".....7ff.....1bfff....3dfcff....cf84ff....25.4ff.......4ff.......4ff.." +
            ".....4ff.......4ff.......4ff.......4ff.......4ff.......4ff.......4ff..",
        ".28dffc5..4effeeff7.2d92..9fe..1....2ff2......2ff1......7fc......2ef4." +
            "....1df9.....1dfa.....1cfa.....1cf9.....1cf8......9ffeeeeee9affffffff9",
        ".4adfec6..5ffedeff8..a5...7ff1......1ff2......3fe...1125df5...8fffd3.." +
            "..5aadfe7.......4ff4.......bf8.......cf854....7ff39fedceff9.3adffeb5..",
        ".....4ff2......dff2.....8fef2....3f9df2....de1ef2...8f5.ef2..3fa..ef2." +
            ".de1..ef2.8f6...ef2.ffeeeeffeeeeeeeeffee......ef2.......ef2.......ef2.",
        ".affffff8..cffeeee7..df4.......ef2.......ff1......1ffbcca4..2fffffff7." +
            ".22..3bff2......1ef6.......cf7.......ef5451..19fe17ffddfff5.3adffda3..",
        "...3adff9...8ffecc9..5fe5......df4......3fd.......7f94bed81.9fbfdcffc." +
            "9ff6..3ef59fb....9f98fa....8f95fd....af8.df8..4ff3.4ffddff9...3aefc7..",
        "cffffffffdceeeeeeffc.......df6......5fe1......bf8......3ff2......afa.." +
            "....2ff3......8fb......1ef5......7fd......1ef7......6fe1......df9.....",
        "..7cffc6...9ffccff9.2ff3..4ff13fe....ef2.ef4..4fd..5ff88fe4...5fffe3.." +
            ".4efbefd3.2ef5.18fe28f9....af79f7....8f97fc1..1df61dfebbefc..18dffd71.",
        "..6cfeb3...9ffdeff4.3ff4..8fd.8fa....df59f8....af89f9....bf95fe3..6ff9" +
            ".cffdefbf9.18cdb49f7.......df3......4fd......5ef5..9cceff8...9ffda3..."
    ).map(::picture)

    val BOLD = arrayOf(
        "..5cffb4...6ffffff4.1efe77ffd.5ff8..8ff49ff4..4ff8aff2..3ffabff1..2ffb" +
            "bff1..2ffbaff2..3ffa8ff4..4ff85ff7..8ff51efe66efe1.5ffffff5...5cffc5..",
        ".....9ff7....1bfff7...4effff7..3ffeaff7...bd37ff7...11.7ff7......7ff7." +
            ".....7ff7......7ff7......7ff7......7ff7......7ff7......7ff7......7ff7.",
        ".29dffc7..5effffffa.6ffb78fff3.84...9ff6......8ff6......dff2.....9ff9." +
            "....7ffc1....6ffc1....6ffb1....6ffb1....6ffe777776dffffffffddffffffffd",
        ".5befec7..7fffffffa.1dc757eff3.2....9ff4......aff1..3459ff6...9fffd4.." +
            "..9efffe8......3cff6......5ffa......7ff9aa6558fff5bfffffffa.4adffeb5..",
        ".....8ff6.....3fff6.....cfff6....6fdff6...2ef7ff6...bf85ff6..6fd15ff6." +
            "1ef4.5ff6.afc237ff82ffffffffffffffffffff111116ff71.....5ff6......5ff6.",
        ".dffffffa..effffffa.1ffd77775.2ff9......3ff8......4ffeffd81.5fffffffb." +
            "177569fff5......9ff8......6ff91.....9ff7ac866afff2afffffff6.4adffda3..",
        "...4aeffc...9fffffd..8ffc7445.1ffb......6ff3.11...9fe3cffc3.bfeeffffe2" +
            "cffc32aff8cff2..2ffbbff1...ffc8ff6..3ffa2ffe65dff5.6ffffffb...4befd7..",
        "ffffffffffffffffffff7777779ffb......9ff4.....1ffd......7ff6.....1efe1." +
            "....6ff8......dff2.....5ffa......cff3.....3ffc......aff6.....2ffe.....",
        "..7cffc7...bffffffb.4ffc33cff45ff6..6ff52ffb1.bff2.8ffddff7...9ffff5.." +
            ".6fffffe5.4ffb24dff3aff1..2ffacfe....efb9ff9239ff82effffffd1.29dffd81.",
        "..7dfeb4...bffffff5.6ffd67efe1bff2..6ff7cff...2ffacff1..3ffc9ffa34dffc" +
            "2effffeefb.4cffc3ff9...11.4ff6.....1cfe1.5447dff7..dfffff9...cffda4...",
        "....98......39dda83..8ffffffc.2ffbba7b6.3ff698.....dffe9.....3dfffc5.." +
            "...6dfff9.....9acff225..986ff33febddffd.2dfffffc2...24ba2.......98...."
    ).map(::picture)

    val PERCENT = picture(
        ".3dfc4....4c5...1ee9ee1...dd1...4f8.7f5..6f6....7f6.5f8.1ec.....7f5.4f8.8f4.....6f6.6f72fb1685..2fb.af49f3cfff9." +
            ".afffb3f94fa1cf2..686.be18f5.7f5.....5f7.9f4.6f6.....de1.8f4.6f6....6f6..6f7.9f4...1ec...1ee9ed....6c4....4dfc3."
    )

    /** How dark each square is, from 0 (written as a dot) to f, row by row. */
    internal fun picture(cells: String) = Ink.normalized(FloatArray(cells.length) { if (cells[it] == '.') 0f else cells[it].digitToInt(16) / 15f })
}
