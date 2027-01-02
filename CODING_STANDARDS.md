# Coding Standards

Review standards for this repository. Read during `$code-review` (base-locked against the target branch) and localized self-checks in `default-coding-loop.md`—not loaded during normal implementation.

Keep this file concise and judgement-focused. If a rule can be enforced mechanically by a linter, typechecker, pre-commit hook, or CI check, put it there instead of here.

## Hard Violations (Blocking)

- **Security & access boundaries**: leaked secrets/credentials, bypassed auth/permission checks, unvalidated trust-boundary input, or injection vectors.
- **Silent data loss or corruption**: swallowed errors on critical paths, unguarded destructive mutations, or broken persistence/transaction invariants.
- **Gate & test integrity**: unauthorized test skips (`.skip`, `@Disabled`, `@Ignore`), weakened assertions on existing tests, newly added linter suppressions without justification, or unrequested weakening of CI/hook/linter configs.
- _(Add repo-specific non-mechanical invariants here only as real bugs or `$retro` findings warrant them.)_

## Judgement Calls (Non-Blocking)

- Cap low-severity Judgement Calls / nits at **5 per review**; bound remediation rounds at **2**.
- Back every behavioral claim with `file:line` evidence and flag systemic patterns once rather than repeating per line.
- Skip lockfiles, generated code, formatting, and anything automated linters, typecheckers, or CI already enforce.

## Regression Hotspots

- **`DailyQuizCoordinator` concurrency & lifecycle invariants (`DailyQuizCoordinator.kt`)**: Guard today's quiz auto-load and regeneration with `generationMutex`, and run MCQ lock-in, draft edits, translation evaluation persistence, and auto-completion (`completedAt` set only when all 10 MCQs are answered and translation is evaluated or self-checked) inside `TransactionRunner.runInTransaction`. In the post-evaluation transaction, verify `createdAt` and `translationPrompt` still match the submitted quiz (returning `TranslationSubmitResult.QuizReplaced` on mismatch so a stale AI response cannot corrupt a regenerated quiz). Never regenerate a quiz once `completedAt != null` or overwrite an already-answered MCQ selection.
- **Material 3 surface tokens (`Theme.kt`)**: Explicitly map all five `surfaceContainer*` tokens (`Lowest`, `Low`, `Default`, `High`, `Highest`) to warm paper/slate tokens so Compose cards stay on-palette instead of falling back to M3 default surfaces.
- **`LocalBackup` v2 validation & snapshot transactions (`LocalBackupValidator.kt`, `RoomLocalBackupStore.kt`)**: Validate schema version, settings, unique `dateKey` rows, and deserialize every embedded quiz JSON column (`questionsJson`, `translationPromptJson`, `translationEvaluationJson`) before allowing Replace-All restore; run both `readSnapshot()` and `replaceAll()` inside `TransactionRunner.runInTransaction` with `ABORT` batch inserts (`insertAllAbort`) so concurrent writes cannot tear a backup or silently overwrite duplicate keys, and emit non-secret `status="DEGRADED"` logs on unexpected failures while propagating exceptions and `CancellationException`.
