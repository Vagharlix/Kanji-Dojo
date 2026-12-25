# AGENTS.md

These instructions apply to the entire repository.

Kanji Dojo is an app to learn to read and write Japanese characters and words with spaced repetition: Kotlin Multiplatform, Compose Multiplatform, SQLDelight and Koin. Android is the only published platform; the desktop version is kept to try the app without a phone. The owner decides, reviews and merges.

## Working agreement

- Never edit `README.md` (the repository root README) unless the owner explicitly asks for that change. Describe user-visible changes in the release notes or `docs/` instead.
- Deliver every change through a draft pull request into `dev`, from a dedicated `claude/*` branch created from an up-to-date `origin/dev`, never from `main`. Do not stop at a local commit or branch.
- Never push directly to `dev` or `main`, never force-push them, never rewrite their history, and never open a pull request against `main`. `main` always holds the code of the last published version, and only the release workflow moves it.
- Merge only when the owner explicitly says so ("fusionne"), and only once the merge gate below is met.
- Keep each pull request to one coherent outcome that can be reviewed alone. When a piece of work needs several, each one says in which order to merge them.
- Commit in small, coherent units with conventional messages (`feat`, `fix`, `chore`, `docs`, `ci`, `style`, `refactor`, `test`, `perf`). When practical, commit a failing test, then its implementation.
- Prefer the smallest change that satisfies the request and fits the existing architecture. Do not mix in refactors, renames, formatting or dependency updates.
- Prefer a maintained library over custom code for standard functionality; check the existing dependencies first.
- Deduplicate when two places genuinely need the same behavior; do not introduce a framework for a one-off.
- Read [docs/architecture.md](docs/architecture.md), including its [known pitfalls](docs/architecture.md#known-pitfalls), before changing an unfamiliar area.
- Propose a large behavior or architecture change to the owner and wait for approval. Record the decision in `docs/decisions/`, one dated file with the options rejected; do not reopen one without new evidence.
- Update the documentation a change affects in the same pull request, and `docs/releases/unreleased.md` for a user-visible change.
- Never commit secrets: signing keys and tokens live only in the repository's GitHub secrets.
- Never write the owner's name or other personal details (email address, real names) anywhere: files, comments, test data, commits, issues, pull requests, release notes. Say "the owner"; in tests use neutral placeholders (`Zoé`, `player@example.com`). Before pushing, check the diff and the pull request text, and never quote the name in a command.
- Never name another project as a source of inspiration: describe a rule by what it brings. Code adapted from a project is credited in `THIRD_PARTY_NOTICES.md`, with its license, and nowhere else.
- Never write an AI model identifier in commits, pull requests, code or documentation.
- Languages: reply to the owner in French. New or rewritten code comments are in French; do not translate the others for its own sake. The interface, documentation, templates and release notes are in English. New interface text goes to `composeResources/values/strings.xml` and `values-ja/strings.xml`, always both. Older text is still in `EnglishStrings.kt` and `JapaneseStrings.kt`.

## Scope, tests, and guards

- Implement the requested behavior, not hypothetical adjacent needs. Before building a feature, check whether an existing one already achieves it; if so, explain how to use it.
- Do not add speculative abstractions, fallbacks, validation, limits or guards. A guard answers a requirement, a reproducible failure or a documented invariant.
- Do not add broad test coverage by default. Add a focused regression test when behavior changes, without duplicating a suite that already covers it. The READMEs of [commonTest](core/src/commonTest/README.md) and [jvmTest](core/src/jvmTest/README.md) say what each test proves.
- Never skip, disable or quarantine a test to get a green run. Lengthen a timeout that is too short.
- There are no end-to-end tests. If one is added, it finds elements by test tag or semantic role, never by interface text, and is written before its implementation.

## The learner's progress

Decks, review history and card states are the only things that can't be downloaded again. Losing them is the worst bug this app can have.

- The review history is never rewritten nor deleted by a feature. Card states can be recalculated from it, not the other way round.
- Never edit a migration that reached `dev`: add the next one. [docs/architecture.md](docs/architecture.md#changing-the-database) lists the steps.
- Every new setting says whether it is part of backups. A backup made by an older version must still be restorable.
- Changing parameters or the scheduler keeps the due dates, unless the user asks to recalculate them.
- Keep changes that depend on each other in one `writeTransaction`, and compute everything before writing.

## Scheduling

- FSRS-7 follows every answer in every mode, so that switching never loses anything. RWKV answers `null` when it can't predict, and the caller then uses FSRS-7; never hide due cards because a model failed.
- Whether a card can be studied is decided in `StudyRules` and `SrsDueRules`, the order of a session in `SessionRules`. Screens ask them; they never compare dates themselves.
- Learning days start at the time set by the user: use `StudyCalendar`, never midnight.
- The RWKV model files must never be committed, bundled in the app, uploaded as an artifact or quoted in a test. The user imports them ([decision](docs/decisions/2026-12-23-rwkv-files-stay-out.md)).

## Accessibility

- A change to colour, contrast, focus, keyboard navigation, semantics, motion or font size carries the `accessibility` label, with screenshots in light and dark themes, on phone and desktop widths when both change.

## Validation

Run the narrowest checks that exercise the change; [CONTRIBUTING.md](CONTRIBUTING.md) lists the commands.

- Documentation only: rendered Markdown, links and final diff.
- Code in `core`: its unit tests and the desktop build. Code in `app`, resources or dependencies: the `release` APK, which is minified and is the one users install.
- Scheduler: the `verify-scheduler` skill. The tests that need the released RWKV models are skipped without their files; say so.
- Database: a fresh database and an upgrade from the previous version.
- Screens: the desktop app, with screenshots in the pull request. Say that a phone was not used.

Do not claim a check that was not run. Report each command and its exact outcome in the pull request, and each relevant check that did not run with the reason.

## Diagnostics

- Keep what diagnoses the scheduler current: the status shown in *Settings → Scheduler*, the *Measure* report and the calibration chart.
- Never put tokens, secrets, email addresses or the learner's data in a log, an error message or a request to a third party.

## Performance

- Measure before and after a change that may affect speed, on representative data and the production path, with several samples on the same machine. Fix a measured regression before merging. Do not claim a gain from a single run.
- State the setup and its limits in the pull request. A computer says little about a phone.

## Reviewable pull requests

Before opening:

- Simplify the complete diff (`/simplify`), run `git diff --check`, reread the whole diff against `dev`, and run `/code-review`.
- Remove accidental generated files, debug logs and unrelated edits.
- Use a conventional title and a body following `.github/PULL_REQUEST_TEMPLATE.md`. Add screenshots for a visible change and name the generated files that changed.

Before merging:

- CI is green on the exact head commit, and the merge state is clean.
- Every substantive review finding is fixed and every thread resolved.
- SonarQube Cloud, queried directly for the pull request, reports 0 issues, 0 security hotspots and 0% duplication on new code. A green quality gate is not enough.
- Run the gate again after every commit, documentation included. Squash-merge with a neutral title and message, then start again from an up-to-date `dev`.
- After the merge nothing stays open: the branch is deleted, and a pull request whose content arrived through another one is closed with a comment naming it.
- Summarize for the owner, in French, what changes, what was checked and what was not, then ask.

## Releases

- Merging `docs/releases/X.Y.Z.md` into `dev` publishes that version. The `release` skill lists the steps.
- One line per change that a user can see, under `### Added`, `### Changed`, `### Removed` or `### Fixed`, without technical detail. Never edit the notes of a published version to describe something new.
- Never change the `applicationId` nor the signing key: installed apps could no longer be updated ([decision](docs/decisions/2026-12-24-own-identity-and-key.md)).
- Afterwards, check that `main` and the tag are on the same commit, and that the release has all its files.

## Dependencies

- Redo a Dependabot pull request on a fresh branch when it started from an old base, then close the original with a link to the new one.
- Changing a version means writing `gradle/verification-metadata.xml` again: [CONTRIBUTING.md](CONTRIBUTING.md#update-a-dependency) gives the command. Dependabot does not do it, so its Gradle pull requests fail and are always redone.
- Kotlin, Compose, the Android Gradle plugin and SQLDelight must stay compatible with each other: update them together when one requires it.
- Pin actions to a commit, with the version in a comment, and give each workflow the smallest permissions.
