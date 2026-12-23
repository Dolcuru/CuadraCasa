# CuadraCasa — Guía de trabajo para agentes

## Entorno y comandos (Windows PowerShell 5.1)
- No usar `&&` en PowerShell 5.1; encadenar con `; if ($?) { ... }`.
- `JAVA_HOME`: `C:\Program Files\Android\Android Studio\jbr`.
- SDK Android: `C:\Users\dolcu\AppData\Local\Android\Sdk` (`compileSdk = 37.1`, `targetSdk = 37`, `minSdk = 26`).
- Verificación estándar antes de cerrar cambios:
  `.\gradlew.bat :app:ktlintCheck :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease`

## Arquitectura y sabores
- Módulo único `:app` (`cl.cuadracasa.app`), Kotlin + Jetpack Compose + Material 3 + Hilt + Room + WorkManager + DataStore + Google Sheets/Drive API.
- **2 flavors (`distribution`):**
  - `play`: incluye lectura opcional local de notificaciones bancarias (`app/src/play/`). Se distribuye como AAB (`:app:bundlePlayRelease`) en Google Play.
  - `direct`: sin `NotificationListenerService` (`app/src/direct/`). Se distribuye como APK (`:app:assembleDirectRelease`) en GitHub Releases.
- Firma release leída desde `local.properties` (ignorado por git, nunca commitear).

## Reglas de diseño y código
- Seguir [DESIGN.md](DESIGN.md): *calm fintech* en *Operate mode*, elevación tonal `0.dp`, tokens en `MaterialTheme.semanticColors`, cifras tabulares (`tnum`) globales en `Type.kt`.
- **Nunca** agregar `material-icons-extended`; usar `material-icons-core` o añadir vectores puntuales en `ui/theme/CuadraCasaIcons.kt`.
- Usar `ClpAmountOutputTransformation` / `AmountOutlinedTextField` para montos CLP (no `VisualTransformation`), `rememberBottomSheetState` (no `rememberModalBottomSheetState`) y `LocalClipboard` (no `LocalClipboardManager`).
- Preservar estado en rotación/redimensionado (`rememberSaveable`, `AdaptiveContentContainer`) y áreas táctiles `>= 48.dp` sin clickables anidados.
- Preferir cambios mínimos y completos (estilo `ponytail`): 0 warnings de Kotlin, 0 errores `ktlint`, pruebas unitarias para lógica nueva no trivial.

## Git y privacidad
- Nunca commitear `.idea/*`, `local.properties`, `app/google-services.json`, `*.apk`, `*.aab` ni keystores.
- Nunca subir commits, tags ni publicar releases sin confirmación explícita del usuario.
- No incluir PII de pruebas reales en código ni en tests.

## Seguimiento y pendientes
- Revisar [PENDIENTES.md](PENDIENTES.md) al planificar nuevas iteraciones y actualizarlo al cerrar hitos o releases.

