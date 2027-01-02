---
status: accepted
---
# Daily IELTS Quiz and Lenient Semantic Translation Practice

DailyDraft pivots from personal journaling (`ADR-0002`) to a local-first daily IELTS English quiz app: each calendar day produces one `Daily Quiz` (10 IELTS Academic `Multiple-Choice Question` items across `Vocabulary`, `Grammar`, `Paraphrasing`, and `Reading` plus 1 Traditional Chinese `Translation Prompt`) generated via Gemini structured JSON (`ADR-0003`) and cached in Room for offline resume. The `Translation Prompt` prioritizes relaxed writing practice ("core meaning right is enough") by evaluating submissions with a lenient semantic AI check (`Pass` / `Close` / `Needs work`) and bundling reference translations so an offline `Self-Check Reveal` always works.

## Considered Options

- **One `Daily Quiz` per calendar date (`dateKey`), immediate per-question MCQ feedback, lenient semantic AI check + offline reference fallback, dual model config** (chosen): aligns with a focused daily habit, locks completed quizzes in `Quiz History` while allowing regeneration of incomplete today's sets, uses `gemini-3-flash-preview` by default for high-quality question/distractor generation and `gemini-3.5-flash-lite` for low-latency semantic translation checks, and supports a configurable `Target Band` (`Band 6.5` / `Band 7.5` / `Band 8.0`).
- **Multiple quizzes per day & submit-all exam mode**: rejected for MVP to keep the daily habit lightweight and maximize immediate learning from explanations on mobile.
- **Zero-API-call self-check only for translation**: rejected because meaning-equivalent English phrasing varies widely and benefits from lenient semantic verification when online.
- **Retaining legacy Diary, Review, Vocab, and Weekly Digest modules**: rejected to keep the domain model, navigation (`Today` / `History` / `Settings`), Room schema, and `Local Backup` clean and focused.

## Consequences

- Room migrates `v2 -> v3` by creating the new daily quiz tables and dropping the retired diary, review, vocabulary, and weekly digest tables (`DiaryEntry`, `Review`, `VocabularyItem`, `VocabularyUsage`, `WeeklyMistakeDigest`).
- `Daily Reminder` now checks whether today's `Daily Quiz` is completed rather than whether a diary entry was written.
- `Local Backup` (`ADR-0004`) advances to backup schema v2 to archive `Daily Quiz` records and non-secret quiz/model/reminder preferences while preserving atomic Replace-All and API key exclusion.
- `ADR-0002` is superseded.
