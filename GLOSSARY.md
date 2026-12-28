# DailyDraft

An offline-first Android diary that turns daily personal journaling into structured IELTS Writing practice.

## Language

### Writing & Review

**Diary Entry**:
A single dated piece of personal writing composed by the user. Multiple Diary Entries may be created on the same calendar day.
_Avoid_: Note, post, journal, article

**Writing Milestone**:
A subtle word-count benchmark inside the editor representing IELTS Task 1 (150 words) and Task 2 (250 words) writing volume.
_Avoid_: Word limit, target length, cap

**Pending Review**:
A Diary Entry whose review has been requested while offline or after a transient network error, waiting to be submitted once connectivity returns.
_Avoid_: Queued job, unsent draft, failed entry

**Review**:
A structured IELTS Writing assessment generated for a Diary Entry, containing estimated band scores, Grammar Corrections, Vocabulary Upgrades, a Natural Rewrite, and a Daily Focus. One Diary Entry may accumulate multiple Reviews over time.
_Avoid_: Evaluation, feedback thread, critique, audit

**Review Snapshot**:
The immutable copy of a Diary Entry's text captured at the moment a Review is requested, ensuring inline highlights stay anchored even if the user later edits the Diary Entry.
_Avoid_: Draft copy, archived body, cached text

**Review Depth**:
The level of detail requested for a Review: `Standard` for fast daily feedback or `Deeper` for thorough analysis.
_Avoid_: Mode, tier, model preset

**Grammar Correction**:
A targeted fix anchored to an excerpt of a Review Snapshot, explaining a specific grammatical issue such as articles, verb tense, prepositions, or sentence structure.
_Avoid_: Diff, edit, annotation

**Vocabulary Upgrade**:
A Band 7+ collocation or natural phrasing alternative suggested during a Review, paired with an example sentence and eligible for one-tap saving.
_Avoid_: Synonym, word suggestion, tip

**Natural Rewrite**:
A full Band 7+ rewrite of the Review Snapshot that elevates grammar and phrasing while preserving the user's personal voice and casual diary tone.
_Avoid_: Paraphrase, model answer, essay

**Daily Focus**:
A single high-leverage grammar or phrasing habit selected by a Review for the user to watch for in their next Diary Entry.
_Avoid_: Goal, tip, takeaway

### Vocabulary & Progress

**Vocabulary Item**:
A word or phrase saved to the user's local Vocabulary Bank, linked back to the originating Diary Entry and example sentence along with its practice history.
_Avoid_: Flashcard, term, bookmark

**Mastery Stage**:
The learning stage of a Vocabulary Item: `New` (saved, not yet reused), `Practicing` (reused in at least one Diary Entry or manually marked), or `Mastered` (confirmed by the user).
_Avoid_: Level, status, rank

**Daily Vocabulary Prompt**:
A daily set of 2–3 non-Mastered Vocabulary Items surfaced above the editor as an optional challenge to reuse in today's writing.
_Avoid_: Challenge words, word of the day, quiz

**Writing Streak**:
The count of consecutive calendar days on which the user has written at least one Diary Entry.
_Avoid_: Active days, login streak

**Progress Overview**:
A summary of the user's writing consistency and IELTS improvement, combining Writing Streak, total entries, and estimated band score trends computed from the latest Review per Diary Entry.
_Avoid_: Dashboard, analytics, stats page

**Weekly Mistake Digest**:
A saved 7-day report highlighting the user's top three recurring Grammar Correction patterns and short targeted practice sentences derived from that week's mistakes.
_Avoid_: Weekly summary, error report, grammar quiz

### Reminders & Data Ownership

**Daily Reminder**:
An optional local notification scheduled at a user-chosen daily time to prompt writing when no Diary Entry has been created yet that day.
_Avoid_: Push notification, alarm, nudge

**Local Backup**:
A versioned, on-device archive of all Diary Entries, Reviews, Vocabulary Items, Weekly Mistake Digests, and non-secret preferences that excludes the user's Gemini API key.
_Avoid_: Cloud sync, export dump, snapshot
