# CuadraCasa — Design System (`DESIGN.md`)

> Guía viva de diseño e interfaz para **CuadraCasa** (Android · Jetpack Compose · Material 3).
> Define los principios visuales, tokens de color, tipografía, superficies, navegación, patrones de formulario, microcopy y pisos mínimos de accesibilidad para mantener coherencia en toda la app.

---

## 1. Identidad, Propósito y Modo de Uso

- **Personalidad:** Claridad doméstica y rigor financiero sereno (*calm fintech*). No es un banco corporativo frío ni una app lúdica infantil: es una herramienta cotidiana para que un hogar (de 1 a 11 integrantes) entienda en segundos cuánto entró, cuánto se gastó y quién le debe a quién.
- **Modo de interfaz (Operate-mode):** La app prioriza velocidad de lectura, baja fatiga visual y acciones directas por sobre efectos decorativos. Cada pantalla debe responder una pregunta concreta en menos de 3 segundos sin obligar a abrir menús ocultos.
- **Principio de restricción:** Antes de añadir una tarjeta, borde, chip o color nuevo, preguntarse si un espacio en blanco, una jerarquía tipográfica o un divisor fino resuelve lo mismo con menos ruido.

---

## 2. Sistema de Color y Semántica Financiera

Definido en `app/src/main/java/cl/cuadracasa/app/ui/theme/Color.kt` y `app/src/main/java/cl/cuadracasa/app/ui/theme/Theme.kt`. Todos los pares texto/fondo cumplen contraste **WCAG AA (>= 4.5:1 en texto normal, >= 3:1 en texto grande e íconos)**.

### 2.1 Paletas de Tema y Neutrales
CuadraCasa ofrece **10 paletas curadas** en `Theme.kt` (`AppThemeOption`: *Fintech Neo-Bank* por defecto `#047857`, *Dynamic / Material You*, *Cyber-Clean*, *Minimalismo Cálido*, *Dopamina Pastel*, *Océano Pacífico*, *Editorial Suizo*, *Botánica Salvia*, *Atardecer Coral* y *Grafito & Oro*), además de modo Claro/Oscuro/Sistema. Cada paleta define su par `ColorScheme` + `FinancialColors` validado automáticamente contra **WCAG AA (>= 4.5:1)** en `ThemePaletteTest.kt`.

Referencia de la paleta base *Fintech Neo-Bank* (`AppThemeOption.FINTECH_NEOBANK`):

| Rol M3 | Modo Claro | Modo Oscuro | Uso |
| :--- | :--- | :--- | :--- |
| `primary` | `#047857` (Esmeralda profundo) | `#34D399` (Esmeralda luminoso) | CTA principal, estado activo, foco, marca |
| `onPrimary` | `#FFFFFF` | `#022C22` | Texto/ícono sobre botón principal |
| `primaryContainer` | `#D1FAE5` | `#065F46` | Hero neutro (transferencias sugeridas, disponible positivo, badges de marca) |
| `onPrimaryContainer` | `#064E3B` | `#D1FAE5` | Contenido sobre `primaryContainer` |
| `secondary` | `#4F46E5` | `#818CF8` | Acciones de apoyo discretas |
| `tertiary` | `#B45309` (Ámbar) | `#FBBF24` | Alertas preventivas (sobre ritmo de gasto) |
| `background` | `#F8FAFC` | `#0F172A` | Lienzo base de la ventana |
| `surface` | `#FFFFFF` | `#162032` | Barras fijas (TopBar, BottomBar, barra inferior de acción) |
| `surfaceContainerLow` | `#FFFFFF` | `#1E293B` | Tarjetas principales y contenedores agrupados (sin borde) |
| `surfaceContainer` | `#F1F5F9` | `#253348` | Sub-bloques dentro de una tarjeta (ej. detalle de mes seleccionado) |
| `surfaceContainerHigh` | `#E2E8F0` | `#304057` | Pistas de barras de progreso, chips interactivos secundarios |
| `onSurface` | `#0F172A` | `#F8FAFC` | Texto principal y montos |
| `onSurfaceVariant` | `#475569` | `#CBD5E1` | Metadatos, fechas, subtítulos, etiquetas secundarias |
| `outlineVariant` | `#E2E8F0` | `#334155` | Divisores finos (`HorizontalDivider`) y bordes de campos de texto |

### 2.2 Tokens Semánticos Financieros (`MaterialTheme.semanticColors`)

Nunca codificar colores de estado a mano (`Color(0xFF...)`) dentro de pantallas. Usar siempre `MaterialTheme.semanticColors`:

| Token | Modo Claro | Modo Oscuro | Significado exclusivo |
| :--- | :--- | :--- | :--- |
| `positive` / `positiveContainer` | `#166534` / `#DCFCE7` | `#4ADE80` / `#14532D` | Ingresos, saldo a favor, ahorro positivo, variación favorable, confirmación de importación |
| `warning` / `warningContainer` | `#9A3412` / `#FEF3C7` | `#FBBF24` / `#78350F` | Presupuesto >= 80% o gasto sobre el ritmo esperado del mes |
| `negative` / `negativeContainer` | `#B91C1C` / `#FEE2E2` | `#FCA5A5` / `#7F1D1D` | Gastos, saldo deudor, presupuesto excedido, acciones destructivas |

> **Regla de oro del color:** El color nunca puede ser la única señal de estado. Todo monto negativo/positivo se acompaña de signo (`+` / `-`) o etiqueta explícita (`Excedido`, `Sobre ritmo`, `Pagado`, `Pendiente`).

### 2.3 Dynamic Color (Material You)
- Disponible como opción seleccionable en **Ajustes → Apariencia** en Android 12+ (`API 31+`) para adaptarse nativamente al fondo de pantalla en modo claro y oscuro, incluyendo el widget de inicio Glance.
- En Android 8–11 (`API 26–30`) o cuando el usuario elige una paleta curada, se aplica la paleta elegida (por defecto *Fintech Neo-Bank* `AppThemeOption.FINTECH_NEOBANK`).
- `SemanticColors` mantiene la semántica universal (verde=ingreso, rojo/coral=gasto, ámbar=alerta) verificada contra WCAG AA en todas las paletas.

---

## 3. Tipografía y Cifras Financieras

Definida en `app/src/main/java/cl/cuadracasa/app/ui/theme/Type.kt` usando **Plus Jakarta Sans** empaquetada localmente como fuente variable única (`app/src/main/res/font/plus_jakarta_sans_variable.ttf` con ejes de peso `400`, `500`, `600`, `700`).

### 3.1 Cifras Tabulares (`tnum`) Globales
- Los 15 estilos de `CuadraCasaTypography` incluyen `fontFeatureSettings = "tnum"`.
- **Regla:** No añadir `.copy(fontFeatureSettings = "tnum")` en pantallas individuales. Todos los montos, fechas, porcentajes y contadores heredan alineación tabular automáticamente.

### 3.2 Escala y Uso Recomendado

| Estilo M3 | Tamaño / Interlineado / Peso / Tracking | Uso en CuadraCasa |
| :--- | :--- | :--- |
| `displaySmall` | `30sp / 38sp / Bold / -0.3sp` | KPI hero principal (Balance neto del mes, Disponible del presupuesto) |
| `headlineSmall` | `22sp / 28sp / SemiBold / -0.15sp` | Total en tiempo real en barra inferior de `Registrar` y marca en `Login` |
| `titleLarge` | `20sp / 28sp / SemiBold / -0.1sp` | Encabezados de sección principales y montos KPI secundarios (Ingresos/Gastos) |
| `titleMedium` | `16sp / 24sp / SemiBold / 0sp` | Títulos de tarjeta, nombres de categoría/integrante, título en TopBar |
| `titleSmall` | `14sp / 20sp / SemiBold / +0.05sp` | Subtotales, variaciones porcentuales, montos en filas densas |
| `bodyLarge` | `16sp / 24sp / Regular / +0.15sp` | Entradas de texto, ítems de listas de selección |
| `bodyMedium` | `14sp / 20sp / Regular / +0.15sp` | Descripciones de movimientos, párrafos de diálogo y estados vacíos |
| `bodySmall` | `12sp / 16sp / Regular / +0.2sp` | Fechas, correo del integrante, texto de ayuda, metadatos secundarios |
| `labelLarge` | `14sp / 20sp / Medium / +0.1sp` | Botones, chips, etiquetas de hero, encabezados de subgrupo |
| `labelMedium` | `12sp / 16sp / Medium / +0.25sp` | Subtítulos de TopBar, etiquetas de filtro, captions sobre KPIs |
| `labelSmall` | `11sp / 16sp / Medium / +0.25sp` | Badges de estado (`Excedido`, `Sobre ritmo`, `Activa`, `Ya en planilla`) |

### 3.3 Formato Numérico (Chile / CLP y USD)
- **CLP:** sin decimales, separador de miles con punto (`.`) y prefijo `$` (`$125.000`, `+$45.000`, `-$12.500`), mediante `ValidationUtils.formatClp`.
- **USD:** 2 decimales con punto en cálculos internos (`Locale.US` / `formatDecimalUs`), prefijo `US$` en visualización.
- **Porcentajes:** formateados con `ValidationUtils.formatPercent` (sin depender del locale del sistema para cálculos ni serialización a Google Sheets).

---

## 4. Jerarquía de Superficies, Formas y Elevación

CuadraCasa usa **elevación tonal sin sombras** (`defaultElevation = 0.dp`) y evita la "sopa de bordes de 1dp".

### 4.1 Niveles de Superficie (de mayor a menor protagonismo)
1. **Nivel 1 — Tarjeta Hero (1 por pantalla como máximo):**
   - Usa `primaryContainer`, `positiveContainer` o `negativeContainer` (sin borde).
   - Forma `MaterialTheme.shapes.large` (`20.dp`), padding interno `18.dp`.
   - Ejemplos: Balance neto en *Resumen*, Transferencias sugeridas en *Saldos*, Disponible del mes en *Presupuesto*.
2. **Nivel 2 — Tarjeta de Sección / Contenedor Agrupado:**
   - Usa `surfaceContainerLow` **sin borde**.
   - Forma `MaterialTheme.shapes.medium` (`14.dp`), padding interno `14–16.dp`.
   - **Regla de listas repetitivas:** Cuando hay múltiples filas homogéneas (saldos por integrante, integrantes del hogar, aportes por integrante), **agruparlas en una sola tarjeta `surfaceContainerLow` separadas por `HorizontalDivider(color = outlineVariant)`** en lugar de crear N tarjetas individuales con borde.
3. **Nivel 3 — Sub-superficie anidada:**
   - Dentro de una tarjeta `surfaceContainerLow`, usar `surfaceContainer` o `surfaceContainerHigh` (sin borde) para destacar un resumen contextual (ej. detalle del mes seleccionado en el gráfico de 12 meses).
4. **Nivel 4 — Ítems de registro individuales (`MovimientoCard`):**
   - `surface` con borde sutil `1.dp outlineVariant` solo cuando cada tarjeta es una entidad independiente con acciones propias (editar, duplicar, eliminar).

### 4.2 Escala de Radios (`CuadraCasaShapes`)
- `extraSmall = 6.dp` → Badges compactos (`Excedido`, `Sobre ritmo`).
- `small = 10.dp` → Chips de categoría, filas clickeables, sub-bloques internos.
- `medium = 14.dp` → Tarjetas estándar, botones principales, campos y barras de subtotal.
- `large = 20.dp` → Tarjetas hero.
- `extraLarge = 28.dp` → Diálogos y modales M3.

---

## 5. Layout, Espaciado y Diseño Adaptativo

- **Rejilla base de `4.dp`:**
  - Padding de pantalla (`contentPadding`): `16.dp`.
  - Separación entre secciones: `12.dp` a `14.dp`.
  - Separación dentro de una tarjeta: `8.dp` a `12.dp`.
  - Separación entre chips (`FlowRow` / `LazyRow`): `8.dp`.
- **Contenedor adaptativo (`AdaptiveContentContainer`):**
  - Formularios centrados (`Registrar`, `Crear/Vincular planilla`): `maxWidth = 640.dp`.
  - Pantallas estándar en teléfono: `maxWidth = 840.dp`.
  - Tablet / plegable abierto (`WindowWidthSizeClass.Expanded`): `maxWidth = 1200.dp` con layout de 2 columnas en *Resumen*, *Presupuesto* y *Saldos*.
- **Edge-to-edge y teclado:**
  - Respetar `displayCutout`, `navigationBars` e `imePadding()` en formularios y listas con búsqueda.
  - Botones de acción principales anclados en una barra inferior fija (`Surface(color = surface)` + `HorizontalDivider` superior) en flujos largos (`Registrar`, `Importar cartola`).

---

## 6. Navegación, TopBar e Iconografía

### 6.1 Arquitectura de Navegación
- **Barra inferior personalizable (2 a 5 destinos)** (Bottom Navigation en compacto / Navigation Rail en mediano-expandido, configurable en **Ajustes → Personalizar pestañas**). Por defecto:
  1. **Resumen** (`Insights`)
  2. **Registrar** (`AddCard`)
  3. **Presupuesto** (`PieChart`)
  4. **Saldos** (`AccountBalanceWallet`)
- **Destinos restantes** (en Drawer lateral / Rail): **Balance personal**, **Categorías**, **Datos**, **Importar**, **Ajustes** (cualquier destino no anclado en la barra inferior queda accesible desde el Drawer).
- **Atajos de lanzador y Widget de inicio (Jetpack Glance):**
  - 4 atajos estáticos (`shortcuts.xml`): **Registrar**, **Escanear boleta**, **Pegar compra** y **Saldos**.
  - Widget de inicio (`CuadraCasaWidget`, Android 17 / `SizeMode.Responsive` con 3 buckets, 0 bitmaps, fallback textual): muestra **Tu saldo**, **Gasto del mes** y accesos directos a **Registrar** y **Boleta** respetando la paleta claro/oscuro de CuadraCasa.

### 6.2 Reglas de la Barra Superior (`MainTopBar`)
- Mostrar siempre el **título real de la pantalla actual** (`Resumen`, `Registrar`, `Presupuesto`, `Saldos`, `Balance personal`, `Categorías`, `Datos`, `Importar`, `Ajustes`), nunca saludos genéricos (`"Hola, ..."`).
- Subtítulo en una sola línea: en `Resumen` muestra `Casa activa · Mes` (o solo `Mes`); en el resto de las pantallas muestra `Casa activa` solo si hay múltiples hogares, evitando fechas desfasadas respecto al contenido.
- **Sin duplicación de controles:** no repetir filtros propios de la pantalla dentro de la TopBar.
- La tira de utilidades (`SmartUtilityStrip`) **solo se renderiza si hay al menos un estado accionable** (pendientes de sincronizar, error de sync, saldo personal, tipo de cambio USD o acción contextual como *Copiar mes anterior* en Presupuesto).

### 6.3 Iconografía Ligera
- Usar exclusivamente `material-icons-core` (`androidx.compose.material.icons.*`) para íconos estándar de navegación/CRUD y `CuadraCasaIcons` (`app/src/main/java/cl/cuadracasa/app/ui/theme/CuadraCasaIcons.kt`) para los 25 vectores de dominio.
- **Prohibido reintroducir `material-icons-extended`** (impacta severamente el tamaño del APK y los tiempos de compilación). Si se necesita un ícono nuevo que no esté en `core`, añadir su `ImageVector` puntual en `CuadraCasaIcons.kt`.
- Marca visual en onboarding y sitio web (`docs/logo.svg`): vector geométrico limpio `ic_login_brand_mark.xml` (sin pixel-art ni bitmaps rasterizados).

---

## 7. Patrones de Interacción, Estados y Formularios

### 7.1 Formularios (`Registrar` y diálogos)
- Mantener las acciones rápidas de cabecera en **una sola fila** (`Escanear boleta` + `Pegar compra`). Guardar un gasto frecuente aparece como botón de ícono discreto en la barra inferior junto a `Guardar gasto` solo cuando el formulario ya tiene descripción y monto.
- Emparejar controles lógicamente relacionados en la misma banda horizontal cuando el ancho y la escala de fuente lo permitan:
  - `Pagado por` + pill compacto de `Fecha`.
  - `Monto` + toggle compacto `CLP / USD` (apilándose automáticamente debajo del campo cuando `fontScale >= 1.35f` para no comprimir el monto).
- En campos CLP, usar `AmountOutlinedTextField` con `ClpAmountOutputTransformation` (Compose `TextFieldState` + `OutputTransformation` con puntos de miles en vivo) y soportar suma inline (`+`) con vista previa inmediata.
- Confirmar siempre las acciones destructivas o difícilmente reversibles (`Eliminar gasto frecuente`, `Eliminar registro`, `Saldar transferencia`, `Reiniciar aplicación` con doble paso).
- **Feedback táctil y reversibilidad:** emitir `HapticFeedbackType.Confirm` al guardar movimientos o saldar transferencias, y ofrecer acción **Deshacer** en el snackbar al descartar sugerencias bancarias o eliminar registros en `Datos`.

### 7.2 Filtros, Drill-down y Agrupación (`Resumen` y `Datos`)
- En `Resumen`, no duplicar el título de la TopBar dentro del cuerpo; las tarjetas KPI (`Ingresos` y `Gastos`) son clickeables con chevrón sutil para ir directo a `Datos` filtrado por periodo y tipo.
- Mantener la barra de búsqueda siempre accesible en la parte superior con placeholder conciso en una línea (`"Buscar movimientos…"`).
- Colapsar filtros multidimensionales (Tipo, Año, Mes, Persona, Orden) detrás de un chip `Filtros` / `Filtros (N)` con `AnimatedVisibility`, mostrando afuera únicamente los chips de filtros activos para poder quitarlos en un toque.
- Al ordenar por fecha (`Más recientes`), agrupar los movimientos sincronizados por día con cabecera liviana sin tarjeta extra (`Hoy`, `Ayer`, `15 dic`, `20 dic 2025`) y subtotal diario alineado a la derecha. Al ordenar por monto, mostrar lista plana.

### 7.3 Estados de Carga, Vacío y Error
- **Carga inicial (`isLoading && lista.isEmpty()`):** mostrar estado centrado con `CircularProgressIndicator` y mensaje breve específico de la pantalla (`"Cargando saldos y movimientos…"`). Evitar pantallas en blanco o falsos estados vacíos durante la primera lectura.
- **Actualización posterior (`PullToRefreshBox`):** mantener los datos visibles en pantalla mientras el indicador superior refresca.
- **Estado vacío:** nunca dejar solo un texto pasivo. Incluir siempre un CTA claro según el contexto (`"Registrar movimiento"` si no hay datos; `"Limpiar filtros"` o `"Ver todos"` si el filtro dejó 0 resultados).
- **Errores:** usar `ErrorBannerCard` con lenguaje humano y accionable. Nunca exponer URLs técnicas de OAuth, stacktraces ni códigos HTTP crudos al usuario.

---

## 8. Convenciones de Microcopy (Español de Chile, claro y directo)

- **Botones de acción con verbo + objeto específico:**
  - Usar `"Guardar gasto"`, `"Guardar ingreso"`, `"Guardar transferencia"`, `"Registrar pago"`, `"Saldar todas"`, `"Importar N movimientos a Sheets"`.
  - Evitar etiquetas genéricas ambiguas como `"Confirmar"`, `"OK"` o `"Guardar"` cuando el botón ejecuta una acción crítica o multi-tipo.
- **Etiquetas honestas al contexto:**
  - En `Registrar`, el total inferior dice `"Total"` cuando la moneda es CLP y `"Equivalente en CLP"` cuando es USD.
- **Pluralización correcta:** diferenciar siempre singular y plural (`"1 movimiento"` vs `"2 movimientos"`, `"1 pendiente"` vs `"3 pendientes"`).
- **Privacidad y permisos:** explicar siempre en lenguaje natural qué hace cada permiso de Google o del sistema antes o cuando falte autorizarlo.

---

## 9. Piso Mínimo de Accesibilidad y Movimiento

- **Áreas táctiles:** todo control interactivo (botones, `IconButton`, chips de categoría, filas de selección) debe garantizar al menos **`48.dp × 48.dp`**.
- **Sin clickables anidados:** nunca anidar un botón/chip clickeable dentro de una fila `.clickable` o `.toggleable` (como en `ImportMovementRow` y `ExpenseTemplatesRow`); separar los contenedores hermanos para que TalkBack y Switch Access enfoquen cada acción correctamente.
- **Semántica explícita:**
  - Marcar encabezados con `Modifier.semantics { heading() }`.
  - Agrupar tarjetas de solo lectura con `semantics(mergeDescendants = true) {}` para lectura fluida en lectores de pantalla.
  - Dar `contentDescription` descriptivos a gráficos (`Canvas`), barras de progreso e indicadores de carga.
- **Movimiento reducido:** respetar `rememberReducedMotionEnabled()` (evitar `animateScrollToItem` o transiciones largas cuando el usuario tiene animaciones desactivadas en Android).
- **Escalado de fuente:** probar layouts con `fontScale = 1.5x–2.0x`; apilar tarjetas KPI en `Resumen` a partir de `1.5x` y el toggle de moneda en `Registrar` a partir de `1.35x`, usar `FlowRow` en grupos de chips, `maxLines = 1` + `TextOverflow.Ellipsis` solo donde el dato no pierda sentido crítico y nunca fijar alturas rígidas (`height(...)`) en contenedores con texto (usar `heightIn(min = ...)` o `defaultMinSize(minHeight = ...)`).
