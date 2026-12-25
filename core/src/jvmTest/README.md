# JVM tests

Tests that need files or a real database. They run with the common ones:

```bash
./gradlew :core:jvmTest
```

| Class | What it proves |
| --- | --- |
| `StudyDataTest` | On a real database and real settings: delays start at the answer, a card is saved with its review or not at all, screens refresh when a card becomes due, parameters are saved with the cards they produced, and a restored backup uses its own parameters |
| `ProgressSafetyTest` | On real files: an upgrade from the original app and a backup restored on another device keep decks, reviews and due dates, a damaged backup changes nothing, and the tokens of the former account are erased |
| `RwkvEngineTest` | States are cached, updated after an answer, rebuilt after a reset, and abandoned after a second failure. Predictions stay the same |
| `RwkvReferenceTest` | The model and its inputs give the reference results of its author |
| `RwkvReleasedModelsTest` | The released models are recognized, and their predictions and intervals make sense |

## RWKV files

`RwkvEngineTest` uses a small model with random weights, built by the test. It always runs, but says nothing about the quality of the predictions. Its recorded values were taken while the reference tests passed.

`RwkvReferenceTest` and `RwkvReleasedModelsTest` need files that can't be distributed. Without them they are reported as skipped. This is the case on GitHub.

To run them, put these files in one folder: `reference.weights.bin`, `user1.vectors` and `user2.vectors` for the reference results, `sm113.weights.bin` and `sm118.weights.bin` for the models.

```bash
KANJI_DOJO_RWKV_DIR=/path/to/files ./gradlew :core:jvmTest --rerun
```

`--rerun` is required: Gradle doesn't notice that the variable changed.

## The database of the original app

`resources/user_data_v12.sql` holds the last version before FSRS-7, with a little progress. Never change it: it stands for the backups that already exist.
