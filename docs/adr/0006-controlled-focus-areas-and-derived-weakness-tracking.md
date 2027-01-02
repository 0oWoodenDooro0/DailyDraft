---
status: accepted
---
# Controlled Focus Areas and Derived Daily Weakness Tracking

DailyDraft tracks daily outcomes, specific weaknesses, and day-over-day progress by tagging each `Multiple-Choice Question` and `Translation Evaluation` with a controlled 15-item `Focus Area` taxonomy (3 sub-skills per `Question Category` plus 3 for translation) inside existing Gemini structured JSON responses, and deriving `Daily Result` and `Weakness Trend` views deterministically from persisted `Daily Quiz` records. Unknown or omitted focus-area values degrade gracefully to category-level tracking so quiz generation and historical data remain resilient.

## Considered Options

- **Controlled `Focus Area` tags inside existing JSON payloads + deterministic derived analytics** (chosen): adds fine-grained weakness visibility with zero extra AI calls, zero Room schema migrations, full backward compatibility with `Local Backup` v2 (`DailyQuizEntityMapper` and `LocalBackupValidator` both deserialize with `ignoreUnknownKeys = true`), instant offline calculation, and retroactive support for prior quizzes at the 4-category + translation level.
- **Category-only weakness tracking (no sub-skills)**: rejected because knowing only "Grammar missed 2" is too coarse to tell learners which concrete skill (e.g., `Complex Clauses` vs `Tense & Aspect`) needs reinforcement.
- **Post-quiz AI diagnostic summary call + dedicated Room weakness table**: rejected for MVP because it adds extra API latency/cost on every completion, breaks offline completion summaries, and duplicates state that can be deterministically derived from `Daily Quiz` records.
- **Weakness-weighted quiz generation in MVP**: deferred so daily 10-question sets retain balanced category coverage as a stable baseline for daily trend comparison first.

## Consequences

- `McqQuestion` gains an optional `focusArea` field and `TranslationEvaluation` gains an optional `weakFocusAreas` list (defaulting to `null` / empty for legacy records and unrecognized AI tokens).
- `Daily Result` and `Weakness Trend` computations exclude incomplete quizzes from cross-day trend curves while `Self-Check Reveal` counts toward completion and `Practice Streak` without skewing AI translation pass rates or translation weakness counts.
- `Local Backup` remains at schema v2 without breaking existing archives, while automatically preserving `Focus Area` metadata inside `questionsJson` and `translationEvaluationJson`.
- Navigation remains 3 top-level tabs (`Today`, `History`, `Settings`), surfacing post-quiz weaknesses in `Today` completion summary and longitudinal trends/prioritized weaknesses at the top of `History` and in `HistoryDetail`.
