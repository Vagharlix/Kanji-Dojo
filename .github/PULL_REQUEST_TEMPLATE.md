<!-- Target `dev`: GitHub proposes `main` by default. -->

## Problem and change
<!-- The problem, then the resulting behavior. Link the related issue if there is one. -->

## Benefit
<!-- How this helps when learning (reviews, decks, writing practice, statistics…), with a concrete example. For a fix or documentation: how it improves the current workflow. -->

## Scope and trade-offs
<!-- Why this is the smallest useful change. Any new setting, dependency or maintenance, and why the benefit justifies it. What is left out on purpose. -->

## Validation
<!-- Each check that ran and its exact outcome; relevant checks that did not run, and why. Never tick a check that did not run. -->
- [ ] `./gradlew :core:jvmTest :desktopApp:assemble`
- [ ] `./gradlew :app:assembleFdroidOptimized`
- [ ] Scheduler changes: RWKV tests with their files, or "they did nothing"
- [ ] Database changes: a new database and an upgrade
- [ ] Visible changes: screenshots in light and dark themes, on a phone or on the desktop app (say which)
- [ ] Changes that may affect speed: measurements before and after
- [ ] Simplification pass over the whole diff and `git diff --check`

## Checklist
- [ ] I have read [CONTRIBUTING.md](https://github.com/Vagharlix/Kanji-Dojo/blob/dev/CONTRIBUTING.md) and the documentation of the area changed.
- [ ] I understand the owner may decline a change that does not fit the app, however well it is made.
- [ ] No secret, personal data or RWKV file in the diff.
- [ ] Accessibility (colour, contrast, focus, keyboard, semantics, motion, font size): labelled `accessibility`, with screenshots of both themes.
