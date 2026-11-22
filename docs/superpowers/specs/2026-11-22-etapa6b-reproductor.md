# Etapa 6b: Reproductor (diseño corto)

Parte de `2026-11-22-fluxiptv2-design.md`. Danilo aprobó la propuesta en la conversación ("Sí, la 6b"). Solo cambia el aspecto; la lógica del reproductor queda igual.

## Qué cambia
- **Letra Inter en todo el reproductor.**
- **Cartel del canal** (al cambiar de canal o con OK en vivo): barra translúcida redondeada abajo.
  - Logo en un recuadro con el número debajo, el nombre, las etiquetas de calidad y «● EN DIRECTO».
  - El programa actual, una barra azul con la hora de inicio y de fin, y «Quedan N min».
  - «A continuación · hora · título». A la derecha, la hora, la fecha, «Opciones OK» y «→ canal anterior».
- **Barra para ir a cualquier punto** (películas y series): título, hora de destino grande, el salto en azul, una barra azul con un punto blanco y la ayuda en botones redondos.
- **Menú rápido** (OK en películas y series): logo, título, avance y calidad. Las acciones son botones redondos que se ponen blancos con el foco.
- **Paneles** (Opciones, Audio y subtítulos, Enviar a la TV, Código, Editar canal): rectángulo redondeado como los cuadros de Ajustes.
  - Las filas se ponen blancas con el foco y tienen el ícono aparte.
  - Lo elegido lleva ✓ y los grupos tienen título chico.
  - Opciones agrupa las filas en «En directo», «Imagen y sonido» y «Canal».
- **Lista lateral de canales**: panel redondeado con filas blancas con el foco. El canal que se ve lleva un fondo suave y «● VIENDO».
- **Barra de pausa del vivo**: botones redondos dentro de una barra redondeada.

## Decisiones mías (revisar)
- **«Estadísticas de conexión» ahora es una fila con ✓** en vez de cambiar su texto entre «Ocultar» y mostrar.
- **Tocar fuera de los cuadros Código y Editar canal ahora los cierra** (antes no hacía nada). Es lo mismo que Cancelar.
- **El fondo oscuro de los paneles no toma el foco.** Antes ← podía dejar el foco en el fondo y la fila enfocada desaparecía.
- **En el celular en vertical** (pantalla angosta), el cartel no muestra la hora y la fecha, y en vez de «Opciones OK» lleva «⋯».

## Fuera de esta etapa
La barra superior táctil y el aviso de partido quedan como estaban.
