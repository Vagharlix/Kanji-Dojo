# SonarQube runs in CI

**Decision.** A CI job runs the SonarQube analysis through its Gradle plugin, with a token requested for each run.

**Why.** The automatic analysis only reads `src/main` folders and missed `core/`, which holds almost all the code. The temporary token means there is no secret to store or renew.

**Rejected.**
- Automatic analysis: 939 lines of Kotlin seen, none of them in `core/`.
- A permanent token in the repository's secrets: it must be renewed and can leak.
