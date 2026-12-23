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

---

## 3. Distribución en Google Play Console
- [ ] **Promoción de pista:** decidir cuándo promover desde **`alpha`** (prueba cerrada) a **`beta`** (prueba abierta) y luego a **`production`**.
- [ ] **Ficha localizada opcional `es-CL`:** decidir si mantener solo `es-419` (ya actualizada y publicada) o duplicar una ficha específica para Chile (`es-CL`) usando [docs/playstore_listing_es_CL.md](docs/playstore_listing_es_CL.md).
