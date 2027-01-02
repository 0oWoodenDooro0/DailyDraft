# DailyDraft

A local-first Android IELTS practice app that generates a daily 10-question multiple-choice quiz and a meaning-based Chinese-to-English writing prompt via AI.

## Language

### Daily Quiz & Practice

**Daily Quiz**:
A single calendar day's IELTS English practice set generated locally via AI, consisting of 10 Multiple-Choice Questions and 1 Translation Prompt.
_Avoid_: Diary Entry, test paper, worksheet, lesson

**Target Band**:
The user's chosen IELTS goal difficulty band (`Band 6.5`, `Band 7.5`, or `Band 8.0`) that serves as the starting level and upper ceiling for per-category adaptive difficulty progression.
_Avoid_: Level, difficulty tier, grade

**Category Difficulty**:
The independent adaptive IELTS Band (`Band 5.0` to `Target Band` in `0.5` steps) maintained for each `Question Category`, stepping down when recent scores are low and rising back toward `Target Band` once accuracy is sustained.
_Avoid_: Skill level, adaptive tier, rating

**Category Score**:
The per-category accuracy score from a `Daily Quiz` (percentage and correct/total count) used to evaluate progress and drive `Category Difficulty` adjustments.
_Avoid_: Section grade, sub-score

**Multiple-Choice Question**:
An IELTS Academic 4-option question (A–D) testing one Question Category, paired with a Traditional Chinese explanation and key academic vocabulary revealed immediately after answering.
_Avoid_: Quiz item, prompt, flashcard

**Question Category**:
The IELTS skill area tested by a Multiple-Choice Question: `Vocabulary` (context vocabulary and collocations), `Grammar` (academic grammar and sentence structure), `Paraphrasing` (synonym precision), or `Reading` (short-passage comprehension).
_Avoid_: Tag, topic, section

**Focus Area**:
A fine-grained IELTS Academic sub-skill from a controlled taxonomy (three per Question Category plus three for translation) attached to a Multiple-Choice Question or Translation Evaluation to pinpoint specific weaknesses.
_Avoid_: Sub-topic, error type, label, weakness tag

**Translation Prompt**:
A 1–2 sentence Traditional Chinese prompt in IELTS writing style for daily English writing practice, bundled with reference Band 7+ English translations.
_Avoid_: Essay task, diary prompt, writing exercise

**Translation Evaluation**:
A lenient semantic assessment of the user's English translation judging whether the core meaning is accurately conveyed (`Pass`, `Close`, or `Needs work`), paired with concise Traditional Chinese phrasing tips and reference translations.
_Avoid_: Grade, band score, review, critique

**Self-Check Reveal**:
An offline fallback on a Translation Prompt that lets the user compare their draft directly against the bundled reference translations without calling the AI.
_Avoid_: Answer key, cheat mode, offline grade

### History & Consistency

**Practice Streak**:
The count of consecutive calendar days on which the user has completed that day's Daily Quiz.
_Avoid_: Writing Streak, login streak, active days

**Quiz History**:
The chronological record of past Daily Quizzes with accuracy summaries, Practice Streak, and read-only review of questions, chosen options, explanations, and translation feedback.
_Avoid_: Archive, journal list, insights, dashboard

**Daily Result**:
The per-day outcome of a completed Daily Quiz, summarizing MCQ score, category breakdown, identified Focus Area weaknesses, translation verdict, and change against recent practice.
_Avoid_: Score report, daily log, diagnostic sheet

**Weakness Trend**:
The longitudinal view of completed Daily Results across selectable windows (recent 7, recent 30, or all quizzes) showing daily score progression, skill-area accuracy deltas, and prioritized areas needing reinforcement.
_Avoid_: Analytics dashboard, report, insight chart

### Vocabulary & Review

**Vocabulary Bank**:
The user's personal, local-first lexicon of unfamiliar English words and collocations captured from quizzes or added manually, supporting search, Traditional Chinese definitions, spaced-repetition review, and quiz generation reinforcement.
_Avoid_: Word list, glossary, dictionary tab, deck

**Vocabulary Entry**:
A single normalized word or phrase stored in the `Vocabulary Bank` with its part of speech, Traditional Chinese meaning, collocations, source quiz context, `Mastery State`, encounter counters, and next review schedule.
_Avoid_: Flashcard, vocab card, word record

**Mastery State**:
A `Vocabulary Entry`'s self-assessed familiarity tier (`Unfamiliar`, `Learning`, or `Mastered`) that is strictly decoupled from multiple-choice answer correctness.
_Avoid_: Status, proficiency, memory level

**Unfamiliar Mark**:
An explicit user action flagging a word from an answered `Multiple-Choice Question` or `Quiz History` as not yet known—regardless of whether the question was answered right or wrong—which immediately sets the word to `Unfamiliar` and prevents `Vocabulary` difficulty advancement for that quiz.
_Avoid_: Bookmark, favorite, flag, star

**Flashcard Review**:
An offline spaced-repetition practice flow over due `Vocabulary Entry` items with three self-assessment responses (`Again`, `Hard`, and `Good`) that schedule progressive review intervals.
_Avoid_: Vocab quiz, drill, deck study

### Reminders & Data Ownership

**Daily Reminder**:
An optional local notification scheduled at a user-chosen daily time to prompt practice when today's Daily Quiz has not yet been completed.
_Avoid_: Push notification, alarm, nudge

**Local Backup**:
A versioned, on-device archive of all Daily Quizzes, answers, Translation Evaluations, `Vocabulary Bank` entries, `Category Difficulty` state, and non-secret preferences that excludes the user's Gemini API key.
_Avoid_: Cloud sync, export dump, snapshot
