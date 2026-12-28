# Fluency

A standalone, fully offline Android app for learning and improving English. No account, no network,
no cloud sync: the dictionary, lessons and progress all live on the phone.

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/today.webp" width="220" alt="Today screen with the daily goal and a ladder of levels from A1 to C2, the current one open with a square per topic and a button for the next step">
      <br>
      <sub><b>Today:</b> the ladder from A1 to C2, the topics of your level and the one next step.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/grammar.webp" width="220" alt="A missed grammar question with the right answer, the rule, and a right and a wrong example">
      <br>
      <sub><b>Try first:</b> after a mistake you see the rule, then new questions on it.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/covered.webp" width="220" alt="Covered screen with one small square for every question and word, green when right, red when wrong">
      <br>
      <sub><b>Covered:</b> a square for every question, word, phrase and sentence, and how the last answer went.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/progress.webp" width="220" alt="Progress screen with streak and XP cards, a level from A1 to C2 for every skill, and level test results">
      <br>
      <sub><b>Progress:</b> your level in each skill and how it moved, level tests, streaks and activity.</sub>
    </td>
  </tr>
</table>

<p><sub>Screenshots come from a simulator and show made-up data.</sub></p>

> [!IMPORTANT]
> **This is a self-hosted template, not a hosted service.**
>
> I built Fluency for my own use and publish the source so you can run your own copy.
>
> - There is **no public instance**, no sign-up, and no account you can use.
> - I **do not provide** credentials, API keys, or access to anything of mine.
> - Prebuilt APKs may be published under [Releases](https://github.com/muthhukumar/fluency/releases), signed with my key and provided as-is. You can also build the app yourself.
> - It is provided **as-is**: no uptime, support, or update guarantee.
>
> Fluency is fully offline, so there is nothing to connect. Build it, install it, use it.

**Status:** personal project. Android only. No network code, no accounts, no analytics.

## What's inside

- **A path from A1 to C2** — 88 topics with 1,837 questions. For every level:
  1. **Check:** one question per topic finds what you don't know.
  2. **Lessons** close those gaps. You try first; after a mistake you see the rule, then new questions
     on it. A gap counts as closed for good only after a right answer on a later day.
  3. **Test:** 85% on questions you have never seen opens the next level. You can open any level yourself.
- **Rules** — all 88 rules to read, a page for each level, each with a mistake corrected. Opens from Practice.
- **Practice** — word quiz, type the word, grammar, confusing words, idioms, phrasal verbs, listen & spell,
  dictation, similar sounds, sentence builder, speaking, and recording yourself next to the phone's voice.
  A question is not repeated while a new one is left, and rounds follow your level in that skill.
- **Covered** — everything the app can ask, one square each: seen, right or wrong
- **Words** — offline search over 120,000+ words that forgives misspellings, meanings, pronunciations and
  examples. Any word can be added to your reviews. Words you get wrong come back; words you know don't.
- **Look up in Fluency** — in the text selection menu of other apps
- **Progress** — level per skill and its change, level tests, streaks, XP, weekly and 16-week activity
- Automatic backups on the phone, backup to a file and back, American, British or Indian accent, daily reminder, haptics

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/rules.webp" width="220" alt="Rules page for level A1, each rule with a sentence whose mistake is struck out and corrected">
      <br>
      <sub><b>Rules:</b> all 88 to read, each with a corrected mistake.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/practice.webp" width="220" alt="Practice screen with the rules on top and tiles for word quiz, type the word, grammar, confusing words, listen and spell, dictation and more">
      <br>
      <sub><b>Practice:</b> twelve kinds of short rounds.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/words.webp" width="220" alt="Words screen with offline search bar, filter chips, stage counts, and the words in review">
      <br>
      <sub><b>Words:</b> search, words in review, saved words, idioms and phrasal verbs.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/word.webp" width="220" alt="Word entry screen for resilient with pronunciation, audio buttons, meanings and synonyms">
      <br>
      <sub><b>Word entry:</b> pronunciation, normal and slow audio, meanings, synonyms and examples.</sub>
    </td>
  </tr>
</table>

The 34 MB read-only dictionary (`app/src/main/assets/english.db`) is copied into app-private
storage on first launch. `tools/` holds the course content as text files and the scripts that put it into
the dictionary. The upstream WordNet/CMUdict/Tatoeba corpora are **not** checked in.

## Architecture

```
Android app ──► local SQLite dictionary + progress database
                 └─ platform TTS / speech recognition (on device)
```

- Kotlin, Jetpack Compose.
- No backend, no Firebase, no HTTP client.
- Progress is local. See [Data ownership](#data-ownership) for backups.

## Requirements

| | Required | Notes |
|---|---|---|
| JDK | 25 | Bundled with Android Studio (JBR 25) |
| Android Studio | Latest stable | Or the command-line SDK |
| Android device | 8.0+ (`minSdk` 26) | `targetSdk` 36 |
| Gradle | 9.9.1 | Wrapper included |
| Device storage | ~50 MB | Dictionary plus app |

## Build and install

```bash
git clone https://github.com/muthhukumar/fluency.git
cd fluency

# Recommended: change app/build.gradle.kts
#   applicationId = "com.muthukumar.fluency"
# to something you own.

./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release build, signed with **your** key — create a git-ignored `keystore.properties`:

```properties
storeFile=your-release.keystore
storePassword=…
keyAlias=…
keyPassword=…
```

then `./gradlew assembleRelease`.

If you keep the original `applicationId` and a build signed with a different key is already
installed, Android refuses the update (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`). Uninstall the old app
or change the `applicationId`.

## Adding or changing content

Questions, topics, idioms, phrasal verbs and extra words are plain text files in `tools/content/`.
[HOW_TO_ADD_CONTENT.md](tools/content/HOW_TO_ADD_CONTENT.md) explains the format and what makes a good question, for
people and for language models.

```bash
python3 tools/content.py count    # what is there, per topic and level
python3 tools/content.py check    # find mistakes
python3 tools/content.py apply    # put it into app/src/main/assets/english.db
```

Only a new dictionary, word list or sentence pool needs the full build. Download the corpora listed at the top of the
script into `<data-dir>` first (WordNet, CMUdict, Tatoeba, word frequencies, WordNet 3.0 via NLTK):

```bash
python3 tools/build_english_db.py <data-dir>
```

Both keep the numbers of everything that was there before, because progress is stored under them.

## Configuration

There is none. No server URL, no API key, no build-time secret.

App name and icon live in `app/src/main/res/values/strings.xml` and `app/src/main/res/mipmap-*`.
Change them if you distribute your build, so people do not confuse it with mine.

## Data ownership

- **You own your data.** Progress lives on your device. Uninstalling the app deletes it, but not its backups.
- **Automatic backups** (Android 10 and later, on by default): when you put the app away, everything you did goes to a new
  file in `Download/Fluency`. The last 7 days you practised are kept, and a copy is made before a reset or before you load
  a backup. **Settings** says when the last one was made and what is in it, or why it didn't work.
- **Settings › Save a backup** writes every answer, your path, reviews and saved words to a file you choose.
  **Load a backup** brings them back, also on another phone.
- Android's own backup is on (`allowBackup`), so Android may keep a copy in your Google account if you use it.
- Fluency never uploads anything itself. Speech uses the platform recogniser, which may process audio
  according to your device's own settings. Recordings of yourself stay on the phone.

## Troubleshooting

| Symptom | Cause | Fix |
|---|---|---|
| `INSTALL_FAILED_UPDATE_INCOMPATIBLE` | Same app ID, different signing key | Uninstall the old app or change `applicationId` |
| No sound for "Listen & spell" | Missing TTS voice | Install an English TTS voice in system settings |
| Speech recognition does nothing | No offline recogniser | Install one, or skip the speaking exercise |
| Gradle sync fails | Wrong JDK selected | Android Studio → Settings → Build Tools → Gradle → Gradle JDK → 25 |
| App opens but the dictionary is empty | Corrupt first-launch copy | Clear app data and relaunch |

## License

MIT. See [LICENSE](LICENSE). Bundled third-party assets and their licenses are listed in
[NOTICE](NOTICE).

The license covers the code and the generated content database. Third-party corpora keep their own
licences; see `tools/` before redistributing a rebuilt database. If you publish your own build,
please use a different app name and icon so users do not confuse it with mine.

## Security

This is a personal project published as open source. There is no server and no secret to protect.
If you find a security problem in the code, please report it privately with GitHub's
[private vulnerability reporting](../../security/advisories/new) rather than in a public issue.

## Contributing

This is a personal project published as open source. **I am not accepting pull requests or feature
requests**, and issues are not monitored. Fork it and make it your own. That is what it is for.
