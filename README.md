# Calistonight

A project based on Moonlight and Sunshine to use an Android device as host.

**Calistonight** convierte tu tablet o celular Android (10 o superior) en un servidor de streaming compatible con
[Moonlight](https://moonlight-stream.org). Desde una tele, una PC u otro celular con Moonlight podés ver y
escuchar lo que pasa en el equipo, por tu red local, sin modificar el cliente.

## Qué soluciona

El programa más usado para hacer de servidor de Moonlight, [Sunshine](https://github.com/LizardByte/Sunshine),
está pensado para computadoras. Calistonight trae esa idea a Android, para llevar su pantalla a otra más grande
sin cables ni una PC de por medio.

## Ventajas frente a compartir pantalla de la forma clásica

- **Pensado para juegos y video:** usa el protocolo de Moonlight, diseñado para tener poca demora.
- **Funciona con muchos receptores:** sirve cualquier equipo que tenga Moonlight.
- **Sin cuentas ni nube:** la transmisión queda en tu red y no depende de internet.
- **Ajustable:** podés elegir resolución, cuadros por segundo, bitrate y cómo llenar la pantalla.
- **Privado:** cada equipo se empareja con un PIN, y el video puede viajar cifrado.
- **Control a distancia:** con Shizuku, el receptor puede manejar el equipo (todavía sin probar en un equipo real).
- **Código abierto y gratis.**

**Limitaciones:** el receptor necesita Moonlight, conviene tener un buen Wi-Fi, la pantalla del equipo debe quedar
encendida y las apps que bloquean la captura pueden verse en negro o sin sonido.

## Cómo usarlo

1. Bajá `calistonight.apk` de la [última versión](https://github.com/PedroPRDH/Calistonight/releases/latest) e
   instalalo en el equipo que va a transmitir.
2. Tocá **Iniciar servidor** y aceptá los permisos y la captura de pantalla. El permiso de «grabar audio» es para
   el sonido del equipo; el micrófono no se usa.
3. En Moonlight, en la misma red Wi-Fi, elegí el equipo (o agregalo con la IP que muestra la app).
4. Moonlight muestra un PIN: escribilo en Calistonight.
5. Abrí **Desktop**.

| 1. Iniciar | 2. Emparejar | 3. Listo |
| --- | --- | --- |
| <img src="docs/img/inicio-detenido.png" alt="Servidor detenido" width="200"> | <img src="docs/img/emparejar.png" alt="Pedido de PIN" width="200"> | <img src="docs/img/inicio-listo.png" alt="Listo para transmitir" width="200"> |

Android corta la captura cuando se bloquea el equipo; por eso la pantalla queda encendida (atenuada) mientras está
permitida. En HyperOS/MIUI conviene además poner la batería de Calistonight en «Sin restricciones».

## La app

| Pestaña | Qué hay |
| --- | --- |
| **Inicio** | Encender y apagar el servidor, la guía de puesta en marcha, la transmisión en curso y los equipos emparejados. |
| **Imagen** | Modo interactivo o multimedia, cómo llenar la pantalla, límites de resolución, FPS y bitrate, códec, bitrate adaptativo, temperatura y cifrado. |
| **Sistema** | Control remoto, segundo plano, acceso rápido, actualizaciones y diagnóstico. |

| Imagen | Sistema |
| --- | --- |
| <img src="docs/img/imagen.png" alt="Pestaña Imagen" width="200"> | <img src="docs/img/sistema.png" alt="Pestaña Sistema" width="200"> |

En una tablet, mientras transmite:

<img src="docs/img/tablet-transmitiendo.png" alt="Tablet transmitiendo, con la información de la transmisión" width="600">

- **Sistema → Iniciar el servidor al abrir la app** (apagado de fábrica) lo enciende solo. Android igual pide permitir la
  captura de pantalla cada vez.
- El botón de arriba a la derecha cambia el **tema**: como el equipo, claro u oscuro.
- Mientras transmite, podés **desconectar** al receptor y activar **Mostrar información de la transmisión**
  (resolución, códec, FPS, Mbps, pérdidas y cifrado).
- La notificación tiene los botones **Detener** y, durante una transmisión, **Desconectar**.
- En Android 13 o superior, **Sistema → Agregar a ajustes rápidos** suma un botón para encender y apagar el
  servidor. En versiones anteriores se agrega editando los ajustes rápidos.
- En los equipos emparejados podés **olvidar** uno solo o todos. Como Moonlight suele mandar el mismo nombre desde
  distintos equipos, cada uno muestra además un identificador.

## Imagen y barras negras

Moonlight suele pedir video 16:9 y muchas pantallas tienen otra forma (la Xiaomi Pad 8 es 3:2), así que las barras
negras van dentro del video. En la pestaña *Imagen*:

| Modo | Qué hace |
| --- | --- |
| Con barras | La pantalla entera, tal cual (predeterminado). |
| Estirar | Ocupa todo, deformando un poco. |
| Ampliar | Ocupa todo sin deformar, recortando bordes. Sigue a la imagen si una app esquiva el agujero de la cámara. |
| Adaptar pantalla | La pantalla toma la forma del video mientras transmite (necesita Shizuku). |

El cambio se aplica al volver a iniciar la transmisión. Si algo deja el equipo con otro tamaño de pantalla, abrí
Calistonight con Shizuku activo o ejecutá `adb shell wm size reset`.

## Video

- **Códec:** por defecto se transmite en H.264. La opción **HEVC** (H.265) se ve mejor con el mismo ancho de banda,
  pero no funciona en todos los receptores: en un Chromecast 4K la imagen queda congelada. Ahí conviene H.264,
  elegido en la app o en Moonlight.
- **Calidad:** H.264 se codifica en perfil High, con los colores que pide el receptor.
- **Demora:** las estadísticas de Moonlight muestran cuánto tarda el host en capturar, codificar y enviar.
- **Modo Multimedia** (en *Imagen*): para películas y videos. Codifica hasta 30 cuadros por segundo con un 50 % más
  de datos que lo que pide Moonlight y manda el sonido estéreo con más calidad. El modo *Interactivo* es el
  predeterminado.
- **Límites:** la resolución, los FPS y el bitrate los pide Moonlight; en la app se pueden poner topes.
- **Bitrate adaptativo:** si la red pierde datos, baja la calidad y después la recupera.
- **Temperatura:** si Android informa que el equipo está muy caliente, la app avisa y transmite a 30 fps y con
  menos bitrate hasta que se enfría. Se puede desactivar la bajada; el aviso queda.
- **Atenuar la pantalla:** opcional; se elige en *Inicio* antes de iniciar el servidor. Mientras transmite, baja el
  brillo al mínimo (no apaga la pantalla); un toque lo devuelve por 15 segundos. Pide «Mostrar sobre otras apps».
- **Prioridad en el Wi-Fi:** cuando Moonlight lo pide (en la red local), los paquetes de video y audio van marcados
  (DSCP) para que el router los pueda atender antes. Depende del router.
- **Cifrado:** el video viaja cifrado (AES-GCM) a los receptores que lo soportan. Se puede desactivar si el equipo
  que recibe va lento.

## Control remoto

Android no deja que una app normal simule toques ni teclas. Calistonight usa
[Shizuku](https://shizuku.rikka.app), que le presta los permisos de `adb` sin root (con root también funciona):

1. Instalá Shizuku y activá las **Opciones de desarrollador** (tocando 7 veces el número de compilación; en
   Xiaomi, la versión de HyperOS).
2. En Opciones de desarrollador activá **Depuración inalámbrica**. En Xiaomi/HyperOS activá además
   **Depuración USB (ajustes de seguridad)**: sin eso Android bloquea la entrada.
3. En Shizuku elegí iniciar con depuración inalámbrica: **Emparejar** la primera vez y después **Iniciar**.
4. En Calistonight, pestaña *Sistema* → *Control remoto*, tocá **Permitir control**.

Shizuku hay que iniciarlo de nuevo cada vez que se reinicia el equipo.

El mouse en modo relativo y los mandos aparecen como dispositivos reales (`/dev/uhid`). Con el mouse en modo
absoluto («optimizar para escritorio remoto»), el clic izquierdo toca la pantalla y el derecho es «Atrás».

### Si Shizuku no empareja o no inicia

Son problemas de Shizuku, no de Calistonight. Según su [guía oficial](https://shizuku.rikka.app/guide/setup/):

- En Xiaomi, si falla al escribir el código, cambiá el estilo de las notificaciones a «Android».
- Si se queda buscando el servicio de emparejamiento, permití que Shizuku siga en segundo plano.
- Si no inicia, apagá y prendé la depuración inalámbrica.
- Con una PC, se puede iniciar por cable con el comando de `adb` que muestra la propia app de Shizuku.

## Si algo falla

- Si la captura se detiene (al bloquear el equipo, por ejemplo), una notificación lleva a permitirla de nuevo.
- En *Sistema* → *Segundo plano*, tocá **No restringir** para que Android no cierre el servidor.
- Si el receptor queda en negro, comprobá que el códec sea H.264. Para ayudar a resolver HEVC, probalo, compartí el
  informe de diagnóstico y contá qué equipo recibe.
- **Sistema → Compartir informe de diagnóstico** reúne los últimos eventos, el último cierre inesperado y cómo
  venía la transmisión (FPS, kbit/s y pérdidas). Incluye nombres de equipos e IP locales; nada sale del equipo si
  no lo compartís.

## Actualizaciones

Al abrirse, la app consulta en GitHub si hay una versión nueva; se instala con **Actualizar** y Android pide
confirmación. **Ver qué cambió** muestra las novedades. Si tenías instalada una versión firmada con otra clave, desinstalala primero y volvé a emparejar.

## Estado

| Parte | Estado |
| --- | --- |
| Descubrimiento en la red y emparejamiento por PIN | Funciona en equipos reales |
| Video H.264 y sonido estéreo | Funciona en equipos reales |
| Modos de imagen (salvo «Adaptar pantalla»), interfaz y actualizador | Funcionan en equipos reales |
| HEVC | Funciona con un Galaxy S22 Ultra como receptor; falla en un Chromecast 4K |
| Control remoto | Escrito; falta probarlo en un equipo real |
| Segundo plano, reconexión, diagnóstico, bitrate adaptativo, temperatura, prioridad en Wi-Fi y atenuar la pantalla | Escritos; falta probarlos a fondo |

El detalle está en [docs/continuar.md](docs/continuar.md).

## Para desarrolladores

Requiere JDK 17 y el SDK de Android, con NDK y CMake. La primera compilación descarga libopus.

```
./gradlew test :app:assembleDebug
```

Para probar el protocolo desde una PC, sin Android:

```
./gradlew :tools:devhost:installDist
tools/devhost/build/install/devhost/bin/devhost     # escribí el PIN en la consola
tools/interop/run.sh                                # prueba automática con el código del cliente oficial
```

`tools/interop/run.sh` necesita además git, un compilador de C, python3 y los archivos de desarrollo de OpenSSL,
libcurl, expat y Opus. El video de `devhost` es sintético: sirve para probar el protocolo, no se puede ver.

### Versiones y firma

Cada push a `main` publica un release si el repositorio tiene los secretos `SIGNING_KEYSTORE_BASE64`
(un keystore PKCS12 en base64, alias `calistonight`) y `SIGNING_PASSWORD`. Sin ellos sale como *pre-release*. La
clave no va en el repositorio: si se pierde, hay que generar otra y reinstalar la app.

### Documentación

- [docs/arquitectura.md](docs/arquitectura.md): módulos, puertos, decisiones de diseño y riesgos.
- [docs/continuar.md](docs/continuar.md): qué está verificado, qué falta y qué sigue.
- [docs/investigacion.md](docs/investigacion.md): control remoto sin Shizuku, HEVC y lo tomado de otros proyectos.
- [native/src/main/cpp/enet/VENDORED.md](native/src/main/cpp/enet/VENDORED.md): origen de ENet.

## Créditos y licencia

GPL-3.0 (ver [LICENSE](LICENSE)). El emparejamiento y las rutas HTTP están adaptados de
[moonlight-host-android](https://github.com/rasulnurmamedow/moonlight-host-android) © Rasul Nurmamedow (GPL-3.0),
que a su vez sigue a [Sunshine](https://github.com/LizardByte/Sunshine). Las pruebas usan
[moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c). El canal de control usa
[ENet](https://github.com/cgutman/enet) (licencia MIT), y el audio [libopus](https://opus-codec.org) (BSD),
que se descarga al compilar. El control remoto usa la API de [Shizuku](https://github.com/RikkaApps/Shizuku-API)
(Apache-2.0); crear dispositivos con UHID es la técnica de [scrcpy](https://github.com/Genymobile/scrcpy).

Proyecto independiente, sin relación con NVIDIA, Moonlight ni Sunshine.
