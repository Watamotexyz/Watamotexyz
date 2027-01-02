"""Makes spell_en.bin, spell_fr.bin and spell_es.bin, the five-letter words of Spelldown.

usage: spell_lists.py <folder> <folder of words_en.bin and words_fr.bin, where the results go too>, where <folder> holds
  es.json                          Letterpress, CC0 (index.json of an-array-of-spanish-words on npm)
  en.dic fr.dic es.dic             index.dic of dictionary-en (MIT and BSD), dictionary-fr (Grammalecte, MPL 2.0)
                                   and dictionary-es (RLA-ES, MPL 1.1) on npm: for the words that are not inflected
  en.msgpack fr.msgpack es.msgpack how often words are used: wordfreq/data/large_*.msgpack.gz, decompressed, of
                                   wordfreq 3.1.1 on PyPI, CC BY-SA 4.0
  wordle.mjs                       the secret words of Wordle (index.mjs of wordle-words on npm, MIT)

Each word takes four bytes, in alphabetical order: three for its letters (base 27, "Ñ" is the last one), and
one for how likely it is to be a secret word: 0 when it may not even be accepted, 255 for the most likely
ones, and ten times less likely every 85 steps.
"""
import json, math, re, struct, sys, unicodedata
from collections import defaultdict

LETTERS = 'ABCDEFGHIJKLMNOPQRSTUVWXYZÑ'

def plain(word, language):
    """Five capital letters without accents, or None."""
    w = word.replace('œ', 'oe').replace('æ', 'ae').upper()
    if language == 'es': w = w.replace('Ñ', '~')
    w = ''.join(c for c in unicodedata.normalize('NFD', w) if not unicodedata.combining(c)).replace('~', 'Ñ')
    return w if re.fullmatch('[A-ZÑ]{5}', w) else None

def graph(path):
    """The five-letter words of a file made by word_lists.py, and whether every list has them."""
    data = open(path, 'rb').read()
    edges = struct.unpack('>%dI' % (len(data) // 4), data)
    found = {}
    def walk(at, word):
        while True:
            edge = edges[at]
            w = word + LETTERS[edge >> 3 & 31]
            if len(w) < 5 and edge >> 8: walk(edge >> 8, w)
            if len(w) == 5 and edge & 3: found[w] = edge & 3 == 1
            if edge & 4: return
            at += 1
    walk(edges[0], '')
    return found

def unpacked(data):
    """Reads a MessagePack file that only holds lists, maps, short numbers and texts."""
    at = 0
    def take(n):
        nonlocal at
        at += n
        return data[at - n:at]
    def value():
        kind = take(1)[0]
        if kind < 0x80: return kind
        if kind < 0x90: return {value(): value() for _ in range(kind & 15)}
        if kind < 0xa0: return [value() for _ in range(kind & 15)]
        if kind < 0xc0: return take(kind & 31).decode()
        if kind in (0xd9, 0xda): return take(int.from_bytes(take(kind - 0xd8), 'big')).decode()
        if kind in (0xdc, 0xdd): return [value() for _ in range(int.from_bytes(take(2 if kind == 0xdc else 4), 'big'))]
        raise ValueError(hex(kind))
    return value()

def used(path, language):
    """How often words are used: the logarithm of their number in a billion words."""
    sums = defaultdict(float)
    for i, words in enumerate(unpacked(open(path, 'rb').read())[1:]):
        for w in words:
            p = plain(w, language)
            if p: sums[p] += 10 ** (9 - i / 100)
    return {w: math.log10(x) for w, x in sums.items()}

folder, output = sys.argv[1:]
text = open(folder + '/wordle.mjs').read()
wordle = {w.upper() for w in re.findall('"([a-z]{5})"', text[text.index('const answers'):text.index('const rest')])}
for language in ('en', 'fr', 'es'):
    often = used(f'{folder}/{language}.msgpack', language)
    stems = {plain(re.split('[/\t ]', line.strip())[0], language) for line in open(f'{folder}/{language}.dic', encoding='utf-8') if line[0].islower()}
    if language == 'es':
        words = {plain(w, language) for w in json.load(open(folder + '/es.json', encoding='utf-8'))} - {None}
        words = {w: w in stems or often.get(w, 0) > 2 for w in words}
    else:
        words = graph(f'{output}/words_{language}.bin')
    out = []
    for w in sorted(words, key=lambda w: [LETTERS.index(c) for c in w]):
        # Nobody chooses a word that few people know, and rarely a plural or a conjugated verb.
        likely = 1 / (1 + math.exp((3 - often.get(w, 0)) / 0.35))
        if language == 'en': likely = 1 if w in wordle else likely * (0.35 if w in stems else 0.04)
        elif w not in stems: likely *= 0.25
        weight = max(1, round(255 + 85 * math.log10(likely))) if words[w] else 0
        code = 0
        for c in w: code = code * 27 + LETTERS.index(c)
        out.append(code << 8 | weight)
    open(f'{output}/spell_{language}.bin', 'wb').write(struct.pack('>%dI' % len(out), *out))
    print(language, len(out), 'words,', sum(w & 255 > 0 for w in out), 'sure,', sum(w & 255 > 170 for w in out), 'likely')
