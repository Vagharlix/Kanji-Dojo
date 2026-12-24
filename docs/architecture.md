# Architecture

## Modules

| Folder | Role |
| --- | --- |
| `core/` | Almost the whole app: logic, database, screens. `commonMain` is shared, `androidMain`, `jvmMain` (desktop) and `iosMain` hold what depends on the system. |
| `app/` | Android shell: activity, notifications, signing, build types and flavors. |
| `desktopApp/` | Desktop shell, used to try the app without a phone. Not published. |
| `buildSrc/` | Version of the app and download of its data files. |
| `iosApp/`, `mediaGenerator/`, the `googlePlay` flavor | Inherited and unused. Their removal is [decided](decisions/2026-12-23-android-only.md). |
| `fastlane/` | Store texts and images. |

Users install the `fdroidOptimized` variant: `fdroid` has no Google service, and `optimized` is a minified build that installs next to the original app.

## Map of `core`

Paths are relative to `core/src/commonMain/kotlin/ua/syt0r/kanji`.

| Package | Role |
| --- | --- |
| `core/srs` | Which cards to study, in which order, and when they come back |
| `core/srs/fsrs` | FSRS-7: memory model, intervals, steps, optimizer, replay of the history |
| `core/srs/rwkv` | RWKV: model files, inputs, states, predictions |
| `core/user_data` | Database of the learner, migrations, settings |
| `core/app_data` | Read-only dictionary database |
| `core/backup`, `core/sync` | Backup files and synchronization |
| `presentation/screen` | One folder per screen: contract, view model, interface, Koin module |
| `presentation/screen/main/screen/practice_common` | `PracticeQueue`, the running session shared by letters and vocabulary |
| `di`, `core/CoreModule.kt`, `core/srs/SrsDI.kt` | Koin definitions |

Tables are in `core/src/commonMain/sqldelight_user_data`, interface text in `core/src/commonMain/composeResources`.

## From an answer to the next card

1. `LetterSrsManager` and `VocabSrsManager` give each deck its new, due and done cards. `StudyRules` decides, from the saved dates or from the predictions of RWKV-Instant.
2. A screen starts a session. `PracticeQueue` asks `SrsScheduler.answers` for the four possible results of the current card, and shows their intervals on the buttons.
3. The chosen result is saved in `fsrs_card`, then the answer in `review_history`. Delays start at the moment of the answer.
4. `SessionRules` picks the next card: learning cards whose delay is over, then new cards and reviews, then learning cards whose delay ends soon.

FSRS-7 updates the memory state of a card on every answer, in every mode. RWKV reads the review history in the background and keeps its own states in a cache, which can always be rebuilt. While it isn't ready, it answers `null` and FSRS-7 decides.

## Changing the database

The database of the learner is at version 15.

1. Add `core/src/commonMain/sqldelight_user_data/migrations/<current version>.sqm`. It starts with `PRAGMA user_version = <new version>;`.
2. Apply the same change to `UserData.sq`, and update the version on its first line. A new database is created from this file, without the migrations.
3. If the data must be recalculated, add a `UserDataDatabaseMigrationAfter<version>` and register it in `UserDataDatabaseMigrationProvider`.
4. Check a new database and an upgrade.

## Settings

Settings are properties of `AppPreferences` and `PracticePreferences`, each with its key and default value in one place. `PreferencesBackupManager` exports the ones that belong to backups. Only settings that were changed are exported: when a backup has no value for a setting, the device keeps its own. The FSRS parameters are the exception, because the cards were calculated with them: a backup without parameters restores the default ones.

## Continuous integration

`.github/workflows/ci.yml` runs on pull requests to `dev` and on `dev`, with three parallel jobs:

- **Tests**: unit tests and desktop build.
- **APK**: the `fdroidOptimized` APK, attached to the run for 30 days.
- **SonarQube analysis**: with a token that lasts 30 minutes, so no secret is stored. Skipped for pull requests from forks.

`.github/workflows/issue-template.yml` closes a new issue when a section of the template is missing or empty, except for the owner and collaborators. Its script is tested when it changes.

`dependabot.yml` asks for grouped updates once a month, into `dev`. GitHub reads that file, the issue templates and the displayed README on `main`: a change to them has no effect before the next release.

There is no release workflow yet. It comes with version 3.0.0.

## Known pitfalls

- **RWKV tests can pass without running.** They need model files that can't be distributed. Without `KANJI_DOJO_RWKV_DIR` they print `Skipped: no RWKV…` and count as passed, on GitHub too.
- **Gradle doesn't see that variable change.** Add `--rerun` after setting it, otherwise the previous result is reused.
- **The first build needs the network.** `PrepareAssetsTask` downloads the dictionary and the voices into `composeResources/files`. Git ignores them.
- **The optimized build is minified.** Code found only by its name, such as a class loaded by reflection, can work in a debug build and fail in the installed app. It needs a rule in `app/proguard-rules.pro`.
- **An answer is saved in two transactions**, the card then the history. If the app is killed in between, the card has moved but the answer is missing from the statistics.
- **A backup can't go back to an older version.** Restoring refuses a database newer than the app.
- **Short intervals can repeat a card in a loop.** See [the analysis](history/2026-11-12-repeated-cards.md) before changing steps, same-day intervals or the learn ahead limit.
- **All builds share a public test key.** An APK signed with another key can't update the installed one: it takes a backup, an uninstall and a restore.
