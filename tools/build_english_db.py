#!/usr/bin/env python3
"""
Builds app/src/main/assets/english.db — everything the Fluency app
needs, bundled so the app works fully offline.

To add questions, phrases or words you don't need this script or its downloads:
see content/HOW_TO_ADD_CONTENT.md and content.py.

Sources (download into a data dir, then pass it as the first argument):
  wn.xml        Open English WordNet 2025 (CC BY 4.0)
                https://github.com/globalwordnet/english-wordnet/releases/download/2025-edition/english-wordnet-2025.xml.gz
  cmudict.dict  CMU Pronouncing Dictionary (BSD)
                https://raw.githubusercontent.com/cmusphinx/cmudict/master/cmudict.dict
  freq.txt      FrequencyWords en_50k, OpenSubtitles 2018 (CC BY-SA 4.0)
                https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018/en/en_50k.txt
  eng.tsv       Tatoeba English sentences (CC BY 2.0 FR)
                https://downloads.tatoeba.org/exports/per_language/eng/eng_sentences.tsv.bz2

  WordNet 3.0 via NLTK (sense frequency counts, used to list a word's most common part of speech first)
                pip install nltk && python -m nltk.downloader -d <data-dir>/nltk_data wordnet

content/senses.tsv lists the words to learn, each with the meaning that is taught and sentences that use the word
in exactly that meaning. Everything written by hand lives in ./content and is added by content.py.

The IDs of words, sentences and sound pairs are read from the database that is there now and never move, because
the learner's progress is stored under them.

Usage: python build_english_db.py <data-dir> [<out.db>]   (with nltk installed)
"""
import hashlib
import os
import re
import sqlite3
import sys
import xml.etree.ElementTree as ET
from collections import defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import content  # noqa: E402  (tools/content.py)
DATA = sys.argv[1]
OUT = sys.argv[2] if len(sys.argv) > 2 else os.path.join(HERE, "..", "app", "src", "main", "assets", "english.db")

DB_VERSION = 2

# Levels A1 to C2 by spoken-frequency rank: a word belongs to the first level whose limit it is under.
WORD_LEVELS = [1500, 3000, 6000, 11000, 20000, 40000]
# Practice sentences: (most words, rank of the rarest word) for each level.
SENTENCE_LEVELS = [(6, 1000), (8, 2500), (10, 5000), (12, 9000), (13, 16000), (14, 40000)]
SENTENCES_PER_LEVEL = 1000

# Never in a practice sentence or a sound pair.
BLOCK = re.compile(
    r"\b(fuck\w*|shit\w*|bitch\w*|bastard\w*|damn\w*|crap|ass|asses|arse|piss\w*|dick|cocks?|pussy|cunt|slut|whore\w*|"
    r"fag\w*|retard\w*|bugger|wank\w*|twat|prick|boobs?|tits?|nude\w*|naked|sex\w*|horny|kinky|rap(e[ds]?|ing|ists?)|"
    r"drugs?|cocaine|heroin|kill\w*|murder\w*|suicid\w*|corpse|dead|die[ds]?|dying|death\w*|gun\w*|shot|shoot\w*|"
    r"blood\w*|bomb\w*|terroris\w*|hitler|nazis?|jews?|muslims?|negro\w*|gay|lesbian|penis|vagina|breasts?|toilet|"
    r"hang(ed)?|stab\w*|hell|devil|drunk\w*|poison\w*|abortion|pregnan\w*|virgin\w*|slave\w*|torture\w*)\b", re.I)

# Sounds that are easy to mix up, by ARPAbet name, with the label the app shows.
CONTRASTS = [
    ("V", "W", "v / w"), ("TH", "T", "θ / t"), ("DH", "D", "ð / d"), ("Z", "S", "z / s"), ("Z", "JH", "z / dʒ"),
    ("S", "SH", "s / ʃ"), ("SH", "CH", "ʃ / tʃ"), ("F", "P", "f / p"), ("B", "V", "b / v"), ("P", "B", "p / b"),
    ("T", "D", "t / d"), ("K", "G", "k / ɡ"), ("L", "R", "l / r"), ("IH", "IY", "ɪ / iː"), ("AE", "EH", "æ / e"),
    ("AE", "AH", "æ / ʌ"), ("AA", "AH", "ɑ / ʌ"), ("UH", "UW", "ʊ / uː"), ("EH", "EY", "e / eɪ"), ("AO", "OW", "ɔ / oʊ"),
]
PAIRS_PER_CONTRAST = 14
# Said differently in British and American English, or too rare to know.
NOT_PAIRED = {"wrath", "mom", "mommy", "wai", "maw", "sec", "soccer"}
# v and w differ in few common words, so these fill up what the search leaves out.
MORE_PAIRS = [("v / w", "vest", "west"), ("v / w", "vow", "wow"), ("v / w", "viper", "wiper"), ("v / w", "vent", "went"),
              ("v / w", "vile", "while"), ("v / w", "veal", "wheel")]

# ---------------------------------------------------------------- pronunciation
ARPA = {
    "AA": "ɑ", "AE": "æ", "AH": "ʌ", "AO": "ɔ", "AW": "aʊ", "AY": "aɪ", "B": "b", "CH": "tʃ",
    "D": "d", "DH": "ð", "EH": "ɛ", "ER": "ɝ", "EY": "eɪ", "F": "f", "G": "ɡ", "HH": "h",
    "IH": "ɪ", "IY": "i", "JH": "dʒ", "K": "k", "L": "l", "M": "m", "N": "n", "NG": "ŋ",
    "OW": "oʊ", "OY": "ɔɪ", "P": "p", "R": "ɹ", "S": "s", "SH": "ʃ", "T": "t", "TH": "θ",
    "UH": "ʊ", "UW": "u", "V": "v", "W": "w", "Y": "j", "Z": "z", "ZH": "ʒ",
}


ONSETS = {"pl", "pɹ", "bl", "bɹ", "tɹ", "dɹ", "kl", "kɹ", "ɡl", "ɡɹ", "fl", "fɹ", "θɹ", "ʃɹ",
          "st", "sp", "sk", "sl", "sm", "sn", "sw", "tw", "kw", "pj", "bj", "kj", "fj", "mj", "hj", "nj", "vj"}
VOWELS = set("ɑæʌɔaɛɝeɪioʊuəɚ")


def arpa_to_ipa(phones):
    out = []
    for p in phones:
        m = re.match(r"([A-Z]+)([012])?", p)
        base, stress = m.group(1), m.group(2)
        sym = ARPA.get(base, "")
        if base == "AH" and stress == "0":
            sym = "ə"
        if base == "ER" and stress == "0":
            sym = "ɚ"
        if stress == "1":
            # The stress mark goes before the syllable's onset: the consonants right before
            # the vowel, keeping only a legal onset cluster (so "flap" → ˈflæp, "extra" → ˈɛkstɹə).
            i = len(out)
            while i > 0 and out[i - 1] and out[i - 1][0] not in VOWELS:
                i -= 1
            cons = out[i:]
            if i > 0 and len(cons) >= 2:
                keep = 2 if (cons[-2] + cons[-1]) in ONSETS else 1
                if keep == 2 and len(cons) >= 3 and cons[-3] == "s" and (cons[-2] + cons[-1]) in ONSETS - {"st", "sp", "sk"}:
                    keep = 3 if cons[-2] in "ptk" else 2
                i = len(out) - keep
            if i < len(out):
                out[i] = "ˈ" + out[i]
            else:
                sym = "ˈ" + sym
        out.append(sym)
    return "".join(out)


def load_cmu():
    """word -> its sounds, by ARPAbet name; and the words that can be said in more than one way."""
    d = {}
    several = set()
    with open(os.path.join(DATA, "cmudict.dict"), encoding="utf-8") as f:
        for line in f:
            parts = line.split("#")[0].split()
            if parts and "(" in parts[0]:
                several.add(parts[0].split("(")[0].lower())
            elif parts:
                d[parts[0].lower()] = tuple(parts[1:])
    return d, several


def sound_pairs(cmu, words):
    """Pairs of [words] (most common first) that differ in one sound of CONTRASTS and nothing else."""
    by_sounds = {}
    for w in words:
        if w in cmu and len(cmu[w]) <= 6:
            by_sounds.setdefault(cmu[w], w)
    rank = {w: i for i, w in enumerate(words)}
    out = []
    for a, b, label in CONTRASTS:
        found = []
        for sounds, w in by_sounds.items():
            for i, s in enumerate(sounds):
                if s.rstrip("012") != a:
                    continue
                other = by_sounds.get(sounds[:i] + (b + s[len(a):],) + sounds[i + 1:])
                if other and other != w:
                    found.append((max(rank[w], rank[other]), w, other))
        used = defaultdict(int)
        for _, x, y in sorted(found):
            if used[x] < 2 and used[y] < 2 and sum(o[0] == label for o in out) < PAIRS_PER_CONTRAST:
                used[x] += 1
                used[y] += 1
                out.append((label, x, y))
    return out


# ---------------------------------------------------------------- wordnet
POS_NAME = {"n": "noun", "v": "verb", "a": "adjective", "s": "adjective", "r": "adverb"}


def load_wordnet():
    print("parsing wordnet…")
    tree = ET.parse(os.path.join(DATA, "wn.xml"))
    lex = tree.getroot().find("Lexicon")
    entries = []   # dicts: word, pos, ipa_us, ipa_gb, forms, senses[(sense_id, synset_id)]
    synsets = {}
    sense_owner = {}  # sense id -> entry index
    antonym_pairs = []  # (sense id, target sense id)
    for el in lex:
        if el.tag == "LexicalEntry":
            lemma = el.find("Lemma")
            e = {
                "word": lemma.get("writtenForm"),
                "pos": lemma.get("partOfSpeech"),
                "ipa_us": None, "ipa_gb": None, "ipa": None,
                "forms": [f.get("writtenForm") for f in el.findall("Form")],
                "senses": [],
            }
            for p in lemma.findall("Pronunciation"):
                v = p.get("variety")
                if v == "US":
                    e["ipa_us"] = p.text
                elif v == "GB":
                    e["ipa_gb"] = p.text
                elif e["ipa"] is None:
                    e["ipa"] = p.text
            idx = len(entries)
            for s in el.findall("Sense"):
                e["senses"].append((s.get("id"), s.get("synset")))
                sense_owner[s.get("id")] = idx
                for r in s.findall("SenseRelation"):
                    if r.get("relType") == "antonym":
                        antonym_pairs.append((s.get("id"), r.get("target")))
            entries.append(e)
        elif el.tag == "Synset":
            synsets[el.get("id")] = {
                "pos": el.get("partOfSpeech"),
                "def": (el.findtext("Definition") or "").strip(),
                "examples": [x.text.strip() for x in el.findall("Example") if x.text],
                "members": el.get("members", "").split(),
                "lexfile": el.get("lexfile"),
            }
    return entries, synsets, sense_owner, antonym_pairs


# ---------------------------------------------------------------- sense frequency
def load_wn30():
    import nltk
    nltk.data.path.insert(0, os.path.join(DATA, "nltk_data"))
    from nltk.corpus import wordnet as wn30
    wn30.ensure_loaded()
    return wn30


def pos_weight(wn30, word):
    w = defaultdict(int)
    for l in wn30.lemmas(word):
        w[l.synset().pos().replace("s", "a")] += l.count() + 1
    return w


# ---------------------------------------------------------------- tatoeba
SENT_OK = re.compile(r"^[A-Z][A-Za-z ,.'?!\-]+[.?!]$")
TOKEN = re.compile(r"[A-Za-z']+")
CAPITAL = re.compile(r"^(I|I'(m|ve|ll|d)|(Mon|Tues|Wednes|Thurs|Fri|Satur|Sun)days?|January|February|March|April|May|June|July|"
                     r"August|September|October|November|December|English)$")


def load_sentences():
    """Every clean sentence without names, since spelling a stranger's name teaches nothing; and the names."""
    texts = {}
    middle = defaultdict(lambda: [0, 0])  # word -> times written small, times with a capital, inside a sentence
    with open(os.path.join(DATA, "eng.tsv"), encoding="utf-8") as f:
        for line in f:
            parts = line.rstrip("\n").split("\t")
            if len(parts) < 3:
                continue
            s = parts[2].strip().replace("’", "'")
            tokens = TOKEN.findall(s)
            for t in tokens[1:]:
                middle[t.lower()][t[0].isupper()] += 1
            if SENT_OK.match(s) and 4 <= len(s.split()) <= 14 and not re.search(r"[.?!] ", s) and not BLOCK.search(s):
                texts.setdefault(s, tokens)
    names = {t for t, (small, capital) in middle.items() if capital > small}
    return {s: tokens for s, tokens in texts.items()
            if not any(t[0].isupper() and not CAPITAL.match(t) for t in tokens[1:])
            and (tokens[0].lower() not in names or CAPITAL.match(tokens[0]))}, names


def sentence_pool(sentences, freq):
    """The practice sentences of each level. Picked by hash, so a rebuild keeps the ones that were there."""
    levels = defaultdict(list)
    for s, tokens in sentences.items():
        rarest = max(freq.get(t.lower(), 99999) for t in tokens)
        n = len(s.split())
        level = next((i for i, (most, rank) in enumerate(SENTENCE_LEVELS, 1) if n <= most and rarest < rank), None)
        if level:
            levels[level].append(s)
    return [(level, s) for level in sorted(levels)
            for s in sorted(levels[level], key=lambda s: hashlib.md5(s.encode()).digest())[:SENTENCES_PER_LEVEL]]


def load_learning():
    """word -> (synset id, sentences) from content/senses.tsv."""
    out = {}
    for _, line in content.lines("senses.tsv"):
        word, synset, *sentences = line.split("\t")
        out[word] = (synset, [s for s in sentences if s])
    return out


def old_ids():
    """The IDs already given out: word -> id, sentence -> id, (contrast, a, b) -> id, and the counters in meta."""
    if not os.path.exists(OUT):
        return {}, {}, {}, []
    db = sqlite3.connect(OUT)
    words = {w: i for i, w in db.execute("SELECT id, word FROM word")}
    known = {r[0] for r in db.execute("SELECT name FROM sqlite_master")}
    pairs = {(c, a, b): i for i, c, a, b in db.execute("SELECT id, contrast, a, b FROM sound_pair")} if "sound_pair" in known else {}
    # Version 1 kept no record of which sentences were asked, so its IDs mean nothing.
    sentences = {t: i for i, t in db.execute("SELECT id, text FROM sentence")} if pairs else {}
    meta = [(k, v) for k, v in db.execute("SELECT k, v FROM meta") if k.startswith("last_")]
    db.close()
    return words, sentences, pairs, meta


# ---------------------------------------------------------------- build
def main():
    course, err = content.read_all()
    if err:
        sys.exit("\n".join(err))
    learning = load_learning()
    ids_word, ids_sentence, ids_pair, meta = old_ids()
    cmu, several = load_cmu()
    wn30 = load_wn30()
    entries, synsets, sense_owner, antonym_pairs = load_wordnet()

    freq = {}
    with open(os.path.join(DATA, "freq.txt"), encoding="utf-8") as f:
        for i, line in enumerate(f, 1):
            w = line.split()[0]
            freq.setdefault(w, i)

    # Merge entries by written form: one dictionary entry per word, senses grouped by pos.
    by_word = {}
    for e in entries:
        key = e["word"]
        w = by_word.setdefault(key, {"word": key, "ipa_us": None, "ipa_gb": None, "ipa": None,
                                     "groups": [], "forms": set()})
        for k in ("ipa_us", "ipa_gb", "ipa"):
            w[k] = w[k] or e[k]
        w["groups"].append(e)
        w["forms"].update(e["forms"])

    words = sorted(by_word.values(), key=lambda w: (w["word"].lower(), w["word"]))

    # Antonyms at word level, per synset.
    ant = defaultdict(set)  # (word, synset) -> antonym words
    sense_synset = {}
    for e in entries:
        for sid, syn in e["senses"]:
            sense_synset[sid] = (e["word"], syn)
    for a, b in antonym_pairs:
        if a in sense_synset and b in sense_synset:
            ant[sense_synset[a]].add(sense_synset[b][0])

    member_word = {}
    for e in entries:
        member_word[f"oewn-{e['word']}-{e['pos']}"] = e["word"]

    # Built beside the old file and swapped in at the end: a failed build must not lose the IDs.
    fresh = OUT + ".new"
    if os.path.exists(fresh):
        os.remove(fresh)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    db = sqlite3.connect(fresh)
    c = db.cursor()
    c.executescript("""
        CREATE TABLE meta (k TEXT PRIMARY KEY, v TEXT);
        CREATE TABLE word (id INTEGER PRIMARY KEY, word TEXT NOT NULL, lower TEXT NOT NULL,
                           ipa TEXT, ipa_gb TEXT, rank INTEGER, level INTEGER);
        CREATE TABLE sense (word_id INTEGER, ord INTEGER, pos TEXT, def TEXT, examples TEXT,
                            synonyms TEXT, antonyms TEXT);
        CREATE TABLE form (form TEXT, word_id INTEGER);
        CREATE TABLE learn (word_id INTEGER PRIMARY KEY, level INTEGER, rank INTEGER, pos TEXT, def TEXT,
                            example TEXT, sentences TEXT, topic TEXT, synonyms TEXT);
        CREATE TABLE sentence (id INTEGER PRIMARY KEY, text TEXT, level INTEGER);
        CREATE TABLE sound_pair (id INTEGER PRIMARY KEY, contrast TEXT, a TEXT, b TEXT, ipa_a TEXT, ipa_b TEXT);
    """)
    c.executemany("INSERT INTO meta VALUES (?,?)", meta)

    def ipa(word):
        return arpa_to_ipa(cmu[word]) if word in cmu else None

    print("writing dictionary…")
    taught = defaultdict(int)
    for id_, w in content.ids(ids_word, lambda w: w["word"], words, "last_word_id", db):
        word = w["word"]
        low = word.lower()
        rank = freq.get(low) if word == low else None
        level = None
        weights = pos_weight(wn30, low) if word == low else {}
        w["groups"].sort(key=lambda g: -weights.get(g["pos"].replace("s", "a"), 0))
        senses = [(g["pos"], syn, synsets[syn]) for g in w["groups"] for _, syn in g["senses"] if syn in synsets]
        synset, sentences = learning.pop(word, (None, []))
        if synset:
            # The meaning that is taught is also the one the dictionary shows first.
            senses.sort(key=lambda s: s[1] != synset)
            pos, first, s = senses[0]
            if first != synset:
                sys.exit(f"senses.tsv: {word} has no meaning {synset}")
            level = next(i for i, most in enumerate(WORD_LEVELS, 1) if rank < most)
            taught[level] += 1
            c.execute("INSERT INTO learn VALUES (?,?,?,?,?,?,?,?,?)", (
                id_, level, rank, POS_NAME.get(pos, pos), s["def"], "", "\n".join(sentences), s["lexfile"],
                ", ".join(m for m in (member_word.get(m) for m in s["members"]) if m and m != word)))
        c.execute("INSERT INTO word VALUES (?,?,?,?,?,?,?)", (
            id_, word, low, (ipa(low) if " " not in word else None) or w["ipa_us"] or w["ipa"], w["ipa_gb"], rank, level))
        for ord_, (pos, syn, s) in enumerate(senses):
            syns = [m for m in (member_word.get(m) for m in s["members"]) if m and m != word][:6]
            c.execute("INSERT INTO sense VALUES (?,?,?,?,?,?,?)", (
                id_, ord_, POS_NAME.get(pos, pos), s["def"], "\n".join(s["examples"][:3]), ", ".join(syns),
                ", ".join(sorted(ant.get((word, syn), ()))[:4])))
        for f in w["forms"]:
            c.execute("INSERT INTO form VALUES (?,?)", (f.lower(), id_))
    if learning:
        sys.exit(f"senses.tsv: not in WordNet: {', '.join(learning)}")
    print("words to learn per level:", dict(sorted(taught.items())))
    c.execute("CREATE INDEX word_lower ON word(lower)")
    c.execute("CREATE INDEX word_ipa ON word(ipa) WHERE ipa IS NOT NULL AND rank IS NOT NULL")
    c.execute("CREATE INDEX sense_word ON sense(word_id, ord)")
    c.execute("CREATE INDEX form_form ON form(form)")

    print("choosing practice sentences…")
    sentences, names = load_sentences()
    pool = sentence_pool(sentences, freq)
    for i, (level, s) in content.ids(ids_sentence, lambda p: p[1], pool, "last_sentence_id", db):
        c.execute("INSERT INTO sentence VALUES (?,?,?)", (i, s, level))
    print("sentences per level:", {n: sum(p[0] == n for p in pool) for n in range(1, 7)}, "of", len(sentences))

    # Only everyday words that a voice says in just one way.
    entries_low = {w["word"] for w in words}
    common = [w for w, r in sorted(freq.items(), key=lambda kv: kv[1])
              if r < 20000 and w in entries_low and w not in several and w not in names and w.isalpha() and len(w) > 2
              and w not in NOT_PAIRED and not BLOCK.search(w)]
    pairs = sound_pairs(cmu, common) + MORE_PAIRS
    for i, (label, a, b) in content.ids(ids_pair, lambda p: p, pairs, "last_sound_id", db):
        c.execute("INSERT INTO sound_pair VALUES (?,?,?,?,?,?)", (i, label, a, b, ipa(a), ipa(b)))
    print("sound pairs:", len(pairs))

    # ------------------------------------------------ everything written by hand
    old = sqlite3.connect(OUT) if os.path.exists(OUT) else None
    content.apply(db, course, lambda w: (ipa(w), freq.get(w)), old)
    if old:
        old.close()
    c.execute("INSERT INTO meta VALUES ('version', ?)", (str(DB_VERSION),))
    db.commit()
    c.execute("VACUUM")
    db.close()
    os.replace(fresh, OUT)
    print("wrote", OUT, os.path.getsize(OUT) // 1024, "KB")


if __name__ == "__main__":
    main()
