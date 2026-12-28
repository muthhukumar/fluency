# How to add content

Everything the course asks is in the text files of this folder. To add questions or make them harder, edit the files,
run two commands, build the app. A person can do it, or a language model: point it at this file and say what you want,
for example "add 10 harder questions to every B2 topic" or "write 40 new idioms for C1".

## The files

| File | What is in it |
| --- | --- |
| `path/topics.txt` | The path: 88 grammar and usage topics from A1 to C2, each with its rule and a right and a wrong example |
| `path/a1.txt` … `path/c2.txt` | The questions of every topic, easy ones first |
| `idioms.txt`, `phrasal_verbs.txt` | `phrase \| level 1-6 \| meaning \| example sentence` |
| `words.txt` | `word \| level 1-6 \| part of speech \| meaning \| sentence \| sentence …` for words the dictionary lacks |
| `senses.tsv` | Which meaning of each dictionary word is taught, with checked sentences. Generated: see the end |
| `tips.json` | Short tips on Today |

Levels are 1 = A1, 2 = A2, 3 = B1, 4 = B2, 5 = C1, 6 = C2.

## Steps

1. See where it is thin: `python3 tools/content.py count`
2. Add lines to the files.
3. `python3 tools/content.py check` finds mistakes in the format, duplicates and broken lines, with file and line number.
4. Have a **different** model solve the new questions without seeing the answers (below), and fix what it finds.
5. `python3 tools/content.py apply` puts everything into `app/src/main/assets/english.db`.
6. Build the app and run its tests. The phone unpacks the new dictionary on the next start. Progress is kept.

## Questions

A `## 301` line starts topic 301. Every line after it is one question. The **right answer always comes first**; the app
shuffles the choices.

```
## 301
I ___ him yesterday. | saw | have seen | had saw
? I lost my wallet last night. | I have lost my wallet last night. | I had lose my wallet last night.
! I / have finished / school / ten years ago. | have finished | finished
In all my years as a judge, I ___ a case like this. | have never seen | never see | did never see = A whole life up to now.
```

- **Gap** (no mark): a sentence with exactly one `___`, then the choices. 3 to 5 of them; 2 only for a real pair such as
  affect/effect.
- **`?` Which is right:** 3 to 5 whole sentences.
- **`!` Which part is wrong:** the sentence cut into 3 to 5 parts with ` / `, then the wrong part, then its correction.
  Exactly one part is wrong.
- **`(nothing)`** is a choice that means "no word goes here", for articles and prepositions. As the correction of a `!`
  question it means the part should be left out.
- **` = `** at the end adds a note, shown after a miss. Only add one when the topic's rule doesn't already explain it.
- At most 170 letters for a sentence and 90 for a choice.

### What makes a question good

1. **Only one choice can be right.** This is the mistake models make most. Read every wrong choice in the sentence and ask
   if any native speaker, British or American, would say it in any situation. "We ___ dinner" accepts "had" and "have";
   "We ___ dinner last Friday" doesn't. Add a time, a reason or a second sentence until only one is left.
2. **Wrong choices are mistakes learners really make**, not nonsense. Think of what a direct translation produces.
3. **It tests the topic** it is under, not a rare word in the sentence.
4. **Easy to hard inside a topic.** The app starts at the top of the list for somebody new to the topic and takes level
   tests from the bottom. Harder means: longer and more natural sentences, the clue further from the gap, exceptions of the
   rule, two rules that meet. It doesn't mean obscure vocabulary.
5. **Never ask the same thing twice** with another name in it. A different verb, tense, clue or trap is a new question.
6. Mix the kinds: about half gaps, the rest split between `?` and `!`.
7. No names of real people, no violence, sex, religion or politics.

Aim for at least 20 questions in a topic. The app never repeats one while a new one is left, so more questions mean more
practice.

### New topics

`id | title | rule | right example | wrong example` in `path/topics.txt`. The hundreds digit of the id is the level. Take the
next free number. **Never renumber or reuse an id:** the learner's progress is stored under it. The rule is at most two
or three short sentences in plain English, because it is read right after a mistake. Give a new topic at least 15 questions.
The two examples should be the same sentence with one mistake: the Rules page then shows them as one corrected sentence (up to
four words struck out and written in). If more differs, it shows both.

### Changing or removing questions

Fixing the wording makes it a new question for the learner; that is fine. Delete lines freely. Moving a question up or down
in its topic changes its difficulty and nothing else.

## Checking with a second model

```
python3 tools/content.py blind 301 302 > questions.txt     # or without numbers for all topics
```

Give `questions.txt` to a model that didn't write the questions, with this instruction:

> You are a strict English examiner. Solve every question. Answer with one line per question: its number, then the letter.
> If more than one choice is correct in standard British or American English, or none is, add the word AMBIGUOUS and the
> other letters after it. Example: `301-4 B` or `301-7 A AMBIGUOUS C`.

Save the answers and run:

```
python3 tools/content.py compare answers.txt
```

It lists every question where that model disagrees or sees two right choices. Look at each: either the question is
ambiguous (rewrite it) or the model is wrong (leave it). When this course was written, about 1 question in 35 needed a fix.

## Phrases

`idioms.txt` and `phrasal_verbs.txt`. Only phrases people say today. The meaning is one plain line that doesn't repeat the
phrase. Use the phrase in the example the way it is listed where you can: then the app can also ask it as a gap. The example
must make the meaning clear.

## Words

The 128,000 dictionary entries and the levels of the words come from `tools/build_english_db.py`; see the README. To teach
one more word, or a better meaning for one, add a line to `words.txt`. Give it two or more sentences that contain the word
exactly as written and that make sense only with this meaning.

Only nouns, verbs, adjectives and adverbs are asked in the word quizzes. Small grammar words such as "and" or "under" go
into the dictionary only, because a question on their meaning has several right answers. Test those in a topic instead.

`senses.tsv` lists, for every word the course teaches, the WordNet meaning and sentences that a model checked against that
meaning (`word`, meaning id, sentences, separated by tabs). Delete a line to stop teaching a word. Words with several
meanings that couldn't be checked were left out on purpose: no question is better than a wrong one. After changing this
file, run `build_english_db.py`.
