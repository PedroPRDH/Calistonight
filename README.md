# Calistonight

A project based on Moonlight and Sunshine to use an Android device as host.

Calistonight convierte una tablet Android (10 o superior) en un host compatible con GameStream: el cliente
[Moonlight](https://moonlight-stream.org) que ya existe (PC, TV, celular o tablet) se conecta a ella sin modificaciones.

## Estado

| Fase | Qué incluye | Estado |
| --- | --- | --- |
| 1 | Descubrimiento en la red, HTTP/HTTPS, emparejamiento por PIN | Funciona en una tablet real |
| 2 | Video (MediaProjection → H.264 → RTP con FEC) y canal de control mínimo | Funciona en una tablet real |
| 3 | Audio (Opus, estéreo) | Funciona en una tablet real |
| 4 | Control remoto (mouse, teclado, toques y mando, con Shizuku) | Escrita; falta probarla en una tablet real |
| 5 | Estabilidad: reconexión, aviso de captura detenida, segundo plano, diagnóstico | Escrita; falta probarla en una tablet real |

Moonlight muestra la pantalla de la tablet, reproduce su sonido y la maneja. Las apps que prohíben la captura
de audio salen en silencio.

## Probar

1. Bajá `calistonight.apk` de la [última versión](https://github.com/PedroPRDH/Calistonight/releases/latest).
2. Instalalo en la tablet. Las siguientes versiones se instalan desde la app, con **Actualizar**.
   Si tenías una anterior firmada con otra clave, desinstalala primero y volvé a emparejar.
3. Tocá **Iniciar servidor** y aceptá la captura de pantalla.
4. En Moonlight, en la misma red Wi-Fi, elegí la tablet (o agregala por IP) y emparejá con el PIN.
5. Abrí **Desktop**.

Android corta la captura cuando se bloquea la tablet; por eso la pantalla queda encendida (atenuada) mientras
está permitida. En HyperOS/MIUI conviene además poner la batería de Calistonight en «Sin restricciones».

## Si algo falla

- Si la captura se detiene (al bloquear la tablet, por ejemplo), una notificación lleva a permitirla de nuevo.
- En la sección *Segundo plano*, tocá **No restringir** para que Android no cierre el servidor.
- **Compartir informe de diagnóstico** reúne los últimos eventos, el último cierre inesperado y cómo venía la
  transmisión (FPS y kbit/s). Incluye nombres de equipos e IP locales; nada sale de la tablet si no lo compartís.

## Códec

Por defecto se transmite en H.264. En *Límites de video*, **Auto (experimental)** permite además HEVC (H.265),
que se ve mejor con el mismo ancho de banda, pero en algunos equipos deja la pantalla en negro.

## La transmisión

- **Cifrado:** el video viaja cifrado (AES-GCM) a los clientes que lo soportan.
- **Bitrate adaptativo:** si la red pierde datos, baja la calidad y después la recupera.
- Mientras transmite, la pantalla principal permite **desconectar** y, si querés, ver resolución, FPS, Mbps y pérdidas.
- La notificación tiene los botones **Detener** y **Desconectar**, y hay un acceso para los ajustes rápidos.

## Imagen y barras negras

Moonlight suele pedir video 16:9 y muchas tablets no lo son (la Xiaomi Pad 8 es 3:2), así que las barras
negras van dentro del video. En Calistonight, sección *Imagen*:

| Modo | Qué hace |
| --- | --- |
| Con barras | La pantalla entera, tal cual (predeterminado). |
| Estirar | Ocupa todo, deformando un poco. |
| Ampliar | Ocupa todo sin deformar, recortando bordes. Sigue a la imagen si una app esquiva el agujero de la cámara. |
| Adaptar la tablet | La tablet toma la forma del video mientras transmite (con Shizuku). |

El cambio se aplica al volver a iniciar la transmisión. Si algo deja la tablet con otro tamaño de pantalla,
abrí Calistonight con Shizuku activo o ejecutá `adb shell wm size reset`.

## Control remoto

Android no deja que una app normal simule toques ni teclas. Calistonight usa
[Shizuku](https://shizuku.rikka.app), que le presta los permisos de `adb` sin root (con root también funciona):

1. Instalá Shizuku y en la tablet activá **Opciones de desarrollador** (tocando 7 veces el número de compilación).
2. En Opciones de desarrollador activá **Depuración inalámbrica**. En Xiaomi/HyperOS activá además
   **Depuración USB (ajustes de seguridad)**: sin eso Android bloquea la entrada.
3. En Shizuku elegí iniciar con depuración inalámbrica: **Emparejar** la primera vez y después **Iniciar**.
4. En Calistonight, sección *Control remoto*, tocá **Permitir control**.

Shizuku hay que iniciarlo de nuevo cada vez que se reinicia la tablet.

El mouse en modo relativo y los mandos aparecen como dispositivos reales (`/dev/uhid`). Con el mouse en modo
absoluto («optimizar para escritorio remoto»), el clic izquierdo toca la pantalla y el derecho es «Atrás».

## Versiones y firma

Cada push a `main` publica un release si el repositorio tiene los secretos `SIGNING_KEYSTORE_BASE64`
(un keystore PKCS12 en base64, alias `calistonight`) y `SIGNING_PASSWORD`. La clave no va en el repositorio:
si se pierde, hay que generar otra y reinstalar la app.

## Compilar

Requiere JDK 17 y el SDK de Android.

```
./gradlew test :app:assembleDebug
```

Para probar el protocolo desde una PC, sin Android:

```
./gradlew :tools:devhost:installDist
tools/devhost/build/install/devhost/bin/devhost     # escribí el PIN en la consola
tools/interop/run.sh                                # prueba automática con el código del cliente oficial
```

## Documentación

- [docs/arquitectura.md](docs/arquitectura.md): diseño, librerías y riesgos por fase.
- [docs/continuar.md](docs/continuar.md): qué está verificado y qué sigue.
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
