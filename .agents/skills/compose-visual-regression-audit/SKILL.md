---
name: compose-visual-regression-audit
description: Audits CuadraCasa Jetpack Compose UI for visual regressions, accessibility, @Preview matrix coverage, and DESIGN.md compliance. Use when building or modifying Compose screens, themes, palettes, adaptive layouts, Glance widgets, or accessibility semantics.
---

# Compose Visual & Accessibility Regression Audit (CuadraCasa)

Scope: `:app` (`cl.cuadracasa.app`) Jetpack Compose screens, components, `ui/theme/`, and `CuadraCasaWidget`. Ground truth: [DESIGN.md](../../../DESIGN.md).
Environment: Windows PowerShell 5.1 (never `&&`/`||`; use `; if ($?) { ... }`), `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`, Android CLI `C:\Users\dolcu\AppData\Local\Android\Sdk\cmdline-tools\latest\bin\android.exe`.

## 1. `@Preview` Matrix Coverage

Verify key screens and components define or are covered by `@Preview` configurations across:
1. **10 Palettes (`AppThemeOption`):** `MATERIAL_YOU`, `FINTECH_NEOBANK`, `CYBER_CLEAN`, `WARM_MINIMALISM`, `DOPAMINE_PASTEL`, `TECH_MINIMALIST`, `PACIFIC_OCEAN`, `BOTANICAL_SAGE`, `CORAL_SUNSET`, `GRAPHITE_GOLD` (light + dark, verifying WCAG AA contrast >= 4.5:1 text / >= 3:1 large text & icons).
2. **Font Scaling:** `fontScale = 1.0f`, `1.35f` (currency toggle stacking in `Registrar`), and `2.0f` (KPI stacking in `Resumen`, `FlowRow` chips, no clipped text or fixed `height(...)` on text containers).
3. **Adaptive Widths:** Compact (`360dp`/`411dp`) vs Expanded (`840dp`+ / `1200dp` 2-column `AdaptiveContentContainer`).

## 2. Render & Visual Lint Execution

Use IDE Compose preview tools (prefer when Android Studio MCP is active) or Android CLI:
- Render previews with `studio_render_compose_preview` (or prototype variations via `studio_show_in_memory_compose_preview`).
- Run automated accessibility/contrast/typography/layout checks with `studio_visual_lint_service_tool` on target `@Preview` functions.
- Alternatively via Android CLI:
  ```powershell
  $androidExe = "C:\Users\dolcu\AppData\Local\Android\Sdk\cmdline-tools\latest\bin\android.exe"
  & $androidExe preview --help
  ```
- Verify live rotation & state restoration in `NavigationAndUiInstrumentedTest.kt` (`StateRestorationTester`).

## 3. `DESIGN.md` & CuadraCasa Compose Rules

Audit target files against these mandatory project rules:
- **Color & Elevation:**
  - Zero hardcoded `Color(0xFF...)` in UI screens; financial status uses `MaterialTheme.semanticColors` (`positive`, `warning`, `negative`, and `*Container` tokens).
  - Tonal elevation `0.dp` (`surfaceContainerLow` cards without `1.dp` border spam; group homogeneous rows in one `surfaceContainerLow` card separated by `HorizontalDivider(color = outlineVariant)`).
  - Status never conveyed by color alone (always include `+`/`-` sign or explicit badge label).
- **Typography:**
  - `fontFeatureSettings = "tnum"` is set globally on all 15 `CuadraCasaTypography` styles in `Type.kt`; zero per-screen `.copy(fontFeatureSettings = "tnum")` overrides.
- **Icons:**
  - Only `androidx.compose.material.icons.*` (`material-icons-core`) and `CuadraCasaIcons.kt`. **Never** `material-icons-extended`.
- **Forms, Modals & Clipboard:**
  - CLP amounts MUST use `AmountOutlinedTextField` / `ClpAmountOutputTransformation` (never `VisualTransformation`).
  - Bottom sheets MUST use `rememberBottomSheetState` (never `rememberModalBottomSheetState`).
  - Clipboard MUST use `LocalClipboard` (never `LocalClipboardManager`).
- **State & Layout Safety:**
  - Preserve state across rotation/resizing (`rememberSaveable`, `AdaptiveContentContainer`, `imePadding()`).
  - Avoid `BoxWithConstraints` inside `LazyColumn` items (use `LocalWindowInfo`); provide `key` and `contentType` on `LazyColumn`/`LazyRow` items.
  - Respect `rememberReducedMotionEnabled()` for animations/auto-scroll.
- **Accessibility (a11y):**
  - Touch targets `>= 48.dp × 48.dp` for all interactive controls.
  - Zero nested clickables (no `.clickable`/button inside another `.clickable`/`.toggleable` row); use `Switch` with `.toggleable` on parent row only when appropriate.
  - `Modifier.semantics { heading() }` on section headers; `semantics(mergeDescendants = true) {}` on read-only summary cards; descriptive `contentDescription` on charts/progress/loading.

## Pass / Fail Checklist

| Check | Pass Criteria |
| :--- | :--- |
| Preview matrix | Light/dark, `AppThemeOption` palettes, `fontScale` `1.35x`/`2.0x`, compact/expanded verified |
| Visual lint | `studio_visual_lint_service_tool` reports 0 contrast, touch-target, or clipping errors |
| Design tokens | `MaterialTheme.semanticColors`, `0.dp` tonal elevation, global `tnum`, `material-icons-core`/`CuadraCasaIcons` only |
| CuadraCasa APIs | Uses `AmountOutlinedTextField`/`ClpAmountOutputTransformation`, `rememberBottomSheetState`, `LocalClipboard`, `rememberSaveable` |
| Accessibility | All touch targets `>= 48.dp`, 0 nested clickables, headings/merged semantics/chart descriptions present |

## Verification Commands

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:ktlintCheck :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease
# With emulator/device connected:
.\gradlew.bat :app:connectedDirectDebugAndroidTest :app:connectedPlayDebugAndroidTest
```
