---
status: accepted
---
# Native Kotlin + Jetpack Compose Android Architecture

DailyDraft targets Android only (`minSdk 26`, `targetSdk 35`, `compileSdk 36`) with 100% local on-device ownership and no backend server. We chose native Kotlin with Jetpack Compose (Material 3), Room (SQLite), Hilt, WorkManager, OkHttp, and Kotlinx Serialization over Flutter or React Native.

## Considered Options

- **Native Kotlin + Jetpack Compose** (chosen): first-class access to Android Keystore (`AES-256-GCM`) for API key protection, WorkManager for reliable offline review queue submission, Storage Access Framework (SAF) for future local backup/export, and fast local JVM + Robolectric verification.
- **Flutter / React Native**: adds cross-platform runtime overhead and native-bridge complexity for Keystore and background work with no iOS/web target in scope.
