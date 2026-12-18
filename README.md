# KozoEdge

Offline-first native Android local AI chatbox powered by **Google AI Edge LiteRT-LM** (`.litertlm`), Jetpack Compose Material 3, Room SQLite + FTS5 (`BundledSQLiteDriver`), DataStore Preferences, and WorkManager resumable HTTP `Range` downloads.

## Highlights
- **Multi-Model `.litertlm` Switching & Single-Engine Guard**: At most one LiteRT-LM `Engine` is loaded in RAM on a single dedicated background thread; switching cancels streaming and closes the prior `Conversation` + `Engine` strictly before initializing the next model.
- **Hybrid 3-Level Model Defaults & Lazy Loading**: Resolves `chats.model_id` -> `presets.default_model_id` -> `settings.default_model_id`, verifies file existence (falling back cleanly if `MISSING` while keeping chats readable), loads only on Send (0 MB LLM RAM on chat open), and shows a warm-model switch banner (`[Switch]` / `[Keep <Model A>]`).
- **Per-Chat Pre-Instruction Snapshots**: Starter `Default Assistant` and `Roleplay Storyteller` presets (plus custom prompts) are snapshotted into `chats.system_prompt` at creation time so preset edits never mutate existing chats.
- **Opt-In Cross-Chat Referencing**: Chats stay isolated by default. Attach chats via `@` or the attach picker in `SUMMARY`, `RECENT`, or SQLite FTS5 `SEARCH` mode (strictly scoped to `target_chat_id`), wrapped with explicit read-only background boundaries and live token budget trimming.
- **No Bundled Weights**: Import `.litertlm` files locally via SAF or download via WorkManager with HTTP `Range` resume, progress notifications, disk-space checks, and metered-network warnings.

## Build & Verify
```bash
./gradlew testDebugUnitTest assembleDebug assembleRelease
```

Release signing is strictly environment-variable driven (`SIGNING_KEYSTORE_PATH`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`). See [AGENTS.md](AGENTS.md) for pinned project invariants.
