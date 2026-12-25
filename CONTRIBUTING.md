# Contributing to Kanji Dojo

## Before you start

- Open an issue before a large change and wait for the owner's agreement. The owner may decline a change that does not fit the project.
- Keep each pull request to one outcome.
- [AGENTS.md](AGENTS.md) holds the working rules, [docs/architecture.md](docs/architecture.md) maps the code.

## Set up a checkout

You need JDK 17 and, for the Android app, the Android SDK with platform 37.1. Point to the SDK with `ANDROID_HOME` or with `sdk.dir` in `local.properties`, which git ignores.

The first build downloads the dictionary database and the voices, about once per version of these files.

```bash
./gradlew :desktopApp:run
```

The desktop app keeps its data in `~/.local/share/kanji-dojo` on Linux. Close it and delete that folder to start from nothing.

## Run the checks

These are the commands CI runs.

Unit tests and desktop build:

```bash
./gradlew :core:jvmTest :desktopApp:assemble
```

APK, in `app/build/outputs/apk/release/`:

```bash
./gradlew :app:assembleRelease
```

It is signed with the debug key of your computer, so it can't update an app installed from GitHub.

One test class:

```bash
./gradlew :core:jvmTest --tests StudyRulesTest
```

Some tests compare RWKV with reference results, and are skipped without files that can't be distributed. [The jvmTest README](core/src/jvmTest/README.md) explains how to run them.

Tests of the bot that closes incomplete issues, with Node.js 22 or newer:

```bash
node --test .github/scripts/*.test.mjs
```

CI also runs a SonarQube analysis of every pull request opened from this repository.

## Update a dependency

Gradle refuses a file whose checksum isn't in `gradle/verification-metadata.xml`, so that a tampered library can't reach the signed APK. After changing a version, delete that file and write it again:

```bash
./gradlew --refresh-dependencies --write-verification-metadata sha256 :core:jvmTest :desktopApp:assemble :app:assembleRelease :app:assembleDebug sonar -Dsonar.scanner.internal.dumpToFile=/dev/null
```

CI downloads everything again and compares. Checksums are written for Linux: on another system, Gradle asks for a few more.

## Pull requests

- Branch from `dev` and target `dev`. GitHub proposes `main` by default: change it.
- Use a conventional title (`feat`, `fix`, `chore`, `docs`, `ci`, `style`, `refactor`, `test`, `perf`).
- Fill in [the template](.github/PULL_REQUEST_TEMPLATE.md), with each command you ran and its result. Say what you did not check.
- Add screenshots of visible changes.
- Update the documentation the change affects, and [docs/releases/unreleased.md](docs/releases/unreleased.md) when users can see the change.
- The APK of each pull request is attached to its CI run, for people signed in to GitHub. It updates the installed app: make a backup first. The APK of a fork has a throwaway key and can't update it.

## Reporting bugs

Open an issue and fill in every section of the template. An issue with a missing or empty section is closed automatically: open a new one with every section filled in. Never include a backup file, a token or an email address.
