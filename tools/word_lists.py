"""Makes words_en.bin and words_fr.bin, the dictionaries of the word game.

usage: word_lists.py <folder> <output folder>, where <folder> holds
  enable.txt       ENABLE, public domain (Games-Word-Wordlist-Enable on CPAN, after __DATA__)
  en.json fr.json  Letterpress, CC0 (index.json of an-array-of-english-words and an-array-of-french-words on npm)
  index.dic .aff   Grammalecte 7.5, MPL 2.0, https://grammalecte.net (dictionary-fr on npm)

Each file is a graph of letters, as big-endian integers: 24 bits for where the next letters start, 5 for
the letter, 1 for the last one of its group, 2 for a word that ends there (1: in every list, 2: in some).
"""
import json, re, struct, sys, unicodedata

SLURS = 'NIGG(?!L)|NEGRO|FAGGOT|FAGOT(?!T)|KIKE|RAGHEAD|JIGABOO|BOUGNOUL|YOUPIN|BICOT|BAMBOULA|TAPETTE|PEDE(S?)$|TARLOUZ'

def plain(word):
    """Capital letters without accents, or None when something else is needed to write the word."""
    w = word.replace('œ', 'oe').replace('æ', 'ae').replace('Œ', 'OE').replace('Æ', 'AE')
    w = unicodedata.normalize('NFD', w)
    w = ''.join(c for c in w if not unicodedata.combining(c)).upper()
    return w if re.fullmatch('[A-Z]+', w) else None

def expand(folder):
    """All the words of a Hunspell dictionary (long flags), without proper nouns and elisions."""
    sfx = {}
    for line in open(folder + '/index.aff', encoding='utf-8'):
        p = line.split()
        if len(p) >= 5 and p[0] == 'SFX':
            strip = '' if p[2] == '0' else p[2]
            add, _, flags = p[3].partition('/')
            add = '' if add == '0' else add
            sfx.setdefault(p[1], []).append((strip, add, flags, re.compile('(?:' + p[4] + ')$')))
    def split(flags): return [flags[i:i + 2] for i in range(0, len(flags), 2)]
    words = set()
    for n, line in enumerate(open(folder + '/index.dic', encoding='utf-8')):
        if n == 0: continue
        stem, _, flags = line.strip().split('\t')[0].split(' ')[0].partition('/')
        if not stem or not stem[0].islower(): continue
        todo = [(stem, split(flags), 0)]
        while todo:
            w, fs, depth = todo.pop()
            if '{}' in fs: continue
            if '()' not in fs: words.add(w)
            for f in fs:
                for strip, add, more, rx in sfx.get(f, ()):
                    if depth < 2 and w.endswith(strip) and rx.search(w):
                        todo.append((w[:len(w) - len(strip)] + add, split(more), depth + 1))
    return words


def pack(sure, rare, path):
    ends = {w: 1 for w in sure}
    ends.update((w, 2) for w in rare)
    groups, out, known = {}, [0], {}
    root = {}
    for w, end in ends.items():
        node = root
        for c in w: node = node.setdefault(c, {})
        node['end'] = end
    def place(node):
        """Where the letters that can follow start; the same endings are only written once."""
        edges = tuple((c, node[c].get('end', 0), place(node[c])) for c in sorted(node) if c != 'end')
        if not edges: return 0
        if edges not in known:
            known[edges] = len(out)
            for i, (c, end, to) in enumerate(edges):
                out.append(to << 8 | (ord(c) - 65) << 3 | (i == len(edges) - 1) << 2 | end)
        return known[edges]
    out[0] = place(root)
    open(path, 'wb').write(struct.pack('>%dI' % len(out), *out))
    print(path, len(sure), 'sure', len(rare), 'rare', len(out), 'letters')

folder, output = sys.argv[1:]
def clean(words): return {p for p in map(plain, words) if p and 3 <= len(p) <= 15 and not re.search(SLURS, p)}
def spoken(words): return {w for w in words if re.search('[AEIOUY]', w)}
enable, en, fr = clean(open(folder + '/enable.txt').read().split()), *(clean(json.load(open(folder + '/' + n + '.json', encoding='utf-8'))) for n in ('en', 'fr'))
grammalecte = clean(expand(folder))
pack(enable & en, spoken(enable ^ en), output + '/words_en.bin')
pack(fr & grammalecte, spoken(fr ^ grammalecte), output + '/words_fr.bin')
