# Cómo seguir

Equipo de prueba: Xiaomi Pad 8 (3200×2136, 3:2; Snapdragon 8s Gen 4; HyperOS 3).

## Verificado

- Entrada: el cliente oficial envía los 12 tipos de evento y el host los lee intactos. Los descriptores HID y
  el formato de `/dev/uhid` se comprobaron en PC (hid-tools y `linux/uhid.h`).

- El video funciona en la Xiaomi Pad 8 (confirmado por el usuario, 24/12/2026).
- Audio con el cliente oficial: estéreo, cifrado con 4 % de pérdida y 5.1; se comprueban los tonos decodificados.

- Fase 1 en la tablet: empareja, lista «Desktop» y abre la sesión (24/12/2026, antes del video).
- 6 tests JVM de emparejamiento (`PairingTest`).
- `tools/interop/run.sh`: el código oficial del cliente empareja, lanza, negocia por RTSP, conecta el control,
  recibe cuadros sintéticos byte por byte (también con 4 % de paquetes perdidos) y recibe el fin de sesión.
  Con 33 % de pérdida falla, como se espera con 20 % de FEC.

## Sin verificar

- Todo `remote/` en un equipo real: Shizuku, inyección, UHID en HyperOS.
- Los modos de imagen en la tablet: el dibujo con OpenGL de Estirar y Ampliar (`FrameScaler`) y el
  `wm size` de Adaptar la tablet.
- La captura de audio en la tablet (Fase 3) y que siga sonando con el volumen bajo.
- Cuánto tarda cada cuadro, fluidez a 60 FPS y consumo.

## Actualizador

La app consulta el último release de GitHub (etiqueta `v<versionCode>`, archivo `calistonight.apk`) e
instala con PackageInstaller. Sin probar en un equipo real.

## Sigue

1. Probar los modos de imagen (también girando la tablet) y el control en la tablet: toques, mouse relativo y absoluto, teclado (con ñ y acentos), mando.
2. Fase 5: estabilidad.

## Limitaciones conocidas

- Solo H.264. Sin vibración ni sensores del mando. Lápiz tratado como un toque. Sin control de bitrate adaptativo.
- En el modo predeterminado, la imagen 3:2 de la tablet lleva barras negras en una transmisión 16:9.
- Sin los secretos de firma, el APK de CI usa una clave distinta en cada compilación y no se actualiza encima.
