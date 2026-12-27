---
status: accepted
---
# Direct Gemini 3 REST API with Structured JSON Output

DailyDraft calls the Gemini REST `generateContent` endpoint directly over OkHttp with `responseMimeType: "application/json"`, a strict `responseSchema`, and Gemini 3 `thinkingConfig.thinkingLevel`, rather than pulling in a higher-level client SDK. Based on live probing against the Gemini API (2026-12-27), `Standard` reviews default to `gemini-3.5-flash-lite` (`thinkingLevel: "LOW"`, ~1.3s) and `Deeper` reviews default to `gemini-3-flash-preview` (`thinkingLevel: "HIGH"`, ~3.5s), while Settings allows overriding either model ID and running a live connectivity test.

## Considered Options

- **Direct REST with configurable Gemini 3 Flash/Flash-Lite defaults** (chosen): minimal dependency footprint, deterministic MockWebServer testing, strict JSON schema enforcement, and resilience when Google deprecates or rate-limits specific preview model IDs.
- **Defaulting Deeper mode to `gemini-3.1-pro-preview` or `gemini-3.5/3.6/3.7/3.8-flash`**: rejected after live probing showed free-tier quota `429` on `gemini-3.1-pro-preview` and `503 UNAVAILABLE` / >45s timeouts on `gemini-3.5`–`3.8-flash`.
- **Google GenAI Kotlin SDK**: rejected to avoid SDK version churn lagging behind Gemini 3 `thinkingLevel` parameters and to keep network serialization explicit.
