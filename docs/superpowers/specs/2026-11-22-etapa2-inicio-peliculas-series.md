# Etapa 2: Inicio, Películas y Series (diseño corto)

Parte de `2026-11-22-fluxiptv2-design.md`. Lo aprobó Danilo en la conversación: la propuesta de filas al estilo Lume, con una **franja fina sin portada** arriba de Películas y Series.

## Películas y Series (TV y celular con el mismo diseño)
- **Arriba, una franja fina:** el título del póster enfocado en negrita y una línea con año · nota · duración · géneros. También la posición ("3 / 40"). La portada grande se va.
- **Filas** (las mismas de hoy, en el mismo orden): Favoritos, Tendencias, Recién agregados, las categorías de la lista y los géneros.
  - Pósters 2:3 más grandes que hoy, con el título debajo.
  - El nombre de la fila va en MAYÚSCULAS chicas y gris, con la cantidad de títulos.
- **«Mostrar todo ›»:**
  - Al final de cada fila hay una tarjeta «Mostrar todo ›». En el celular, el nombre de la fila también se puede tocar.
  - Abre la grilla completa de esa fila; Atrás vuelve a las filas.
- **El celular deja los botones de categoría y la grilla**, y usa las mismas filas.

## Inicio
- **Filas** con el mismo estilo de encabezado:
  - Visto recientemente (logos en tarjeta gris)
  - Continuar viendo
  - Próximo episodio
  - Tu equipo
  - Partidos de hoy
  - Favoritos (canales)
  - Para ti
  - Películas en tendencia
  - Series en tendencia
  - Películas favoritas
  - Series favoritas
  - Deportes en vivo
  - Tus más vistos
  - Grabaciones
- **Para ti:** películas y series del catálogo de los mismos géneros que lo que viste o marcaste favorito. Se excluye lo ya terminado, y se ordena por cuánto pesa cada género y luego por nota. Se calcula en el equipo, sin pedir nada nuevo a internet.
- **Ajustes → Inicio:** lista de filas.
  - OK muestra u oculta una fila.
  - Mantener OK la mueve, con arriba y abajo o con los botones ↑ ↓ en el celular.
  - Se guarda en los ajustes del perfil.

## Decisiones mías (revisar)
- **Inicio deja la portada grande** (el partido de tu equipo o el último canal): queda como fila, para que sea coherente con la franja fina.
- **«Mostrar todo» como tarjeta al final de la fila** y no como botón en el encabezado. Con el control, las flechas arriba y abajo saltan entre filas, y un botón en el encabezado sería difícil de alcanzar.
- **Para ti** se calcula por géneros y no con recomendaciones de TMDB, porque Flux no guarda el número de TMDB de lo que viste.

## Fuera de esta etapa
Ficha del título, buscador y reproductor (etapa 6).
