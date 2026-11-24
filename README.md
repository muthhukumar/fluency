# Fluency

A standalone, fully offline Android app for learning and improving English — ported from the
English module of Sefira, keeping its design, lessons and data. No account, no network, no cloud
sync: the dictionary, lessons and progress all live on the phone.

## What's inside

- **Today** — daily goal, word of the day, week strip and a five-minute daily lesson
- **Practice** — word quiz, grammar, confusing words, idioms, phrasal verbs, listen & spell,
  sentence builder and speaking
- **Words** — offline search over 120,000+ words, senses, pronunciations, example sentences,
  "my words" and saved words
- **Progress** — streaks, XP, weekly and 16-week activity, vocabulary stages, accuracy by skill
- Daily reminder (local alarm + notification), adjustable level/goal/voice, haptics

The 34 MB read-only dictionary (`app/src/main/assets/english.db`) is copied into app-private
storage on first launch. `tools/` holds the offline DB generator and its hand-written content
(the upstream WordNet/CMUdict/Tatoeba corpora are downloaded by the script, not checked in).

Build setup comes from the shared Android app template: version bumping, release signing from
`keystore.properties`, a GitHub Actions release workflow and Parcel support.

## Build and test

```bash
make install          # debug build on a connected device/emulator
make test             # unit tests
make apk              # debug APK
make release          # signed release APK (bumps version.properties)
```

`make emu` boots the shared emulator. Publishing is via the release workflow / `publish-apk` skill.

## Layout

```
app/src/main/kotlin/com/muthukumar/fluency/
  EnglishRoot.kt        app shell: tabs, navigation stack, onboarding, lesson dispatch
  data/                 content DB, progress DB, settings and repository
  domain/               lesson builder, Leitner SRS, text helpers
  design/               the Sefira palette, theme and typography (kept from the original)
  speech/               platform TTS + speech recognition
  reminder/             daily alarm, notification and boot receiver
  ui/                   screens, session runner and shared components
tools/                  DB generator + content JSON
```
