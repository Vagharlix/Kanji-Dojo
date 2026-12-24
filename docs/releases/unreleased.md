# Unreleased

### Added

- FSRS-7 scheduler, with an optimizer that fits it to your own reviews.
- RWKV-Instant and RWKV-Curve schedulers, with a model file that you import. The app goes on with FSRS-7 when they can't answer.
- *Measure*, which compares the schedulers on your own reviews.
- Settings for the desired retention, the learning and relearning steps, the learn ahead limit, the maximum interval, the order of reviews and same-day intervals.
- Pass / Fail buttons, to answer with Again and Good only.
- Reset the progress of selected cards or of a whole deck. Past reviews stay in the statistics.
- Statistics: yearly heatmap with streaks, true retention, review forecast, and distributions of recall, stability and difficulty.

### Changed

- The app has its own identity: it installs next to the original Kanji Dojo.
- Existing cards move to FSRS-7 from their review history and keep their due dates.
- A learning card waits for its delay before it comes back in a session.
- Reviews are spread over quiet days, close to their ideal date.
- The monthly calendar is replaced by the yearly heatmap.
- The automatic copy made by Android holds your decks and reviews only, so that it fits in the size allowed by Google.

### Removed

- Account, synchronization and *Text Analysis*, which used the servers of the original app. Backup files work as before.

### Fixed

- Only forgotten review cards count as lapses.
- Delays start when you answer, not when the card appears.
- Restoring a damaged backup no longer destroys the current progress.
