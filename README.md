# Fluency

A standalone, fully offline Android app for learning and improving English. No account, no network,
no cloud sync: the dictionary, lessons and progress all live on the phone.

<table>
  <tr>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/today.webp" width="220" alt="Today screen with daily goal ring, next lesson button, week strip, review card, and word of the day">
      <br>
      <sub><b>Today:</b> daily goal ring, next lesson, week strip, words due for review and word of the day.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/practice.webp" width="220" alt="Practice screen with tiles for word quiz, grammar, speaking, listen and spell, sentence builder, and confusing words">
      <br>
      <sub><b>Practice:</b> pick a skill for a short round: word quiz, grammar, speaking, listening, sentence building and more.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/words.webp" width="220" alt="Words screen with offline search bar, filter chips, stage counts, and list of learned words">
      <br>
      <sub><b>Words:</b> offline search over 120,000+ words, plus your learned words, saved words, idioms and phrasal verbs.</sub>
    </td>
    <td align="center" valign="top" width="25%">
      <img src="design/screenshots/progress.webp" width="220" alt="Progress screen with streak and XP cards, weekly bar chart, and 16-week activity grid">
      <br>
      <sub><b>Progress:</b> streaks, total XP, words learned, weekly XP bars and a 16-week activity grid.</sub>
    </td>
  </tr>
</table>

<p><sub>Screenshots come from the Android emulator and show made-up data.</sub></p>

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

- **Today** — daily goal, word of the day, week strip and a five-minute daily lesson
- **Practice** — word quiz, grammar, confusing words, idioms, phrasal verbs, listen & spell,
  sentence builder and speaking
- **Words** — offline search over 120,000+ words, senses, pronunciations, example sentences,
  "my words" and saved words
- **Progress** — streaks, XP, weekly and 16-week activity, vocabulary stages, accuracy by skill
- Daily reminder (local alarm + notification), adjustable level/goal/voice, haptics

<table>
  <tr>
    <td align="center" valign="top" width="50%">
      <img src="design/screenshots/quiz.webp" width="240" alt="Word quiz screen showing the word bug with four meaning choices and correct answer feedback">
      <br>
      <sub><b>Word quiz:</b> pick the meaning of a word, hear it spoken, and get instant feedback.</sub>
    </td>
    <td align="center" valign="top" width="50%">
      <img src="design/screenshots/grammar.webp" width="240" alt="Grammar exercise screen with a sentence choice, correct answer highlight, and short rule explanation">
      <br>
      <sub><b>Grammar:</b> pick the right form in a sentence and read a short explanation right away.</sub>
    </td>
  </tr>
  <tr>
    <td align="center" valign="top" width="50%">
      <img src="design/screenshots/word.webp" width="240" alt="Word entry screen for resilient with IPA pronunciation, audio buttons, meanings, synonyms, and example sentences">
      <br>
      <sub><b>Word entry:</b> pronunciation, normal and slow audio, meanings, synonyms, example sentences and bookmarking.</sub>
    </td>
    <td align="center" valign="top" width="50%">
      <img src="design/screenshots/skills.webp" width="240" alt="Progress screen scrolled down to show the 16-week grid, vocabulary stage bar, and accuracy by skill bars">
      <br>
      <sub><b>Vocabulary &amp; skills:</b> how many words are at each stage and your accuracy in each skill.</sub>
    </td>
  </tr>
</table>

The 34 MB read-only dictionary (`app/src/main/assets/english.db`) is copied into app-private
storage on first launch. `tools/` holds the offline database generator and its hand-written content;
the upstream WordNet/CMUdict/Tatoeba corpora are downloaded by the script and are **not** checked
in.

## Architecture

```
Android app ──► local SQLite dictionary + progress database
                 └─ platform TTS / speech recognition (on device)
```

- Kotlin, Jetpack Compose.
- No backend, no Firebase, no HTTP client.
- Progress is local; uninstalling the app removes it.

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

## Rebuilding the dictionary

Only needed if you change the bundled content:

```bash
python3 -I tools/build_english_db.py <data-dir> [app/src/main/assets/english.db]
```

The script's docstring lists the corpora it expects in `<data-dir>` (WordNet, CMUdict, Tatoeba, WordNet 3.0 via NLTK).

## Configuration

There is none. No server URL, no API key, no build-time secret.

App name and icon live in `app/src/main/res/values/strings.xml` and `app/src/main/res/mipmap-*`.
Change them if you distribute your build, so people do not confuse it with mine.

## Data ownership

- **You own your data.** Progress lives only on your device.
- Uninstalling the app deletes it. There is no cloud backup; the app has no export.
- Nothing is sent anywhere. Speech uses the platform recogniser, which may process audio according
  to your device's own settings — Fluency never uploads anything itself.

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
