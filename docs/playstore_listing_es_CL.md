# Ficha de Google Play Store — CuadraCasa (`es-CL`)

> Documento listo para copiar y pegar en **Google Play Console → Presencia en Google Play → Ficha principal de Play Store (Español — Chile / Latinoamérica)**.
> Todos los campos respetan los límites oficiales de caracteres de Google Play Console.

---

## 1. Título de la app (máx. 30 caracteres)

```text
CuadraCasa: Gastos del Hogar
```

- **Largo:** 28 / 30 caracteres.

---

## 2. Descripción breve (máx. 80 caracteres)

```text
Presupuesto familiar y gastos en tu Google Sheets. Sin claves bancarias.
```

- **Largo:** 72 / 80 caracteres.

---

## 3. Descripción completa (máx. 4.000 caracteres)

```text
¿Por qué no usar solo Excel o Splitwise para los gastos de la casa?

Editar una planilla de Excel o Google Sheets en el celular es lento, incómodo y fácil de romper con un dedo mal puesto. Y Splitwise sirve para dividir un viaje, pero no lleva el presupuesto mensual del hogar, el ritmo de gasto por categoría ni la evolución de tus últimos 12 meses.

CuadraCasa une lo mejor de ambos mundos: la rapidez de una app nativa en tu bolsillo con la libertad y transparencia de guardar todos tus datos en tu propio Google Sheets, sin pedirte jamás claves bancarias.

¿QUÉ INCLUYE CUADRACASA v2.8?

• Explora antes de conectar tu cuenta
Prueba la app con un modo de ejemplo local (sin iniciar sesión ni tocar tu Drive) para ver el resumen de 12 meses, presupuestos y saldos antes de crear o vincular tu planilla.

• Escaneo local de boletas (foto y PDF)
Toma una foto, elige una imagen o comparte un PDF hacia CuadraCasa. Se analiza 100% en tu teléfono (IA local con Gemini Nano + OCR) para prellenar comercio, monto y fecha en segundos.

• Alertas locales de bancos chilenos y Billetera de Google (opcional)
Actívalo solo si quieres en Ajustes: captura avisos de compra de Itaú, BCI, Banco de Chile, Santander, BancoEstado, Falabella, Scotiabank, MACH, Tenpo y Billetera de Google para sugerirte rellenar el gasto. Apagado por defecto, 100% local y sin entregar claves bancarias.

• Importación de cartolas (PDF Itaú/BCI/Banco de Chile y CSV otros bancos)
Sube cartolas en PDF nativo de Banco Itaú, Banco BCI o Banco de Chile (Tarjeta de Crédito y Cuenta Corriente), o archivos CSV de Santander, BancoEstado, Falabella, Scotiabank y más (con guía paso a paso integrada). El soporte de PDF nativo para otros bancos está en desarrollo y se incluirá en futuras actualizaciones. Omite pagos de tarjeta, traspasos propios y duplicados.

• Liquidación del hogar y balance personal
Divide gastos en partes iguales, por porcentaje o individuales entre hasta 11 integrantes y administra múltiples hogares. Ve en un segundo cuánto pagó cada persona, tu balance personal y qué transferencias saldan el mes, cuadrando exacto al peso.

• Dividir cuenta desde la boleta
Escanea la boleta del restaurante o supermercado (o ingresa los ítems a mano), reparte en partes iguales o por ítem con propina y descuentos, y comparte el cobro listo para WhatsApp. Todo en tu teléfono.

• Presupuesto mensual y evolución de 12 meses
Define topes por categoría con alertas de ritmo de gasto, compara ingresos vs. gastos en un gráfico anual interactivo y toca cualquier cifra para ir al detalle.

• Pensada para el día a día en Chile
Modo offline-first (registra sin señal en el supermercado o el metro y sincroniza al volver internet), widget de inicio, CLP y USD con dólar automático, plantillas de gastos frecuentes, vistas de 2 columnas en tablets, atajos de teclado en ChromeOS, Material You y 10 paletas de color en modo claro u oscuro.

PRIVACIDAD SIN LETRA CHICA

• Cero servidores propios: no copiamos ni almacenamos tus finanzas en infraestructura externa. Todo vive en tu propio Google Sheets (Movimientos, Presupuesto, Liquidacion, Configuracion y pestañas Historico_YYYY si archivas años cerrados).
• Permiso mínimo drive.file: CuadraCasa solo ve las planillas que tú creas o eliges mediante Google Drive Picker, nunca otros archivos de tu Drive.
• Notificaciones 100% opcionales: nunca se piden al iniciar sesión, vienen apagadas por defecto y descartan al instante mensajes, correos y claves OTP.

DISPONIBILIDAD ACTUAL

CuadraCasa es una app nativa de Android actualmente en prueba abierta gratuita (Open Beta). ¿Tu pareja o familia usa iPhone o computador? Como toda la información vive en tu Google Sheets compartido, pueden revisar y editar la misma planilla directo desde la app de Google Sheets o el navegador sin perder sincronización.
```

- **Largo:** 3.823 / 4.000 caracteres.

---

## 4. Notas de la versión / What's New (máx. 500 caracteres)

```text
Novedades en v2.8.0:
• Experiencia mejorada en tablets y escritorio/ChromeOS: vistas de 2 columnas en Datos e Importar cartola, tooltips y atajos de teclado (Ctrl+N, Ctrl+F, Ctrl+R, Esc).
• Escaneo de boletas con salida estructurada en Gemini Nano (100% local en el dispositivo).
• Sincronización offline más segura al eliminar o deshacer movimientos en vuelo.
• Navegación atrás paso a paso en Dividir cuenta, barra superior colapsable y mejor rendimiento de inicio.
```

- **Largo:** 467 / 500 caracteres.

---

## 5. Declaración de Seguridad de los datos (Google Play Console)

Configuración exacta correspondiente a la analítica anónima mínima con Firebase Analytics (`AD_ID`, `SSAID`, señales publicitarias y auto-screen-reporting desactivados por código):

- **¿Tu app recopila o comparte alguno de los tipos de datos de usuario obligatorios?** → **Sí** (solo recopilación **opt-in** de estadísticas anónimas si el usuario la activa expresamente; **no** se comparten datos con terceros).
- **¿Todos los datos recopilados están encriptados en tránsito?** → **Sí** (HTTPS/TLS).
- **¿Ofreces una forma para que los usuarios soliciten la eliminación de sus datos / desactiven la recopilación?** → La recopilación de analítica anónima viene **desactivada por defecto (opt-in)** en la bienvenida y en **Ajustes → Estadísticas anónimas de uso**. Al desactivarla se detiene la recopilación y se ejecuta `resetAnalyticsData()` para borrar los datos e identificador locales de Firebase Analytics.
- **Tipos de datos a marcar:**
  1. **Actividad en la app → Interacciones con la app**
     - Recopilado: **Sí (opt-in)** · Compartido: **No** · Efímero: **No** · Opcional: **Sí** (desactivado por defecto; el usuario decide activarlo en bienvenida o Ajustes).
     - Finalidad: **Estadísticas (Analytics)** únicamente.
     - Qué mide exactamente: 7 eventos anónimos de navegación del embudo (`onboarding_carousel_completed`, `demo_mode_started`, `connect_sheets_clicked`, `oauth_sign_in_completed`, `sheets_linked_success`, `csv_guide_opened`, `notifications_optin_enabled`), p. ej. cuántos usuarios pasan del modo de ejemplo a conectar su Google Sheets. Nunca incluye montos, comercios, correos ni IDs de planilla.
  2. **ID de dispositivo u otros IDs**
     - Recopilado: **Sí (opt-in)** (App Instance ID técnico interno de Firebase Analytics; `AD_ID` y `SSAID` están desactivados y `com.google.android.gms.permission.AD_ID` se elimina del manifiesto) · Compartido: **No** · Opcional: **Sí**.
     - Finalidad: **Estadísticas (Analytics)** únicamente.
  3. **Información y rendimiento de la app → Diagnósticos (SDK ML Kit OCR local)**
     - Recopilado: **Sí (técnico del SDK Google Play Services / ML Kit Text Recognition)** · Compartido: **No** · Efímero: **Sí** · Opcional: **No** (cuando el usuario usa el escaneo de boletas).
     - Finalidad: **Funcionamiento de la app / Estadísticas técnicas de OCR** (latencia y códigos de error del SDK; nunca envía imágenes ni texto de boletas).
- **Datos financieros / Información personal / Mensajes:** **No recopilados ni compartidos** por el desarrollador (viven únicamente en el Google Sheets del usuario).
- **Declaración de ID de publicidad (Advertising ID):** **No** (el permiso `AD_ID` fue removido con `tools:node="remove"`).

---

## 6. Acceso a la app y enlace de eliminación (Google Play Console)

- **Acceso a la app (`App Access`):**
  - La app permite explorar todas las pantallas principales **sin iniciar sesión** tocando **"Probar con datos de ejemplo"** en la pantalla de bienvenida (modo Demo 100% local sin cuenta ni internet).
  - Para probar el flujo conectado con Google Sheets/Drive, iniciar sesión con cualquier cuenta de Google estándar desde **"Conectar con Google"** y tocar **"Crear nueva planilla de la casa"** (se crea automáticamente una hoja privada en el propio Google Drive de la cuenta de prueba, usando exclusivamente el scope `drive.file`).
- **URL pública de eliminación de cuenta/datos:** `https://cuadracasa.cl/privacidad.html#eliminacion` (explica tanto el cierre de sesión como **Ajustes → Borrar todos los datos y partir de 0** y la revocación en Google Drive / `myaccount.google.com/permissions`).


