# Versiones de una película en la ficha (23/12/2026)

## Para qué
Al abrir una película desde cualquier lista, ver en la misma ficha todas las listas que la tienen, con su
calidad e idioma, y elegir cuál reproducir sin salir a buscarla.

## Qué se ve
- Bajo los botones de la ficha, una fila «Versiones» con una tarjeta por versión: nombre de la lista,
  calidad (4K/1080p/720p/SD) e idioma (Latino, Subtitulada…). La calidad que el nombre no dice se lee
  del archivo (de a una) y aparece cuando llega.
- La versión abierta viene marcada; al elegir otra, «Reproducir» usa esa y su avance guardado.
- Orden: mejor calidad conocida primero; a igual calidad, el orden de «Mis listas».
- Con una sola versión, la fila no aparece.
- Búsqueda y Tendencias de Inicio: una película abre la ficha directo con la mejor versión marcada (ya no
  pasa por «¿Dónde verla?»). Las series siguen con la ventana.

## Series (agregado el mismo día)
- La misma fila en la ficha de una serie. Elegir otra versión abre la serie desde esa lista: temporadas y
  episodios se recargan (cada lista tiene los suyos; p. ej. una con 3 temporadas y otra con 4).
- Calidad solo por el nombre (una serie no tiene un archivo que leer).
- Búsqueda y Tendencias abren la ficha de la serie directo con la mejor versión; «¿Dónde verla?» ya no se usa.

## No
- La lista maestra no se recorre (sus títulos son copias).

## Enfoques
1. Fila de versiones en la ficha (elegido): todo en un lugar, sirve venga de donde venga la película.
2. Reusar la ventana «¿Dónde verla?» al apretar Reproducir: menos trabajo, pero un paso más cada vez y
   no deja ver la calidad antes.

## Cómo
- `CrossCatalog.versionsOf(vm, s)`: busca el nombre limpio (`matchKey`) en el índice de cada lista
  (ya existe para Tendencias), filtra categorías ocultas, incluye siempre `s`.
- `CrossCatalog.orderVersions(...)`: función pura, con pruebas.
- `ModernDetailScreen`: estado `chosen`; Reproducir, etiqueta de avance y favorito usan `chosen`.
