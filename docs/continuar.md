# Cómo seguir

Equipo de prueba: Xiaomi Pad 8 (3200×2136, 3:2; Snapdragon 8s Gen 4; HyperOS 3).

## Verificado

- Fase 1 en la tablet: empareja, lista «Desktop» y abre la sesión (24/12/2026, antes del video).
- 6 tests JVM de emparejamiento (`PairingTest`).
- `tools/interop/run.sh`: el código oficial del cliente empareja, lanza, negocia por RTSP, conecta el control,
  recibe cuadros sintéticos byte por byte (también con 4 % de paquetes perdidos) y recibe el fin de sesión.
  Con 33 % de pérdida falla, como se espera con 20 % de FEC.

## Sin verificar

- Todo lo de Android en la Fase 2: consentimiento, codificador de hardware, VirtualDisplay, servicio.
- Que un decodificador real muestre la salida del codificador de la tablet.
- Cuánto tarda cada cuadro, fluidez a 60 FPS y consumo.

## Actualizador

La app consulta el último release de GitHub (etiqueta `v<versionCode>`, archivo `calistonight.apk`) e
instala con PackageInstaller. Sin probar en un equipo real.

## Sigue

1. Probar el video en la tablet: 720p y 1080p, con la pantalla quieta y en movimiento, girando la tablet,
   saliendo y volviendo a entrar, 10 minutos seguidos.
2. Fase 3: audio (AudioPlaybackCapture → Opus).
3. Fase 4: entrada (Shizuku / ADB).

## Limitaciones conocidas

- Sin audio ni entrada. Solo H.264. Sin control de bitrate adaptativo.
- La imagen 3:2 de la tablet lleva barras negras en una transmisión 16:9.
- Sin los secretos de firma, el APK de CI usa una clave distinta en cada compilación y no se actualiza encima.
