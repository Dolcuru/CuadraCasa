# CuadraCasa — Pendientes y Roadmap

> Última actualización: 23 de diciembre de 2026 (estado posterior a publicación de **v2.3.1**, `versionCode = 19`, en Google Play `alpha` y GitHub Releases).
> Mantener este archivo actualizado al cerrar cada iteración; está referenciado desde [AGENTS.md](AGENTS.md).

---

## 1. Medición y validación de mercado (corto plazo)
- [ ] **Revisar embudo de onboarding en Firebase Analytics** (`project: cuadracasa`) cuando haya mayor volumen de usuarios en `v2.1.2`+ (telemetría verificada y funcionando; **3 usuarios** al 22/12/2026):
  - Embudo principal: `onboarding_carousel_completed` → `demo_mode_started` → `connect_sheets_clicked` (`demo_banner` vs `login_screen`) → `oauth_sign_in_completed` *(renombrado desde `google_oauth_completed` por prefijo reservado de Firebase)* → `sheets_linked_success` (`create` vs `link`).
  - Adopción de mejoras: `csv_guide_opened` y `notifications_optin_enabled`.
- [ ] **Ejecutar Ronda 2 en MiroFish (pospuesto)** — se ejecutará más adelante, una vez avanzados otros pendientes, para validar impacto en conversión Día 1, disposición a pagar y prioridad real de v2.2.

---

## 2. Producto y desarrollo (Roadmap v2.2)
- [ ] **Parsers PDF nativos para otros bancos chilenos** en `StatementParserRegistry`:
  - **Ya soportados en PDF nativo:** **Banco Itaú** (TC + Cuenta Corriente) y **Banco BCI** (TC 2024–2026 + Cartola Cuenta Corriente Personas).
  - Pendiente conseguir PDFs de cartolas/estados de cuenta anonimizados de **Santander**, **Banco de Chile**, **BancoEstado**, **Falabella** y **Scotiabank** (el resto sigue entrando por CSV con guía integrada).
- [x] **Gastos recurrentes / cuentas fijas mensuales:** implementado 100% local en Room v5 (`RecurringExpenseEntity`, `RecurringExpenseDao`, `MIGRATION_4_5`), `RecurringExpensePlanner`, `NuevoGastoViewModel` y `RecurringExpensesSheet` / `DueRecurringBillsBanner` en **Registrar** (sin servidores propios ni permisos extra, con registro/omisión + Deshacer, edición de monto y limpieza por casa/reset). Cobertura en `RecurringExpenseTest.kt` y `CuadraCasaDatabaseInstrumentedTest.kt`.
- [ ] **Estrategia para hogares mixtos con iOS:** evaluar con datos reales si el flujo actual (planilla compartida en Google Sheets desde iPhone/navegador) es suficiente o si conviene una web app ligera / cliente iOS futuro.
- [ ] **Monetización (cuando termine la beta):** definir estructura (Freemium Pro mensual/anual vs pago único) y qué automatizaciones pasan a Pro según resultados de MiroFish + embudo real.
- [ ] **Calibrar notificaciones bancarias para otros bancos chilenos** (`BankNotificationParser` / `SupportedBank` en flavor `play`): hoy solo **Itaú** está validado con textos reales; conseguir ejemplos reales y confirmar `packageName` de **BCI**, **Banco de Chile**, **Santander**, **BancoEstado**, **Falabella**, **Scotiabank**, **MACH** y **Tenpo** (actualmente usan patrones genéricos).
- [x] **Separar plantillas rápidas e historial de categorías por casa/planilla:** implementado en `PreferencesRepository` (`EXPENSE_TEMPLATES_BY_HOUSEHOLD_JSON` y `CATEGORY_HISTORY_BY_HOUSEHOLD_JSON` indexados por `spreadsheetId`, con migración automática única desde claves globales heredadas, limpieza al quitar una casa inactiva y cobertura en `MultiHouseholdTest.kt`).
- [x] **Mejorar diagnóstico de error en autorización OAuth (`MainActivity`):** implementado (`GoogleAuthManager.diagnoseNonOkResolution` / `formatAuthorizationError` + `MainActivity.kt` + tests en `ValidationUtilsTest.kt`); inspecciona extras del `Intent` en `authResolutionLauncher` y `drivePickerLauncher` para distinguir cancelación del usuario vs error real de Google Play Services (ej. `DEVELOPER_ERROR` / `28444` / SHA-1, red, etc.).
- [x] **Archivado histórico de `Movimientos`:** implementado en `ArchiveHistoryPlanner`, `SheetsRepository.archiveMovimientosToHistorySheet` y `ArchiveHistorySheet` (accesible desde **Ajustes → Mantenimiento e historial**), con banner sugerido en `DatosScreen` desde `8.000` filas, verificación de saldos en `$0` (global y post-corte, tolerancia `±1 CLP`), cola local vacía y confirmación de `ID_UUID` antes de limpiar `Movimientos`; además se diferenciaron los timeouts HTTP de lectura (`10 s` auth/`mindicador.cl`, `30 s` Sheets/Drive, `60 s` archivado).

---

## 3. Distribución en Google Play Console y Google Cloud
- [ ] **Promoción de pista:** completar el requisito de cuenta personal en **`alpha`** (prueba cerrada: al menos **12 verificadores inscritos durante 14 días continuos**) para solicitar acceso a **`production`**, y decidir cuándo pasar por **`beta`** (prueba abierta).
- [ ] **Verificar propiedad y estado OAuth en Google Cloud Console (`project: cuadracasa`) — bloqueado hasta salir de `alpha`:** al publicar en producción, ejecutar **Verificar propiedad** en los clientes OAuth Android de Play App Signing (`81:D7`, `67:81` / `Cliente 2` y `BA:6E` / `Cliente3`, renombrándolos para mayor claridad) y comprobar en *Verificación del proyecto* el estado de los avisos **Usa flujos seguros** y **Autorización incremental** (ya implementado en código en `7b16241`).
- [x] **Ficha localizada opcional `es-CL`:** descartado como idioma separado — la API de Google Play confirmó que `es-CL` no está soportado (`HTTP 400: The requested language is not currently supported: es-CL`) y la ficha predeterminada `es-419` ya tiene publicado el copy exacto para Chile de [docs/playstore_listing_es_CL.md](docs/playstore_listing_es_CL.md).

---

## 4. Verificación en dispositivo y pruebas (QA)
- [ ] **Completar checklist de pruebas manuales E2E en dispositivo real** (referencia completa en [README.md](README.md#pruebas-manuales-requeridas-en-dispositivo)):
  - *Ya verificado en emulador `Medium_Phone_API_37.0` (API 37, APK release `v2.3.0`/`v2.3.1` con R8 + planilla real `CuadraCasa - Pruebas_QA`):*
    - OAuth 2.0 + `userinfo` en vivo (`google-http-client 2.2.1`), consentimiento incremental `drive.file` (`FullScreenConsentActivity`), cancelación limpia en `authResolutionLauncher` / `drivePickerLauncher`, reinicio en frío sin `accessToken` persistido, modo ejemplo, contraste tema claro/oscuro, escalado de fuente `1.3x` (sin truncamiento en `DemoModeBanner` ni detalle mensual de `ResumenCharts`), rotación y `ACTION_SEND` (app cerrada y en primer plano con `Registrar` ya instanciado).
    - Creación de planilla nueva (4 hojas) y sincronización real (`Movimientos` + recálculo `Liquidacion!A2:D30`), cuentas fijas mensuales con registro en 1 toque, y auto-reparación/edición de **Presupuesto** en locale `es_CL` (fórmulas `D:F` con `SUMPRODUCT + TO_TEXT` y `;`).
    - **Modo offline real:** 2 gastos registrados en modo avión (incl. suma inline `10000+5000 = $15.000`), badge `2 pend.`, y sincronización automática por lotes en `SyncMovimientosWorker` al reconectar con recálculo en vivo de `Resumen`, `Presupuesto` y `Liquidacion`.
    - **App Shortcuts (`Ver saldos`, `Registrar gasto`), exportación CSV (`FileProvider` → `cuadracasa_movimientos.csv`), vista multi-año (`2025` / `2026` en `Resumen`) y archivado histórico real (`Ajustes → Mantenimiento e historial → Historico_2025`)** con preflight, copia verificada por `ID_UUID`, limpieza en `Movimientos` y `Liquidacion` en `$0`, con 0 errores en `logcat`.
  - *Pendiente (requiere 2º dispositivo/cuenta, PDFs reales o apps bancarias reales):*
    - **OAuth 2.0 recuperación avanzada:** denegación parcial de scopes, recuperación automática ante `401` y diálogo de correo manual tras 2 respuestas `403` consecutivas en `userinfo`.
    - **Planilla compartida entre 2 dispositivos:** vinculación desde un segundo dispositivo/cuenta (Google Drive Picker / enlace) y validación de error `403`/`404` sin permisos de Editor.
    - **Presupuesto avanzado:** creación automática al cambiar de mes y diálogo de conflicto por `Updated_At` remoto (*Recargar del servidor* vs *Sobrescribir servidor*).
    - **Importación de cartolas PDF en dispositivo real:** comprobar la extracción de texto con `pdfbox-android` (`PDFTextStripper`) frente a PDFs reales de Itaú/BCI, deduplicación por `ID_UUID`, carga por lotes y recálculo de `Liquidacion` en vivo.
    - **Notificaciones bancarias reales (`flavor play`):** validar detección en vivo con notificaciones reales (Itaú y otros bancos de `SupportedBank`).
    - **Multi-casa en vivo y atajo *Pegar compra*:** cambiar entre 2+ planillas reales en Drive/Sheets y probar `shortcut_pegar_compra` con portapapeles real en Android 10+.
- [x] **Agregar pruebas instrumentadas (`app/src/androidTest/`):** agregadas `CuadraCasaDatabaseInstrumentedTest.kt` (DAOs en SQLite en memoria + `MigrationTestHelper` de Room `4 → 5`) y `NavigationAndUiInstrumentedTest.kt` (`Navigation 3` + `StateRestorationTester`, `DemoModeScreen` y `RecurringExpensesSheetContent`).

---

## 5. Plataforma, dependencias y deuda técnica
- [ ] **Actualizar Kotlin a `2.5.0+` (bloqueado por Hilt):** hoy fijado en `2.4.0` (`gradle/libs.versions.toml`) porque Hilt `2.61` soporta metadata hasta `2.4.0`; subir cuando haya una versión de Hilt compatible con metadata `2.5.0`.
- [x] **Migrar `google-http-client-gson` `1.x` → `2.x`:** migrado a `2.2.1` (`gradle/libs.versions.toml`), validado con tests unitarios (`play`/`direct`), R8 release acotado (`-66,4%` seeds) y lectura/escritura real en vivo en Google Drive/Sheets en emulador (`CuadraCasa - Pruebas_QA`).
- [x] **Migrar a Navigation 3 (`androidx.navigation3`):** migrado atómicamente a `navigation3-runtime` / `navigation3-ui` `1.2.2` y `lifecycle-viewmodel-navigation3` `2.11.1` con claves `@Serializable` (`RootKey`, `MainTabKey`), `NavigationState`, `Navigator`, decoradores `SaveableStateHolder` + `ViewModelStore` y `NavDisplay`. Cobertura en `Navigation3Test.kt` y `NavigationAndUiInstrumentedTest.kt`.
- [x] **Limpieza técnica y optimización R8:** des-trackeado `.idea/*` de git (`/.idea/` en `.gitignore`), movido `BankNotificationListenerService.kt` a `app/src/play/` y acotado `app/proguard-rules.pro` (sin reglas comodín `sheets.**` / `drive.**` ni reglas redundantes `ComponentRegistrar` / `ActionCallback`).
- [x] **Endurecimiento de buenas prácticas Android/Kotlin/Compose (Pasadas 1 y 2):**
  - Coroutines & DataStore: helpers `runCatchingCancellable` / `runCatchingNonFatal`, inyección de `@IoDispatcher` / `@DefaultDispatcher` (`DispatchersModule`), `safeData` + `.distinctUntilChanged()` en `PreferencesRepository`, `WidgetSnapshotDispatcher` con reintento tras fallo, limpieza del widget Glance (`CuadraCasaWidgetUpdater.clearSnapshot`) al cerrar sesión/reiniciar e I/O fuera del hilo principal en el widget.
  - Arquitectura y ViewModels: `ReauthCoordinator` + `AuthResolutionQueue` (eliminados callbacks de Activity en 9 ViewModels), eventos únicos sobre `Channel(Channel.BUFFERED)` en vez de `MutableSharedFlow()` sin buffer, extracción de `MainViewModel`, `CsvExportRepository`, `SheetsRowMapper`, `RecurringExpenseRepository` (desde `NuevoGastoViewModel`) y `ArchiveHistoryCoordinator` (desde `ConfiguracionViewModel`).
  - Compose & pruebas: orden de parámetros y `Modifier` en componentes clave, `rememberSaveable` / `rememberUpdatedState` en pantallas y snacks, sin `by lazy` en `UiState` y suite de tests de coroutines/repositorios con `kotlinx-coroutines-test` (`CoroutinesAndRepositoriesTest.kt`).
- [x] **Migración gradual de strings UI a `app/src/main/res/values/strings.xml` (4 fases):**
  - [x] **Fase 1 — Componentes compartidos y navegación:** base de recursos + `<plurals>` en `strings.xml`, `SignOutConfirmDialog`, `ManualEmailDialog`, `MovimientoCard`, `MainTopBar` y `CuadraCasaNavHost`.
  - [x] **Fase 2 — Onboarding y Modo Ejemplo:** `LoginScreen` (incl. `googleScopeDescriptionRes`), `CreateSpreadsheetScreen`, `LinkSpreadsheetScreen`, `DemoModeScreen` y `tools:locale="es"` + cantidades `many` en `<plurals>` de `strings.xml`.
  - [x] **Fase 3 — Flujo diario principal:** `NuevoGastoScreen`, `NuevoGastoComponents`, `RecurringExpensesSheet`, `DatosScreen`, `MovimientoEditorDialog` y `SaldosMovimientosScreen` (incl. `<plurals>` y `LocalResources`).
  - [x] **Fase 4 — Analítica, mantenimiento y ajustes:** `ResumenScreen`, `ResumenCharts`, `BalancePersonalScreen`, `PresupuestoScreen`, `CategoriasScreen`, `ImportarCartolaScreen`, `ConfiguracionScreen`, `ConfiguracionDialogs`, `ArchiveHistorySheet` y `LayoutCustomizationSheets` (todas las pantallas, diálogos y hojas Compose migradas; los mensajes dinámicos de ViewModels/catálogos internos se dejan en Kotlin hasta que se decida soporte multi-idioma).
