# Cómo seguir

Equipo de prueba: Xiaomi Pad 8 (3200×2136, 3:2; Snapdragon 8s Gen 4; HyperOS 3).

## Verificado

- Entrada: el cliente oficial envía los 12 tipos de evento y el host los lee intactos. Los descriptores HID y
  el formato de `/dev/uhid` se comprobaron en PC (hid-tools y `linux/uhid.h`).

- El video funciona en la Xiaomi Pad 8 (confirmado por el usuario, 24/12/2026), y el sonido (25/12/2026).
- HEVC en PC: el cliente oficial lo negocia y recibe los cuadros sintéticos byte por byte.
- Audio con el cliente oficial: estéreo, cifrado con 4 % de pérdida y 5.1; se comprueban los tonos decodificados.

- Fase 1 en la tablet: empareja, lista «Desktop» y abre la sesión (24/12/2026, antes del video).
- 6 tests JVM de emparejamiento (`PairingTest`).
- `tools/interop/run.sh`: el código oficial del cliente empareja, lanza, negocia por RTSP, conecta el control,
  recibe cuadros sintéticos byte por byte (también con 4 % de paquetes perdidos) y recibe el fin de sesión.
  Con 33 % de pérdida falla, como se espera con 20 % de FEC.
- Reconexión: si el cliente desaparece a mitad del stream (se mata el proceso), otro puede conectarse enseguida.

- El usuario probó los modos de imagen el 25/12/2026: a primera vista funcionan; quedó en revisarlos mejor.

- La interfaz (`app/.../ui/`) se dibuja a partir de un `UiModel` sin dependencias del sistema. Se revisó el
  25/12/2026 con capturas de tablet y teléfono hechas con Compose Preview Screenshot Testing en una rama
  temporal de CI; ese andamiaje no quedó en `main`.

- El usuario confirmó el actualizador, y el silencio de la tablet bajando su volumen (25/12/2026).
- Cifrado de video: el cliente oficial lo descifra y recibe los cuadros byte por byte, con pérdidas y sin ellas.

## Problemas conocidos

- HEVC muestra pantalla negra en el equipo del usuario: quedó como opción experimental, apagada. Pendiente
  investigarlo (pedir informe de diagnóstico y saber qué equipo recibe).
- Con Shizuku el usuario no logra emparejar (falla de Shizuku en HyperOS).

## Sin verificar

- El centrado de «Ampliar» junto al agujero de la cámara (`CropCentering`), en un teléfono real.
- En un equipo real: bitrate adaptativo, acceso de ajustes rápidos, botones de la notificación.

- La interfaz nueva en un equipo real (tablet y teléfono).
- Todo `remote/` en un equipo real: Shizuku, inyección, UHID en HyperOS.
- Cada modo de imagen por separado, y girando la tablet.
- La fase 5 en la tablet: la notificación de captura detenida, «No restringir» en HyperOS, el cambio de red
  y el informe de diagnóstico.
- Cuánto tarda cada cuadro, fluidez a 60 FPS y consumo.

## Actualizador

La app consulta el último release de GitHub (etiqueta `v<versionCode>`, archivo `calistonight.apk`) e
instala con PackageInstaller. Funciona (confirmado por el usuario).

## Sigue

1. Probar los modos de imagen (también girando la tablet) y el control en la tablet: toques, mouse relativo y absoluto, teclado (con ñ y acentos), mando.
2. Con informes de diagnóstico reales, ajustar lo que falle: latencia, fluidez, temperatura.

## Limitaciones conocidas

- H.264 y HEVC de 8 bits (sin AV1 ni HDR). Sin vibración ni sensores del mando. Lápiz tratado como un toque.
- En el modo predeterminado, la imagen 3:2 de la tablet lleva barras negras en una transmisión 16:9.
- Sin los secretos de firma, el APK de CI usa una clave distinta en cada compilación y no se actualiza encima.
