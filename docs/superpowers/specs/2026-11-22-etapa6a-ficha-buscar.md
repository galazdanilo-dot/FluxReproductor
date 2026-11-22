# Etapa 6a: Ficha y Buscar (diseño corto)

Parte de `2026-11-22-fluxiptv2-design.md`. Danilo aprobó la propuesta en la conversación ("Sí, constrúyela"). La etapa 6 se parte en dos: 6a (ficha y buscador) y 6b (aspecto del reproductor), por el riesgo del reproductor.

## Ficha (la misma para película y serie)
- Imagen de fondo a pantalla completa con degradado. Encima: título grande, una línea con año · nota · duración · géneros, la sinopsis en 3 líneas y botones en píldora (el enfocado se ve blanco).
- Botón principal:
  - Película: «▶ Ver ahora» o «▶ Continuar 42 %».
  - Serie: «▶ T2 E5» con el episodio que toca, o «▶ Continuar T2 E5» si va a medias.
- Tráiler (si TMDB lo tiene) y ☆ Favorito.
- **Serie:** pestañas «Temporada N» y fila horizontal de episodios con miniatura, número, título, avance y ✓ si ya se vio. Al abrir quedan en la temporada y el episodio que tocan.
- **Reparto:** los nombres en una línea (TMDB no entrega fotos en lo que Flux guarda).
- **Más como esta:** títulos del mismo género, con la lógica de «Para ti» y sin pedir nada a internet.

## Buscar
- Campo grande redondeado con micrófono.
- Resultados en filas por tipo: Canales (logos), Películas y Series (pósters, de todas las listas) y En la guía (tarjetas con la hora). Una fila sin resultados no aparece.
- Sin texto: búsquedas recientes (las últimas 8, se guardan en el equipo) y tus recordatorios.
- Busca mientras escribes, como antes.

## Decisiones mías (revisar)
- Reparto sin fotos: Flux guarda solo los nombres; pedir fotos sería otra consulta a TMDB por título.
- Una búsqueda se guarda en recientes al abrir uno de sus resultados (no en cada letra).
