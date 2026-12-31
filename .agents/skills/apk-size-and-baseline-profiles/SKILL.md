---
name: apk-size-and-baseline-profiles
description: Audits CuadraCasa APK/AAB size, resource/dependency bloat, and Baseline Profile packaging. Use when shrinking release artifacts, investigating binary size regressions, optimizing fonts/assets/resources, or verifying androidx.profileinstaller and :baselineprofile outputs.
---

# APK Size & Baseline Profiles Audit (CuadraCasa)

Scope: `:app` (`cl.cuadracasa.app`), flavors `play` (AAB for Google Play) and `direct` (APK for GitHub Releases), `minSdk = 26`, `targetSdk = 37`.
Environment: Windows PowerShell 5.1 (never `&&`/`||`; chain with `; if ($?) { ... }`), `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`, `python` (not `python3`), Android CLI `C:\Users\dolcu\AppData\Local\Android\Sdk\cmdline-tools\latest\bin\android.exe`.

## 1. Build Release Artifacts & Measure Size

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:bundlePlayRelease :app:assembleDirectRelease
```

Inspect artifacts with Android CLI + PowerShell Zip inspection:

```powershell
$androidExe = "C:\Users\dolcu\AppData\Local\Android\Sdk\cmdline-tools\latest\bin\android.exe"
& $androidExe analyze app\build\outputs\apk\direct\release\app-direct-release.apk
& $androidExe analyze app\build\outputs\bundle\playRelease\app-play-release.aab

Add-Type -AssemblyName System.IO.Compression.FileSystem
function Get-ZipBreakdown($path, $topN = 25) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path $path))
    try {
        $zip.Entries | Sort-Object CompressedLength -Descending | Select-Object -First $topN `
            @{N='CompressedKB';E={[math]::Round($_.CompressedLength/1KB,1)}}, `
            @{N='RawKB';E={[math]::Round($_.Length/1KB,1)}}, FullName | Format-Table -AutoSize
    } finally { $zip.Dispose() }
}
Get-ZipBreakdown "app\build\outputs\apk\direct\release\app-direct-release.apk"
```

## 2. Targeted Size Audits

### A. Locale & Resource Shrinking
- Verify `android.defaultConfig.resourceConfigurations` / `android.androidResources.localeFilters` in `app/build.gradle.kts` restricts unused translations from Play Services / Material / AndroidX (CuadraCasa targets Spanish `es`, `es-419`, `es-CL` + base).
- Verify `isShrinkResources = true` and `optimization { enable = true }` (R8 Full Mode) in `buildTypes.release`.
- Run `.\gradlew.bat :app:analyzePlayReleaseR8Config` after ProGuard/R8 edits; ensure `app/proguard-rules.pro` has no wildcard `-keep` rules (`sheets.**`, `drive.**`, `**`).

### B. AAR `assets/` Bloat (`pdfbox-android`)
- Inspect `assets/com/tom_roush/pdfbox/resources/cmap/` inside the APK/AAB.
- CJK CMaps (`UniCNS-*`, `UniGB-*`, `UniJIS-*`, `UniKS-*`, `Adobe-*`, `ETen*`, `KSC*`, etc.) add several MB for Asian PDF encodings unused by Chilean bank statements.
- **Must preserve:** `Identity-H`, `Identity-V`, `afm/`, `glyphlist/`, `ttf/`, `unicode/`, and `text/` (required by `PDFTextStripper` in `StatementFileReader` / `ItauStatementParser`).
- Exclude unwanted CMap patterns via `packaging.resources.excludes` or `androidResources.ignoreAssetsPattern` / packaging rules and re-run `StatementFileReaderInstrumentedTest`.

### C. Unused Java Resources
- Confirm `app/build.gradle.kts` `packaging.resources.excludes` strips:
  - `/META-INF/{AL2.0,LGPL2.1,DEPENDENCIES,INDEX.LIST}`
  - `/org/bouncycastle/pqc/**` (~4 MB post-quantum tables unused by PDFBox)
  - Unused signing/test artifacts (`**/*.p12`, `**/*.jks`, `google.p12`, `google.jks`, `META-INF/*.kotlin_module` if unused by reflection).

### D. Fonts & Typography (`tnum`)
- Inspect `app/src/main/res/font/plus_jakarta_sans_*.ttf` (`regular`, `medium`, `semibold`, `bold`).
- Check total compressed font size; evaluate a single variable TTF (`PlusJakartaSans[wght].ttf`) if `minSdk = 26` variable font axis (`wght`) renders identically and preserves `fontFeatureSettings = "tnum"` in `Type.kt`.

### E. Dependency Bloat
- Check transitive bloat (Guava, Apache HTTP, proto-lite, `material-icons-extended`):
  ```powershell
  .\gradlew.bat :app:dependencyInsight --configuration playReleaseRuntimeClasspath --dependency com.google.guava:guava
  .\gradlew.bat :app:dependencies --configuration playReleaseRuntimeClasspath | Select-String -Pattern "material-icons-extended|httpclient|bouncycastle"
  ```
- Confirm `material-icons-extended` is absent (only `material-icons-core` + `CuadraCasaIcons.kt`).

## 3. Baseline Profiles Verification

When `:baselineprofile` / `androidx.profileinstaller` is configured:
1. Check dependencies in `gradle/libs.versions.toml` and `app/build.gradle.kts` (`androidx.profileinstaller`, `baselineProfile` plugin/module if present).
2. Inspect generated profile inside release APK/AAB:
   ```powershell
   $zip = [System.IO.Compression.ZipFile]::OpenRead((Resolve-Path "app\build\outputs\apk\direct\release\app-direct-release.apk"))
   try {
       $zip.Entries | Where-Object { $_.FullName -match "baseline\.prof|startup-prof\.txt" } |
           Select-Object FullName, Length, CompressedLength
   } finally { $zip.Dispose() }
   ```
3. Verify `assets/dexopt/baseline.prof` exists, uncompressed size `< 1.5 MB` (Play Store hard limit), and `startup-prof.txt` covers `MainActivity`, `CuadraCasaApp`, Navigation 3 startup destinations, and Room initialization.

## Pass / Fail Checklist

| Check | Pass Criteria |
| :--- | :--- |
| APK/AAB size breakdown | Measured via `android.exe analyze` + `ZipFile`; top 25 entries justified |
| `localeFilters` / resource shrinking | `isShrinkResources = true`, unused non-`es` library locales filtered |
| `pdfbox-android` CMaps | CJK CMaps excluded; `Identity-H`/`Identity-V`, `afm/`, `glyphlist/`, `ttf/`, `unicode/`, `text/` intact |
| Java resources | `/org/bouncycastle/pqc/**`, `META-INF/*`, `*.p12`/`*.jks` excluded |
| Fonts | `plus_jakarta_sans_*.ttf` audited; `tnum` intact across `CuadraCasaTypography` |
| Dependencies | Zero `material-icons-extended`, zero `org.apache.httpcomponents`, R8 Full Mode enabled |
| Baseline Profile | `androidx.profileinstaller` present and `assets/dexopt/baseline.prof` < 1.5 MB (or flagged as missing gap if `:baselineprofile` not yet added) |

## Final Verification

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :app:ktlintCheck :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease
```
