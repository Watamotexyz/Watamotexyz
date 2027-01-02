# Stockfish 11

[Stockfish](https://stockfishchess.org) is a chess engine, free software under the GNU General Public
License version 3 (`COPYING.txt`). Plato Helper does not contain it in its own code: it ships it as a
separate program, starts it in a process of its own and talks to it with text lines (the UCI protocol),
see `core/src/main/kotlin/com/watamote/plato/core/ChessEngine.kt`.

- `stockfish_11.orig.tar.gz`: the complete source, unmodified. SHA-256
  `c6f2a8287d60c8ffa181d86ce6c398a0f1d3f037c096a68c51cf3f60635806b2`.
- It comes from the Ubuntu source package `stockfish 11-1build1` (focal, universe):
  `http://archive.ubuntu.com/ubuntu/pool/universe/s/stockfish/stockfish_11.orig.tar.gz`. Its checksum was
  compared with the `Sources.gz` index of the archive, and that one with the signed `InRelease` file.
- `app/src/main/jniLibs/<abi>/libstockfish.so`: this source, built with the Android NDK 27.2.12479018.
  They are programs, not libraries: Android only lets an app run files that it installed from there, with
  such a name.

To build them again:

```bash
ANDROID_NDK=/path/to/ndk/27.2.12479018 tools/build_stockfish.sh   # the three programs of the app
tools/build_stockfish.sh host                                     # core/build/stockfish, for the tests
```

`echo bench | core/build/stockfish` must end with `Nodes searched : 5156767`, the signature of Stockfish 11.
