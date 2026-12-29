# Hoja de ruta

Acordada con el usuario el 29/12/2026. Una etapa por versión; se pasa a la siguiente cuando el usuario la probó.

## Etapa 1: atenuar la pantalla

Opción apagada por defecto, que se elige en Inicio antes de iniciar el servidor. Pide «Mostrar sobre otras
apps». Mientras un equipo recibe la transmisión:

- a los 5 segundos la pantalla baja al brillo mínimo;
- un toque devuelve el brillo (ese toque no llega a la app de abajo);
- tras 15 segundos sin tocar, se vuelve a atenuar;
- al terminar la transmisión, todo queda como antes.

No apaga el panel. Prueba: que se atenúe y vuelva, que en el receptor la imagen se vea normal, y que el brillo
quede como antes al desconectar, al detener el servidor y al cerrar la app.

## Etapa 2: pausar sin desconectar

Botón «Pausar» en la tarjeta de la transmisión (y en la notificación). El receptor sigue conectado, sin sonido,
y ve una pantalla de «En pausa». No se congela la última imagen: al pausar desde la app sería la propia
Calistonight. Mientras dura, se ignora el control remoto. «Reanudar» vuelve con un cuadro clave. Al desconectar
se quita la pausa.

Prueba: pausar 2 minutos sin que Moonlight corte, y reanudar con imagen y sonido.

## Etapa 3: baja latencia (experimental)

Opción apagada por defecto en Imagen. Agrega al codificador `latency = 0`, `operating-rate` y, en H.264 con
Qualcomm, `vendor.qti-ext-enc-low-latency.enable`. Si el codificador las rechaza, sigue sin ellas. El informe de
diagnóstico suma la demora media y máxima entre captura y envío, el codificador y si la opción estaba activa.

### Cómo se prueba

Mismo receptor, mismos ajustes de Moonlight y el mismo video en la tablet, con H.264.

1. Opción apagada: transmitir 2 minutos y compartir el informe.
2. Opción activada (hay que desconectar y volver a conectar): lo mismo.
3. Demora total: un cronómetro en la tablet y una foto en la que salgan la tablet y el televisor. La diferencia
   entre los dos números es la demora. Cinco fotos con la opción apagada y cinco con ella activada. Con la
   pantalla sin atenuar.
4. Anotar si cambia la imagen, si hay tirones o si la tablet calienta más.

Se queda si la demora baja de forma clara (unos 5 ms o más) sin empeorar lo demás; si no, se quita.
