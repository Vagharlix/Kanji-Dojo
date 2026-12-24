---
name: ideas-to-issues
description: Turn a list of ideas, feedback or review notes into separate Kanji Dojo GitHub issues, one per independent outcome. Use when the owner pastes ideas or feedback and asks to file them ("fais des issues", "crée les tickets").
---

# Turn ideas into issues

## 1. Split

- One issue per outcome that can be built, tested and reviewed on its own. Merge duplicates; split an item that mixes two outcomes.
- Before filing a feature, check whether an existing one already does it: a scheduler setting, daily limits, filters and sorting of a deck, *Reset progress*, statistics, backups. If it does, answer with how to use it instead.
- Read the [decisions](../../../docs/decisions/). An idea that reopens one needs new evidence: tell the owner before filing it.
- Search the open and closed issues for each idea. Comment on an existing issue instead of opening a duplicate.

## 2. Write each issue

Use the four sections of `.github/ISSUE_TEMPLATE/issue.md`, in English:

- **What is your problem?** The situation in the app, concretely.
- **Debug log** The version, device, scheduler and settings when known; otherwise "Not applicable".
- **Why is it a problem?** What it prevents.
- **What is your ideal solution?** The expected behavior; name the files concerned when known.

Title: a short statement of the outcome, in sentence case. Label `bug` or `enhancement`, and `accessibility` when it applies.

Never write the owner's name, other personal details or the learner's data in a title, a body or a comment.

## 3. File and report

- Show the owner the list first when it has more than five issues.
- Create them through the GitHub API, with their labels.
- Reply in French with each issue (title and link) and the ideas not filed, with the reason.
