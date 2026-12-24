# Merging the notes publishes the version

**Decision.** A version is published when its notes, `docs/releases/X.Y.Z.md`, are merged into `dev`. The workflow then moves `main` to the published commit. The first version is 3.0.0.

**Why.** The notes and the version are reviewed like any other change, and nothing has to be done by hand afterwards. `main` always shows the code of the APK that visitors can download. The original app stopped at 2.2.1, so 3.0.0 can't be confused with it.

**Rejected.**
- A pull request from `dev` to `main`: its merge commit, absent from `dev`, would block the next fast-forwards.
- Pushing a tag by hand: a version could be published without notes.
- Pre-releases: the APK of each pull request already plays that role.
