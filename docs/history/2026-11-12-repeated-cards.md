# Cards repeated in a loop

Reported on 2026-11-05, understood and fixed on 2026-11-12.

## What happened

After several Good answers in a row, a card came back in the same session with delays of 1, 1, 1, 2, 4, then 6 minutes. The learner did many more reviews than expected.

## Cause

Three behaviors that were correct on their own:

1. The learning steps were empty, so FSRS-7 chose the delays of learning cards itself, starting around one minute.
2. The session showed a card again after a few others, or at once when nothing else was left, without waiting for its delay.
3. A review made seconds after the previous one barely strengthens the memory in the model, so the next delay was barely longer.

The answers were saved correctly and the formulas were right.

## Fix

- Default learning steps of 1 and 10 minutes, and a relearning step of 10 minutes.
- A session respects delays. A learning card is shown early only when nothing else is left and its delay ends within the learn ahead limit.

## What still matters

With empty steps and *Same-Day Intervals* on, the model can again ask for less than 12 hours, and the learn ahead limit can show the card early. The default settings avoid it. RWKV-Instant has its own protection: some time must pass before a card is repeated, and other answers too as long as other cards are left.

Check the settings first when someone reports too many repeats.
