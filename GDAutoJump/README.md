# GD AutoJump Overlay

Overlay flotante de automatización (auto jumper / auto player) para **testing técnico de niveles** en Geometry Dash. Proyecto Android Studio en Kotlin, exclusivamente para investigación técnica, testing de automatización y desarrollo educativo.

## Arquitectura

```
app/src/main/java/com/testing/gdautojump/
├── MainActivity.kt                        # Asistente de permisos + arranque
├── overlay/
│   └── FloatingOverlayService.kt          # Panel flotante (WindowManager + TYPE_APPLICATION_OVERLAY)
├── automation/
│   ├── AutoJumpAccessibilityService.kt    # Inyección de gestos (dispatchGesture)
│   ├── TapController.kt                   # Punto de pulsación en pantalla
│   ├── AutoJumpEngine.kt                  # Motor de timing (rítmico + reactivo)
│   └── GameMode.kt                        # Perfiles: cube/ship/ball/ufo/wave/robot/spider
└── detection/
    ├── ScreenCaptureService.kt            # MediaProjection a 1/4 de resolución
    ├── ColorDetectionEngine.kt            # Análisis de color de la zona de juego
    └── ProjectionHolder.kt                # Token de MediaProjection
```

### Cómo funciona

1. **Overlay**: `FloatingOverlayService` dibuja un panel semi-transparente y arrastrable con `TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE` (no roba el foco del juego). Botones: `AUTO ON/OFF`, ciclo de vehículo, estado de detección, colapsar a un punto discreto y cerrar.
2. **Pulsaciones**: el servicio de accesibilidad inyecta taps/holds con `dispatchGesture()` en la zona derecha de la pantalla. No lee contenido de otras apps (`canRetrieveWindowContent="false"`).
3. **Timing**: `AutoJumpEngine` combina dos estrategias:
   - **Detección por color** (si la captura está activa): muestrea una columna de píxeles por delante de la posición del jugador; si el color se aleja de la media móvil del fondo → obstáculo → salto (con cooldown por vehículo).
   - **Modo rítmico** (fallback): pulsa a intervalos fijos según el perfil del vehículo.
4. **Vehículos**: `GameMode` define duración de pulsación (tap corto vs. hold para ship/wave), intervalo base y cooldown de detección para cada uno.

## Requisitos

- Android Studio (Koala o superior), JDK 17
- Dispositivo/emulador con Android 8.0+ (API 26)

## Compilación

1. **Abrir**: Android Studio → *Open* → carpeta `GDAutoJump/`. Deja que Gradle sincronice (descarga AGP 8.5.2 y dependencias).
2. **Compilar debug**: `Build → Build Bundle(s)/APK(s) → Build APK(s)`, o por terminal:
   ```bash
   ./gradlew assembleDebug
   # APK en app/build/outputs/apk/debug/app-debug.apk
   ```
3. **Instalar**: `adb install app/build/outputs/apk/debug/app-debug.apk`

## Firma del APK (release)

### Opción A — Android Studio (recomendada)
1. `Build → Generate Signed App Bundle / APK → APK`.
2. *Create new…* para generar el keystore (guarda ruta y contraseñas).
3. Selecciona variante `release` → *Finish*. APK firmado en `app/release/`.

### Opción B — Línea de comandos
```bash
# 1. Generar keystore (una sola vez)
keytool -genkeypair -v -keystore gdautojump.keystore -alias gdautojump \
        -keyalg RSA -keysize 2048 -validity 10000

# 2. Compilar release sin firmar
./gradlew assembleRelease

# 3. Alinear y firmar (herramientas del build-tools del SDK)
zipalign -v -p 4 app/build/outputs/apk/release/app-release-unsigned.apk app-aligned.apk
apksigner sign --ks gdautojump.keystore --out GDAutoJump-release.apk app-aligned.apk
apksigner verify GDAutoJump-release.apk
```

## Uso

1. Abre la app y sigue los pasos: **1)** permiso de superposición, **2)** activar el servicio de accesibilidad "GD AutoJump" en Ajustes, **3)** (opcional) conceder captura de pantalla para la detección por color.
2. Pulsa **Iniciar overlay flotante** y abre el juego.
3. En el panel: `AUTO` enciende el auto-jump; el botón de vehículo cicla entre Cube → Ship → Ball → UFO → Wave → Robot → Spider; `–` colapsa el panel a un punto discreto.

### Ajuste fino

- **Punto de pulsación**: `TapController.TAP_X_FRACTION` / `TAP_Y_FRACTION`.
- **Zona de detección**: `ColorDetectionEngine.SAMPLE_X_FRACTION` y la franja `BAND_TOP/BOTTOM_FRACTION`.
- **Sensibilidad**: `COLOR_DISTANCE_THRESHOLD` y `OBSTACLE_PIXEL_RATIO`.
- **Timings por vehículo**: constantes de `GameMode`.

## Notas técnicas

- API 34+: los servicios declaran `foregroundServiceType` (`specialUse` para el overlay, `mediaProjection` para la captura).
- En Android 14+ el token de MediaProjection es de un solo uso: si detienes la detección, vuelve a concederla desde la app.
- La detección por color es heurística; ajusta los umbrales según el nivel que estés testeando.

## Aviso

Herramienta de investigación técnica y testing de automatización de UI en Android con fines educativos. Úsala solo en tus propios dispositivos y niveles de prueba; no está pensada para obtener ventajas en línea ni afectar a otros jugadores.
