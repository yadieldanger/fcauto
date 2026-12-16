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
Captura (MediaProjection) → doble buffer (RGBA)
        │
        ├── DatasetRecorder (opcional, ~2 fps JPEG para entrenar después)
        ▼
Percepción (hilo propio, última gana)
  YOLO11n-TFLite  → jugadores + balón
  BallTracker     → velocidad px/s, gate por altura, timeout 550 ms
  BallSpotter     → respaldo clásico de mancha blanca cerca de la predicción
  TeamClassifier  → histograma HSV del torso, 3 muestras por equipo
        │ MatchState
        ├── MenuFsm (plantillas NCC creadas desde el teléfono)
        └── ControlLoop 20 Hz
              extrapola el balón con su velocidad
              Policy: attack / defense / loose
        ▼
Input (AccessibilityService)
  joystick continuo por continued strokes + gesto de dos dedos
  tap, swipe de tiro y hold de sprint conviven con el joystick
```

El backend Shizuku se evaluó y se sacó: la API 13.1.5 no expone `newProcess`
y la inyección por binder de `InputManager` requiere código nativo.

## Requisitos

- Android 8.0+ (API 26), arm64. Compilado contra SDK 35; pensado para
  Redmi/POCO con HyperOS 1, 2 o 3 (Android 14+) y Android stock.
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

Clases COCO usadas: `person` (0) y `sports ball` (32). El modelo fine-tuneado
con clases propias (`player`, `ball`, `goalkeeper`, propio/rival) sigue siendo
la mejora pendiente de mayor impacto: requiere capturas reales del Redmi,
etiquetarlas y entrenar fuera del teléfono. Para juntar esas capturas, v1.3
trae el grabador de dataset (abajo).

## Plantillas de menú y pausa (editor en el teléfono)

Ya no hace falta recortar PNG ni recompilar. En v1.3:

1. Iniciá la captura y poné en pantalla lo que quieras detectar (botón
   *Jugar* del lobby, *Continuar* del resultado, *Reanudar* de pausa, etc.).
2. Panel flotante → `PLANTILLAS` (o Ajustes → **5 · Editor de plantillas**).
   Se congela el último frame y el bot queda en pausa.
3. Arrastrá un recuadro sobre el botón o elemento. Cuanto más ajustado al
   botón, mejor; el editor rechaza recuadros demasiado chicos o gigantes.
4. Escribí un nombre, elegí modo y acción, y tocá `GUARDAR`.
   - **MODO: MENÚ** (acción TOCAR): se evalúa cuando YOLO ve **menos de 6
     jugadores** (lobby, resultado, desconexión, mantenimiento...). Al
     coincidir toca el centro del recuadro. Ideal para *Jugar*, *Continuar*,
     *Reintentar*, *Aceptar*.
   - **MODO: PARTIDO**: se evalúa durante el partido (≥6 jugadores).
     - `ACCIÓN: PAUSAR` → mientras se vea el recuadro el bot suelta el
       joystick y no juega. Para repeticiones, entretiempo o pausa.
     - `ACCIÓN: TOCAR` → además de pausar, toca el centro cada 4 s. Para
       *Reanudar* o *Continuar* de una pausa.
5. `PROBAR` compara el recuadro contra el frame congelado y muestra la
   coincidencia (umbral 0.82). `BORRAR ÚLTIMA` elimina la última regla.

Las reglas se guardan como PNG en `filesDir/tpl_rules/` y metadatos en
SharedPreferences; `MenuFsm` las recarga solas al volver al panel, sin
recompilar. También sigue cargando las plantillas clásicas opcionales
`assets/tpl/lobby.png` y `assets/tpl/result.png` si existen.

Si el bot está en `AUTO ON` y una pantalla de pausa no tiene plantilla, puede
seguir mandando gestos: conviene grabar **Reanudar/Continuar** como PARTIDO
TOCAR y las pantallas de <6 jugadores como MENÚ.

## Calibración de controles y equipos

`CALIBRAR` abre la pantalla de calibración sobre un frame congelado. Son 12
toques:

1. centro del joystick
2. botón de tiro
3. botón de pase
4. botón de sprint
5. botón de cambio de jugador (switch)
6. botón de quite/barrida → guarda controles en prefs
7. tu jugador · muestra 1 de 3
8. tu jugador · muestra 2 de 3
9. tu jugador · muestra 3 de 3
10. un rival · muestra 1 de 3
11. un rival · muestra 2 de 3
12. un rival · muestra 3 de 3 → guarda perfiles de equipo

Cada muestra es un histograma HSV del torso (117 bins: hue 12 + gris,
saturación 3, brillo 3), ignorando pasto verde. Se promedian las 3 muestras y
se comparan por intersección de histogramas. `CAMBIAR`/`QUITE` solo se usan si
la calibración de extras se completó. En `DEBUG`, cada jugador muestra
`P confianza` (verde, propio), `R confianza` (rojo, rival) o `?` si es dudoso;
también se ve el estado de posesión y el origen del balón.

Ajustes → **Reiniciar muestras de equipo** borra los perfiles para
recalibrar con otra camiseta o iluminación. El clasificador recarga los
perfiles guardados cada 0.5 s, así que no hace falta reiniciar la captura.

### Dataset para afinar el modelo

Panel → `DATOS ON/OFF` o Ajustes → **Grabar capturas para entrenar el
modelo**. Guarda JPEG calidad 92 a ~2 fps (máximo 2500 frames) en:

```
/storage/emulated/0/Android/data/com.smith.fcauto/files/dataset/frame_000001.jpg ...
```

Se extraen por USB (`adb pull`) o gestor de archivos con acceso a Android/data.
No etiqueta ni entrena: el entrenamiento (Ultralytics YOLO11n con clases
`player/ball/...` y export TFLite) se hace en la compu. El contador se ve en
Ajustes y en el estado del panel cuando está activo.

## Redmi / POCO / HyperOS (MIUI)

| Comportamiento de HyperOS | Efecto en fcauto | Corrección |
|---|---|---|
| Android 14+ exige FGS `mediaProjection` **antes** de `getMediaProjection` | crash/`SecurityException` al iniciar captura | `CaptureService` arranca en foreground, pide el token y recién ahí crea el display |
| Android 14+ exige `MediaProjection.Callback` antes de `createVirtualDisplay` | `IllegalStateException` | callback registrado, con parada limpia y resize por rotación |
| Mata servicios en segundo plano | el panel flotante desaparecía | `OverlayService` también es foreground (`specialUse`) |
| Apaga la accesibilidad al forzar la app (Ultra Battery Saver, limpieza de RAM) | el bot seguía "jugando" sin tocar la pantalla | monitor cada 1 s: pausa `AUTO`, avisa en panel y notificación |
| Joystick se corta si un frame tarda | jugador quieto en un Redmi lento | segmentos encadenados por callback; el dedo queda apoyado |
| Un gesto aparte cancela el joystick | sprint/pase/tiro cortaban el arrastre | gestos combinados de dos dedos: joystick + botón en el mismo `GestureDescription` |
| Permisos ocultos de MIUI | overlay/autostart/batería no funcionan | botones directos a Autostart, Batería y Otros permisos, con fallback a la ficha |

### Pasos en el teléfono (Redmi)

1. Instalar el APK. Si Android muestra **"Ajustes restringidos"** al activar
   accesibilidad: Ajustes → Apps → fcauto → menú ⋮ → **Permitir ajustes
   restringidos**.
2. Abrir `fcauto` y usar la sección **HYPEROS / MIUI**:
   - **Autostart** → activar fcauto.
   - **Batería → Sin restricciones** → elegir *Sin restricciones*.
   - **Otros permisos** → permitir *ventanas emergentes en segundo plano*.
3. En **Recientes**, deslizar la tarjeta de fcauto hacia abajo para
   bloquearla; no cerrarla con la papelera ni con "Limpiar todo".
4. No usar **Ultra Battery Saver** durante el partido.
5. Iniciar captura, volver a FC Mobile y pulsar `AUTO ON` en el panel.

Referencias: [Don't kill my app — Xiaomi](https://dontkillmyapp.com/xiaomi) y
[hyperos-accessibility-fix](https://github.com/chkndrp/hyperos-accessibility-fix).
Los intents de Autostart/Batería son actividades internas del ROM y pueden
cambiar entre versiones; cada botón cae a la ficha de la app.

## Compilar

```bash
cd fcauto
./gradlew assembleDebug        # requiere Android SDK 35 y JDK 17
./gradlew testDebugUnitTest    # tests JVM del tracker (4)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

APK compilado: `dist/fcauto-v1.3-debug.apk` (debug-signed, arm64,
26.512.816 bytes, SHA-256
`BF805A383048886C4B78805C755787A2C4A4325D0D4156E52229C8EBC165FDD5`).
Los releases publicados están en
[github.com/yadieldanger/fcauto/releases](https://github.com/yadieldanger/fcauto/releases):
`v1.2` quedó como punto de partida estable; `v1.3` agrega lo de este README.

## Uso

1. Instalar y abrir `fcauto`.
2. Botón 1: conceder overlay. Botón 2: activar accesibilidad.
3. En Redmi/POCO, completar Autostart, Batería y Otros permisos (arriba).
4. FC Mobile → `fcauto` → **3 · Captura + arrancar** → aceptar captura.
5. Panel → `CALIBRAR`: los 12 toques (controles + 3 muestras propias y 3
   rivales).
6. Opcional: `PLANTILLAS` para grabar *Jugar*, *Continuar*, *Reanudar*...
7. Opcional: `DATOS ON/OFF` si vas a juntar frames para entrenar.
8. `DEBUG` muestra cajas, confianza de equipo, estado (`attack/shot`,
   `defense/intercept`, `loose/chase`...), origen del balón y FPS.
9. `AUTO ON`.

## Novedades v1.3 (prioridades 1 y 2)

- **Editor de plantillas en la app** + `MenuFsm` por reglas: lobby,
  resultado, desconexión, pausa, reanudar, repeticiones; pausa el joystick
  mientras dure la pantalla detectada.
- **Posesión explícita** en `Policy`: `attack` (tiro/pase/conducción),
  `defense` (cierre de carril hacia el arco propio, cambio y quite si están
  calibrados) y `loose` (persecución). El tiro chequea carril bloqueado.
- **Equipos robustos**: 3 muestras por lado, histograma HSV de 117 bins,
  recarga en caliente, borrado desde Ajustes y confianza visible en DEBUG.
- **Control separado de la inferencia**: `ControlLoop` a 20 Hz extrapola el
  balón entre frames; YOLO puede ir a 5–10 FPS en un Redmi sin congelar la
  dirección del joystick.
- **Tracker independiente de resolución/FPS**: velocidad en px/s, gate por
  fracción de altura, timeout de 550 ms, `BallSpotter` clásico de respaldo.
- **Gestos unificados**: tap de pase, swipe de tiro, hold de sprint y tap de
  quite/cambio se combinan con el joystick en un gesto de dos dedos; dejan de
  cancelar el arrastre.
- **Grabador de dataset** para el futuro fine-tuning del modelo.
- `versionCode 3`, `versionName 1.3`.

## Ajustes

| Constante | Archivo | Efecto |
|---|---|---|
| `SCORE_MIN` 0.35 | `Detector.kt` | confianza mínima de detección |
| `IOU_MAX` 0.45 | `Detector.kt` | supresión de cajas solapadas |
| `gateFrac` 0.07 | `BallTracker.kt` | radio base de asociación, fracción de altura |
| `maxMissMs` 550 | `BallTracker.kt` | tiempo que extrapola sin detección |
| `MIN_SIM` 0.42 / `MARGIN` 0.055 | `TeamClassifier.kt` | umbral y margen de equipo |
| 50 ms | `ControlLoop.kt` | período del lazo de control (20 Hz) |
| `h * 0.12f` | `Policy.kt` | distancia para considerar posesión |
| `h * 0.36f` | `Policy.kt` | distancia de tiro al arco |
| `h * 0.17f` | `Policy.kt` | distancia a quemarropa que perdona bloqueo |
| `h * 0.13f` | `Policy.kt` | presión que dispara el pase |
| 0.075h / 800 ms | `Policy.kt` | distancia y cooldown de quite |
| 0.15h / 2800 ms | `Policy.kt` | distancia y cooldown de cambio |
| 500 / 320 / 240 ms | `Policy.kt` | cooldowns de tiro, pase, sprint |
| `SEG_MS` 100 | `AutoTouchService.kt` | duración de cada segmento del joystick |
| 0.82 | `TemplateStore.kt` | umbral por defecto de plantilla |
| 4000 ms | `TemplateStore.kt` | cooldown por defecto de tap de plantilla |
| `scale` 0.125 | `TemplateMatcher.kt` | resolución de matching NCC |
| 500 ms / 2500 | `DatasetRecorder.kt` | intervalo y máximo de frames del dataset |

## Límites conocidos

- **Sin dispositivo físico**: v1.3 compila, pasa lint y 4 tests JVM del
  tracker; no se probó en un Redmi real. Los umbrales de posesión, histograma
  y plantillas pueden necesitar ajuste con capturas reales.
- **Modelo COCO**: el fine-tuning con datos del Redmi no está hecho; el
  grabador de dataset deja el camino listo. `BallSpotter` solo rescata balones
  casi blancos y redondos cerca de la última predicción.
- **Sin memoria**: el estado sale de píxeles; la reacción ronda 100–180 ms más
  el tiempo de inferencia. La política no lee el estado interno del juego.
- **Cámara que panea**: la geometría es en píxeles; el arco rival se asume
  arriba (H2H/VS Attack). `PitchMapper` existe pero la política v1.3 todavía no
  lo usa en metros.
- **PvP**: EA revisa patrones del lado del servidor y banea actividad
  automatizada. Los modos contra IA son el terreno seguro.
- **Plantillas**: cada temporada cambia la UI; hay que recapturarlas. Los
  botones de calibración son coordenadas guardadas; si cambia la disposición
  del HUD, recalibrar.

## Roadmap

1. Etiquetar el dataset grabado y entrenar YOLO11n propio (`player`, `ball`,
   `goalkeeper`) en la compu; exportar TFLite y ajustar `ObjClass`.
2. Usar `PitchMapper` para decisiones en metros (distancia real al arco,
   ángulo, riesgo de bloqueo) en vez de fracciones de pantalla.
3. Tests JVM de `Policy`/`TeamClassifier` con estados sintéticos y CI que
   compile el APK en cada push.
4. Firma release con keystore propio y R8.
