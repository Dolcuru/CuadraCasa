# CuadraCasa — Pendientes y Roadmap

> Última actualización: 22 de diciembre de 2026 (estado posterior a publicación de **v2.1.2**, `versionCode = 16`, en Google Play `alpha`, GitHub Releases y `cuadracasa.cl`).
> Mantener este archivo actualizado al cerrar cada iteración; está referenciado desde [AGENTS.md](AGENTS.md).

---

## 1. Medición y validación de mercado (corto plazo)
- [ ] **Revisar embudo de onboarding en Firebase Analytics** (`project: cuadracasa`) cuando haya volumen inicial de usuarios en `v2.1.2`:
  - Embudo principal: `onboarding_carousel_completed` → `demo_mode_started` → `connect_sheets_clicked` (`demo_banner` vs `login_screen`) → `google_oauth_completed` → `sheets_linked_success` (`create` vs `link`).
  - Adopción de mejoras: `csv_guide_opened` y `notifications_optin_enabled`.
- [ ] **Ejecutar Ronda 2 en MiroFish** (si aplica) para validar impacto de v2.1.2 en conversión Día 1, disposición a pagar y prioridad real de v2.2.

---

## 2. Producto y desarrollo (Roadmap v2.2)
- [ ] **Parsers PDF nativos para otros bancos chilenos** en `StatementParserRegistry`:
  - Conseguir PDFs de cartolas/estados de cuenta anonimizados de **BCI**, **Santander**, **Banco de Chile**, **BancoEstado**, **Falabella** y **Scotiabank** (hoy solo Banco Itaú soporta PDF nativo; el resto entra por CSV con guía integrada).
- [ ] **Gastos recurrentes / cuentas fijas mensuales:** evaluar recordatorios o precarga automática mensual (arriendo, dividendo, luz, agua, internet) respetando la arquitectura local + Google Sheets sin servidores propios.
- [ ] **Estrategia para hogares mixtos con iOS:** evaluar con datos reales si el flujo actual (planilla compartida en Google Sheets desde iPhone/navegador) es suficiente o si conviene una web app ligera / cliente iOS futuro.
- [ ] **Monetización (cuando termine la beta):** definir estructura (Freemium Pro mensual/anual vs pago único) y qué automatizaciones pasan a Pro según resultados de MiroFish + embudo real.
- [ ] **Calibrar notificaciones bancarias para otros bancos chilenos** (`BankNotificationParser` / `SupportedBank` en flavor `play`): hoy solo **Itaú** está validado con textos reales; conseguir ejemplos reales y confirmar `packageName` de **BCI**, **Banco de Chile**, **Santander**, **BancoEstado**, **Falabella**, **Scotiabank**, **MACH** y **Tenpo** (actualmente usan patrones genéricos).
- [ ] **Separar plantillas rápidas e historial de categorías por casa/planilla:** en `PreferencesRepository` (`EXPENSE_TEMPLATES_JSON` y `CATEGORY_HISTORY_JSON`) siguen guardándose de forma global por dispositivo en vez de por `spreadsheetId`, por lo que al usar 2 o más casas se mezclan sugerencias y plantillas entre hogares.
- [ ] **Mejorar diagnóstico de error en autorización OAuth (`MainActivity`):** cuando `authResolutionLauncher` recibe `resultCode != RESULT_OK`, hoy siempre muestra *"Autorización cancelada. Operación detenida."* sin diferenciar cancelación del usuario vs error real de Google Play Services (ej. SHA-1 o configuración).
- [ ] **Archivado histórico de `Movimientos` (largo plazo / baja prioridad):** al superar ~8.000–10.000 filas (5–10 años de uso) definir/documentar o asistir el archivado de años cerrados a una pestaña `Historico_YYYY_YYYY` (exigiendo saldos en `$0` antes de mover filas) y revisar `HTTP_READ_TIMEOUT_MS` (`10 s` en `Constants.kt`).

---

## 3. Distribución en Google Play Console y Google Cloud
- [ ] **Promoción de pista:** completar el requisito de cuenta personal en **`alpha`** (prueba cerrada: al menos **12 verificadores inscritos durante 14 días continuos**) para solicitar acceso a **`production`**, y decidir cuándo pasar por **`beta`** (prueba abierta).
- [ ] **Verificar propiedad y estado OAuth en Google Cloud Console (`project: cuadracasa`):** ahora que la app ya está publicada en Play Store (`alpha`), ejecutar **Verificar propiedad** en los clientes OAuth Android de Play App Signing (`81:D7`, `67:81` / `Cliente 2` y `BA:6E` / `Cliente3`, renombrándolos para mayor claridad) y comprobar en *Verificación del proyecto* el estado de los avisos **Usa flujos seguros** y **Autorización incremental** (ya implementado en código en `7b16241`).
- [ ] **Ficha localizada opcional `es-CL`:** decidir si mantener solo `es-419` (ya actualizada y publicada) o duplicar una ficha específica para Chile (`es-CL`) usando [docs/playstore_listing_es_CL.md](docs/playstore_listing_es_CL.md).

---

## 4. Verificación en dispositivo y pruebas (QA)
- [ ] **Ejecutar checklist de pruebas manuales E2E en dispositivo real** (referencia completa en [README.md](README.md#pruebas-manuales-requeridas-en-dispositivo)):
  - **OAuth 2.0 y perfil:** concesión y denegación de scopes (`drive.file` incremental), reinicio en frío sin `accessToken` persistido, recuperación automática ante `401` y diálogo de correo manual tras 2 respuestas `403` consecutivas en `userinfo`.
  - **Planilla compartida entre 2 dispositivos:** bloqueo offline al crear planilla, creación con 4 hojas + compartir URL canónica, vinculación desde un segundo dispositivo (Google Drive Picker / enlace) y validación de error `403`/`404` sin permisos de Editor.
  - **Modo offline real:** registrar movimientos en modo avión, comprobar pendientes en Room y verificar sincronización por lotes en `SyncMovimientosWorker` + recálculo de `Liquidacion!A2:D30` al reconectar.
  - **Presupuesto en vivo:** creación automática al cambiar de mes y diálogo de conflicto por `Updated_At` remoto (*Recargar del servidor* vs *Sobrescribir servidor*).
  - **Importación de cartolas PDF en dispositivo real:** comprobar la extracción de texto con `pdfbox-android` (`PDFTextStripper`) frente a PDFs reales de Itaú, deduplicación por `ID_UUID`, carga por lotes y recálculo de `Liquidacion` en vivo.
  - **Notificaciones bancarias y texto compartido (`flavor play` / `direct`):** validar detección en vivo con notificaciones reales (Itaú y otros bancos de `SupportedBank`) y el flujo **Compartir → CuadraCasa** (`ACTION_SEND`) con la app cerrada.
  - **Atajos del launcher y exportación CSV:** probar `App Shortcuts` (*Registrar gasto*, *Pegar compra* con foco de ventana en Android 10+ y *Ver saldos*) y compartir el `.csv` filtrado vía `FileProvider`.
  - **Multi-casa, multi-año y revisión visual en pantalla real:** cambiar entre 2+ planillas en Drive/Sheets, navegar con varios años cargados en **Resumen** y **Datos**, y revisar contraste de bordes finos en tema claro, oscuro y Material You (Colores dinámicos).
- [ ] **Agregar pruebas instrumentadas (`app/src/androidTest/`):** hoy el directorio está vacío (solo existen pruebas unitarias JVM en `app/src/test/`); cubrir al menos flujos críticos de Compose/navegación y persistencia Room en dispositivo o emulador.

---

## 5. Plataforma, dependencias y deuda técnica
- [ ] **Actualizar Kotlin a `2.5.0+` (bloqueado por Hilt):** hoy fijado en `2.4.0` (`gradle/libs.versions.toml`) porque Hilt `2.61` soporta metadata hasta `2.4.0`; subir cuando haya una versión de Hilt compatible con metadata `2.5.0`.
- [ ] **Migrar `google-http-client-gson` `1.x` → `2.x`:** hoy en `1.45.0`; validar compatibilidad con `google-api-client` (`google-api-services-sheets` / `google-api-services-drive`) y probar sincronización real con Google Sheets y Drive.
- [ ] **Migrar a Navigation 3 (`androidx.navigation3`):** hoy en `navigation-compose` `2.10.2`; abordar en una iteración dedicada para migrar el grafo/backstack declarativo y escenas adaptativas.
