# Cómo seguir

Equipos de prueba: Xiaomi Pad 8 (3200×2136, 3:2; Snapdragon 8s Gen 4; HyperOS 3) y un teléfono Android con
cámara en la pantalla.

## Verificado en equipos reales (por el usuario)

- Fase 1: empareja, lista «Desktop» y abre la sesión (24/12/2026).
- Video H.264 (24/12/2026) y sonido (25/12/2026).
- Modos de imagen (salvo «Adaptar pantalla», que necesita Shizuku); «Ampliar» queda centrado también en el teléfono, junto al agujero de la cámara (25/12/2026).
- La interfaz, en tablet y teléfono, y el actualizador (25/12/2026).
- Bajar el volumen del equipo que transmite lo silencia y el receptor sigue con sonido (25/12/2026).
- Después de la versión 0.2.133 el usuario informó que todo anda bien, sin detallar cada función nueva.
- Modo multimedia (0.2.149, 27/12/2026): anda bien y se nota que mantiene la calidad.

## Verificado en PC

- Tests JVM: emparejamiento (`PairingTest`), entrada y mapeo (`InputTest`), bitrate adaptativo y cifrado de
  video (`StreamTest`), niveles, perfil, demora y colores (`VideoDetailsTest`), temperatura y lectura del ANNOUNCE (`HeatTest`), texto de las novedades (`ReleaseNotesTest`).
- La marca DSCP se comprobó en los paquetes que envía la JVM en Linux (40, 48 y 0).
- `tools/interop/run.sh`: el código oficial del cliente empareja, lanza, negocia por RTSP, conecta el control,
  recibe cuadros sintéticos byte por byte (cifrados y sin cifrar, H.264 y HEVC, con 4 % de paquetes perdidos),
  sus informes de pérdida llegan al host y recibe el fin de sesión. Con 33 % de pérdida falló, como se espera
  con 20 % de FEC.
- Audio con el cliente oficial: estéreo, cifrado con 4 % de pérdida y 5.1; se comprueban los tonos decodificados.
- Reconexión: si el cliente desaparece a mitad del stream (se mata el proceso), otro puede conectarse enseguida.
- Entrada: el cliente oficial envía los 12 tipos de evento y el host los lee intactos. Los descriptores HID y
  el formato de `/dev/uhid` se comprobaron en PC (hid-tools y `linux/uhid.h`).

## Problemas conocidos

- Corregido el 27/12/2026: desde la 0.2.138 hasta la 0.2.146 ninguna transmisión arrancaba en Android («RTSP
  handshake, error 110»). El hilo de RTSP cambiaba la prioridad de los sockets de video y audio, que Android
  bloquea mientras otro hilo recibe. Java 21 en PC no los bloquea: `devhost` usa ahora `AndroidLikeSocket` para
  que `interop` lo detecte. Confirmado por el usuario con la 0.2.147 (27/12/2026): H.264 funciona bien.
- HEVC falla en Moonlight en un Chromecast con Google TV 4K (imagen congelada o negra) y funciona en un Galaxy S22
  Ultra. Desde el 27/12/2026 es una opción normal («HEVC», apagada por defecto) con ese aviso, por decisión del
  usuario. Ver `docs/investigacion.md`.
- Con Shizuku el usuario no logra emparejar (falla de Shizuku en HyperOS).

## Sin confirmar en un equipo real

- Todo `remote/`: Shizuku, inyección, UHID en HyperOS, «Adaptar pantalla».
- Iniciar el servidor al abrir la app.
- La bajada por temperatura (incluido el cambio de codificador en plena transmisión) y el efecto de la prioridad en
  el Wi-Fi.
- Bitrate adaptativo en una red con pérdidas, acceso de ajustes rápidos, botones de la notificación, olvidar un
  equipo y la información de la transmisión.
- La notificación de captura detenida, «No restringir» en HyperOS, el cambio de red y el informe de diagnóstico.
- El perfil High, el nivel, los colores y la demora que se informa a Moonlight (0.2.146 en adelante).
- El modo multimedia: la fluidez y la sincronía del sonido en el televisor no se comentaron.
- Atenuar la pantalla (etapa 1 de `docs/hoja-de-ruta.md`), en especial en HyperOS.
- Cuánto tarda cada cuadro, fluidez a 60 FPS, temperatura y consumo.

## Actualizador

La app consulta el último release de GitHub (etiqueta `v<versionCode>`, archivo `calistonight.apk`) e
instala con PackageInstaller. Vuelve a consultar al abrirla si pasó una hora. En español, la tarjeta deja ver lo
escrito para ese release (no lo de las versiones salteadas).

Cada push a `main` (salvo con `[skip ci]`) publica un release. Su explicación sale de `RELEASE_NOTES.md`, que se
reescribe para cada versión; si no cambió desde la anterior, el release dice solo que son cambios internos.

## Capturas de la interfaz

La interfaz (`app/.../ui/`) se dibuja a partir de un `UiModel` sin dependencias del sistema. Para revisarla se
usó Compose Preview Screenshot Testing en una rama temporal de CI (`interfaz-capturas`). Esa rama nunca se
fusiona en `main`. Las del README están en `docs/img/`.

## Sigue

Primero, `docs/hoja-de-ruta.md`: el usuario prueba cada etapa antes de la siguiente. Además:

1. Probar el control remoto cuando Shizuku funcione: toques, mouse relativo y absoluto, teclado (con ñ y
   acentos) y mando.
2. HEVC: la opción Experimental funciona con un Galaxy S22 Ultra como receptor (27/12/2026), falla en el
   Chromecast 4K. El informe confirma que el teléfono pidió `codec=HEVC`. Para el Chromecast, forzar H.264 en
   su Moonlight; queda como posible mejora que el codificador no divida el cuadro en columnas.
3. Con informes de diagnóstico reales, ajustar lo que falle: latencia, fluidez, temperatura.

Descartado por el usuario (26/12/2026): lista de apps y juegos en Moonlight, y aviso de versión nueva en segundo
plano.

## Ideas

Vibración del mando y presión del lápiz. Control básico por accesibilidad en un APK aparte, si se pide.

## Limitaciones conocidas

- H.264 y HEVC de 8 bits (sin AV1 ni HDR). Sin vibración ni sensores del mando. Lápiz tratado como un toque.
- El bitrate adaptativo no cambia la resolución ni los FPS. La bajada por temperatura no cambia la resolución.
- La app no silencia sola el equipo mientras transmite, aunque Moonlight lo pida.
- En el modo predeterminado, una pantalla que no es 16:9 lleva barras negras en una transmisión 16:9.
- Un solo receptor a la vez.
- Sin los secretos de firma, el APK de CI usa una clave distinta en cada compilación y no se actualiza encima.
