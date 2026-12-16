# CuadraCasa

Aplicación nativa para Android (Kotlin, Jetpack Compose, Material 3) para el control de gastos, ingresos, presupuestos y liquidación compartida de uno o más hogares (hasta **11 integrantes** por hogar), usando planillas de **Google Sheets** en Google Drive como única base de datos, sin servidores ni hostings externos.

## Funcionalidades Principales

- **Multi-hogar:** crea o vincula múltiples planillas de Google Sheets y alterna entre casas desde **Ajustes** o la barra superior.
- **Registro flexible (CLP y USD):** gastos, ingresos y transferencias (individuales o a múltiples receptores), sumas inline (`12500+4500`), conversión USD vía `mindicador.cl` (con caché de 24 h), gastos frecuentes (plantillas locales), pegar compras desde el portapapeles y cola offline-first con Room + WorkManager.
- **Importación de cartolas:** carga de archivos PDF y CSV bancarios (por ejemplo Itaú Chile) con clasificación automática de categorías, detección de duplicados y omisión de traspasos internos o pagos de tarjeta.
- **Presupuesto mensual:** control por categoría con ritmo del mes (*sobre ritmo* / *excedido*), copia de presupuestos del mes anterior y detección de conflictos remotos vía `Updated_At`.
- **Resumen familiar y liquidación:** balance neto mensual o anual, gráfico nativo de 12 meses en Canvas, top de categorías, aportes por integrante, cálculo mínimo de transferencias de liquidación y exportación CSV / compartir resumen.

## Stack Técnico

- **Package / Application ID:** `cl.cuadracasa.app`
- **SDK:** `minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`, **JDK 17**
- **Gradle / AGP / Kotlin / KSP:** AGP `9.5.3`, Kotlin `2.2.10` (`org.jetbrains.kotlin.plugin.compose`), KSP `2.3.6`
- **DI y Background:** Hilt `2.59.2`, `androidx.hilt` `1.2.0` (`hilt-work`, `hilt-navigation-compose`, ambos compiladores KSP), WorkManager `2.9.0` (con `WorkManagerInitializer` desactivado en Manifest y `Configuration.Provider` en `CuadraCasaApp`)
- **Flavors de distribución (`distribution`):** `play` (Google Play Store `.aab`) y `direct` (GitHub Releases `.apk` sin `NotificationListenerService` para evitar advertencias de Play Protect). Ambos comparten `applicationId = "cl.cuadracasa.app"`.
- **Persistencia local:** Room `2.8.5` (cola offline de movimientos pendientes y sugerencias locales), DataStore Preferences `1.1.1` (hogares guardados, `spreadsheetId` activo, perfil de usuario, plantillas, tema/Dynamic Color, caché USD 24 h y estado de sincronización `SyncStatus`)
- **UI y Tipografía:** Compose BOM `2024.11.00`, Material 3 `1.3.1` + `material3-window-size-class`, Navigation Compose `2.8.4`, fuente **Plus Jakarta Sans** con cifras tabulares (`tnum`) centralizadas, `material-icons-core` + vectores propios en `CuadraCasaIcons`
- **Documentos y APIs:** `pdfbox-android:2.0.27.0`, `play-services-auth:21.2.0` (`Identity.getAuthorizationClient`), `google-api-services-sheets:v4-rev20220927-2.0.0`, `google-api-services-drive:v3-rev20220815-2.0.0`, `google-http-client-gson:1.45.0` sobre `NetHttpTransport` y `GsonFactory` (sin Retrofit ni OkHttp)
- **Calidad y Tests:** `ktlint-cli:1.8.0` (`:app:ktlintCheck`) y JUnit `4.13.2`

> **Nota sobre dependencia Drive:** `v3-rev20220812-2.0.0` no está publicada en Maven Central; se usa la versión oficial equivalente de agosto 2022 `v3-rev20220815-2.0.0`.

## Estructura de la Planilla (`CuadraCasa_Gastos_Hogar`)

Al crear una planilla desde la app se generan exactamente 4 hojas:

1. **`Movimientos` (`A1:N1` — 14 columnas):** `ID_UUID`, `Fecha`, `Mes_Anio`, `Pagado_Por`, `Categoria`, `Descripcion`, `Moneda`, `Monto_Original`, `Tipo_Cambio`, `Monto_CLP`, `Modo_Reparto`, `Detalle_Reparto`, `Registrado_Por`, `Tipo_Movimiento`.
2. **`Presupuesto` (`A1:G1`):** `Categoria`, `Presupuesto_Mensual_CLP`, `Mes_Referencia`, `Gastado_Mes_CLP`, `Disponible_CLP`, `Porcentaje_Uso`, `Updated_At`.
3. **`Liquidacion` (`A1:D30`):**
   - Fila 1: encabezados `Integrante`, `Pagado_CLP`, `Corresponde_CLP`, `Saldo_Neto_CLP`.
   - Filas 2..12: saldos por integrante (hasta 11 integrantes).
   - Fila separadora vacía + encabezado `Deudor`, `Acreedor`, `Monto_CLP`.
   - Filas siguientes hasta fila 30: transferencias sugeridas (hasta 10 transferencias).
4. **`Configuracion` (`A1:C12` + `E1:F51`):**
   - `A1:C12`: `Email`, `Nombre`, `Porcentaje_Default` (hasta 11 integrantes).
   - `E1:F51`: `Categoria_Gasto`, `Categoria_Ingreso` (hasta 50 categorías por tipo).

## Limitación Conocida (Deduplicación Offline)

La deduplicación de movimientos en `SyncMovimientosWorker` se realiza leyendo `Movimientos!A2:N5000` al inicio del Worker, filtrando los `ID_UUID` ya existentes y luego ejecutando `values.append`. Este patrón (*leer y luego escribir*) **no es atómico entre dos dispositivos** que sincronicen exactamente al mismo tiempo el mismo UUID; dado que cada dispositivo genera un `UUID.randomUUID()` único por movimiento registrado localmente, es una limitación conocida y aceptable para el caso de uso del hogar.

## Funcionalidad en Pausa: Detección Automática de Compras Bancarias

El código base de detección automática de compras a partir de notificaciones bancarias permanece **dormido (inactivo)** en el repositorio a la espera de resolver la apelación / revisión de permisos sensibles en Google Play (y para evitar advertencias de Google Play Protect al distribuir APKs fuera de la tienda).

- **Qué hace:** escucha notificaciones de apps bancarias y de pagos en Chile, extrae comercio, monto y moneda de forma 100% local en el dispositivo y crea sugerencias para prellenar un movimiento en **Registrar**.
- **Por qué está inactivo hoy:**
  - El `<service>` con `android.permission.BIND_NOTIFICATION_LISTENER_SERVICE` está comentado en `app/src/play/AndroidManifest.xml` (y ausente en `main` y `direct`), por lo que ni `play` ni `direct` declaran ni solicitan el permiso en `1.4.2`.
  - En `ConfiguracionScreen.kt`, la tarjeta de acceso a notificaciones (con diálogo de Divulgación Destacada y consentimiento explícito ya implementado) se oculta automáticamente mientras `BankNotificationAccessHelper.isListenerServiceRegistered(context)` devuelva `false`.
  - En builds release con R8 (`isMinifyEnabled = true`), el servicio no referenciado queda excluido del binario final.
- **Archivos incluidos (dormidos):**
  - `app/src/main/java/cl/cuadracasa/app/data/notifications/BankNotificationListenerService.kt` — `NotificationListenerService` que filtra y procesa notificaciones bancarias entrantes.
  - `app/src/main/java/cl/cuadracasa/app/data/notifications/BankNotificationAccessHelper.kt` — verifica si el servicio está registrado/habilitado y abre el ajuste de acceso a notificaciones del sistema.
  - `app/src/main/java/cl/cuadracasa/app/domain/logic/BankNotificationParser.kt` — parser puro de texto para extraer comercio, monto y moneda (CLP/USD).
  - `app/src/test/java/cl/cuadracasa/app/BankNotificationParserTest.kt` — tests unitarios del parser y catálogo de bancos.
- **Cómo reactivarlo en el flavor `play` (`1.5.0`):**
  1. Descomentar el bloque `<service android:name=".data.notifications.BankNotificationListenerService" ...>` en `app/src/play/AndroidManifest.xml` (el flavor `direct` seguirá limpio para APKs de GitHub).
  2. La tarjeta de configuración con Divulgación Destacada volverá a mostrarse automáticamente en **Ajustes** solo en `play`.
  3. Antes de subir el `.aab` de `play` a Google Play, publicar la actualización de `docs/privacidad.html`, actualizar la ficha de Play Store y activar *Publicación administrada*.

## Guía de Diseño

Los principios visuales, tokens de color, tipografía, superficies, microcopy y pisos mínimos de accesibilidad están documentados en [`DESIGN.md`](DESIGN.md).

## Compilación y Verificación Local

```bash
./gradlew :app:ktlintCheck
./gradlew :app:testPlayDebugUnitTest :app:testDirectDebugUnitTest
./gradlew :app:assemblePlayDebug
./gradlew :app:bundlePlayRelease
./gradlew :app:assembleDirectRelease
```

## Pruebas Manuales Requeridas en Dispositivo

Las pruebas de OAuth 2.0, Google Drive/Sheets en vivo y planillas compartidas requieren ejecución manual en un dispositivo Android (o emulador con Google Play Services):

1. **Configuración previa en Google Cloud (`cuadracasa`):**
   - Verificar que el SHA-1 del keystore de debug coincida con el registrado en el Android Client ID.
   - Confirmar que las cuentas Google de prueba del hogar estén agregadas como *Test Users* en la pantalla de consentimiento OAuth.
2. **Flujo OAuth 2.0 y perfil:**
   - Abrir la app y pulsar **Iniciar sesión con Google**.
   - Aceptar los 4 scopes no sensibles solicitados (`drive.file`, `openid`, `userinfo.email`, `userinfo.profile`).
   - Probar denegar un scope para confirmar que se muestra el aviso en lenguaje claro y la opción de reintentar.
   - Verificar que al cerrar y volver a abrir la app se solicita nuevamente el token (el `accessToken` solo vive en memoria).
3. **Crear planilla del hogar:**
   - Probar sin conexión (modo avión): verificar que se muestra el Snackbar indicando que se requiere internet y no se crea ni encola trabajo.
   - Con conexión, ingresar correos de integrantes (hasta 10 adicionales) y pulsar **Crear planilla**.
   - Verificar en Google Drive la existencia de la planilla con exactamente 4 hojas (sin `Sheet1`/`Hoja 1`), fórmulas activas en `Presupuesto` y permisos de Editor compartidos.
4. **Compartir y vincular desde un segundo dispositivo (Google Drive Picker):**
   - Usar el botón **Compartir** en la barra superior para enviar el enlace canónico al segundo integrante.
   - En el segundo dispositivo, iniciar sesión con el correo invitado, pulsar **Vincular planilla existente**, elegir la planilla compartida mediante **Elegir planilla en Google Drive** (o pegar el enlace y pulsar **Autorizar y vincular enlace**) y verificar que se agrega a `Configuracion!A2:C12` y entra a la pantalla principal.
   - Probar cancelar el selector de Drive o seleccionar una planilla sin permiso de Editor (403/404) para verificar el mensaje de bloqueo.
5. **Nuevo Movimiento (CLP, USD y Modo Offline):**
   - Registrar un gasto en CLP (incluyendo suma inline `10000+5000`) y un gasto en USD (verificar carga de `mindicador.cl`, caché 24 h y edición manual).
   - Activar modo avión, registrar 2 movimientos, comprobar que quedan pendientes en Room y el indicador en la barra superior / **Datos**; reconectar internet y verificar que `SyncMovimientosWorker` sincroniza en lote y recalcula `Liquidacion!A2:D30`.
6. **Presupuesto (cambio de mes y concurrencia):**
   - Editar `Presupuesto_Mensual_CLP` de una categoría.
   - Para probar conflictos: abrir la pantalla **Presupuesto**, modificar `Updated_At` de una fila directamente en Google Sheets a una fecha futura, intentar guardar desde la app y comprobar que aparece el diálogo con **Recargar del servidor** y **Sobrescribir servidor**.
