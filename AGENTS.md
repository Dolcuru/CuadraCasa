# CuadraCasa — Guía de trabajo para agentes

## Entorno y comandos (Windows PowerShell 5.1)
- No usar `&&` en PowerShell 5.1; encadenar con `; if ($?) { ... }`.
- `JAVA_HOME`: `C:\Program Files\Android\Android Studio\jbr`.
- SDK Android: `C:\Users\dolcu\AppData\Local\Android\Sdk` (`compileSdk = 37.1`, `targetSdk = 37`, `minSdk = 26`).
- Verificación estándar antes de cerrar cambios:
  `.\gradlew.bat :app:ktlintCheck :app:detektPlayDebug :app:detektDirectDebug :app:koverVerifyPlayDebug :app:koverVerifyDomainLogic :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease`
- Pruebas instrumentadas (con emulador/dispositivo conectado):
  `.\gradlew.bat :app:connectedDirectDebugAndroidTest :app:connectedPlayDebugAndroidTest`
- **Builds release R8:** ejecutar `:app:bundlePlayRelease` y `:app:assembleDirectRelease` en invocaciones secuenciales separadas (y con serialización `r8Serial` activa en `app/build.gradle.kts`) para evitar que dos tareas `minify*WithR8` compitan por heap/CPU en paralelo.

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

## Exploración de código (CodeGraph)
- El repo cuenta con índice local de CodeGraph (`.codegraph/`, generado con `codegraph init`).
- Antes de encadenar `grep`/`find`/`read_file` para explorar flujos Kotlin, implementaciones o impacto de un cambio, usar la herramienta MCP `codegraph_explore` (o en CLI: `codegraph explore "<consulta>"`, `codegraph impact <símbolo>`, `codegraph affected <archivo>`).
- Si el índice queda desactualizado tras editar archivos, refrescarlo con `codegraph sync`.
- Para recursos Android (`app/src/main/res/`, referencias `R.*`) o código generado por Hilt/KSP/Room, complementar con las herramientas semánticas del IDE o lectura directa.

## Auditoría estándar (21 skills)
Cuando el usuario pida una auditoría completa del código de CuadraCasa, aplicar siempre estas **21 skills** como estándar (evitar `run-workflow` salvo que reduzca el gasto de tokens; corregir de inmediato los hallazgos abordables y registrar los de tamaño `M`/`L` divididos en fases en [PENDIENTES.md](PENDIENTES.md)):
- **Arquitectura, calidad, sync y R8 (5):** `ponytail-audit`, `kotlin-architecture-and-coverage`, `offline-sync-chaos-audit`, `ponytail-debt`, `r8-analyzer`.
- **Seguridad, privacidad, Play e IA (5):** `android-intent-security`, `android-permissions-security`, `play-policy-insights`, `firebase-analytics`, `ml-kit-genai-prompt-api`.
- **Memoria, ANR, APK y Glance (4):** `android-memory-and-strictmode-audit`, `anr-audit-and-fix`, `apk-size-and-baseline-profiles`, `glance-appwidget-updates-and-memory`.
- **Compose, UX, adaptabilidad y navegación (7):** `compose-visual-regression-audit`, `jetpack-compose-performance`, `impeccable`, `edge-to-edge`, `adaptive`, `navigation-3`, `navigation-event`.

## Git y privacidad
- Nunca commitear `.idea/*`, `.codegraph/*`, `local.properties`, `app/google-services.json`, `*.apk`, `*.aab` ni keystores.
- Nunca subir commits, tags ni publicar releases sin confirmación explícita del usuario.
- Los cambios se acumulan sin commitear hasta cerrar los pendientes de la iteración; la subida de versión se hace de una sola vez (no commitear por partes salvo que el usuario lo pida).
- **Cada subida de versión** debe actualizar también la página web (`docs/index.html`, y `docs/privacidad.html` si cambian datos/permisos) y la ficha de Play Store (`docs/playstore_listing_es_CL.md`, incl. novedades); ver skill `cuadracasa-release`.
- No incluir PII de pruebas reales en código ni en tests.

## Seguimiento y pendientes
- Revisar [PENDIENTES.md](PENDIENTES.md) al planificar nuevas iteraciones y actualizarlo al cerrar hitos, fases o releases.
- Cuando el usuario pida ver "los pendientes", listar únicamente los ítems abiertos (`[ ]`) en **dos bloques**:
  1. **Pendientes grandes (`Tamaño L`)**: mostrar cada iniciativa con su progreso (`X/N` fases), el detalle de sus fases (`[ ]`/`[x]`) y la **próxima fase recomendada** (con cuota estimada y archivos clave).
  2. **Resto de pendientes abiertos**: agrupados por sección/tamaño (Medición, Producto, Play/Cloud, QA, Plataforma y `Tamaño M`), indicando bloqueos si existen.

