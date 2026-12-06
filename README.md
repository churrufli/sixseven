# SixSeven ⚡ Potencia de carga

App Android (Kotlin, sin librerías externas) con un **widget de pantalla de inicio** que dice al momento si el móvil está cargando a tope y cuántos vatios entran.

| Estado | Widget |
|---|---|
| Carga a tope (≥ umbral durante N s) | **⚡ Cargando a 67 W** · cifra en verde |
| Carga por debajo del umbral | **🔌 Cargando (41 W)** · cifra en amarillo |
| Sin cargador | **Desconectado** · % de batería |

Requisitos: Android 8.0 (API 26) o superior. Probado pensando en Xiaomi/Redmi con HyperCharge (MIUI / HyperOS).

## Instalar

1. Descarga el `.apk` de la última [release](../../releases).
2. Ábrelo en el móvil y permite "instalar apps de origen desconocido".
3. Abre **SixSeven** una vez (acepta las notificaciones) y añade el widget **Potencia de carga** a la pantalla de inicio.
4. En Xiaomi: pulsa en la app **Batería: sin restricciones** e **Inicio automático**. Si no, MIUI/HyperOS puede cerrar la app y el widget se queda congelado.

> Las releases se firman con una clave de depuración generada en cada compilación. Para instalar una versión nueva puede que tengas que desinstalar la anterior. Si quieres actualizaciones encima, crea tu propia clave y guárdala como secretos del repositorio (`KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`): el workflow la usará automáticamente. Nunca subas la clave al repositorio.

## Qué mide exactamente (léelo)

Android no tiene una forma estándar de saber cuántos vatios entrega el cargador. Hay dos vías:

1. **API estándar (funciona en casi todos los móviles).** Se lee el voltaje y la corriente de la **batería** (`BatteryManager`) y se calcula `P = V × I`. Es la potencia que **entra en la batería**, que siempre es menor que la que da el cargador: parte se pierde en calor en el convertidor del móvil. Con un cargador de 67 W es normal ver 45-60 W aquí aunque el cargador vaya perfecto.
2. **Sensores avanzados (sysfs, experimental).** Algunos móviles dejan leer el voltaje y la corriente del puerto USB en `/sys/class/power_supply/usb/…`. Eso sí es (casi) lo que entrega el cargador. Depende del fabricante y Android suele bloquearlo. La app lo intenta y, si no puede, vuelve a la vía 1 sin fallar. El widget indica siempre de dónde sale la cifra ("batería" o "entrada USB"). En la app hay un botón **Ver qué sensores puede leer este móvil**.

Además, **ningún móvil carga a 67 W todo el rato**: solo durante los primeros minutos, con la batería baja y fría. A partir del 50-60 % o si se calienta, el móvil baja la potencia a propósito. Que baje no significa que el cargador o el cable estén mal.

## El umbral, explicado fácil

El icono que muestra MIUI al enchufar ("67 W") solo dice que el cargador y el móvil **han acordado** la carga rápida. No dice cuánto está entrando después.

SixSeven mide los vatios cada segundo. Como la cifra baila (63, 66, 61…), se usa una regla para que el widget no parpadee:

- Si la medida se mantiene **por encima del umbral** (por defecto 50 W) **3 segundos seguidos**, se muestra **⚡ Cargando a 67 W** (va a tope).
- Si se mantiene **por debajo** (con 2 W de margen) otros 3 segundos, vuelve a **🔌 Cargando (X W)**.

Cómo ajustarlo a tu móvil: carga con la batería por debajo del 30 %, deja la app abierta un minuto y pulsa **Usar el pico como umbral**. Así "a tope" significa "al 95 % de lo máximo que he visto en tu móvil con tu cargador". Si un día con otro cable no llega a ese valor, el widget se quedará en 🔌 y sabrás que ese cable o cargador rinde menos.

## Cómo funciona por dentro

```
app/src/main/
├── AndroidManifest.xml
├── java/com/sixseven/charge/
│   ├── ChargeMonitorService.kt   # servicio en primer plano: escucha enchufe y refresca cada 1-2 s
│   ├── ChargeWidgetProvider.kt   # AppWidgetProvider + pintado con RemoteViews
│   ├── ChargeEvaluator.kt        # umbral con tiempo sostenido y margen (sin parpadeos)
│   ├── PowerReader.kt            # lectura sysfs (USB/batería) con fallback a BatteryManager
│   ├── ChargeText.kt             # textos del widget y la notificación
│   ├── SettingsActivity.kt       # pantalla mínima de ajustes y diagnóstico
│   ├── BootReceiver.kt           # rearranca el servicio al encender el móvil
│   └── Prefs.kt
└── res/ (layout del widget, xml/charge_widget_info.xml, iconos)
```

- **Desde Android 8** los receptores declarados en el manifest ya no reciben `ACTION_POWER_CONNECTED/DISCONNECTED`. Por eso un **servicio en primer plano** (tipo `specialUse`) registra el receptor en código. Sin cargador no hace lecturas periódicas, solo espera, así que apenas gasta batería. Con cargador lee cada 1-5 s (configurable).
- Android exige una **notificación fija** para ese servicio. Puedes ocultarla desde los ajustes de notificaciones del sistema (canal "Potencia de carga") sin que deje de funcionar.
- Desde Android 12 una app no puede arrancar servicios en primer plano desde segundo plano. El servicio arranca al abrir la app, al encender el móvil (`BOOT_COMPLETED`) y al actualizar la app. Quitar la optimización de batería ayuda a que el sistema no lo mate.

### Permisos

| Permiso | Para qué |
|---|---|
| `POST_NOTIFICATIONS` | Mostrar la notificación fija (Android 13+, se pide al abrir la app) |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` | Servicio que refresca el widget |
| `RECEIVE_BOOT_COMPLETED` | Rearrancar al encender el móvil |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | Botón para pedir "sin restricciones de batería" |

No usa internet ni recoge datos.

## Compilar

GitHub Actions compila el APK en cada push (`.github/workflows/android.yml`). Se publica una release con el APK al subir una etiqueta `vX.Y.Z` o con un commit que lleve `[release]` en el mensaje (usa la versión de `version.txt`).

En local: `./gradlew assembleRelease` (JDK 17 y Android SDK 35).
