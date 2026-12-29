# Arquitectura y plan

El protocolo vive en módulos sin Android, así se puede probar en una PC.

## Módulos actuales

```
app/                 UI Compose (Inicio, Imagen, Sistema), tema y actualizador
service/             Foreground Service (connectedDevice + mediaProjection), notificación, acceso de ajustes
                     rápidos, diagnóstico y estado que observa la UI
media/               MediaProjection → H.264 o HEVC (MediaCodec), escalado con OpenGL y AudioPlaybackCapture
remote/              Shizuku: inyección de eventos y dispositivos UHID
discovery/           mDNS _nvstream._tcp con NsdManager
native/              ENet y libopus (C) con sus puentes JNI
core/crypto/   JVM   certificados, AES, firmas, clientes emparejados
protocol/
  pairing/     JVM   /pair y manejo del PIN
  nvhttp/      JVM   servidor HTTP/HTTPS: serverinfo, applist, launch, resume, cancel
  stream/      JVM   RTSP, canal de control, paquetes de video y audio, FEC, cifrado, bitrate adaptativo
  input/       JVM   paquetes de entrada, mapeo y centrado en la pantalla, descriptores HID
tools/devhost/ JVM   el mismo host en una PC, con video sintético
tools/interop/ C     empareja y transmite con el código oficial de moonlight-common-c
```

## Puertos

| Puerto | Protocolo | Uso |
| --- | --- | --- |
| 47989 | TCP (HTTP) | serverinfo, emparejamiento |
| 47984 | TCP (HTTPS, certificado de cliente) | clientes emparejados |
| 48010 | TCP (RTSP) | negociación |
| 47998 | UDP | video |
| 47999 | UDP (ENet) | control y entrada |
| 48000 | UDP | audio |

## Decisiones

- El PIN lo muestra Moonlight y se escribe en la tablet. `getservercert` queda esperando hasta entonces.
- El control usa AES-GCM.
- Moonlight abre el canal ENet antes de recibir video, así que un control mínimo entra en la Fase 2.
- El permiso de captura se pide al tocar «Iniciar servidor», no cuando llega el cliente.
- Android 14+ permite un solo VirtualDisplay por consentimiento: entre sesiones se desconecta la Surface.
- El espejo de un VirtualDisplay solo sabe agregar barras. Para estirar o ampliar, el display toma el tamaño
  de la pantalla y OpenGL lo redibuja en el codificador (`FrameScaler`); con barras, va directo. «Adaptar
  pantalla» cambia la pantalla con `wm size` por Shizuku y la restaura al terminar, si muere la app o al
  volver a conectar.
- Resolución, FPS y bitrate los pide el cliente; los ajustes del host son topes.
- El cliente ya reserva el 20 % del bitrate para FEC: lo que pide para video se usa tal cual.
- Codificador: H.264 perfil High (HEVC Main), con el nivel más bajo que admite el tamaño, los FPS y el bitrate, y
  los colores (BT.601 o 709, rango limitado o completo) que pide el cliente en `encoderCscMode`. Si el
  codificador rechaza esas claves, se reintenta sin ellas.
- La cabecera de cada cuadro lleva la demora entre la captura y el envío, como Sunshine; Moonlight la muestra en
  sus estadísticas.
- Modo multimedia: tope de 30 FPS, 1,5 veces el bitrate pedido (hasta 100 Mbit/s, y nunca más que el tope del
  usuario) y Opus estéreo a 256 kbit/s. No agrega búferes ni cambia las claves de latencia del codificador, así que
  la sincronía de audio y video queda como en el modo interactivo.
- Atenuar: una ventana vacía con `screenBrightness = 0` encima de todo, mientras hay un receptor. Atenuada cubre la
  pantalla (el toque solo la despierta); despierta mide 1 píxel y se entera de los toques con
  `FLAG_WATCH_OUTSIDE_TOUCH`. No apaga el panel ni cambia el brillo guardado. Con control remoto, el primer toque
  que llega con la pantalla atenuada se pierde.
- El host pide cifrar el video (AES-GCM, IV con contador y marca `V`); el audio se cifra (AES-CBC) si el
  cliente lo pide.
- Bitrate adaptativo: `BitrateController` baja un porcentaje según los informes de pérdida (0x5502) y los
  pedidos de cuadro clave, y lo recupera de a poco.
- Temperatura: `HeatGovernor` sube de nivel en cuanto Android informa estado grave y baja recién tras un minuto
  más fresco. Menos bitrate se aplica en el codificador en marcha; menos FPS necesita otro codificador del mismo
  tamaño, que empieza con un cuadro clave.
- Prioridad: si el ANNOUNCE trae `qosTrafficType` distinto de 0, el video sale con DSCP 40 y el audio con 48,
  como en Sunshine. La marca la pone el hilo que recibe en ese socket: en Android, cambiar una opción de un
  `DatagramSocket` desde otro hilo espera a que termine `receive`.
- «Ampliar» en pantallas con recorte de cámara: se mide el negro en los bordes para saber si la app centró
  su imagen en toda la pantalla o esquivando la cámara.
- Opus con bitrate constante: la FEC de audio (4+2) exige paquetes del mismo tamaño. Se usa libopus porque
  el codificador de Android no deja elegir cuadros de 5 ms.
- Entrada: un UserService de Shizuku inyecta toques y teclas; mouse relativo y mandos son dispositivos UHID
  (así hay puntero visible y los juegos ven un mando). No hace falta un backend root aparte: Shizuku puede
  arrancar con root.
- La tablet captura en estéreo; en 5.1/7.1 el sonido va a los parlantes delanteros.
- La FEC es Reed-Solomon sobre GF(2^8) compatible con nanors, en Kotlin.
- Un solo cliente a la vez, y solo la IP que hizo `/launch` puede usar la sesión.
- Para H.264 el cliente no recorta el relleno de ceros del último paquete; es lo esperado.
- Android 17 (`targetSdk 37`) exige el permiso `ACCESS_LOCAL_NETWORK`.

## Riesgos y validación temprana

Del plan original; el estado actual está en [continuar.md](continuar.md).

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
