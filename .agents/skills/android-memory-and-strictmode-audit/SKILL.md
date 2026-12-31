---
name: android-memory-and-strictmode-audit
description: Audits CuadraCasa runtime memory safety, stream/bitmap/temp-file lifecycle, coroutine/Context leaks, debug StrictMode hygiene, and heap profiling. Use when reviewing PDF/image receipt parsing, Glance widgets, ViewModels, Application startup, or investigating OOM/jank/leaks.
---

# Android Memory & StrictMode Audit (CuadraCasa)

Scope: `:app` (`cl.cuadracasa.app`), `CuadraCasaApp`, `ReceiptImageAnalyzer`, `StatementFileReader`, `CuadraCasaWidget`, ViewModels, and Hilt singletons.
Environment: Windows PowerShell 5.1 (never `&&`/`||`; use `; if ($?) { ... }`), `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`.

## 1. File Streaming, Temp Files & Resource Closing

- **No unbounded full-file buffering:**
  - Flag `readBytes()`, `ByteArrayOutputStream` over unbounded `Uri`/`InputStream`, or loading entire multi-MB CSV/PDF files into RAM when streaming (`BufferedReader.useLines`, `PDFTextStripper` page-bounded) is feasible.
  - Enforce size guards / magic header checks (`%PDF-`) and catch `SecurityException` on `ContentResolver.openInputStream` (`StatementFileReader`).
- **Guaranteed `.use {}` & `finally {}` cleanup:**
  - Every `InputStream`, `OutputStream`, `Reader`, `Cursor`, `ParcelFileDescriptor`, and PDFBox `PDDocument` MUST be closed via `.use { ... }` or `try { ... } finally { ... }`.
  - Temporary files in `cacheDir/exports/` and `cacheDir/receipts/` MUST be deleted in `finally {}` (and purged on camera cancel, sign-out, and app reset).

## 2. Bitmap Downsampling & Recycling

Audit `ReceiptImageAnalyzer` and image-loading paths:
- Decode bounds first (`BitmapFactory.Options().apply { inJustDecodeBounds = true }`), compute power-of-2 `inSampleSize` matching ML Kit / Gemini Nano target dimensions, then decode.
- Recycle temporary `Bitmap`s in `finally { bitmap.recycle() }` once `InputImage` / inference completes.
- Confirm `CuadraCasaWidget` (`GlanceAppWidget`) uses 0 runtime bitmaps (text/vectors only, staying well under Android 17 `WindowMetrics` RemoteViews bitmap limits).

## 3. Coroutine, ViewModel & Context Leak Prevention

- **Zero Context/UI leaks:**
  - Hilt `@Singleton` repositories and `ViewModel`s MUST NEVER retain `Activity`, `Fragment`, `View`, or non-application `Context` references (use `@ApplicationContext` only when required).
  - Never pass `Activity` lambdas into ViewModels; route auth/UI resolution through `ReauthCoordinator` / `AuthResolutionQueue`.
- **Flow & Dispatcher Hygiene:**
  - `StateFlow`s use `SharingStarted.WhileSubscribed(5_000L)`.
  - One-off events use `Channel(Channel.BUFFERED)` (not unbuffered `MutableSharedFlow`).
  - Heavy computation (`LiquidacionCalculator`, `ResumenCalculator`, `combine(...)` chains) runs on `@DefaultDispatcher` via `.flowOn(defaultDispatcher)`; file/DataStore/IPC (`GlanceAppWidgetManager`, `Settings.Global`, `ClipData.newUri`, camera temp URI creation) runs off `Dispatchers.Main` (`@IoDispatcher`).

## 4. Debug `StrictMode` Hygiene (`CuadraCasaApp`)

Check `CuadraCasaApp.onCreate()`:
- If `StrictMode` is enabled, it MUST be gated strictly behind `(applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0` — **never** active in release builds.
- Use `ThreadPolicy.Builder().detectAll().penaltyLog().build()` and `VmPolicy.Builder().detectLeakedClosableObjects().detectLeakedSqlLiteObjects().detectActivityLeaks().penaltyLog().build()` (avoid `penaltyDeath()` if GMS/Play Services or third-party OEM providers emit benign Binder/DiskRead calls).
- Inspect `logcat` during cold start + Receipt Scan + Import PDF + Sign-out:
  ```powershell
  adb logcat -d | Select-String -Pattern "StrictMode|LeakCanary|OutOfMemoryError|Cursor finalized"
  ```

## 5. Heap Profiling (`android-profiler` / `adb`)

When investigating memory growth or leaks:
1. Trigger GC and capture heap dump on debug build:
   ```powershell
   adb shell am dumpheap cl.cuadracasa.app /data/local/tmp/cuadracasa.hprof
   adb pull /data/local/tmp/cuadracasa.hprof .
   adb shell rm /data/local/tmp/cuadracasa.hprof
   ```
2. Use the `android-profiler` skill (or Android Studio Profiler) to inspect retained `Bitmap`, `PDDocument`, `Activity`, or `ViewModel` instances.
3. If using LeakCanary temporarily, keep it strictly `debugImplementation` and verify it is excluded from `playRelease` / `directRelease` before finishing.

## Pass / Fail Checklist

| Check | Pass Criteria |
| :--- | :--- |
| Streams & `PDDocument` | 100% closed via `.use {}` / `finally {}`; no unbounded `readBytes()` on large user files |
| Temp cache cleanup | `exports/` and `receipts/` temp files deleted in `finally {}`, on cancel, and on sign-out/reset |
| Bitmaps | `ReceiptImageAnalyzer` downsamples via `inJustDecodeBounds` + `inSampleSize` and calls `recycle()` in `finally {}` |
| Leak & threading hygiene | Zero `Activity`/`View` refs in VMs/singletons; `WhileSubscribed(5_000L)`; I/O & JSON/Bitmap work off `Main` |
| `StrictMode` | Gated on `ApplicationInfo.FLAG_DEBUGGABLE`, uses `penaltyLog()`, 0 app-owned violations in `logcat` |
| Heap / Profiler | Zero retained closed `Activity` or leaked `Bitmap`/`PDDocument` instances in heap dump |

## Verification Commands

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:ktlintCheck :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease
```
