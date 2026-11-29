# TV en directo: ficha compacta (diseño corto)

## Para qué
Al usuario no le convence la pantalla TV en directo:
- se ven pocos canales (unos 3),
- el recuadro de vista previa es muy grande,
- en los canales «24 horas» sale «Quedan 22 h»,
- los nombres largos se cortan.

## Caminos
- **A. Ficha compacta:** ficha más baja, vista previa chica a la izquierda y más canales visibles. **Elegido por el usuario.**
- **B. Sin ficha:** la lista ocupa todo el alto y la vista previa queda en una esquina. Se pierde el nombre grande y lo que viene después.

## Diseño (solo TV, `ChannelHeader` en `ui/moderna/LiveTvScreen.kt`)
- **Altura:** la ficha baja de 172 dp a unos 110 dp.
- **Vista previa:** queda a la **izquierda**, de unos 190×107 dp (16:9) en vez de 290×163. Cuando la vista previa en video está apagada, muestra el logo en ese mismo recuadro.
- **Información, a la derecha de la vista previa:**
  - El nombre del canal, de hasta 2 líneas, con letra un poco más chica (22 sp).
  - «● EN DIRECTO» y el programa actual.
  - La barra de progreso, el tiempo restante y lo que viene después, todo en una sola línea.
  - Se quita la línea «número · categoría»: el número ya sale en la lista.
- **Tiempo restante y barra:** se ocultan si el programa dura más de 6 horas (relleno tipo «Programación exclusiva 24/7»). El programa sigue saliendo.
- **Celular:** `ChannelCard` no cambia.

## Queda al implementador
- Los espacios exactos. La meta es que se vean 5 canales o más en el onn (1080p).

## No se hace
- No se cambia la Guía ni la columna de categorías.
- No se prende la vista previa en video por defecto.
