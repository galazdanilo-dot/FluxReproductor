# Ficha de partido como la de Lume (diseño)

## Para qué
Al apretar un partido, el usuario quiere una ficha **como la de Lume** (mandó 8 fotos). Lo que más le gusta:
1. **El diseño.**
2. **Que salgan todos los canales de sus listas que dan el partido.**

Lo segundo es lo que Flux hace mal hoy, y es lo más importante.

**Medido el 06/12/2026 con Tottenham–Arsenal (13:30)** en la onn. Se pasaron los títulos reales de la guía a `Agenda.build` + `SportsBoard.pair`:
- La guía lo trae en **10 canales**.
- La tarjeta muestra **4**: TNT ×3 y ESPN 2 CO.
- Se pierden ESPN Sur, ESPN AR, ESPN Latinoamérica, DAZN 1 ES, Dazn 1 (ES) y Arena 1 Premium.

**Por qué se pierden:**
- Cada canal pone otra hora: 13:00 la previa, 13:20, 13:30 y 14:20 en ESPN Sur.
- `Agenda.mergeSameMatch` junta solo hasta ±30 min.
- `SportsBoard.pair` toma un solo grupo por partido y esconde los demás como "repeticiones".
- Las tarjetas del Inicio (`teamAgenda` en `MainViewModel`) ni siquiera buscan en la guía: solo usan la página de partidos y los canales-evento.

## Metas
- **Pantalla completa de partido** (reemplaza la ventanita `MatchDialog`). Se abre desde el Inicio, Deportes y la Agenda.
  - **Cabecera:**
    - escudos y nombres;
    - logo y nombre de la liga;
    - hora, o el marcador y el minuto si está en vivo o terminó;
    - debajo de cada equipo, su récord (G-E-P) y la racha de los últimos 5 (G E P en cuadritos de color).
  - **"En tus canales":** todos los canales de todas las listas que lo dan.
    - Cada canal muestra su logo, su nombre, la lista (si hay varias) y el programa de la guía con su hora ("13:00 · Tottenham Hotspur vs. Arsenal, Fecha 14").
    - Los que salen de otra fuente dicen de dónde salen: "según la página", "canal del evento", "canal probable".
    - Al apretar uno, se reproduce.
    - Grabar y Recordarme siguen estando, como hoy.
  - **Pestañas** que se recorren con el control:
    - **Estadísticas:** barras comparadas (posesión, remates, al arco, córners, faltas, tarjetas, fueras de juego). Antes del partido, las de la temporada si la fuente las da; si no, la pestaña no aparece.
    - **Alineación:** formación de cada equipo y titulares por línea (Arquero, Defensas, Medios, Delanteros) con dorsal y nombre. Si no hay, no aparece.
    - **Tabla:** posiciones (PJ G E P DG Pts). Los dos equipos del partido van resaltados y las zonas (clasificación, descenso) con color si la fuente las da. Si no hay, no aparece.
  - En vivo, el marcador y las estadísticas se actualizan solos cada ~60 s mientras la ficha está abierta.
- **Búsqueda de canales nueva, la misma en la ficha y en las tarjetas del Inicio y de Deportes:**
  - En la guía de **todas** las listas, un programa es del partido si:
    - nombra a los dos equipos (con `Agenda.sameTeams` / `SportsBoard.sameMatch`, para que sirva aunque se escriban distinto);
    - empieza entre **3 h antes y 90 min después** del pitazo;
    - no es repetición (`replayRx`).
  - **Un renglón por canal.** Si un canal tiene varios programas que calzan, se queda el más cercano al pitazo. Así "Clásicos de la Premier 2015/16" a las 13:00 en Arena cede ante el partido de las 13:30.
  - Se suman las fuentes de hoy: página de partidos, canales-evento y canales probables. Sin repetir el mismo canal.
  - **Orden:** el de `channelScore` (Chile primero, luego confirmados por la página, luego calidad). Las versiones del mismo canal (FHD/HD/op2) van juntas como hoy.
  - En las tarjetas, el número de canales y "¿qué canal?" usan esta misma búsqueda. La tarjeta y la ficha nunca dicen cosas distintas.

## Fuentes de datos
- **ESPN** (partidos con id de ESPN): `https://site.api.espn.com/apis/site/v2/sports/soccer/{liga}/summary?event={id}&lang=es&region=cl`. Probado, trae:
  - `header.competitions[0].competitors[].record` (récord "7-1-6");
  - `lastFiveGames[].events[].gameResult` (G/E/P);
  - `rosters[]` (`formation`, `roster[]` con `jersey`, `athlete.displayName`, `position.abbreviation`, `starter`);
  - `boxscore.teams[].statistics[]`;
  - `standings.groups[].standings.entries[]`.
  - El `{liga}` sale de `Leagues.uidToId[game.league]`. Para el básquetbol (NBA) es `basketball/nba` y las pestañas aplican igual: estadísticas y tabla, sin formación.
- **365Scores** (partidos con id "365:…": Primera B y básquetbol chileno):
  - `/web/game/?…&gameId=`: `lineups` con `formation` y `members`, nombres y dorsal en `game.members`, `recentMatches`;
  - `/web/game/stats/?…&games=` (estadísticas);
  - `/web/standings/?…&competitions={competitionId}` (tabla, con `destinationNum` para las zonas).
  - Los mismos parámetros y User-Agent que `Scores365.games`.
- **Partidos sin ESPN ni 365** (solo en la guía o en un canal-evento): la ficha muestra la cabecera con el título y la hora y "En tus canales", sin pestañas.

## Restricciones
- Android TV con control remoto: todo se maneja con flechas y OK, y el foco se ve claro. Atrás cierra la ficha.
- Tiene que andar fluido en la Mi Box S (2 GB). La ficha abre al tiro con lo que ya se sabe (equipos, hora, canales) y los datos de ESPN/365 llegan después, sin trabar.
- Las búsquedas en la guía son por ventana corta y una por lista. Ojo: recorrer la semana entera tardaba ~10 s (por eso se sacó de `teamAgenda`).
- Si ESPN o 365 no responden, la ficha muestra lo que tiene y las pestañas vacías no aparecen. Nunca un error en pantalla.
- Uso no oficial de ESPN y 365, como hoy: se guarda en memoria (caché) para no pedir de más.
- No se inventan canales: cada canal sale de la guía, la página, un canal-evento o la regla de "probable".
- Textos en español de Chile, como el resto de la app.

## Caminos considerados
- **A, ficha de pantalla completa con todo de una vez:** cabecera, canales, Estadísticas, Alineación y Tabla, más la búsqueda nueva en tarjetas. **Elegido por el usuario.**
- B, lo mismo en dos entregas (primero canales y cabecera, después las pestañas). Mismo resultado, más tarde.
- C, agrandar la ventanita actual sin pestañas. Descartado: no se parece al diseño de Lume, que es lo que le gusta.

## Boceto
```
┌──────────────────────────────────────────────────────────────┐
│  [escudo] Tottenham        13:30        Arsenal [escudo]     │
│           7-1-6  GPPPG   Premier League   7-4-3  GGGEG       │
├──────────────────────────────────────────────────────────────┤
│ En tus canales                                               │
│  [logo] TNT            FHD  HD  SAT   13:00 Tottenham vs …   │
│  [logo] ESPN Sur       FHD  op2       14:20 Tottenham vs …   │
│  [logo] DAZN 1 ES      HD             14:20 Premier League…  │
│  …                                   [Grabar] [Recordarme]   │
├──────────────────────────────────────────────────────────────┤
│  [Estadísticas]  [Alineación]  [Tabla]                       │
│  Posesión   54% ████████████░░░░░░░░ 46%                     │
│  Remates     23 ███████████████░░░░░  9                      │
└──────────────────────────────────────────────────────────────┘
```

## Cómo se ve la de Lume (de las 8 fotos del usuario)
- **Cabecera:** fondo oscuro con los dos escudos grandes a los lados. Al medio, el logo de la liga y la hora del partido. Debajo de cada escudo, el nombre, el récord ("4-4-6"), la racha (W D W D L en cuadritos de color) y un botón "Seguir". En Flux, "Seguir" = agregar a Tu equipo, si ya existe esa función; si no, no va.
- **"En tus canales":** lista de renglones con el logo del canal, su nombre y debajo el programa de la guía (hora y título).
- **Pestañas** "Estadísticas" y "Alineación":
  - Estadísticas: barras comparadas por renglón (Goal Difference, Total Goals, Assists, Goals Against), con el número de cada equipo a los lados.
  - Alineación: formación de cada equipo y la lista de jugadores con dorsal y posición (G/D/M/F).
- **"Tabla":** posiciones con PJ G E P DG Pts y zonas con color.

## Decisiones tomadas al revisar (del implementador, el usuario puede corregir)
- **Dónde se abre:** solo desde el Inicio y Deportes, que son los únicos que usan `MatchDialog` hoy (`AgendaScreen.kt` solo contiene la ventanita).
- **Con qué se abre:** la ficha acepta un partido de ESPN/365 (`Leagues.Game`), un programa de la guía (`AgendaItem`) o ambos. Así se abre también para partidos sin canal y para los de "Ayer", que muestran el resultado, las estadísticas y la tabla.
- **OK en una tarjeta siempre abre la ficha (decidido por el usuario),** también en un partido en vivo. Ya no pone el canal al tiro (`playMatch` del Inicio deja de usarse desde las tarjetas). El canal se elige en la ficha, con el foco puesto de entrada en el mejor canal: OK de nuevo y se ve.
- **Tarjetas "sin canal":** OK abre la ficha (con la búsqueda nueva puede que ya tenga canales). Desde la ficha, si no hay ninguno, un botón "Buscar" lleva a Buscar como hoy. El modo Mosaico no cambia.
- **Búsqueda nueva en el Inicio:** solo busca más canales para las tarjetas que ya existen. No agrega partidos nuevos (eso volvería a recorrer la semana).
- **Orden de los canales:** la lista en uso primero, como hoy, y dentro de cada lista por `channelScore`. Si hay varias listas, un título por lista, como hoy.
- **Grabar y Recordarme:** un solo par para el partido, sobre el mejor canal, como hoy.
- **Eventos sin dos equipos** (F1, UFC, golf): misma ficha con el título, la hora y los canales de hoy, sin pestañas ni búsqueda por equipos.

## Queda al implementador
- Colores, tamaños y animaciones. Tomar el estilo de Lume (fondo oscuro, tarjetas redondeadas, el acento de Flux) y el de las tarjetas actuales (`MatchArt`).
- Qué estadísticas mostrar y en qué orden, entre las que traiga cada fuente.
- Cómo guardar en caché la búsqueda de canales para que las tarjetas no consulten la guía de más.

## No se hace
- Noticias, videos, apuestas ni cuotas (ESPN las trae; Lume no las muestra en estas fotos).
- Llenar canales desde los `tvNetworks` de 365Scores (queda para después).
- Cambiar cómo se baja la guía. Las listas sin guía (hoy Latinostream, Xdplayer y Myultra no traían programas para estas horas) siguen dependiendo de la página y los canales-evento.
