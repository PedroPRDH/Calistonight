# Calistonight

A project based on Moonlight and Sunshine to use an Android device as host.

Calistonight convierte una tablet Android (10 o superior) en un host compatible con GameStream: el cliente
[Moonlight](https://moonlight-stream.org) que ya existe (PC, TV, celular o tablet) se conecta a ella sin modificaciones.

## Estado

| Fase | Qué incluye | Estado |
| --- | --- | --- |
| 1 | Descubrimiento en la red, HTTP/HTTPS, emparejamiento por PIN | Escrita; falta probarla en una tablet real |
| 2 | Video (MediaProjection → H.264 → RTP con FEC) y canal de control mínimo | Pendiente |
| 3 | Audio (Opus) | Pendiente |
| 4 | Control remoto (Shizuku / ADB; root opcional) | Pendiente |
| 5 | Estabilidad | Pendiente |

**Todavía no transmite imagen ni sonido.** Se puede emparejar y ver la app «Desktop»; al abrirla, Moonlight
muestra un aviso de que el video no está implementado.

## Probar la Fase 1

1. Bajá el APK: pestaña **Actions** → última ejecución de `build` → artefacto `calistonight-debug-apk`
   (hay que estar con la sesión de GitHub iniciada). Es un ZIP con el APK adentro.
2. Instalalo en la tablet y tocá **Iniciar servidor**. Dejá la pantalla encendida.
3. En Moonlight, en la misma red Wi-Fi, elegí la tablet (o agregala por IP) y tocá para emparejar.
4. Escribí en la tablet el PIN de 4 dígitos que muestra Moonlight.

## Compilar

Requiere JDK 17 y el SDK de Android.

```
./gradlew test :app:assembleDebug
```

Para probar el emparejamiento desde una PC, sin Android:

```
./gradlew :tools:devhost:installDist
tools/devhost/build/install/devhost/bin/devhost     # escribí el PIN en la consola
tools/interop/run.sh                                # prueba automática con el código del cliente oficial
```

## Documentación

- [docs/arquitectura.md](docs/arquitectura.md): diseño, librerías y riesgos por fase.
- [docs/continuar.md](docs/continuar.md): qué está verificado y qué sigue.

## Créditos y licencia

GPL-3.0 (ver [LICENSE](LICENSE)). El emparejamiento y las rutas HTTP están adaptados de
[moonlight-host-android](https://github.com/rasulnurmamedow/moonlight-host-android) © Rasul Nurmamedow (GPL-3.0),
que a su vez sigue a [Sunshine](https://github.com/LizardByte/Sunshine). Las pruebas usan
[moonlight-common-c](https://github.com/moonlight-stream/moonlight-common-c).

Proyecto independiente, sin relación con NVIDIA, Moonlight ni Sunshine.
