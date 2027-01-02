---
status: accepted
---
# Atomic Replace-All Local Backup Excluding Secrets

DailyDraft exports all local learning data (`DailyQuiz` records including MCQ responses and translation evaluations, plus non-secret quiz, model, and reminder preferences — replacing the pre-ADR-0005 diary/review/vocabulary/digest entities in backup schema v2) as a versioned JSON `Local Backup` via Android Storage Access Framework, and restores it via an atomic Replace-All transaction after explicit user confirmation. The user's Gemini API key (`EncryptedApiKeyStore`) is strictly excluded from backups so exported files never contain plaintext credentials.

## Considered Options

- **Atomic Replace-All with pre-restore validation & summary confirmation** (chosen): Room tables use local auto-generated `Long` primary keys with multi-table foreign-key references (`reviews.entry_id`, `vocabulary_usage`, `vocabulary_items.source_entry_id`). Replacing all tables inside a single Room transaction guarantees referential integrity and prevents silent ID collisions across devices.
- **Cross-device Merge / Upsert by ID**: rejected because auto-generated `Long` IDs collide across independent installs, requiring UUID migrations across all tables and complex conflict resolution for out-of-scope multi-device sync.
- **Including encrypted or plaintext API key in backups**: rejected because Android Keystore keys are hardware-bound to one device (ciphertext is non-portable) and plaintext secrets in user-managed files violate our security boundary.

## Consequences

- Restoring a `Local Backup` overwrites existing local records atomically only after JSON schema validation, referential integrity checks, and user confirmation displaying exact entity counts.
- After restoring onto a new device, the user re-enters their Gemini API key in Settings.
- Plain-text diary export (`.txt`) remains a separate, human-readable export action rather than a restorable archive.
