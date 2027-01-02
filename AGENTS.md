# DailyDraft

## Workflow & Docs

- **Issue tracker**: GitHub (`gh` CLI, `#<number>`, default PR base `main`). See `docs/agents/issue-tracker.md`.
- **Triage labels**: Canonical state roles (`needs-triage`, `needs-info`, `ready-for-agent`, `ready-for-human`, `wontfix`) + category labels (`bug`, `enhancement`). See `docs/agents/triage-labels.md`.
- **Domain docs**: Single-context layout (`GLOSSARY.md` / `docs/adr/`). See `docs/agents/domain.md`.
- **Review standards**: Hard Violations & review rules for `$code-review`. See `CODING_STANDARDS.md`.

## Verification

Always set JDK 21 and Android SDK before running Gradle locally:

```bash
export JAVA_HOME=/home/user/.jdks/temurin-21.0.9
export PATH="$JAVA_HOME/bin:$PATH"
export ANDROID_HOME=/home/user/Android/Sdk
```

- **Format Kotlin / Gradle scripts**: `./gradlew ktlintFormat`
- **Static analysis (ktlint + detekt)**: `./gradlew ktlintCheck detekt detektDebug`
- **Targeted unit tests**: `./gradlew testDebugUnitTest --tests "com.dailydraft.app.domain.*"`
- **Full pre-PR / CI parity**: `./gradlew ktlintCheck detekt detektDebug testDebugUnitTest lintDebug assembleDebug`
- **Local git hooks (one-time per clone)**: `git config core.hooksPath .githooks`
- **Compose UI check**: When modifying Compose UI, verify on an Android Emulator via `device_open` + `agent-device` and attach screenshots; for screens with text inputs, switch IME to Gboard (`adb shell ime set com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME`) so soft-keyboard overlap is visible.
