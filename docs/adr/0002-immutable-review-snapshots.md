---
status: superseded by ADR-0005
---
# Immutable Review Snapshots per Diary Entry

A `DiaryEntry` can accumulate multiple `Review` records (for example, a `Standard` review followed by a `Deeper` review, or a re-review after the user revises their draft). Each `Review` stores an immutable `ReviewSnapshot` of the entry text at submission time rather than referencing live entry text or locking the entry against future edits.

## Consequences

- Inline `GrammarCorrection` highlights always resolve against the exact text that was reviewed, with a clean list fallback if offsets or quotes cannot be matched unambiguously.
- Editing a reviewed `DiaryEntry` preserves historical `Review` records (marked as belonging to an earlier draft) instead of destroying prior feedback or blocking revisions.
- Progress metrics and band trends (Milestone 2) aggregate using the latest `Review` per `DiaryEntry`.
