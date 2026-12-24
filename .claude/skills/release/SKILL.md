---
name: release
description: Prepare and publish a version of Kanji Dojo - number, release notes, pull request to dev, follow-up of the Release workflow. Use when the owner asks to publish or prepare a version ("publie", "fais une 3.1.0", "release").
---

# Publish a version

Merging `docs/releases/X.Y.Z.md` into `dev` publishes the version, then moves `main` to it. [docs/architecture.md](../../../docs/architecture.md#releases) describes the workflow.

## 1. Choose the number

- Fixes only: `x.y.Z+1`. A new feature: `x.Y+1.0`. A change that breaks something for the user: decide with the owner.
- When the database version changed since the last tag, say in the notes that a backup made with this version can't be restored in an older one.

## 2. Prepare the pull request

One branch `claude/*` from an up-to-date `origin/dev`, one commit `chore(release): vX.Y.Z`:

1. `git mv docs/releases/unreleased.md docs/releases/X.Y.Z.md`, and remove its title: the release already has one.
2. Compare the notes with `git log --oneline <last tag>..origin/dev`. Keep one line per change that a user can see.
3. Create a new `docs/releases/unreleased.md` with only its title, `# Unreleased`.
4. Set `versionName` in `buildSrc/src/main/kotlin/AppVersion.kt`. The version code follows.
5. Add the version at the top of `VersionChangeDialog.kt`, with the main lines of the notes: the app shows it after the update.

Put the notes in the body of the pull request.

## 3. Publish

1. Check that `dev` is green, then the merge gate of [AGENTS.md](../../../AGENTS.md#reviewable-pull-requests).
2. Tell the owner in French what the version contains, what was checked and what was not, and that merging publishes it. Merge only on "fusionne".
3. Follow the *Release* run until its last job.

## 4. Check

- `git ls-remote origin refs/heads/main refs/tags/vX.Y.Z` gives the same commit twice.
- The release has two files, `KanjiDojo-FSRS-vX.Y.Z.apk` and `THIRD_PARTY_NOTICES.md`, and the notes followed by the installation text.
- `apksigner verify --print-certs` on the downloaded APK gives the same certificate as the previous version.
- Ask the owner to install it over the previous version and to check their decks.

## If it fails

- **Missing key**: the two secrets are in Settings → Secrets and variables → Actions. Only the owner can set them.
- **Publish** failed: run the failed jobs again. Nothing was published.
- **Move main** failed: run that job again. When GitHub refuses the fast-forward, `main` received a commit that isn't in `dev`: tell the owner, never force it.
