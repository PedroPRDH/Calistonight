# Cómo seguir

## Verificado al escribir la Fase 1 (23/12/2026)

- 6 tests JVM de emparejamiento (`PairingTest`).
- `tools/interop/run.sh`: el código oficial del cliente empareja con clave RSA y EC, lee `/applist`,
  y rechaza un PIN incorrecto y un cliente no emparejado.
- `discovery` y `service` compilan contra la API de Android 17.

## Sin verificar

- La compilación con Gradle y la UI Compose: las hace GitHub Actions (`.github/workflows/build.yml`).
- La app en una tablet real y un Moonlight real contra ella (mDNS, permisos, notificaciones).

## Pendiente de la Fase 1

- Confirmar modelo de tablet, versión de Android y cliente principal.
- Probar en la tablet: emparejar, reiniciar la app y la tablet, y confirmar que sigue emparejada.

## Fase 2

1. Pedir el consentimiento de MediaProjection al iniciar; sumar el tipo `mediaProjection` al servicio.
2. `protocol/rtsp` y `/launch` / `/resume`.
3. Canal de control ENet mínimo.
4. MediaCodec H.264 → RTP + FEC → UDP, primero con un patrón animado y después con la pantalla.
