# KozoEdge — Agent & Project Invariants

This document pins non-negotiable engineering invariants for **KozoEdge**, an offline-first Android local AI chatbox powered by Google AI Edge LiteRT-LM (`.litertlm`). Every future contributor and automated agent must preserve these rules unless explicitly approved by the repository owner.

## 1. Android App Identity & Versioning
- **Fixed `applicationId`**: `com.kozo.kozoedge`
  - **NEVER** change `applicationId` once published; changing it breaks in-place APK/Play upgrades and isolates existing user data.
- **Versioning**: Initial `versionCode = 1` (`1.0.0` initial scaffold), alpha builds progressed through `versionCode = 4` (`1.0.0-alpha.3`), and production release **`v1.0.0` uses `versionCode = 5`, `versionName = "1.0.0"`**.
  - **Rule**: Strictly increment `versionCode` by at least `+1` on every future release.
- **SDK Levels**:
  - `minSdk = 24` — **DO NOT** raise `minSdk` without explicit approval (LiteRT-LM Android AAR supports API 24+).
  - `compileSdk = 36`, `targetSdk = 36` — keep aligned with the current stable Android SDK.

## 2. Signing & Secret Hygiene
- **NEVER** commit keystores (`*.jks`, `*.keystore`), keystore passwords, key aliases/passwords, GitHub PATs, API keys, or `secrets.properties` to git.
- GitHub Actions repository signing secret names are:
  - `KEYSTORE_BASE64`
  - `KEYSTORE_PASSWORD`
  - `KEY_ALIAS`
  - `KEY_PASSWORD`
- Release signing in `app/build.gradle.kts` MUST remain strictly environment-variable driven (`SIGNING_KEYSTORE_PATH`, `SIGNING_KEYSTORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`), mapped from those exact secrets in `.github/workflows/android-ci.yml`.
- **NEVER** fall back to the debug keystore for release builds. When signing env vars are absent on PR CI builds, `assembleRelease` produces an unsigned release APK; on release tag pushes (`v*`), CI MUST fail loudly if any signing secret is missing or invalid.

## 3. Model Weights & Storage Hygiene
- **NEVER** bundle `.litertlm` model weights inside the APK (`assets/`, `res/raw/`, etc.) or commit `*.litertlm` files to git.
- All models live in app-private storage (`filesDir/models/`) via local import or resumable `WorkManager` HTTP `Range` download.
- Enforce a single active LiteRT-LM `Engine` in RAM at any time. All `initialize()`, `createConversation()`, `sendMessageStream()`, `cancelProcess()`, and `close()` calls MUST execute on a single dedicated background thread/dispatcher.
- Never call `close()` twice on an `Engine` or `Conversation`, and never call `close()` on an `Engine` whose `initialize()` threw.

## 4. Database & Schema Safety
- Keep `exportSchema = true` on `KozoEdgeDatabase` and commit exported Room schema JSON files under `app/schemas/` into git (`1.json`, `2.json`, ...).
- Use explicit Room `Migration` objects (starting with `MIGRATION_1_2` for Schema v2) for every schema version bump. **NEVER** enable `fallbackToDestructiveMigration()` in release builds.
- `chats.model_id` and `presets.default_model_id` are nullable soft references (never cascading foreign keys), so deleting a model file never deletes chat history or presets.
- `chats.system_prompt` is an immutable snapshot copied at chat creation time; editing or deleting a preset must never mutate existing chats.
- SQLite FTS5 (`messages_fts`) is backed by `androidx.sqlite:sqlite-bundled` (`BundledSQLiteDriver`) so FTS5 is guaranteed across all API 24+ devices, and cross-chat FTS5 queries MUST always be scoped strictly to `target_chat_id`.

## 5. R8 / ProGuard & Build Verification
- Maintain `app/proguard-rules.pro` keep rules for:
  - `kotlinx.serialization` serializers/models
  - Room entities, DAOs, and generated database classes
  - Bundled SQLite driver (`androidx.sqlite.driver.bundled.**`)
  - `WorkManager` workers
  - Google AI Edge LiteRT-LM (`com.google.ai.edge.litertlm.**`) JNI & reflective classes
- Every PR must pass `./gradlew testDebugUnitTest assembleDebug assembleRelease`.

## 6. Release & CI Governance
- `meta.json` (emitted on release tag workflows) MUST be generated automatically by CI from Gradle / built APK output (`aapt2` / Gradle metadata), never hand-edited.
- **NEVER** create or push a release tag (`vX.Y.Z`) until the feature branch PR passes all CI unit tests and both debug and release builds.
