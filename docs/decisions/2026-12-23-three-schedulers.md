# Three schedulers, with FSRS-7 as the fallback

**Decision.** *Settings → Scheduler* offers FSRS-7 (default), RWKV-Instant and RWKV-Curve. When RWKV has no model file, is still reading the history or fails twice, the app uses FSRS-7 and says so.

- **FSRS-7** predicts from the reviews of one card. Dates are fixed at each answer.
- **RWKV-Instant** predicts the recall of every card now, from the whole history. Cards at or below the desired retention are due, whatever their date.
- **RWKV-Curve** predicts how each card is forgotten and turns it into dates.

**Why.** On a real history of several thousand reviews, the prediction error (log loss) of RWKV-Instant was 11% lower than that of FSRS-7. FSRS-7 needs no file and gives dates that don't move, so it stays the default.

**Rejected.**
- Replacing FSRS-7: without a model file, nothing would work.
- Showing no due card when RWKV fails: a failure would look like a finished day.
- Approximate updates of the queue between answers: the app recalculates the cards of the session, which is fast enough.
