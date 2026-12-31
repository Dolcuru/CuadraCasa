---
name: offline-sync-chaos-audit
description: Audits CuadraCasa offline-first Room and Google Sheets synchronization for atomicity, concurrency, error recovery, multi-household cache safety, and migrations. Use when modifying SyncMovimientosWorker, SheetsRepository, Room DAOs/migrations, or multi-household state.
---

# Offline Sync & Chaos Audit (CuadraCasa)

Scope: `:app` (`cl.cuadracasa.app`), Room (`CuadraCasaDatabase` + `app/schemas/`) <-> Google Sheets/Drive (`SheetsRepository`, `SheetsApiExecutor`, `SyncMovimientosWorker`).
Environment: Windows PowerShell 5.1 (never `&&`/`||`; use `; if ($?) { ... }`), `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`.

## 1. Room Atomicity & Migrations

- Inspect `CuadraCasaDatabase` and all DAOs/repositories performing multi-step writes (`RecurringExpenseRepository`, `BankSuggestionRepository`, `BillSplitRepository`, `AuthOnboardingViewModel` sign-out/reset):
  - Multi-table or read-modify-write local updates MUST execute inside `@Transaction` or `database.withTransaction { ... }`.
  - Recording a recurring bill or bank suggestion + inserting the pending `Movimiento` MUST be atomic so undo/worker runs never leave orphaned states.
  - Undo of dismissed bank suggestions MUST check whether the corresponding `Movimiento` is still pending (never resurrect suggestions already synced by `SyncMovimientosWorker`).
- Inspect `app/schemas/cl.cuadracasa.app.data.local.db.CuadraCasaDatabase/` and `CuadraCasaDatabaseInstrumentedTest.kt`:
  - Every `MIGRATION_X_Y` must have an exported JSON schema and an instrumented `MigrationTestHelper` test validating schema + data preservation.

## 2. Idempotency, Concurrency & Partial-Write Rollback

- **UUID Deduplication (`ID_UUID`):**
  - Every `Movimiento` batch append (`SyncMovimientosWorker`) and historical archive copy (`ArchiveHistoryPlanner` / `SheetsRepository.archiveMovimientosToHistorySheet`) MUST read existing `ID_UUID` values or verify confirmation before deleting local pending rows or clearing `Movimientos`.
- **Concurrency Guards (`Mutex`):**
  - Verify `Mutex` or WorkManager unique work (`ExistingWorkPolicy`) prevents parallel sync/write races between UI-triggered sync, `SyncMovimientosWorker`, and `RecurringExpenseRepository` / `SheetsRepository`.
- **In-Flight Offline Edits:**
  - Verify editing or deleting a pending offline row while `SyncMovimientosWorker` is mid-flight propagates safely without overwriting newer user edits or re-uploading deleted items.
  - Verify local pending queue rows are deleted **only after** remote `SheetsRepository` write confirmation succeeds.

## 3. HTTP Failure, Auth & Timeout Resilience

Audit `SyncMovimientosWorker` + `SheetsApiExecutor`:
- **`401 Unauthorized`:** clears cached OAuth token (`clearCachedToken`), attempts `GoogleAuthManager.requestSilentAuthorization`, retries cleanly without infinite reauth loops (`ReauthCoordinator` / `launchWithReauthRetry`).
- **`403 Forbidden` / `404 Not Found`:** never retries infinitely; maps to clear Spanish error (e.g. read-only shared sheet vs missing file) and preserves local pending queue intact.
- **`429 Too Many Requests` / `5xx` / `SocketTimeoutException`:** returns `Result.retry()` with backoff in `SyncMovimientosWorker`; respects differentiated HTTP read timeouts (`10 s` auth/`mindicador.cl`, `30 s` Sheets/Drive, `60 s` archive).
- **Optimistic Concurrency in `Presupuesto`:** verifies `Updated_At` conflict detection triggers reload/overwrite resolution cleanly on concurrent 2-device edits.

## 4. Multi-Household Cache & Formula Locale Safety

- **Household Switch / Sign-Out / Reset:**
  - `SheetsRepository.notifyDataSourceChanged()` MUST clear `upgradedPresupuestoSheets`, `spreadsheetArgSeparators`, and call `bumpDataVersion()`.
  - Verify every household-switch, reset, and sign-out path (`AuthOnboardingViewModel`, `ConfiguracionViewModel`) invokes `notifyDataSourceChanged()`, clears Room tables atomically, clears `PreferencesRepository` per-household state (`EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON`, `CATEGORY_HISTORY_BY_HOUSEHOLD_JSON` on removal), and resets `CuadraCasaWidgetUpdater.clearSnapshot`.
- **Formula Separator Cache (`spreadsheetArgSeparators`):**
  - Chilean `es_CL` sheets use `;` (`SUMPRODUCT` + `TO_TEXT`) while `en_US` uses `,`.
  - Confirm `spreadsheetArgSeparators` is keyed by `spreadsheetId`, cleared on `notifyDataSourceChanged()`, and **never caches a fallback guess** when the metadata/formula probe fails.
  - Confirm numeric/formula formatting uses `Locale.ROOT` / `Locale.US`, never device default locale.

## Pass / Fail Checklist

| Area | Pass Criteria |
| :--- | :--- |
| Room atomicity | All multi-step local writes wrapped in `@Transaction` / `withTransaction` |
| Idempotency & rollback | `ID_UUID` deduplication verified before delete/archive; local queue survives failed remote calls |
| Concurrency | `Mutex` + WorkManager unique policy prevent duplicate inserts/sync races |
| `401`/`403`/`429`/timeout | `401` refreshes silently once; `403`/`404` fails cleanly without data loss; `429`/timeouts retry via WorkManager |
| Multi-household & locale | `notifyDataSourceChanged()` called on switch/sign-out; `spreadsheetArgSeparators` not poisoned on error; `Locale.ROOT` for serialization |
| Room migrations | Latest schema JSON exists under `app/schemas/`; `CuadraCasaDatabaseInstrumentedTest` tests migrations |

## Verification Commands

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest
# With emulator/device connected:
.\gradlew.bat :app:connectedDirectDebugAndroidTest :app:connectedPlayDebugAndroidTest
```
