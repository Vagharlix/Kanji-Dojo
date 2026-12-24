---
name: verify-scheduler
description: Check that a change to reviews behaves as intended in Kanji Dojo - intervals, learning steps, due cards, order of a session, FSRS-7, RWKV, optimizer. Use after changing core/srs or practice_common, or when the owner reports wrong intervals or too many reviews.
---

# Verify the scheduler

## 0. When something is reported

Ask for the settings before looking for a bug: selected scheduler, desired retention, learning and relearning steps, *Same-Day Intervals*, custom FSRS parameters. Most surprising intervals come from them. Read [the analysis of repeated cards](../../../docs/history/2026-11-12-repeated-cards.md).

## 1. Unit tests

```bash
./gradlew :core:jvmTest
```

[commonTest](../../../core/src/commonTest/README.md) and [jvmTest](../../../core/src/jvmTest/README.md) say what each class proves. Write the failing test first, at the level that decides: `FsrsScheduler` for an interval, `SrsDueRules` or `StudyRules` for a due card, `SessionRules` for the order.

## 2. RWKV tests

`RwkvEngineTest` always runs, on a model with random weights. `RwkvReferenceTest` and `RwkvReleasedModelsTest` are skipped without files that can't be distributed. With the files:

```bash
KANJI_DOJO_RWKV_DIR=/path/to/files ./gradlew :core:jvmTest --rerun
```

Then count the skipped tests. It must be 0:

```bash
cat core/build/test-results/jvmTest/*.xml | grep -c "<skipped"
```

Never commit, upload or attach these files. If they are not available, say which tests were skipped. If `predictionsStayTheSame` fails after an intended change, check the reference results first, then replace its values.

## 3. In the app

Run the desktop app on simulated data, never on a real backup. Its data is in `~/.local/share/kanji-dojo` on Linux: look at that folder before replacing anything in it.

```bash
./gradlew :desktopApp:run
```

Without a screen, start it under `Xvfb`.

- Answer Again, then Good until the card graduates. The delays on the buttons must match the steps, then grow.
- Compare the database with the screen: `last_review` in `fsrs_card` equals the time of the last row of `review_history` for that card.
- With RWKV-Instant: the card disappears when its recall rises above the desired retention, and comes back no sooner than the spacing set by the user.
- Remove the model file: the app must say so and go on with FSRS-7, with the same decks.
- Restart: due counts must not change.

## 4. Report

Give the scheduler and settings used, each command with its result, and what did not run. The desktop app says nothing about the speed on a phone: the *Measure* button of the scheduler screen does, on the owner's device.
