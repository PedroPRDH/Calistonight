# Calistonight

A project based on Moonlight and Sunshine to use an Android device as host.

Calistonight convierte una tablet Android (10 o superior) en un host compatible con GameStream: el cliente
[Moonlight](https://moonlight-stream.org) que ya existe (PC, TV, celular o tablet) se conecta a ella sin modificaciones.

## Estado

| Fase | Qué incluye | Estado |
| --- | --- | --- |
| 1 | Descubrimiento en la red, HTTP/HTTPS, emparejamiento por PIN | Funciona en una tablet real |
| 2 | Video (MediaProjection → H.264 → RTP con FEC) y canal de control mínimo | Escrita; falta probarla en una tablet real |
| 3 | Audio (Opus, estéreo) | Escrita; falta probarla en una tablet real |
| 4 | Control remoto (Shizuku / ADB; root opcional) | Pendiente |
| 5 | Estabilidad | Pendiente |

**Todavía no hay control remoto:** Moonlight muestra la pantalla de la tablet y reproduce su sonido, pero no puede
manejarla. Las apps que prohíben la captura de audio salen en silencio.

## Probar

1. Bajá `calistonight.apk` de la [última versión](https://github.com/PedroPRDH/Calistonight/releases/latest).
2. Instalalo en la tablet. Las siguientes versiones se instalan desde la app, con **Actualizar**.
   Si tenías una anterior firmada con otra clave, desinstalala primero y volvé a emparejar.
3. Tocá **Iniciar servidor** y aceptá la captura de pantalla.
4. En Moonlight, en la misma red Wi-Fi, elegí la tablet (o agregala por IP) y emparejá con el PIN.
5. Abrí **Desktop**.

Android corta la captura cuando se bloquea la tablet; por eso la pantalla queda encendida (atenuada) mientras
está permitida. En HyperOS/MIUI conviene además poner la batería de Calistonight en «Sin restricciones».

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
que se descarga al compilar.

Proyecto independiente, sin relación con NVIDIA, Moonlight ni Sunshine.
