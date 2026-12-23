# Cómo seguir

## Verificado al escribir la Fase 1 (23/12/2026)

- 6 tests JVM de emparejamiento (`PairingTest`).
- `tools/interop/run.sh`: el código oficial del cliente empareja con clave RSA y EC, lee `/applist`,
  y rechaza un PIN incorrecto y un cliente no emparejado.
- GitHub Actions compila todo el proyecto (incluida la UI Compose), corre los tests y la prueba con el
  cliente oficial, y genera el APK de depuración.

## Sin verificar

- La app en una tablet real y un Moonlight real contra ella (mDNS, permisos, notificaciones).

## Pendiente de la Fase 1

- Confirmar modelo de tablet, versión de Android y cliente principal.
- Probar en la tablet: emparejar, reiniciar la app y la tablet, y confirmar que sigue emparejada.

## Fase 2

1. Pedir el consentimiento de MediaProjection al iniciar; sumar el tipo `mediaProjection` al servicio.
2. `protocol/rtsp` y `/launch` / `/resume`.
3. Canal de control ENet mínimo.
4. MediaCodec H.264 → RTP + FEC → UDP, primero con un patrón animado y después con la pantalla.
