# Investigación (26/12/2026)

## Control remoto sin Shizuku

| Vía | Qué permite | Qué cuesta |
| --- | --- | --- |
| Servicio de accesibilidad | Toques, deslizamientos, Atrás / Inicio / Recientes y, desde Android 13, escribir en campos de texto. Sin mando ni mouse real (sin puntero flotante ni clic derecho). | Play Protect puede bloquear la instalación de un APK que lo pida si se baja con el navegador; Android 13+ pide habilitar «ajustes restringidos»; con la Protección avanzada de Android 17 no funciona. |
| Cliente propio de depuración inalámbrica | Lo mismo que Shizuku, sin instalar otra app. | El mismo emparejamiento (opciones de desarrollador) y bastante código. |
| Root | Todo. | Muy pocos equipos. |

Si se hace la vía de accesibilidad, conviene que sea **un APK aparte y opcional**, para no arriesgar la instalación
ni las actualizaciones de la app principal. Shizuku sigue siendo la vía completa.

Referencias: [API InputMethod de accesibilidad](https://developer.android.com/reference/android/accessibilityservice/InputMethod),
[protección contra fraude de Play Protect](https://security.googleblog.com/2024/02/piloting-new-ways-to-protect-Android-users-from%20financial-fraud.html),
[Android 17 y accesibilidad](https://thehackernews.com/2026/10/android-17-advanced-protection-locks.html).

## HEVC

- Android exige **decodificar** HEVC en teléfonos y tablets, no codificarlo
  ([CDD 16](https://source.android.com/docs/compatibility/16/android-16-cdd)). La app solo lo ofrece si el equipo
  tiene codificador por hardware, así que al que transmite no le falta hardware.
- La causa de la pantalla negra **no está confirmada**: puede ser nuestra transmisión o el decodificador del que
  recibe. Las pruebas en PC usan cuadros sintéticos; nunca se comprobó la salida HEVC de un codificador real.
- Desde esta versión los parámetros del códec se toman también del formato de salida (precaución) y el informe de
  diagnóstico anota los tipos de NAL del primer cuadro clave. En HEVC se esperan parámetros `[32, 33, 34]` y un
  cuadro con `19`, `20` o `21`.
- El 26/12/2026 el usuario la reprodujo enviando desde la Xiaomi Pad 8 a Moonlight en un Chromecast (modelo sin
  confirmar).
- Moonlight para Android anota que los decodificadores Amlogic, usados en algunos Chromecast, pueden colgarse con
  más de un cuadro de referencia en HEVC, y lo pide en el ANNOUNCE (`maxNumReferenceFrames`). Android no tiene una
  clave estándar para fijarlo en el codificador, así que no se sabe si es la causa.
- El informe de diagnóstico ahora anota además los bytes de VPS, SPS y PPS (perfil, nivel y búferes que se piden
  al decodificador) y lo que pide el cliente, incluidos los cuadros de referencia.
- El 27/12/2026 se fijaron perfil Main y el nivel más bajo que alcanza (antes los elegía el codificador), por si
  el receptor rechazaba lo elegido. No se sabe si cambia algo.
- El receptor de prueba es un Chromecast con Google TV 4K (confirmado el 27/12/2026).
- En su informe del 27/12/2026, el Chromecast pide 0 cuadros de referencia en HEVC (1 en H.264): no exige uno
  solo, lo que debilita esa hipótesis. Ese intento no llegó a enviar video (error de la 0.2.138 a la 0.2.146).
- Informe de la 0.2.147 (27/12/2026): HEVC sigue en negro. Se envía Main, nivel 4.1, 1920×1088 recortado a 1080,
  y el Chromecast recibe los paquetes (2 cuadros clave pedidos en 10 s). El codificador de Qualcomm divide cada
  cuadro en 3 columnas (`tiles`) y 3 slices. Hipótesis sin probar: el decodificador Amlogic falla con eso. Probar
  con límite de 720p, donde el codificador quizá no divida el cuadro (el informe lo dice: `frame [19]`).
- Precisión del usuario sobre esa prueba: no queda en negro. Tras un momento negro se ve la pantalla de la tablet
  casi congelada, que se actualiza muy de a poco. Pendiente: la prueba a 720p y una foto de las estadísticas de
  rendimiento de Moonlight (tiempo de decodificación y cuadros perdidos).
- Después de probar HEVC (27/12/2026) el Chromecast quedó trabado y hubo que desenchufarlo. La causa sigue sin
  confirmar; H.264 queda como opción recomendada.
- El usuario probó la opción Experimental con Moonlight en un Galaxy S22 Ultra (27/12/2026) y funciona bien. Si
  negoció HEVC (no se vio el informe), el problema es propio del Chromecast.
- Confirmado con el informe: el teléfono pidió HEVC (1280×720, Main nivel 4.0, 2 slices por cuadro) y se envió a
  18–30 fps sin problemas a la vista. La transmisión HEVC es válida; la falla es propia del Chromecast 4K.

## Transmitir con la pantalla apagada

- Con el botón de encendido no se puede: desde Android 15 QPR1 bloquear el equipo detiene MediaProjection
  ([Android](https://developer.android.com/media/grow/media-projection)).
- scrcpy apaga solo el panel sin bloquear, con permisos de shell; desde Android 15 existe `cmd display power-off 0`
  ([scrcpy](https://github.com/Genymobile/scrcpy/blob/master/doc/device.md)). Se podría hacer con el servicio de
  Shizuku que ya tiene la app, restaurando la pantalla al terminar. Sin probar.
- Sin Shizuku solo queda bajar el brillo al mínimo. MoonCast lo hace con una ventana transparente encima de todo
  (`screenBrightness = 0`, permiso «Mostrar sobre otras apps»): no cambia el brillo guardado, se deshace sola si
  la app muere y el primer toque solo restaura. Es mejor que escribir los ajustes del sistema. Sin probar.
- El usuario eligió atenuar (29/12/2026), como etapa 1 de [hoja-de-ruta.md](hoja-de-ruta.md).

## AV1

- No se implementó: hace falta un codificador AV1 por hardware en el equipo que transmite, y la Xiaomi Pad 8 no
  tiene (su informe de diagnóstico del 27/12/2026 lista H.264 y HEVC).

## MoonCast y Mirror

Revisado el 29/12/2026: [meta-tabchen/MoonCast](https://github.com/meta-tabchen/MoonCast) 0.9 (commit `1e510b3`,
GPL-3.0). Su servidor de Moonlight es Sunshine en C++, tomado de
[jqssun/android-display-mirror](https://github.com/jqssun/android-display-mirror) (Mirror, GPL-3.0; de este solo se
leyó la página). No se copió código ni se ejecutó nada.

| Idea | Notas |
| --- | --- |
| Atenuar la pantalla con una ventana transparente | Ver «Transmitir con la pantalla apagada». No necesita Shizuku. |
| Pausar imagen y sonido sin desconectar | Repiten el último cuadro. Sirve para escribir una contraseña. |
| Claves de baja latencia del codificador | `vendor.qti-ext-enc-low-latency.enable` (H.264), `latency = 0` y `operating-rate`. No midieron el efecto; acá se puede medir con «ms from capture to network». |
| Apagado del panel con plazo que se renueva | Si nadie lo renueva en 30 s, se restaura. Ellos lo tienen desactivado hasta probarlo en equipos reales. |

No aporta: para HEVC en el Chromecast no hacen nada distinto (nivel 5.1 fijo, sin ajustes de columnas); AirPlay,
navegador, receptor para TV y varios receptores quedan fuera del alcance.

## nanaoniiiii/sunshine

Otro host de Moonlight para Android (GPL-3.0), revisado en el commit `b7a8ac3`. No se copió código.

| Idea | En Calistonight |
| --- | --- |
| Si HEVC falla, cortar en vez de seguir en H.264 | Ya es así. |
| Permiso `INTERACT_ACROSS_USERS_FULL` en el proveedor de Shizuku | Ya está. |
| Pedir cuadro clave y ajustar el bitrate en la sesión | Ya está. |
| Probar otros codificadores y tamaños si el predeterminado falla | Pendiente, si algún equipo lo necesita (ya se reduce el tamaño). |
| `/dev/uinput` como alternativa a `/dev/uhid` | Pendiente, solo si UHID falla en un equipo real. |
| Apagar el panel mientras transmite; segunda pantalla virtual | Ideas a futuro. |
| Búfer de audio propio y colas por cliente | No hace falta: hay un solo receptor y el sonido funciona. |

### Segunda revisión: qué queda por aprovechar

| Mejora | Origen | Requiere | Notas |
| --- | --- | --- | --- |
| Lista de apps y juegos en Moonlight | nanaoniiiii | Permiso «mostrar sobre otras apps» | Descartada por el usuario. |
| Apagar el panel mientras transmite | nanaoniiiii | Shizuku | `SurfaceControl.setDisplayPowerMode`, como scrcpy. |
| Sin diálogo de captura | nanaoniiiii | Shizuku o `adb` (`appops set io.github.pedroprdh.calistonight PROJECT_MEDIA allow`) | Ellos solo lo aplican en Android 10–13; sin probar en HyperOS 3. Se revierte con `default`. |
| Aviso y bajada de calidad si el equipo se calienta | nanaoniiiii | Nada | Hecho; sin probar en un equipo real. |
| Aviso de versión nueva en segundo plano | nanaoniiiii | Nada | Descartado por el usuario. |
| Ignorar un «soltar» con posición disparatada | nanaoniiiii | Shizuku | Revisar al probar el control remoto. |
| Gestores compatibles con Shizuku (Stellar) | nanaoniiiii | Otra app de terceros | La app solo detecta el paquete oficial de Shizuku; compatibilidad sin probar. |
| Marcar video y audio para prioridad en Wi-Fi (DSCP) | Sunshine | Nada | Hecho; efecto sin medir. |
| Respetar el espacio de color que pide el cliente | Sunshine | Nada | Hoy no se fija en el codificador. |

No conviene traer: escritorio DeX / segunda pantalla, gestión USB, navegación con mando por accesibilidad, API
REST ni el motor en un proceso aparte. Varios clientes a la vez solo si hace falta.
