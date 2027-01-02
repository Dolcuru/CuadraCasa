---
name: cuadracasa-release
description: Flujo estándar de verificación, empaquetado firmado y publicación de releases de CuadraCasa (Google Play AAB flavor play + GitHub Release APK flavor direct). Usar cuando el usuario pida preparar, subir versión, compilar release o publicar una versión de CuadraCasa.
---

# CuadraCasa Release Workflow

Sigue este orden exacto y no publiques ni hagas `git push` sin confirmación explícita del usuario.

## 1. Subir versión
- Editar `versionCode` (+1) y `versionName` en `app/build.gradle.kts`.

## 2. Verificación completa (0 warnings, 0 errores)
En Windows PowerShell 5.1 (con `JAVA_HOME = C:\Program Files\Android\Android Studio\jbr`):
1. `.\gradlew.bat :app:ktlintCheck :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest :app:lintVitalPlayRelease :app:lintVitalDirectRelease`
2. Revisar que la compilación Kotlin no emita warnings nuevos.

## 3. Generar artefactos firmados (R8)
> **Importante:** ejecutar cada flavor en una invocación separada (secuencial, nunca juntos en un mismo `gradlew` paralelo) para evitar contención de heap/CPU de R8 Full Mode. Además `app/build.gradle.kts` serializa `minify*WithR8` mediante `BuildService` (`maxParallelUsages = 1`).
- Play Store (AAB): `.\gradlew.bat :app:bundlePlayRelease` -> `app/build/outputs/bundle/playRelease/app-play-release.aab`
- GitHub directo (APK): `.\gradlew.bat :app:assembleDirectRelease` -> `app/build/outputs/apk/direct/release/app-direct-release.apk`

## 4. Smoke test en emulador
- Instalar `app-direct-release.apk` en emulador activo (`adb install -r`), verificar `versionCode`/`versionName`/`targetSdk` con `dumpsys package cl.cuadracasa.app`, probar pantalla principal + rotación y revisar `logcat` (0 crashes / 0 errores R8).

## 5. Notas de versión, página web y ficha de Play Store (obligatorio en cada subida de versión)
- Preparar texto plano (<= 500 caracteres) para `es-419` (y bloque `<es-419>...</es-419>` si se pega manual).
- Actualizar la página web (`docs/index.html`): badge y footer con `vX.Y.Z`, título "Ya disponible en CuadraCasa vX.Y" y tarjetas de funciones nuevas o cambiadas (bancos PDF soportados, utilidades, apariencia, etc.).
- Revisar `docs/privacidad.html` (y `docs/terminos.html` si aplica) si la versión agrega datos locales, permisos, servicios externos o analítica; actualizar fecha de "Última actualización".
- Actualizar `docs/playstore_listing_es_CL.md`: "¿QUÉ INCLUYE CUADRACASA vX.Y?", viñetas de funciones, "Novedades en vX.Y.Z" (= notas de versión) y largos de caracteres (título <= 30, breve <= 80, completa <= 4.000, novedades <= 500).

## 6. Commit, tag, GitHub Release y Google Play (solo cuando el usuario confirme)
- Excluir `.idea/*` y archivos locales (`local.properties`, keystores, JSON de cuenta de servicio).
- Crear tag anotado `vX.Y.Z`, subir `main` y tag.
- Publicar APK directo en GitHub Releases:
  `gh release create vX.Y.Z "app\build\outputs\apk\direct\release\app-direct-release.apk#CuadraCasa-vX.Y.Z.apk"`
- Publicar AAB en Google Play Console (vía `PLAY_SERVICE_ACCOUNT_JSON` en `local.properties`):
  - Verificar conexión: `python scripts/publish_play.py --check`
  - Subir a prueba cerrada (`alpha`, o `production` / `--status draft` según indique el usuario):
    `python scripts/publish_play.py --aab app/build/outputs/bundle/playRelease/app-play-release.aab --track alpha --release-name "X.Y.Z" --notes "..." --status completed`
