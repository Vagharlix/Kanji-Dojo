# Common tests

Pure logic, without a database or a file. They run on the JVM:

```bash
./gradlew :core:jvmTest
```

| Class | What it proves |
| --- | --- |
| `Fsrs7Test` | The memory model matches the published formulas, intervals reach the desired retention, and replaying a history gives the same card as answering |
| `Fsrs7OptimizerTest` | The gradients are right, training improves predictions, and short histories are refused |
| `ReviewIntervalsTest` | Steps, order of the four answers, maximum interval, fuzz and load balancing |
| `SrsDueRulesTest` | When a card is due: start of the study day, night reviews, learn ahead limit, clock changes |
| `StudyRulesTest` | Which cards are due and in which order, by date and with RWKV-Instant, daily limit included |
| `SrsResetTest` | A reset starts the card again without counting old reviews twice |
| `FsrsStatsCalculatorTest` | True retention and streaks |
| `RwkvMathTest` | Checksum, half-precision numbers and intervals from a forgetting curve |

Expected values come from the reference formulas, not from the app.
