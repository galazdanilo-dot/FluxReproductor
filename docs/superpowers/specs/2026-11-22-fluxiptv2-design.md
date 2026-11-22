# FluxIPTV2 — diseño

## Para qué
Danilo usa Lume IPTV en su Apple TV y le gusta toda la app: cómo se ve y cómo está organizada. Quiere probar esa experiencia en Android (TV y celular) **sin arriesgar Flux IPTV**, que hoy funciona y usa a diario. FluxIPTV2 es un experimento: si le gusta, después se decide si queda como segunda app o si la vista se incorpora a Flux.

## Objetivos
- App Android nueva, **FluxIPTV2**, instalable al lado de Flux (otro `applicationId`), para Android TV y celular.
- Misma lógica que Flux (listas M3U/Xtream, EPG, ExoPlayer + FFmpeg, buffer/reconexión, favoritos, perfiles, grabaciones, agenda deportiva, TMDB) con una **interfaz nueva inspirada en Lume**.

## No objetivos (esta etapa)
- Versión PC (proyecto aparte, más adelante).
- Lo que Lume tiene y Flux no: Trakt/Simkl/MDBList, sincronización iCloud/nube, selector de motores de reproducción.
- Cambiar el reproductor o la lógica de datos.

## Anti-objetivos (sería un fracaso aunque funcione)
- Que Flux IPTV se rompa, cambie o se actualice sola a FluxIPTV2 (o al revés).
- Usar el nombre, logo o gráficos de Lume.
- Que en la Mi Box / equipos lentos quede lenta por efectos visuales.

## Enfoques considerados
- **A. Selector de vista dentro de Flux con un "si" en cada pantalla:** rápido pero mezcla dos diseños por archivo; descartado.
- **B. Carpeta `ui/moderna/` dentro de Flux + selector en Ajustes:** limpio, pero toca la app en uso.
- **C. Módulos compartidos + dos apps:** obliga a reorganizar todo Flux primero.
- **Elegido (por Danilo): copia independiente del proyecto como FluxIPTV2.** Cero riesgo para Flux y se ve resultado rápido. Costo: los arreglos futuros de Flux (reproductor, buffers) hay que pasarlos a mano a FluxIPTV2 mientras sea experimento.

## Cómo se arma
1. Copiar `~/Documents/FluxIPTV` a `~/Documents/FluxIPTV2` (con su historial git, en un repo propio). Sin carpetas de build.
2. Identidad propia:
   - `applicationId = "com.danilo.fluxiptv2"`, nombre "Flux IPTV 2", ícono con distintivo "2". El paquete Kotlin (`com.danilo.fluxiptv`) queda igual para no reescribir imports.
   - **Actualizaciones desactivadas** (el chequeo apunta hoy a `fluxiptv-releases`; si quedara, ofrecería instalar Flux). `publicar.sh` deshabilitado hasta que exista un repo de releases propio.
   - Puerto del control remoto desde el celular `8790 → 8791` y nombre de servicio en red distinto, para que ambas apps funcionen a la vez en la misma tele.
   - Base de datos y ajustes ya son por app (Android los separa por `applicationId`): FluxIPTV2 parte vacía y se cargan las listas de nuevo (o con la transferencia QR existente).
3. La interfaz nueva reemplaza la carpeta `ui/` (las pantallas se rehacen; `MainViewModel`, `data/` y `player/` se reutilizan tal cual).

## La interfaz (lenguaje visual)
- **Fondo:** degradé suave; azul profundo → negro (Ajustes, TV en directo), gris verdoso oscuro (Películas, Series, Deportes, Inicio). En celular, negro.
- **Color:** casi todo blanco y grises. Azul (#0A84FF aprox.) solo para detalles: línea de "ahora", progreso, ítem activo en el celular. Rojo para "EN DIRECTO" y acciones de borrar.
- **Foco (TV):** la fila/tarjeta enfocada se pinta blanca con texto oscuro; pósters crecen ~8 % con sombra. Sin bordes de neón.
- **Letra:** Inter (sans limpia tipo Apple), títulos grandes en negrita; títulos de sección en MAYÚSCULAS pequeñas grises.
- **Formas:** esquinas redondeadas generosas (12–20 dp), superficies translúcidas. En modo liviano (`Perf.lite`) las translucideces pasan a colores sólidos equivalentes.

## Navegación
- **TV:** píldora flotante arriba y centrada: 🔍 · Inicio · Películas · Serie · TV en directo · Deportes · ⚙. Pestaña activa = píldora blanca con texto oscuro. Al bajar a la página la píldora se mantiene visible (sobre el contenido).
- **Celular:** píldora flotante abajo: Inicio · Películas · Serie · Buscar · Más. "Más" abre lista con TV en directo, Deportes y Ajustes (íconos azules, flecha ›).

## Pantallas
| Pantalla | Contenido | Viene de Flux |
|---|---|---|
| Inicio | Filas: Visto recientemente (logos de canal en tarjeta gris), Favoritos, Para ti, Películas/Series en tendencia, Deportes. Ajuste para activar/ordenar secciones. | HomeScreen + Tmdb |
| Películas / Serie | Filas por categoría, pósters 2:3 con título debajo, botón píldora "Mostrar todo" → grilla completa. | VodBrowse / VodScreens |
| Ficha | Fondo con imagen del título, datos, Reproducir/Continuar, favoritos; series con temporadas y episodios. (Diseño propio en el mismo estilo.) | MovieDetailScreen, series |
| TV en directo | Panel izquierdo redondeado con categorías (Visto recientemente arriba). Arriba: canal enfocado, EN DIRECTO, programa actual, barra de progreso, "Quedan N min", "A continuación", vista previa a la derecha. Abajo: guía con línea azul de hora actual. Ajuste Guía/Lista. Mantener pulsado → Favoritos / Multi-vista. | LiveScreen + GuideScreen + PreviewPlayer |
| Deportes | "Mis equipos ⌄", selector Ayer/Hoy/Próximamente, filas por liga con tarjetas del color del equipo (escudos + hora o marcador, EN DIRECTO). Gestionar equipos/ligas (lista con ☰ y ★). Cada partido abre el canal. | AgendaScreen + LeaguesScreen |
| Buscar | Campo grande + resultados por tipo (canales, películas, series). | SearchScreen |
| Ajustes | Panel lateral redondeado a la izquierda; a la derecha grupos con título en mayúsculas, filas con valor gris a la derecha, check ✓, flecha ›, nota al pie. Secciones: Perfiles, Listas, Guía de TV, Biblioteca, Inicio, TV en directo, Deportes, Reproductor, Grabaciones, Almacenamiento y caché, Información. | SettingsScreen (mismos ajustes, reordenados) |
| Reproductor | Misma lógica; controles rediseñados en el estilo (barra inferior translúcida, menús de audio/subtítulos en panel). Última etapa. | PlayerOverlay |

Lo de Flux que Lume no tiene (multi-vista, grabaciones, perfiles con PIN, control remoto, diagnóstico) se mantiene, ubicado en el lugar natural del nuevo diseño.

## Etapas (cada una instalable en la tele)
1. Copia + identidad propia + base visual (colores, letra, foco, menús TV y celular). Pantallas viejas siguen funcionando detrás.
2. Inicio, Películas, Series.
3. TV en directo con guía.
4. Deportes.
5. Ajustes.
6. Ficha, Buscar, reproductor.

## Decisiones que tomé yo (revisar)
- Nombre visible "Flux IPTV 2" y `com.danilo.fluxiptv2`.
- Letra Inter.
- Actualizaciones automáticas apagadas por ahora.
- Puerto 8791 para el control remoto.
- Ficha, Buscar y reproductor diseñados por mí sin referencia de Lume.

## Queda al criterio de quien lo construya
Tamaños exactos, animaciones, organización interna de archivos de la nueva `ui/`, qué componentes viejos se reaprovechan.
