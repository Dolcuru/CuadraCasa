# CuadraCasa

Aplicación nativa para Android (Kotlin, Jetpack Compose, Material 3) para el control de gastos compartidos de un hogar (2 a 5 integrantes), usando una planilla de Google Sheets en Google Drive como única base de datos, sin servidores ni hostings externos.

## Stack Técnico

- **Package / Application ID:** `cl.cuadracasa.app`
- **SDK:** `minSdk = 26`, `targetSdk = 35`, `compileSdk = 35`, **JDK 17**
- **Gradle / AGP / Kotlin / KSP:** AGP `8.7.3`, Kotlin `2.0.21` (`org.jetbrains.kotlin.plugin.compose`), KSP `2.0.21-1.0.28`
- **DI y Background:** Hilt `2.56.2`, `androidx.hilt` `1.2.0` (`hilt-work`, `hilt-navigation-compose`, ambos compiladores KSP), WorkManager `2.9.0` (con `WorkManagerInitializer` desactivado en Manifest y `Configuration.Provider` en `CuadraCasaApp`)
- **Persistencia local:** Room `2.6.1` (cola offline de movimientos pendientes), DataStore Preferences `1.1.1` (`spreadsheetId`, perfil de usuario, caché USD 24h y estado de sincronización `SyncStatus`)
- **UI:** Compose BOM `2024.11.00`, Material 3 `1.3.1`, Navigation Compose `2.8.4`
- **Autenticación y APIs:** `play-services-auth:21.2.0` (`Identity.getAuthorizationClient`), `google-api-services-sheets:v4-rev20220927-2.0.0`, `google-api-services-drive:v3-rev20220815-2.0.0`, `google-http-client-gson:1.45.0` sobre `NetHttpTransport` y `GsonFactory` (sin Retrofit ni OkHttp).

> **Nota sobre dependencia Drive:** `v3-rev20220812-2.0.0` no está publicada en Maven Central; se usa la versión oficial equivalente de agosto 2022 `v3-rev20220815-2.0.0`.

## Estructura de la Planilla (`CuadraCasa_Gastos_Hogar`)

Al crear la planilla desde la app se generan exactamente 4 hojas:

1. **`Movimientos` (`A1:M1`):** `ID_UUID`, `Fecha`, `Mes_Anio`, `Pagado_Por`, `Categoria`, `Descripcion`, `Moneda`, `Monto_Original`, `Tipo_Cambio`, `Monto_CLP`, `Modo_Reparto`, `Detalle_Reparto`, `Registrado_Por`.
2. **`Presupuesto` (`A1:G1`):** `Categoria`, `Presupuesto_Mensual_CLP`, `Mes_Referencia`, `Gastado_Mes_CLP`, `Disponible_CLP`, `Porcentaje_Uso`, `Updated_At`.
3. **`Liquidacion` (`A1:D30`):**
   - Fila 1: encabezados `Integrante`, `Pagado_CLP`, `Corresponde_CLP`, `Saldo_Neto_CLP`.
   - Filas 2..6: saldos por integrante (máx. 5).
   - Fila 7: separadora vacía.
   - Fila 8: `Deudor`, `Acreedor`, `Monto_CLP`.
   - Filas 9..30: transferencias sugeridas (máx. 4).
4. **`Configuracion` (`A1:C6`):** `Email`, `Nombre`, `Porcentaje_Default` (columna reservada escrita siempre en `0`, nunca usada en cálculos).

## Limitación Conocida (Deduplicación Offline)

La deduplicación de gastos en `SyncMovimientosWorker` se realiza leyendo `Movimientos!A2:M5000` al inicio del Worker, filtrando los `ID_UUID` ya existentes y luego ejecutando `values.append`. Este patrón (*leer y luego escribir*) **no es atómico entre dos dispositivos** que sincronicen exactamente al mismo tiempo el mismo UUID; dado que cada dispositivo genera un `UUID.randomUUID()` único por gasto registrado localmente, es una limitación conocida y aceptable para el caso de uso del hogar.

## Compilación Local

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
```

## Pruebas Manuales Requeridas en Dispositivo

Las pruebas de OAuth 2.0, Google Drive/Sheets en vivo y planillas compartidas requieren ejecución manual en un dispositivo Android (o emulador con Google Play Services):

1. **Configuración previa en Google Cloud (`cuadracasa`):**
   - Verificar que el SHA-1 del keystore de debug coincida con el registrado en el Android Client ID (`284747912929-ir9if4t47o33mul78jsmm0evssplnmpj.apps.googleusercontent.com`).
   - Confirmar que las cuentas Google de prueba del hogar estén agregadas como *Test Users* en la pantalla de consentimiento OAuth.
2. **Flujo OAuth 2.0 y perfil:**
   - Abrir la app y pulsar **Iniciar sesión con Google**.
   - Aceptar los 5 scopes solicitados (`spreadsheets`, `drive.file`, `openid`, `userinfo.email`, `userinfo.profile`).
   - Probar denegar un scope para confirmar que se muestra el aviso del scope faltante y la opción de reintentar.
   - Verificar que al cerrar y volver a abrir la app se solicita nuevamente el token (el `accessToken` solo vive en memoria).
3. **Crear planilla del hogar:**
   - Probar sin conexión (modo avión): verificar que se muestra el Snackbar indicando que se requiere internet y no se crea ni encola trabajo.
   - Con conexión, ingresar 1 a 4 correos de integrantes y pulsar **Crear planilla**.
   - Verificar en Google Drive la existencia de `CuadraCasa_Gastos_Hogar` con exactamente 4 hojas (sin `Sheet1`/`Hoja 1`), fórmulas activas en `Presupuesto` y permisos de Editor compartidos.
4. **Compartir y vincular desde un segundo dispositivo:**
   - Usar el botón **Compartir** en la barra superior para enviar el enlace canónico al segundo integrante.
   - En el segundo dispositivo, iniciar sesión con el correo invitado, pulsar **Vincular planilla existente**, pegar el enlace y verificar que se agrega a `Configuracion!A2:C6` y entra a la pantalla principal.
   - Probar pegar un enlace sin permisos (403/404) para verificar el mensaje de bloqueo.
5. **Nuevo Gasto (CLP, USD y Modo Offline):**
   - Registrar un gasto en CLP (verificar que no aparece campo de tipo de cambio) y un gasto en USD (verificar carga de `mindicador.cl`, caché 24h y edición manual).
   - Activar modo avión, registrar 2 gastos, comprobar que quedan pendientes en Room y el indicador en **Saldos y Movimientos**; reconectar internet y verificar que `SyncMovimientosWorker` sincroniza en lote y recalcula `Liquidacion!A2:D30`.
6. **Presupuesto (cambio de mes y concurrencia):**
   - Editar `Presupuesto_Mensual_CLP` de una categoría.
   - Para probar conflictos: abrir la pantalla Presupuesto, modificar `Updated_At` de una fila directamente en Google Sheets a una fecha futura, intentar guardar desde la app y comprobar que aparece el diálogo con **Recargar del servidor** y **Sobrescribir servidor**.
