# fcauto

Bot de auto-juego para EA SPORTS FC Mobile. Corre en el teléfono, sin root.
Menú flotante, captura de pantalla, detección de jugadores/balón y control por
gestos de accesibilidad.

## Licencia

[Uso personal únicamente](LICENSE): podés descargar, modificar y usar el
proyecto para uso personal. No se permite comercializarlo ni distribuirlo.

---

## Arquitectura

```
Captura (MediaProjection) → doble buffer
        │
        ▼
Percepción (hilo propio, última gana)
  YOLO11n-TFLite → jugadores + balón
  Tracker        → predicción y extrapolación
  Equipos        → hue del torso vs colores calibrados
        │
        ▼
FSM de pantalla
  ≥6 jugadores  → partido → política geométrica
  <6 jugadores  → menú    → plantillas NCC (opcional)
        │
        ▼
Input
  joystick continuo por AccessibilityService (continued strokes)
  taps/swipes por accesibilidad (misma vía)
```

El backend Shizuku se evaluó y se sacó: la API 13.1.5 no expone `newProcess`
y la inyección por binder de `InputManager` requiere código nativo. Queda
como camino opcional documentado en el roadmap.

## Requisitos

- Android 8.0+ (API 26), arm64. Probado a compilar contra SDK 35; pensado para
  Redmi/POCO con HyperOS 1, 2 o 3 (Android 13/14/15) y Android stock.
- Modelo `yolo11n.tflite` en `app/src/main/assets/` (incluido en el APK).
- Permiso de overlay (`SYSTEM_ALERT_WINDOW`).
- Servicio de accesibilidad activado.
- Aceptar la captura de pantalla (MediaProjection).

## Modelo (incluido)

El APK ya trae `assets/yolo11n.tflite`: YOLO11n COCO float32, entrada
`[1,640,640,3]` normalizada a `/255`, salida `[1,84,8400]`.

Para regenerarlo:

```bash
pip install "ultralytics==8.3.0" tensorflow-cpu onnx onnxruntime onnx2tf onnxscript \
            onnxslim tf_keras sng4onnx onnx_graphsurgeon
yolo export model=yolo11n.pt format=tflite imgsz=640
cp yolo11n_saved_model/yolo11n_float32.tflite app/src/main/assets/yolo11n.tflite
```

Ojo: `ultralytics>=8.4` deriva TFLite a LiteRT y solo exporta en Linux x86 o
macOS; en Windows hay que usar 8.3.0. El paso final de metadatos falla con
`ModuleNotFoundError: imp` en Python 3.13+, pero el `.tflite` ya quedó escrito
y es válido. El detector lee los dos layouts de salida (`[1,84,8400]` o
`[1,8400,84]`).

Clases COCO usadas: `person` (0) y `sports ball` (32). Un modelo fine-tuneado
con clases propias mejora el balón: reemplazá el archivo y ajustá los ids en
`ObjClass`.

## Plantillas de menú (opcional)

Recortá el botón de la pantalla de lobby y de la de resultados:

```bash
adb exec-out screencap -p > shot.png
# recortar en cualquier editor → lobby.png / result.png
mkdir -p app/src/main/assets/tpl
cp lobby.png result.png app/src/main/assets/tpl/
```

`MenuFsm` las busca con NCC a 1/8 de resolución, umbral 0.82. Sin plantillas el
bot sigue detectando el partido por cantidad de jugadores, pero no navega menús.

## Compilar

```bash
cd fcauto
./gradlew assembleDebug        # requiere Android SDK 35 y JDK 17
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Uso

1. Instalar y abrir `fcauto`.
2. Botón 1: conceder overlay.
3. Botón 2: activar el servicio de accesibilidad.
4. En Redmi/POCO con HyperOS, completar además los botones de **Autostart**,
   **Batería → Sin restricciones** y **Otros permisos** (ver abajo).
5. Abrir FC Mobile y entrar a un partido (o al lobby).
6. Botón 3 en `fcauto`: aceptar captura y arrancar.
7. Overlay → `CALIBRAR`: tocar centro del joystick, tiro, pase, sprint, tu
   jugador y un rival. Se guarda en prefs.
8. Overlay → `DEBUG` para ver cajas y estado.
9. Overlay → `AUTO ON`.

APK compilado: `dist/fcauto-v1.2-debug.apk` (debug-signed, arm64).

## Redmi / POCO / HyperOS (MIUI)

HyperOS no es Android stock. Lo que cambia y lo que se corrigió en v1.2:

| Comportamiento de HyperOS | Efecto en fcauto | Corrección |
|---|---|---|
| Android 14+ exige FGS `mediaProjection` **antes** de `getMediaProjection` | crash/`SecurityException` al iniciar captura | `CaptureService` arranca en foreground, pide el token y recién ahí crea el display |
| Android 14+ exige `MediaProjection.Callback` antes de `createVirtualDisplay` | `IllegalStateException` | callback registrado, con parada limpia y resize por rotación |
| Mata servicios en segundo plano | el panel flotante desaparecía | `OverlayService` ahora también es foreground (`specialUse`) |
| Apaga la accesibilidad al forzar la app (Ultra Battery Saver, limpieza de RAM) | el bot seguía "jugando" sin tocar la pantalla | monitor cada 1 s: pausa AUTO, avisa en el panel y en la notificación |
| Joystick por `continueStroke` se corta si un frame tarda | el jugador se quedaba quieto en Redmi lentos | segmentos encadenados por callback, no por frame; el dedo queda apoyado |
| Sprint con un `dispatchGesture` aparte cancelaba el joystick | no se podía esprintar y moverse | gesto de dos dedos: joystick + sprint en el mismo `GestureDescription` |
| Permisos ocultos de MIUI | overlay/autostart/batería no funcionan | botones directos a Autostart, Batería y Otros permisos, con fallback a la ficha de la app |

### Pasos en el teléfono

1. Instalar el APK. Si Android muestra **"Ajustes restringidos"** al intentar
   activar accesibilidad (pasa al instalar desde el navegador/archivo):
   Ajustes → Apps → fcauto → menú ⋮ → **Permitir ajustes restringidos**.
2. Abrir `fcauto` y usar los botones de la sección **HYPEROS / MIUI**:
   - **Autostart** → activar fcauto.
   - **Batería → Sin restricciones** → elegir *Sin restricciones* (no
     *Ahorro de batería*).
   - **Otros permisos** → permitir *ventanas emergentes en segundo plano* /
     *mostrar ventanas emergentes mientras se ejecuta en segundo plano*.
3. En **Recientes**, deslizar la tarjeta de fcauto hacia abajo para
   bloquearla (candado). No cerrarla con la papelera ni con "Limpiar todo".
4. No usar **Ultra Battery Saver** durante el partido: HyperOS fuerza la
   detención de la app y Android le quita la accesibilidad.
5. Iniciar captura desde fcauto, volver a FC Mobile y pulsar `AUTO ON` en el
   panel. Si HyperOS apaga la accesibilidad, el panel y la notificación lo
   dicen; volver a fcauto, reactivarla y pulsar `AUTO ON`.

Referencias usadas para el comportamiento del ROM:
[Don't kill my app — Xiaomi](https://dontkillmyapp.com/xiaomi) y
[hyperos-accessibility-fix](https://github.com/chkndrp/hyperos-accessibility-fix)
(documenta que HyperOS fuerza la detención y Android elimina el permiso de
accesibilidad). Los intents de Autostart/Batería son actividades internas del
ROM y pueden cambiar entre versiones; por eso cada uno tiene fallback a la
ficha de la app.

## Ajustes

| Constante | Archivo | Efecto |
|---|---|---|
| `SCORE_MIN` 0.35 | `Detector.kt` | confianza mínima de detección |
| `IOU_MAX` 0.45 | `Detector.kt` | supresión de cajas solapadas |
| `gate` 140 px | `BallTracker.kt` | radio de asociación del balón |
| `maxMiss` 8 | `BallTracker.kt` | frames que extrapola sin detección |
| `h * 0.11f` | `Policy.kt` | radio de control del balón |
| `h * 0.36f` | `Policy.kt` | distancia de tiro al arco |
| `h * 0.13f` | `Policy.kt` | presión que dispara el pase |
| `h * 0.17f` | `Policy.kt` | distancia de esquive al rival |
| 500 / 320 / 240 ms | `Policy.kt` | cooldowns de tiro, pase, sprint |
| `SEG_MS` 100 | `AutoTouchService.kt` | duración de cada segmento del joystick |
| 0.82 | `MenuFsm.kt` | umbral de plantilla |
| `scale` 0.125 | `TemplateMatcher.kt` | resolución de matching |

## Límites conocidos

- **Sin memoria**: el estado sale de píxeles. La reacción es ~100–180 ms,
  suficiente contra IA y contra humanos lentos, no contra la física del motor.
- **Balón chico**: COCO lo pierde en tomas abiertas; el tracker extrapola y la
  política tolera 8 frames sin detección.
- **Cámara que panea**: la geometría es en píxeles; el arco rival se asume
  arriba (cierto en FC Mobile H2H/VS Attack).
- **PvP**: EA revisa patrones del lado del servidor y banea actividad
  automatizada. Los modos contra IA son el terreno seguro.
- **Plantillas**: cada temporada cambia la UI; recapturarlas es mantenimiento.

## Roadmap

1. Modelo fine-tuneado (balón, propio, rival, arquero) — sube la detección del
   balón de ~60% a ~95%.
2. `PitchMapper` ya incluido: calibrar 4 puntos de cancha y pasar la política a
   metros.
3. Con root: `uinput` para input indetectable + Frida/Il2Cpp para estado exacto.
   La interfaz `StateProvider` deja enchufar la capa de memoria sin tocar la
   política.
4. Grabación de partidas humanas → imitación para v2.
