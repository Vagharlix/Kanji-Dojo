# RWKV files stay out of the app

**Decision.** The user downloads the model file from its author and imports it in the settings. The repository, the APK and the artifacts never contain it, and neither do the tests.

**Why.** Its author allows personal and research use only until the license of the training data is settled. This repository and its APKs are public.

**Rejected.**
- Shipping the file with the app: it would distribute it without permission.
- Downloading it from the app: same doubt about the terms, and a link that can break.

**To reopen.** A clear license for the files.
