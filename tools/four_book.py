#!/usr/bin/env python3
"""Builds core/src/main/resources/four_book.bin, the "4 in a row" opening table.

It holds win, draw or loss for the player to move in every quiet position with 11 pieces, up to
mirror symmetry. Keys are not stored: a value is the xor of three 2-bit cells, so asking about a
position outside the table returns noise. FourBook.kt reads it.

Exact values come from the opening database of the "bitbully" package (database: MIT license):
    pip install bitbully numpy
    python tools/four_book.py core/src/main/resources/four_book.bin
"""
import sys
import time
from multiprocessing import Pool

import numpy as np

PIECES = 11
U = np.uint64
BOTTOM = 0x40810204081
BOARD = BOTTOM * 0x3F


def mirror(x):
    out = np.zeros_like(x)
    for c in range(7):
        out |= ((x >> U(7 * c)) & U(0x7F)) << U(7 * (6 - c))
    return out


def winning_cells(p, everything):
    r = (p << U(1)) & (p << U(2)) & (p << U(3))
    for s in (6, 7, 8):
        up = (p << U(s)) & (p << U(2 * s))
        down = (p >> U(s)) & (p >> U(2 * s))
        r |= up & ((p << U(3 * s)) | (p >> U(s)))
        r |= down & ((p >> U(3 * s)) | (p << U(s)))
    return r & U(BOARD) & ~everything


def positions():
    """All positions with PIECES pieces and no four, one of each mirror pair."""
    mine = np.zeros(1, U)
    everything = np.zeros(1, U)
    for _ in range(PIECES):
        parts = []
        for c in range(7):
            move = (everything + U(1 << 7 * c)) & U(0x3F << 7 * c)
            ok = (move != 0) & (winning_cells(mine, everything) & move == 0)
            parts.append(((mine ^ everything)[ok], (everything | move)[ok]))
        mine = np.concatenate([p[0] for p in parts])
        everything = np.concatenate([p[1] for p in parts])
        flipped_mine, flipped = mirror(mine), mirror(everything)
        flip = flipped_mine + flipped < mine + everything
        mine = np.where(flip, flipped_mine, mine)
        everything = np.where(flip, flipped, everything)
        _, first = np.unique(mine + everything, return_index=True)
        mine, everything = mine[first], everything[first]
    return mine, everything


def quiet(mine, everything):
    """Positions the solver does not settle by itself before asking the table."""
    possible = (everything + U(BOTTOM)) & U(BOARD)
    threats = winning_cells(mine ^ everything, everything)
    forced = possible & threats
    moves = np.where(forced != 0, forced, possible) & ~(threats >> U(1))
    return ((winning_cells(mine, everything) & possible) == 0) & \
        ((forced & (forced - U(1))) * (forced != 0) == 0) & (moves != 0)


def solve(chunk):
    from bitbully import BitBully, bitbully_core
    agent = BitBully('12-ply')._core
    board = bitbully_core.BoardCore()
    out = np.zeros(len(chunk[0]), np.uint8)
    for i, (mine, everything) in enumerate(zip(*(a.tolist() for a in chunk))):
        grid = [[0] * 6 for _ in range(7)]
        for c in range(7):
            for r in range(6):
                bit = 1 << (7 * c + r)
                if everything & bit:
                    # With 11 pieces the second player, number 2, is to move.
                    grid[c][r] = 2 if mine & bit else 1
        assert board.setBoard(grid)
        score = agent.mtdf(board, 0)
        out[i] = 1 if score > 0 else 2 if score < 0 else 0
    return out


def cells(keys, block):
    x = keys * U(0x9E3779B97F4A7C15)
    x ^= x >> U(32)
    x *= U(0xD6E8FEB86659FD93)
    x ^= x >> U(32)
    return [(U(i * block) + (((x >> U(21 * i)) & U(0x1FFFFF)) * U(block) >> U(21))).astype(np.int64) for i in range(3)]


def pack(keys, values):
    block = int(len(keys) * 1.24 / 3) + 64
    own = cells(keys, block)
    degree = np.zeros(3 * block, np.int64)
    owner = np.zeros(3 * block, np.int64)
    ids = np.arange(len(keys))
    for h in own:
        np.add.at(degree, h, 1)
        np.bitwise_xor.at(owner, h, ids)
    rounds = []
    left = len(keys)
    while left:
        single = np.flatnonzero(degree == 1)
        if len(single) == 0:
            raise SystemExit('peeling failed, enlarge the table')
        key, first = np.unique(owner[single], return_index=True)
        rounds.append((key, single[first]))
        for h in own:
            np.subtract.at(degree, h[key], 1)
            np.bitwise_xor.at(owner, h[key], key)
        left -= len(key)
    table = np.zeros(3 * block, np.uint8)
    for key, cell in reversed(rounds):
        table[cell] = 0
        table[cell] = values[key] ^ table[own[0][key]] ^ table[own[1][key]] ^ table[own[2][key]]
    assert (table[own[0]] ^ table[own[1]] ^ table[own[2]] == values).all()
    table = np.concatenate([table, np.zeros(-len(table) % 4, np.uint8)]).reshape(-1, 4)
    return block, (table[:, 0] | table[:, 1] << 2 | table[:, 2] << 4 | table[:, 3] << 6).astype(np.uint8)


if __name__ == '__main__':
    t = time.time()
    mine, everything = positions()
    keep = quiet(mine, everything)
    print(f'{len(mine)} positions, {keep.sum()} quiet, {time.time() - t:.0f} s', flush=True)
    mine, everything = mine[keep], everything[keep]
    chunks = list(zip(np.array_split(mine, 64), np.array_split(everything, 64)))
    with Pool(4) as pool:
        values = np.concatenate(pool.map(solve, chunks, chunksize=1))
    print(f'draw/win/loss {np.bincount(values).tolist()}, {time.time() - t:.0f} s', flush=True)
    block, packed = pack(mine + everything, values)
    with open(sys.argv[1], 'wb') as f:
        f.write(int(block).to_bytes(4, 'big') + packed.tobytes())
    print(f'{len(packed) + 4} bytes, {time.time() - t:.0f} s')
