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
- Play Store (AAB): `.\gradlew.bat :app:bundlePlayRelease` -> `app/build/outputs/bundle/playRelease/app-play-release.aab`
- GitHub directo (APK): `.\gradlew.bat :app:assembleDirectRelease` -> `app/build/outputs/apk/direct/release/app-direct-release.apk`

## 4. Smoke test en emulador
- Instalar `app-direct-release.apk` en emulador activo (`adb install -r`), verificar `versionCode`/`versionName`/`targetSdk` con `dumpsys package cl.cuadracasa.app`, probar pantalla principal + rotación y revisar `logcat` (0 crashes / 0 errores R8).

## 5. Notas de versión
- Entregar bloque `<es-419>...</es-419>` (<= 500 caracteres) listo para pegar en Play Console.

## 6. Commit, tag y GitHub Release (solo cuando el usuario confirme)
- Excluir `.idea/*` y archivos locales.
- Crear tag anotado `vX.Y.Z`, subir `main` y tag, y publicar con `gh release create vX.Y.Z "app\build\outputs\apk\direct\release\app-direct-release.apk#CuadraCasa-vX.Y.Z.apk"`.
