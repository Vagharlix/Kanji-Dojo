# No account and no synchronization

**Decision.** The account screen, the paid synchronization and *Text Analysis* are removed. Progress moves between devices with a backup file, or with the automatic copy made by Android.

**Why.** They only worked with the servers of the original project, which this app has no link with. The sign-in also left connection tokens in the settings file.

**Rejected.**
- Keeping them: a service that can stop or refuse this app at any time, and a sign-in to maintain.
- Running a server for this app: a cost and a responsibility for a single user.

**Consequence.** The table `text_analysis` stays in the database, so nothing the learner wrote is deleted.

**To reopen.** A need to study on two devices on the same day.
