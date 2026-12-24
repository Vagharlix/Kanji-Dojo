# An identity and a signing key of its own

**Decision.** From 3.0.0, the Android identifier is `app.kanjidojo.fsrs` and the name is *Kanji Dojo FSRS*. The APK is signed with a key kept by the owner and in the secrets of the repository. APKs of pull requests have the same identifier and the same key.

**Why.** Android recognizes an app by its identifier and its key, and neither can change later. The previous builds used a test key published in the repository: anyone could have signed an update that Android accepts. A new identifier also makes the change safe: the new app installs next to the old one, so the progress is restored and checked before anything is uninstalled.

**Rejected.**
- Keeping the test key, public forever in the history of the repository.
- Keeping the old identifier with the new key: the old app would have to be uninstalled, with its progress, before the new one can be installed.
- A separate app for the APKs of pull requests: a change could not be tried with real decks and settings without moving a backup each time. The risk is a change of the database, so a backup comes first.

**Consequence.** Losing the key means a new app, and a backup to restore.
