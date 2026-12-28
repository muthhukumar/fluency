#!/usr/bin/env python3
"""
Checks the hand-written course in tools/content and puts it into app/src/main/assets/english.db.

  python3 tools/content.py check              find mistakes in the files, with file and line
  python3 tools/content.py count              how many questions, phrases and words there are per topic and level
  python3 tools/content.py blind [201 ...]    the questions without their answers, for a second model to solve
  python3 tools/content.py compare FILE       compare that model's answers with ours and list every difference
  python3 tools/content.py apply              check, then update english.db

Needs only Python 3. The dictionary itself is built by build_english_db.py, which also calls apply().
How to write new content (or have a model write it): tools/content/HOW_TO_ADD_CONTENT.md
"""
import json
import os
import random
import re
import sqlite3
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
CONTENT = os.path.join(HERE, "content")
DB = os.path.join(HERE, "..", "app", "src", "main", "assets", "english.db")
LEVELS = ["A1", "A2", "B1", "B2", "C1", "C2"]
GAP = "___"
NO_WORD = "—"  # the app shows this option as "(no word)"
# Words the app quizzes. The others only go into the dictionary: "used to join words" fits "and", "or" and "but",
# so a quiz on them has several right answers. The grammar topics test them in sentences instead.
QUIZZED = {"noun", "verb", "adjective", "adverb"}
POS = QUIZZED | {"pronoun", "preposition", "conjunction", "determiner", "auxiliary verb", "interjection", "number"}


class Errors(list):
    def add(self, where, message):
        self.append(f"{where}: {message}")


def lines(name):
    path = os.path.join(CONTENT, name)
    with open(path, encoding="utf-8") as f:
        for n, line in enumerate(f, 1):
            line = line.strip()
            if line and not line.startswith("# ") and line != "#":
                yield f"{name}:{n}", line


def fields(line):
    return [p.strip() for p in line.split("|")]


def norm(text):
    return re.sub(r"[^a-z0-9_ ]", "", text.lower().replace("—", "nothing")).strip()


# ---------------------------------------------------------------- reading the files

def read_topics(err):
    topics = {}
    for where, line in lines("path/topics.txt"):
        f = fields(line)
        if len(f) != 5 or not f[0].isdigit():
            err.add(where, "a topic is: id | title | rule | right example | wrong example")
            continue
        tid, title, rule, good, bad = int(f[0]), f[1], f[2], f[3], f[4]
        if tid in topics:
            err.add(where, f"topic {tid} is there twice")
        if not 1 <= tid // 100 <= 6:
            err.add(where, f"topic {tid}: the hundreds digit is the level, 1 to 6")
        topics[tid] = {"id": tid, "level": tid // 100, "title": title, "rule": rule, "good": good, "bad": bad}
    return topics


def read_question(where, line, err):
    line, _, note = line.partition(" = ")
    kind = {"?": "pick", "!": "error"}.get(line[0], "gap")
    if kind != "gap":
        line = line[1:]
    f = [NO_WORD if p in ("no word", "(nothing)") else p for p in fields(line)]
    if any(not p for p in f):
        return err.add(where, "there is an empty part between two |")
    if kind == "gap":
        prompt, answer, options = f[0], f[1] if len(f) > 1 else "", f[1:]
        if prompt.count(GAP) != 1:
            return err.add(where, f"a gap sentence needs exactly one {GAP}")
    elif kind == "pick":
        prompt, answer, options = "", f[0], f
    else:
        parts = [p.strip() for p in re.split(r"\s+/\s+", f[0])]
        if len(f) != 3:
            return err.add(where, "an error question is: ! part / part / part | the wrong part | its correction")
        prompt, answer, options = " ".join(parts), f[1], parts
        if answer not in parts:
            return err.add(where, f"the wrong part \"{answer}\" is not one of the parts")
        # The first line of the note is the corrected sentence; the app also reads it aloud.
        fixed = " ".join(p for p in ((f[2] if p == answer else p) for p in parts) if p != NO_WORD)
        note = fixed[0].upper() + fixed[1:] + (f"\n{note}" if note else "")
    if not (2 if kind == "gap" else 3) <= len(options) <= 5:
        return err.add(where, f"{len(options)} choices; there must be 3 to 5 (2 is enough for a pair such as affect/effect)")
    if len({o if kind == "pick" else o.lower() for o in options}) != len(options):
        return err.add(where, "two choices are the same")
    if any(len(o) > 90 for o in options) or len(prompt) > 170:
        return err.add(where, "too long for a phone: at most 170 letters for the sentence and 90 for a choice")
    return {"kind": kind, "prompt": prompt, "answer": answer, "options": options, "note": note.strip(), "where": where}


def read_questions(topics, err):
    questions, seen = [], {}
    for level in LEVELS:
        name = f"path/{level.lower()}.txt"
        topic = None
        for where, line in lines(name):
            if line.startswith("##"):
                topic = topics.get(int(line[2:].strip())) if line[2:].strip().isdigit() else None
                if topic is None:
                    err.add(where, f"\"{line}\" is not a topic in topics.txt")
                elif LEVELS[topic["level"] - 1] != level:
                    err.add(where, f"topic {topic['id']} belongs in {LEVELS[topic['level'] - 1].lower()}.txt")
                continue
            q = read_question(where, line, err)
            if q is None or topic is None:
                continue
            key = norm(q["prompt"] or q["answer"])
            if key in seen and seen[key][1] == q["answer"]:
                err.add(where, f"the same question is already at {seen[key][0]}")
                continue
            seen[key] = (where, q["answer"])
            questions.append({**q, "topic": topic["id"]})
    have = {q["topic"] for q in questions}
    for tid in topics:
        if tid not in have:
            err.add("path/topics.txt", f"topic {tid} has no questions")
    return questions


def read_phrases(err):
    phrases, seen = [], {}
    for kind, name in (("idiom", "idioms.txt"), ("phrasal", "phrasal_verbs.txt")):
        for where, line in lines(name):
            f = fields(line)
            if len(f) != 4 or not re.fullmatch("[1-6]", f[1]) or not all(f):
                err.add(where, "a phrase is: phrase | level 1-6 | meaning | example sentence")
                continue
            if f[0].lower() in seen:
                err.add(where, f"\"{f[0]}\" is already at {seen[f[0].lower()]}")
                continue
            seen[f[0].lower()] = where
            phrases.append({"kind": kind, "phrase": f[0], "level": int(f[1]), "meaning": f[2], "example": f[3]})
    return phrases


def read_words(err):
    words, seen = [], {}
    for where, line in lines("words.txt"):
        f = fields(line)
        if len(f) < 5 or not re.fullmatch("[1-6]", f[1]) or not all(f):
            err.add(where, "a word is: word | level 1-6 | part of speech | meaning | sentence | sentence ...")
            continue
        word, level, pos, meaning, sentences = f[0], int(f[1]), f[2], f[3], f[4:]
        if pos not in POS:
            err.add(where, f"\"{pos}\" is not a part of speech; use one of: {', '.join(sorted(POS))}")
        if word in seen:
            err.add(where, f"\"{word}\" is already at {seen[word]}")
        for s in sentences:
            if not re.search(rf"(?<![A-Za-z']){re.escape(word)}(?![A-Za-z'])", s, re.I):
                err.add(where, f"the sentence \"{s}\" doesn't contain \"{word}\"")
        seen[word] = where
        words.append({"word": word, "level": level, "pos": pos, "def": meaning, "sentences": sentences})
    return words


def read_all():
    err = Errors()
    topics = read_topics(err)
    course = {"topics": topics, "questions": read_questions(topics, err), "phrases": read_phrases(err), "words": read_words(err)}
    with open(os.path.join(CONTENT, "tips.json"), encoding="utf-8") as f:
        course["tips"] = json.load(f)
    return course, err


# ---------------------------------------------------------------- writing the database

def ids(old, key, items, counter, db):
    """Gives every item the ID it already has. New ones get IDs that were never used, even by something deleted."""
    row = db.execute("SELECT v FROM meta WHERE k = ?", (counter,)).fetchone()
    top = max([int(row[0]) if row else 0, *old.values()])
    out = []
    for item in items:
        i = old.get(key(item))
        if i is None:
            top += 1
            i = top
        out.append((i, item))
    db.execute("INSERT OR REPLACE INTO meta VALUES (?, ?)", (counter, str(top)))
    return out


def table(db, name):
    return db.execute("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = ?", (name,)).fetchone() is not None


def question_key(q):
    return (q["topic"], q["kind"], q["prompt"], q["answer"])


def apply(db, course, look_up=lambda word: (None, None), old=None):
    """
    Replaces the course in an open database. The learner's progress is stored under these IDs, so they never move:
    they are read from [old], the dictionary that is being replaced, or from [db] itself.
    [look_up] gives the pronunciation and frequency rank of a word that is new to the dictionary.
    """
    old = old or db
    old_q = {}
    if table(old, "question"):
        old_q = {(t, k, p, a): i for i, t, k, p, a in old.execute("SELECT id, topic_id, kind, prompt, answer FROM question")}
    old_p = {(k, p): i for i, k, p in old.execute("SELECT id, kind, phrase FROM idiom")} if table(old, "idiom") else {}
    db.executescript("""
        DROP TABLE IF EXISTS grammar;
        DROP TABLE IF EXISTS topic;
        DROP TABLE IF EXISTS question;
        DROP TABLE IF EXISTS idiom;
        DROP TABLE IF EXISTS tip;
        CREATE TABLE topic (id INTEGER PRIMARY KEY, level INTEGER, title TEXT, rule TEXT, good TEXT, bad TEXT);
        CREATE TABLE question (id INTEGER PRIMARY KEY, topic_id INTEGER, ord INTEGER, kind TEXT, prompt TEXT, answer TEXT,
                               options TEXT, note TEXT);
        CREATE INDEX question_topic ON question(topic_id, ord);
        CREATE TABLE idiom (id INTEGER PRIMARY KEY, kind TEXT, phrase TEXT, level INTEGER, meaning TEXT, example TEXT);
        CREATE TABLE tip (id INTEGER PRIMARY KEY, title TEXT, body TEXT);
    """)
    db.executemany("INSERT INTO topic VALUES (:id, :level, :title, :rule, :good, :bad)", course["topics"].values())
    order = {}
    for i, q in ids(old_q, question_key, course["questions"], "last_question_id", db):
        order[q["topic"]] = order.get(q["topic"], 0) + 1
        db.execute("INSERT INTO question VALUES (?,?,?,?,?,?,?,?)", (
            i, q["topic"], order[q["topic"]], q["kind"], q["prompt"], q["answer"], json.dumps(q["options"], ensure_ascii=False), q["note"]))
    for i, p in ids(old_p, lambda p: (p["kind"], p["phrase"]), course["phrases"], "last_phrase_id", db):
        db.execute("INSERT INTO idiom VALUES (?,?,?,?,?,?)", (i, p["kind"], p["phrase"], p["level"], p["meaning"], p["example"]))
    db.executemany("INSERT INTO tip VALUES (?,?,?)", [(i, t["title"], t["body"]) for i, t in enumerate(course["tips"], 1)])

    there = {w: i for i, w in db.execute("SELECT id, word FROM word")}
    old_w = {w: i for i, w in old.execute("SELECT id, word FROM word")} | there
    for i, w in ids(old_w, lambda w: w["word"], course["words"], "last_word_id", db):
        if w["word"] not in there:
            low = w["word"].lower()
            ipa, rank = look_up(low)
            db.execute("INSERT INTO word VALUES (?,?,?,?,NULL,?,NULL)", (i, w["word"], low, ipa, rank))
        if not db.execute("SELECT 1 FROM sense WHERE word_id = ? AND ord = 0 AND def = ?", (i, w["def"])).fetchone():
            db.execute("DELETE FROM sense WHERE word_id = ? AND def = ?", (i, w["def"]))
            db.execute("UPDATE sense SET ord = ord + 1 WHERE word_id = ?", (i,))
            db.execute("INSERT INTO sense VALUES (?,0,?,?,?,'','')", (i, w["pos"], w["def"], "\n".join(w["sentences"][:2])))
        db.execute("UPDATE word SET level = ? WHERE id = ?", (w["level"], i))
        if w["pos"] not in QUIZZED:
            db.execute("DELETE FROM learn WHERE word_id = ?", (i,))
            continue
        db.execute("INSERT OR REPLACE INTO learn (word_id, level, rank, pos, def, example, sentences, topic, synonyms) "
                   "VALUES (?,?,COALESCE((SELECT rank FROM word WHERE id = ?), 0),?,?,'',?,'','')",
                   (i, w["level"], i, w["pos"], w["def"], "\n".join(w["sentences"])))


# ---------------------------------------------------------------- commands

def count(course):
    by_topic = {}
    for q in course["questions"]:
        by_topic[q["topic"]] = by_topic.get(q["topic"], 0) + 1
    for n, level in enumerate(LEVELS, 1):
        mine = [t for t in course["topics"].values() if t["level"] == n]
        print(f"{level}: {len(mine)} topics, {sum(by_topic.get(t['id'], 0) for t in mine)} questions")
        for t in mine:
            print(f"   {t['id']}  {by_topic.get(t['id'], 0):3}  {t['title']}")
    for kind in ("idiom", "phrasal"):
        mine = [p for p in course["phrases"] if p["kind"] == kind]
        print(f"{kind}: {len(mine)}, by level {[sum(p['level'] == n for p in mine) for n in range(1, 7)]}")
    print(f"extra words: {len(course['words'])}")
    print(f"total questions: {len(course['questions'])}")


def number(i, q):
    """A short label that stays the same as long as the question does."""
    return f"{q['topic']}-{i}"


def blind(course, only):
    n = {}
    for q in course["questions"]:
        n[q["topic"]] = n.get(q["topic"], 0) + 1
        if only and q["topic"] not in only:
            continue
        options = q["options"][:]
        random.Random(q["prompt"] + q["answer"]).shuffle(options)
        if q["kind"] == "error":
            options = q["options"]
        ask = {"gap": q["prompt"], "pick": "Which sentence is correct?", "error": f"Which part is wrong? {q['prompt']}"}[q["kind"]]
        shown = [f"{'ABCDE'[k]}) {'(no word)' if o == NO_WORD else o}" for k, o in enumerate(options)]
        yield number(n[q["topic"]], q), q, options, f"{ask}  {'  '.join(shown)}"


def compare(course, path):
    said = {}
    with open(path, encoding="utf-8") as f:
        for line in f:
            m = re.match(r"\s*(\d{3}-\d+)\W+([A-E])\b(.*)", line)
            if m:
                said[m.group(1)] = (m.group(2), m.group(3).strip())
    differ = 0
    for label, q, options, text in blind(course, None):
        if label not in said:
            continue
        letter, extra = said[label]
        right = "ABCDE"[options.index(q["answer"])]
        if letter != right or extra:
            differ += 1
            print(f"{q['where']}  {label}  {text}\n     we say {right}, they say {letter} {extra}")
    print(f"{len(said)} answers compared, {differ} to look at")


def main():
    command = sys.argv[1] if len(sys.argv) > 1 else "check"
    course, err = read_all()
    if command in ("check", "apply") and err:
        print("\n".join(err))
        sys.exit(f"{len(err)} problems. Nothing was changed.")
    if command == "check":
        print(f"All good: {len(course['questions'])} questions in {len(course['topics'])} topics, "
              f"{len(course['phrases'])} phrases, {len(course['words'])} extra words.")
    elif command == "count":
        count(course)
    elif command == "blind":
        for label, _, _, text in blind(course, {int(a) for a in sys.argv[2:]}):
            print(f"{label}  {text}")
    elif command == "compare":
        compare(course, sys.argv[2])
    elif command == "apply":
        db = sqlite3.connect(DB)
        with db:
            before = db.execute("SELECT COUNT(*) FROM question").fetchone()[0] if table(db, "question") else 0
            apply(db, course)
        db.execute("VACUUM")
        db.close()
        print(f"english.db now has {len(course['questions'])} questions (it had {before}). Build the app to use them.")
    else:
        sys.exit(__doc__)


if __name__ == "__main__":
    main()
