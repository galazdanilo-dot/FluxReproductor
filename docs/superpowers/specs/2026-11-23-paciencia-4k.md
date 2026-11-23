# Paciencia con el 4K (diseño corto)

## Para qué
En los canales 4K el servidor a veces manda imagen a ráfagas y después nada durante un rato. Flux Reproductor hoy se rinde rápido y pasa solo a la versión FHD (lo que pasó con TNT Sports Premium *4K). Danilo quiere que la app pregunte antes de dejar el 4K.

## Enfoques
- A. Esperar más antes de cambiar (5º intento, 3 cortes). Simple, pero si el 4K se cayó de verdad, más rato girando.
- **B. Preguntar antes de cambiar, con cambio solo si no hay respuesta (elegido por Danilo).**
- C. No cambiar nunca desde 4K. Pantalla negra si se cae.

## Qué cambia
- **Solo en canales 4K** que tienen otra versión (FHD, HD…) y con «Respaldo automático» encendido. Los demás canales siguen igual.
- **Las tres razones de hoy** (el servidor no responde, 2 cortes en 4 min, la reserva se vacía) ya no cambian solas: muestran un aviso abajo:
  «El 4K no responde bien · [Cambiar a FHD] [Seguir esperando] · Cambia solo en 10 s».
  - El nombre del botón usa la versión que se elegiría («Cambiar a HD» si no hay FHD).
  - El foco parte en «Cambiar a …». Atrás = «Seguir esperando».
  - Mientras el aviso está, el canal sigue intentando reconectar como siempre.
  - Al llegar a 0 cambia solo, igual que hoy.
- **«Seguir esperando»**: se queda en 4K y no vuelve a preguntar por 2 minutos. Si después sigue fallando, pregunta otra vez.
- **Si el 4K se arregla solo** mientras está el aviso (vuelve a reproducir con reserva), el aviso se cierra.
- **Volver al 4K antes y más de una vez**: si se pasó a FHD por un problema del 4K, se prueba el 4K de nuevo a los 5 minutos sin cortes. Si vuelve a fallar, la espera se duplica (10, 20, 40 min…). Hoy es una sola vez a los 15 min. El aviso «La conexión mejoró: volviendo a 4K» queda igual.

## Decisiones mías (revisar)
- 10 s de cuenta atrás y 2 minutos sin preguntar tras «Seguir esperando».
- Si sigues esperando y el servidor no manda nada por ~2 minutos, se muestra el error de siempre («No se pudo reproducir»), como hoy en cualquier canal.
- En el celular el aviso es el mismo (se toca el botón).
