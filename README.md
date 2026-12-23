# KozoEdge

Offline-first native Android local AI chatbox powered by **Google AI Edge LiteRT-LM** (`0.21.0`, `.litertlm`), Jetpack Compose Material 3 floating-pill UI, Room SQLite Schema v2 + FTS5 (`BundledSQLiteDriver`), DataStore Preferences, `WorkManager` HTTP `Range` resumable downloads, and on-device `SpeechRecognizer` voice input.

## Highlights (`v1.0.0`)
- **Minimalist Floating-Pill UI**: Adaptive dark/light Material 3 chrome with detached floating top pills (menu + model selector popover with **Find more**), wide bottom pill composer (`+` attachment sheet, Thinking **Brain** toggle, **Mic** voice input), external circular Send/Stop button, collapsible **Thought** accordions, and per-turn TTFT + decode speed metadata directly above AI bubbles.
- **Isolated `Chat` & `K.AI` Modes**: Slide-out drawer segmented pill switches between standard assistant (`Chat`, default) and roleplay (`K.AI`) histories with per-mode search, roleplay preset creation, and immutable per-chat `system_prompt` snapshots.
- **Hardware-Aware Model Manager**: Auto-detects total device RAM via `ActivityManager.MemoryInfo.totalMem` with manual RAM tier override (`4 GB` / `6 GB` / `8 GB` / `12 GB+` / `16 GB+`), ranks a curated catalog of 10 verified `litert-community` Hugging Face `.litertlm` releases (`Recommended` / `Tight Fit` / `Exceeds RAM`), supports HTTP redirect-preserving `Range` resume via `WorkManager`, SAF local import with free-space checks, and non-destructive uninstall.
- **Single-Engine LiteRT-LM Lifecycle & Thinking Control**: Enforces at most one `Engine` in RAM on a single background thread, lazy-loads only on Send, offers a warm-model switch banner (`[Switch]` / `[Keep <Model>]`), supports CPU / GPU / AUTO (GPU→CPU fallback) / NPU (when vendor libs are bundled), passes explicit `SamplerConfig` (`temperature`, `topK`, `topP`), and forwards `extraContext["enable_thinking"]` per request.
- **Opt-In Cross-Chat Referencing**: Chats remain isolated by default; `@` references inject read-only background context (`SUMMARY`, `RECENT`, or FTS5 `SEARCH` strictly scoped to `target_chat_id`) with automatic oldest-turn trimming.
- **Room Schema v2 & Explicit Migration**: `exportSchema = true` with tracked schemas (`1.json`, `2.json`) and explicit `MIGRATION_1_2` (`DEFAULT -> CHAT`, `ROLEPLAY -> K_AI`, model capabilities, thought/perf/attachment columns). Zero destructive fallback.

## Build & Verify
```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Release signing is strictly environment-variable driven (`SIGNING_KEYSTORE_PATH`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`) mapped from GitHub Actions secrets (`KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`). Release tags fail loudly if any signing secret is missing (zero debug fallback). See [AGENTS.md](AGENTS.md) for pinned invariants.
