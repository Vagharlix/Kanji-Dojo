# Resetting a card keeps its history

**Decision.** *Reset progress* makes cards new again, for the current practice type. Their past reviews stay in the statistics and are still used by the optimizer. FSRS-7 starts again after the time of the reset, stored in `fsrs_card_reset`.

**Why.** Past reviews happened. Deleting them would change the heatmap and remove data that improves predictions.

**Rejected.**
- Deleting the reviews of the card: it can't be undone.
- Resetting all practice types at once: writing and reading progress separately.
