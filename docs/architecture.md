# Architecture

## Modules

| Folder | Role |
| --- | --- |
| `core/` | Almost the whole app: logic, database, screens. `commonMain` is shared, `androidMain` and `jvmMain` (desktop) hold what depends on the system, and `javaMain` the Java code common to Android and the desktop. |
| `app/` | Android shell: activity, identity, build types. |
| `desktopApp/` | Desktop shell, used to try the app without a phone. Not published. |
| `buildSrc/` | Version of the app and download of its data files. |
| `fastlane/` | Store texts and images. |

Users install the `release` build, which is minified. A `debug` build installs next to it, as a separate app.

## Map of `core`

Paths are relative to `core/src/commonMain/kotlin/ua/syt0r/kanji`.

| Package | Role |
| --- | --- |
| `core/srs` | Which cards to study, in which order, and when they come back |
| `core/srs/fsrs` | FSRS-7: memory model, intervals, steps, optimizer, replay of the history |
| `core/srs/rwkv` | RWKV: model files, inputs, states, predictions |
| `core/user_data` | Database of the learner, migrations, settings |
| `core/app_data` | Read-only dictionary database |
| `core/backup` | Backup files |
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
4. Run `ProgressSafetyTest`: it upgrades a database of the original app, and compares its tables with a new one.

A migration never reads interface text. It names the message to show, and the dialog reads it: an error in the interface must not stop the conversion of the database.

## Settings

Settings are properties of `AppPreferences` and `PracticePreferences`, each with its key and default value in one place. `PreferencesBackupManager` exports the ones that belong to backups. Only settings that were changed are exported: when a backup has no value for a setting, the device keeps its own. The FSRS parameters are the exception, because the cards were calculated with them: a backup without parameters restores the default ones.

## Backups

The user makes a backup file from the settings: the database, the settings that changed, and the version of the database.

Restoring reads the whole archive first, then writes the database next to the current one and replaces it at once. The settings only change after it. A damaged file therefore changes nothing.

Android also makes automatic copies, set in `app/src/main/res/xml/backup_rules.xml`. The cloud copy holds the learner's database alone: the dictionary is over Google's limit of 25 MB, and the settings file says whether the daily reminder is on, which is tied to one phone. After such a restore, custom FSRS parameters must be set again. A direct transfer between two phones copies everything.

## Network

The app makes no request itself and doesn't have the `INTERNET` permission. Links open in the browser. The addresses of this repository and of the original app are in `ProjectLinks`.

## Continuous integration

`.github/workflows/ci.yml` runs on pull requests to `dev` and on `dev`, with three parallel jobs:

- **Tests**: unit tests and desktop build.
- **APK**: the `release` APK, attached to the run for 30 days. `apk.yml` builds and signs it, for CI and for releases.
- **SonarQube analysis**: with a token that lasts 30 minutes, so no secret is stored. Skipped for pull requests from forks.

`.github/workflows/issue-template.yml` closes a new issue when a section of the template is missing or empty, except for the owner and collaborators. Its script is tested when it changes.

`dependabot.yml` asks for grouped updates once a month, into `dev`. GitHub reads that file, the issue templates and the displayed README on `main`: a change to them has no effect before the next release.

## Releases

`release.yml` starts when a file `docs/releases/X.Y.Z.md` arrives on `dev`:

1. **Read the version** from `AppVersion.kt`. Nothing happens when its tag exists. Without notes for that version, the workflow fails.
2. **APK**: the same build as in CI. It fails without the signing key.
3. **Publish** creates the tag and the GitHub release, with the notes, the installation text of `.github/release-install.md`, the APK and `THIRD_PARTY_NOTICES.md`.
4. **Move main to the released commit** is a fast-forward, never forced. It can be run again alone.

A step that fails stops the next ones, so `main` never holds a version that isn't published.

The signing key is in two repository secrets, `ANDROID_KEYSTORE_BASE64` and `ANDROID_KEYSTORE_PASSWORD`. Only the signing step reads them, after Gradle has finished. The owner keeps the key file: without it, no installed app can be updated. It was made with:

```bash
openssl req -x509 -newkey rsa:4096 -sha256 -days 10000 -noenc -subj "/CN=Kanji Dojo FSRS" -keyout - -out - | openssl pkcs12 -export -name kanji-dojo -out kanji-dojo.keystore
```

The version code follows from the version: 3.1.2 gives 30102.

## Known pitfalls

- **Six RWKV tests are skipped on GitHub.** They need model files that can't be distributed, and run when `KANJI_DOJO_RWKV_DIR` is set. The others use a model with random weights.
- **Gradle doesn't see that variable change.** Add `--rerun` after setting it, otherwise the previous result is reused.
- **The first build needs the network.** `PrepareAssetsTask` downloads the dictionary and the voices into `composeResources/files`. Git ignores them.
- **The release build is minified.** Code found only by its name, such as a class loaded by reflection, can work in a debug build and fail in the installed app. It needs a rule in `app/proguard-rules.pro`. A library too old for the Android Gradle plugin can crash the same way, and the CI builds the APK without starting it: after updating either, start the release APK on a phone or an emulator.
- **The launcher activity must keep its name**, `FdroidMainActivity`. The shortcut on the home screen points to it, and disappears with an update that renames it.
- **An answer is saved in two transactions**, the card then the history. If the app is killed in between, the card has moved but the answer is missing from the statistics.
- **A backup can't go back to an older version.** Restoring refuses a database newer than the app.
- **Short intervals can repeat a card in a loop.** See [the analysis](history/2026-11-12-repeated-cards.md) before changing steps, same-day intervals or the learn ahead limit.
- **An APK only updates an app signed with the same key.** Local builds, and pull requests from forks or Dependabot, have a throwaway key. Android refuses to install them over the published app.
- **An APK from a pull request updates the published app.** When it changes the database, going back to the published version takes an uninstall and a restore: make a backup first.
