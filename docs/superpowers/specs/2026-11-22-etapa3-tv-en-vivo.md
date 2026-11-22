# Etapa 3: TV en vivo (diseño corto)

Parte de `2026-11-22-fluxiptv2-design.md`. Danilo aprobó la propuesta en la conversación ("Yes, build it").

## Pantalla (TV)
- **Una sola pantalla con sub-pestañas «Guía · Lista».** La tele abre en Guía; elegir otra vez «TV en directo» no cambia la sub-pestaña.
- **Izquierda:** panel redondeado de categorías, en este orden: Visto recientemente (solo si hay), Favoritos, Todos y las categorías de la lista.
  - Recorrerlas cambia la lista, como antes.
  - ↑ en la primera categoría sube a «Guía · Lista»; en esta pantalla no da la vuelta.
- **Arriba:** el canal enfocado.
  - Número y categoría, nombre, «● EN DIRECTO» con el programa actual, barra de progreso, «Quedan N min» y «A continuación».
  - A la derecha: vista previa en video si está activada en Ajustes (se apaga mientras se revisan canales), o el logo grande.
- **Abajo:**
  - **Guía:** cuadrícula con la línea de «ahora» en **azul**. OK en un programa en vivo abre el canal; en uno futuro, el detalle (grabar / recordar).
  - **Lista:** filas de canales con el programa actual y su progreso.
- **Mantener OK en un canal:** menú con ★ Favorito / Ver en multi-vista. La multi-vista abre con ese canal en el primer cuadro.
- **Celular:** categorías como botones, el canal en una tarjeta (el último que abriste o el primero de la categoría) y debajo la lista o la guía. El celular abre en Lista.

## Decisiones mías (revisar)
- **Mantener OK en un programa de la guía sigue abriendo el detalle.** El menú Favorito / Multi-vista sale al mantener OK en la celda del canal (o en «Sin guía»).
- **La celda «Sin guía» empieza 20 minutos antes de ahora.** Antes cubría las 14 horas, y al enfocarla la cuadrícula se iba 6 horas atrás y la línea de ahora quedaba fuera de vista.
- **Al cambiar de categoría, la guía y la lista vuelven arriba.** Antes se quedaban ancladas al canal anterior y el primero quedaba oculto.
- **→ sin nada a la derecha no sale de la pantalla.** Mientras la lista carga, antes se escapaba a la barra de arriba y cambiaba a Inicio.

## Fuera de esta etapa
Ajustes (etapa 5). Ficha, buscador y reproductor (etapa 6).
