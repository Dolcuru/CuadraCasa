---
name: kotlin-architecture-and-coverage
description: Audits CuadraCasa Kotlin architecture, god-classes, DI constructor bloat, layer coupling, dead code, ktlint/Detekt complexity, and test coverage gaps across ViewModels, Workers, and Repositories. Use during refactoring, pre-release quality gates, or technical debt reviews.
---

# Kotlin Architecture & Coverage Audit (CuadraCasa)

Scope: `:app` (`cl.cuadracasa.app`, flavors `play` and `direct`). Aligns with `ponytail` minimalism: smallest clean split, zero speculative abstractions, zero unused helpers.
Environment: Windows PowerShell 5.1 (never `&&`/`||`; use `; if ($?) { ... }`), `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`.

## 1. Quick PowerShell Structural Metrics

Run from repo root to spot oversized files and bloated `@Inject` constructors:

```powershell
Get-ChildItem -Path app\src\main\java, app\src\play\java, app\src\direct\java -Recurse -Filter *.kt -ErrorAction SilentlyContinue |
    ForEach-Object {
        $lines = (Get-Content $_.FullName).Count
        if ($lines -gt 500) {
            [PSCustomObject]@{ Lines = $lines; File = $_.FullName.Replace((Get-Location).Path + "\", "") }
        }
    } | Sort-Object Lines -Descending | Format-Table -AutoSize
```

Check DI constructor parameter count (`@Inject constructor` / `@HiltViewModel` / `@AssistedInject`):

```powershell
python -c "
import pathlib, re
for p in pathlib.Path('app/src').rglob('*.kt'):
    t = p.read_text(encoding='utf-8', errors='ignore')
    for m in re.finditer(r'(?:@Inject|@AssistedInject)\s+constructor\s*\((.*?)\)', t, re.S):
        params = [x.strip() for x in m.group(1).split(',') if x.strip() and not x.strip().startswith('//')]
        if len(params) > 6:
            print(f'{len(params):2d} params | {p}')
"
```

## 2. Layer Coupling & Dependency Direction

Expected package direction:
`ui/` (Composables + `*ViewModel`) -> `domain/` (calculators, models, planners) & `data/` (repositories, DAOs, workers, remote/local).

Flag any violation:
- `ui/` importing `com.google.api.services.*`, `androidx.room.*` entities/DAOs directly, or `android.database.sqlite.*` (must go through repositories/domain).
- `domain/` importing `androidx.compose.*`, `android.content.Context`, `View`, or `Activity` (keep pure Kotlin + `Locale.ROOT` / `BigInteger`).
- `ViewModel` holding `Activity`, `Context` (unless `@ApplicationContext` where strictly needed, prefer repositories), or Compose `State` callbacks to Activities (use `ReauthCoordinator` / `AuthResolutionQueue` + `Channel(Channel.BUFFERED)`).

## 3. Dead Code & Unused Symbols

Before deleting any symbol, search **all** consumers:
- `app/src/main/`, `app/src/play/`, `app/src/direct/`
- `app/src/test/`, `app/src/androidTest/`
- `app/src/main/res/` (XML shortcuts, manifest receivers/services, Glance `previewLayout`)
- Prefer `studio_find_usages` for Kotlin/Android resource symbols, then confirm with `studio_grep`.

## 4. Style, Complexity & Coverage

1. **ktlint:** `.\gradlew.bat :app:ktlintCheck` (uses `.editorconfig`: 100-char line limit, `android_studio` style).
2. **Detekt (`dev.detekt:2.0.0-alpha.8`, type resolution):**
   - Run `.\gradlew.bat :app:detektPlayDebug :app:detektDirectDebug --console=plain`.
   - Config: `config/detekt/detekt.yml` (`warningsAsErrors: true`, Compose-friendly, zero overlap with `ktlint`).
   - Shared baseline: `config/detekt/baseline.xml` (only pre-existing Size-L complexity/size smells in `app/src/main/`; zero flavor-specific entries).
   - HTML/XML/SARIF/MD reports: `app/build/reports/detekt/`.
3. **Kover (`org.jetbrains.kotlinx.kover:0.9.11`):**
   - Reports: `.\gradlew.bat :app:koverLogPlayDebug :app:koverXmlReportPlayDebug :app:koverHtmlReportPlayDebug --console=plain` (outputs under `app/build/reports/kover/`).
   - Regression gates: `:app:koverVerifyPlayDebug` (`>= 25%` overall line coverage) and `:app:koverVerifyDomainLogic` (`>= 87%` line coverage across `cl.cuadracasa.app.domain.logic` and subpackages, reusing `playDebug` tests via `copyVariant`).
   - Audit gaps across:
     - `ui/**/*ViewModel.kt`
     - `data/sync/SyncMovimientosWorker.kt` & `data/**/*Repository.kt`
     - `domain/**/*Calculator.kt`, `*Planner.kt`, `*Parser.kt`
   - Verify non-trivial business logic uses `kotlinx-coroutines-test` (`StandardTestDispatcher` / `runTest`) with minimal fake repositories instead of heavy mocking frameworks.

## Pass / Fail Thresholds

| Metric | Pass | Fail / Action Required |
| :--- | :--- | :--- |
| File size (`*.kt` non-Preview) | `<= 700` lines (`<= 450` target for screens/VMs) | `> 700` lines -> split cohesive coordinator/step/helper |
| DI constructor params | `<= 8` parameters (`<= 6` target) | `> 8` parameters -> extract domain coordinator/repository |
| Layer boundaries | Zero `ui/` -> Room DAO/Google API imports; zero Android UI in `domain/` | Any cross-layer leak |
| Dead code | Zero unused public helpers/methods across `main`, `play`, `direct`, `test`, `androidTest`, `res` | Any orphaned helper/class |
| `ktlintCheck` | 0 errors, 0 Kotlin compiler warnings | Any ktlint violation or warning |
| Coverage (VM / Worker / Repo / Domain) | Every critical branch (sync retry, transactions, calculators, parsers, multi-household) has unit tests; Kover thresholds met if configured | Untested financial math, sync retry, or Room transaction paths |

## Verification Commands

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:ktlintCheck :app:detektPlayDebug :app:detektDirectDebug :app:koverVerifyPlayDebug :app:koverVerifyDomainLogic :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease
```
