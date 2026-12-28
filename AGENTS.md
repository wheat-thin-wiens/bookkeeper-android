---
name: bookkeeper-android
description: Android client for Bookkeeper book server
---

## Stack
- Kotlin 2.x + Jetpack Compose (Material 3) + Coroutines / `Flow`
- Gradle (Kotlin DSL) with Version Catalog (`gradle/libs.versions.toml`)
- Navigation: Jetpack Navigation Compose (type-safe routes)
- DI: Hilt (including `HiltWorker` for WorkManager)
- Networking: OkHttp + Retrofit + `kotlinx.serialization`
- API client & DTOs generated from `api/openapi.yaml` via OpenAPI Generator (`openApiGenerate`)
- Local persistence: Room (catalog cache, downloaded book index, offline reading outbox) + DataStore (preferences, server URL) + Android Keystore-backed encrypted storage (auth tokens)
- Background work: WorkManager (resumable book downloads via `Range`/`ETag`, background sync of reading progress/bookmarks/annotations)
- Image loading: Coil 3 (sharing the authenticated `OkHttpClient` for book covers)
- Reader: Readium Kotlin Toolkit for EPUB, Jetpack PDF (`androidx.pdf`) / `PdfRenderer` for PDF
- Testing: JUnit + MockK + Turbine (Flow testing) + Room in-memory DB + Compose UI Test

## Target Platforms
- Android 17+ (`minSdk = 37`, `compileSdk = 37`, `targetSdk = 37`)
- Phones, tablets, and foldables (adaptive Material 3 layouts)

## Layout
- `api/openapi.yaml` — public REST contract synced from `../bookkeeper-server/api/openapi.yaml`
- `app/` — application entrypoint, Hilt wiring, top-level navigation graph, adaptive scaffold
- `core/network/` — generated OpenAPI client/DTOs (do not hand-edit), OkHttp dynamic base-URL & auth interceptors, cover/file URL helpers
- `core/database/` — Room database, entities, DAOs, and offline sync outbox
- `core/storage/` — app-private downloaded book file store (keyed by `sha256`), encrypted token storage, user preferences
- `core/sync/` — WorkManager workers for book downloads and offline reading state reconciliation
- `core/ui/` — shared Compose primitives and Material 3 theme (no repository or API calls)
- `feature/auth/` — server URL setup, login / initial admin setup, personal API token creation, account/token management
- `feature/library/` — cover grid, reading list, search, author/series/tag/shelf views, filters
- `feature/book/` — book detail, download/offline controls, metadata editor, external provider match picker, shelf assignment
- `feature/reader/` — isolated EPUB (Readium) & PDF reader screens, bookmarks, highlights/annotations, progress tracking
- `feature/ingest/` — system document picker upload (`POST /books`) and embedded PDF highlight import prompt

## Commands
- `./gradlew assembleDebug` — build debug APK
- `./gradlew testDebugUnitTest` — run JVM unit tests
- `./gradlew connectedDebugAndroidTest` — run instrumented tests on a connected device/emulator
- `./gradlew lintDebug` — run Android Lint checks
- `./gradlew openApiGenerate` — regenerate API client & DTOs from `api/openapi.yaml`

## Hard Rules
- **Never duplicate backend DTOs by hand.** All `/api/v1` request/response models must come from code generated from `api/openapi.yaml`. If a field is missing, update `bookkeeper-server/api/openapi.yaml`, sync it to `api/openapi.yaml`, and re-run `./gradlew openApiGenerate`.
- **Dynamic server URL and Bearer token auth.** Never hardcode a server base URL. Users configure their Bookkeeper server URL on sign-in. Authenticate requests with a personal API token (`Authorization: Bearer <token>`) stored in Keystore-backed encrypted storage; never persist raw passwords.
- **Never mutate downloaded book files.** Store downloaded originals in app-private storage keyed by `BookFile.sha256` (mirroring server content addressing). Progress, bookmarks, and annotations live in Room and sync via the API—never write back into downloaded EPUB or PDF files.
- **Preserve cross-client reader compatibility with `bookkeeper-web`.**
  - EPUB `location` uses EPUB CFI (`epubcfi(...)`), with `progress` clamped to `[0.0, 1.0]`.
  - PDF `location` uses 1-based page strings (matching `page`), `progress` is `page / total`, and `AnnotationPosition.rects` use normalized `[0.0, 1.0]` page coordinates (`x`, `y`, `width`, `height`).
- **Offline-first for reading, server-authoritative for catalog edits.** Reading progress (debounced), bookmarks, and annotations persist to Room immediately and sync in the background via WorkManager. Metadata, shelf, and series edits wait for server confirmation, and external metadata suggestions never auto-overwrite user data.
- **No direct URL construction for book assets.** Always build cover (`/api/v1/books/{id}/cover`) and file download (`/api/v1/books/{id}/files/{fileId}`) URLs through `core/network/` helpers so dynamic base URLs, auth headers, and `Range`/`ETag` support stay consistent.
- **Keep the reader module isolated.** `feature/reader/` owns all Readium and PDF rendering dependencies so browsing and library screens remain decoupled and lightweight.
- **Strict unidirectional data flow (UDF).** Composables render immutable `StateFlow` UI state from ViewModels and emit user intents; never access Retrofit, Room, or filesystem APIs directly from UI composables.
- **Keep shared UI primitives minimal.** Only promote a composable to `core/ui/` when reused across 2+ feature modules.
- **Use the Gradle Version Catalog.** Declare all dependencies and plugin versions in `gradle/libs.versions.toml`; never hardcode versions in module `build.gradle.kts` files.

## Verification
Before finishing a task: run `./gradlew testDebugUnitTest`, `./gradlew lintDebug`, and `./gradlew assembleDebug`.

## API Design and Documentation
The REST API contract for `bookkeeper-server` is stored at `api/openapi.yaml` and should be kept in sync with `../bookkeeper-server/api/openapi.yaml`.
