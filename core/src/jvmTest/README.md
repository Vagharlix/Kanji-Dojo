# JVM tests

Tests that need files or a real database. They run with the common ones:

```bash
./gradlew :core:jvmTest
```

| Class | What it proves |
| --- | --- |
| `StudyDataTest` | On a real database and real settings: delays start at the answer, screens refresh when a card becomes due, parameters are saved with the cards they produced, and a restored backup uses its own parameters |
| `RwkvReferenceTest` | The model and its inputs give the reference results of its author |
| `RwkvEngineTest` | States are cached, updated after an answer, rebuilt after a reset, and abandoned after a second failure |

## RWKV files

`RwkvReferenceTest` and `RwkvEngineTest` need files that can't be distributed. Without them they print `Skipped: no RWKV…`, do nothing, and still count as passed. This is the case on GitHub.

To run them, put these files in one folder: `reference.weights.bin`, `user1.vectors` and `user2.vectors` for the reference results, `sm113.weights.bin` and `sm118.weights.bin` for the models.

```bash
KANJI_DOJO_RWKV_DIR=/path/to/files ./gradlew :core:jvmTest --rerun
```

`--rerun` is required: Gradle doesn't notice that the variable changed.

No test covers the upgrade of a database or a complete backup and restore yet.
