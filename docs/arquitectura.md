# Arquitectura y plan

El protocolo vive en módulos sin Android, así se puede probar en una PC.

## Módulos actuales

```
app/                 UI Compose: estado, iniciar/detener, PIN, equipos emparejados
service/             Foreground Service (connectedDevice) y estado que observa la UI
discovery/           mDNS _nvstream._tcp con NsdManager
core/crypto/   JVM   certificados, AES, firmas, clientes emparejados
protocol/
  pairing/     JVM   /pair y manejo del PIN
  nvhttp/      JVM   servidor HTTP/HTTPS: serverinfo, applist, launch, resume, cancel
tools/devhost/ JVM   el mismo servidor, ejecutable en una PC
tools/interop/ C     empareja con el código oficial de moonlight-common-c
```

## Módulos previstos

```
protocol/rtsp/       OPTIONS, DESCRIBE, SETUP, ANNOUNCE, PLAY
session/             orquesta protocolo, media y entrada
media/capture|video|audio/   MediaProjection, MediaCodec, AudioPlaybackCapture
input/api|shizuku|root/      InputInjector y sus backends
native/              RTP, FEC, cifrado y envío (C++: enet, nanors, opus)
```

## Puertos

| Puerto | Protocolo | Uso |
| --- | --- | --- |
| 47989 | TCP (HTTP) | serverinfo, emparejamiento |
| 47984 | TCP (HTTPS, certificado de cliente) | clientes emparejados |
| 48010 | TCP (RTSP) | negociación (Fase 2) |
| 47998 | UDP | video (Fase 2) |
| 47999 | UDP (ENet) | control (Fase 2/4) |
| 48000 | UDP | audio (Fase 3) |

## Decisiones

- El PIN lo muestra Moonlight y se escribe en la tablet. `getservercert` queda esperando hasta entonces.
- El cifrado de video es opcional en Sunshine: la primera imagen puede ir sin cifrar. El control usa AES-GCM.
- Moonlight abre el canal ENet antes de recibir video, así que un control mínimo entra en la Fase 2.
- El permiso de captura se pide al tocar «Iniciar servidor», no cuando llega el cliente.
- Android 14+ permite un solo VirtualDisplay por consentimiento: entre sesiones se desconecta la Surface.
- Resolución, FPS y bitrate los pide el cliente; los ajustes en el host llegan con el video.
- Android 17 (`targetSdk 37`) exige el permiso `ACCESS_LOCAL_NETWORK`.

## Riesgos y validación temprana

| Fase | Riesgo | Cómo validarlo antes |
| --- | --- | --- |
| 1 | mDNS falla en algunas tablets o redes | Probar también el alta manual por IP |
| 2 | RTP/FEC mal armados: pantalla negra | Comparar con el empaquetador de Sunshine usando datos fijos |
| 2 | Moonlight aborta si no conecta el control | Responder inicio, ping y pedido de IDR antes de enviar video |
| 2 | Cada chip codifica distinto | Grabar `.h264` y medir ms por cuadro en la tablet |
| 2 | Pantalla quieta: sin cuadros, Moonlight corta a los 10 s | Repetición de cuadro |
| 3 | Algunas apps bloquean la captura de audio | Grabar un WAV antes de programar la red |
| 4 | Shizuku se apaga al reiniciar | Probar el arranque en la tablet y mostrar su estado |
| 4 | Juegos que ignoran el gamepad | Prototipo UHID (`/dev/uhid` puede no estar) |
| 5 | Android 15 QPR1+ corta la captura al bloquear | Mantener la pantalla encendida y avisar |
| 5 | Contenido `FLAG_SECURE` se ve negro | Documentarlo; no se esquiva |

Listo cuando, por fase: (1) empareja, lista «Desktop» y sigue emparejado tras reiniciar; (2) 1080p60 estable
10 minutos; (3) audio continuo y sin desfase perceptible; (4) se maneja la tablet con touch, teclado, mouse y
mando; (5) reconecta solo, salvo que Android pida un consentimiento nuevo.
