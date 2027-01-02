---
status: accepted
---
# Adaptive Per-Category Difficulty and Decoupled Vocabulary Bank

DailyDraft extends the daily IELTS quiz loop (`ADR-0005`, `ADR-0006`) with two reinforcing mechanisms: independent per-category adaptive difficulty (`Band 5.0`–`Target Band` in `0.5` steps) driven by `Category Score` history, and a local-first `Vocabulary Bank` that captures unfamiliar words regardless of MCQ correctness and feeds both offline `Flashcard Review` and future `Daily Quiz` generation.

## Considered Options

- **Independent per-category adaptive Band (`5.0`–`Target Band`) with fast step-down / sustained step-up, preserving balanced 10-question distribution** (chosen): steps a category down `-0.5` immediately when a completed quiz scores `< 60%`, holds in `60%–79%`, and steps up `+0.5` only after 2 consecutive completed quizzes at `>= 80%`. Keeps 4-category balance intact for longitudinal `Weakness Trend` comparability while allowing a weak skill (such as `Vocabulary`) to drop to `Band 5.5` without dragging down stronger skills; `Translation Prompt` scales with overall recent performance between `Band 5.0` and `Target Band`.
  - *Rejected*: single global difficulty band or weighted category counts that skew daily category sample sizes; 3-quiz rolling average (too slow to ease difficulty after a bad day); single-quiz 100% step-up (too noisy with 2–3 questions per category).
- **Decoupled `Vocabulary Bank` with dual-track capture + `Unfamiliar Mark` gating** (chosen): embeds 3–5 AI-extracted key academic words inside each generated MCQ payload (zero extra API calls) so users can one-tap mark unfamiliar words after answering regardless of right/wrong, and adds an in-question word-token picker plus manual entry (with online AI definition lookup and offline pending-lookup batch enrichment). Answering an MCQ right records a context encounter without auto-promoting `Mastery State`, whereas any `Unfamiliar Mark` immediately resets the word to `Unfamiliar` (due today) and blocks `Vocabulary` band advancement for that quiz.
  - *Rejected*: auto-promoting mastery on correct MCQs (guesses masquerade as mastery); clickable inline text spans across the entire reading passage (accidental taps while scrolling); auto-adding only missed-question words (misses unfamiliar words on guessed questions and non-target words in stems/passages).
- **Dedicated 4th `Vocab` bottom-navigation tab with 3-tier spaced-repetition `Flashcard Review` (`1 -> 3 -> 7 -> 14 -> 30` days)** (chosen): elevates high-frequency dictionary lookup and offline flashcard review (`Again` / `Hard` / `Good`) to top-level navigation (`Today` / `Vocab` / `History` / `Settings`), extending the 3-tab decision from `ADR-0005` and `ADR-0006`, and injects 3–5 due `Unfamiliar`/`Learning` entries plus per-category adaptive bands and recent weak `Focus Area`s into daily Gemini quiz generation.
  - *Rejected*: nesting vocabulary inside `History` or `Today` (adds friction to daily review); separate unlimited vocabulary mini-quizzes in MVP (dilutes the single daily quiz habit and adds extra API usage); full SM-2 ease-factor scheduling (unnecessary complexity for mobile one-handed review).

## Consequences

- Room migrates `v3 -> v4` to persist `Vocabulary Entry` records (normalized lowercase deduplication, mastery/SRS schedule, pending-lookup flag, encounter counts, source context) and `Category Difficulty` state (current Band, consecutive high-score streak, last score/delta, updated timestamp), seeded cleanly from existing completed `Daily Quiz` history on first read or migration.
- `McqQuestion` gains optional embedded `keyVocabulary` metadata and `unfamiliarWords` markers while remaining backward-compatible with existing persisted `questionsJson` (`ignoreUnknownKeys = true`), and `DailyQuiz` optionally records the per-category target bands and target vocabulary used for generation.
- `Local Backup` (`ADR-0004`) advances to schema `v3` to archive `Vocabulary Bank` entries and `Category Difficulty` state atomically alongside quizzes and settings, while retaining backward-compatible validation and restore for `v2` backup documents.
- `Settings` treats `Target Band` as the adaptive ceiling (lowering it clamps categories above the new ceiling; raising it preserves current progress) and offers a reset action to restore all categories to `Target Band`.
