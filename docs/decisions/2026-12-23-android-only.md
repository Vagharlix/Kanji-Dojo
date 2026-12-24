# Android is the only published platform

**Decision.** Releases contain one Android APK, published on GitHub, starting with version 3.0.0. The desktop version stays, to try the app without a phone. The iOS app, the Google Play variant, the media generator and the desktop installers are removed.

**Why.** Only the Android app is used. Each other platform adds code to maintain and nobody to check it.

**Rejected.**
- Publishing the desktop version: more files to build and test, without users.
- Removing the desktop version: every visual check would need a phone.
- Publishing on a store.
