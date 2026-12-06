# Ficha de partido como la de Lume — plan de trabajo

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Al apretar un partido se abre una ficha de pantalla completa como la de Lume, con todos los canales de todas las listas que lo dan, más estadísticas, alineación y tabla.

**Architecture:**
- La búsqueda en la guía por partido ya existe (`MainViewModel.gamesChannels`), pero solo mira ±45 min y Deportes la llama sin guía para las tarjetas.
- Se saca la regla de qué programa es del partido a una función pura (`MatchChannels.pick`) con la ventana nueva y un renglón por canal, y se usa en las tarjetas.
- Los datos de la ficha (récord, racha, alineación, estadísticas, tabla) salen de un módulo nuevo `MatchDetail`, que lee ESPN `summary` o 365Scores.
- La pantalla nueva `MatchScreen` reemplaza a `MatchDialog`.

**Tech Stack:** Kotlin, Jetpack Compose (TV), OkHttp (`Net.api`), org.json, JUnit 4.

**Spec:** `docs/superpowers/specs/2026-12-06-ficha-de-partido-design.md`

## Global Constraints
- Raíz del código: `app/src/main/java/com/danilo/fluxiptv/`. Tests en `app/src/test/java/com/danilo/fluxiptv/`; fixtures JSON en `app/src/test/resources/`.
- Todo se maneja con flechas y OK; el foco se ve claro; Atrás cierra la ficha.
- Fluido en la Mi Box S (2 GB). La ficha abre al tiro con lo ya conocido y los datos de ESPN/365 llegan después. Nada de red ni SQL en el hilo de la pantalla (usar `BgWork.dispatcher` o `Dispatchers.IO`).
- Si ESPN o 365 fallan o tardan más de 12 s: la ficha muestra lo que tiene y las pestañas sin datos no aparecen. Nunca un error en pantalla.
- No se inventan canales: todo sale de la guía, la página, un canal-evento o la regla de "probable".
- Textos en español de Chile.
- Ventana de la guía: un programa es del partido si empieza entre **3 h antes y 90 min después** del pitazo, nombra a los dos equipos y no es repetición. Un renglón por canal: el programa más cercano al pitazo.
- Comando de tests: `./gradlew -q testDebugUnitTest` (uno: `--tests '*Nombre*'`). Build: `./gradlew -q testDebugUnitTest assembleRelease`.

## Review Focus
1. **Lista sin guía** (hoy Latinostream, Xdplayer y Myultra): la ficha igual muestra los canales de la página y de los canales-evento → test en Task 1 (`pickKeepsWebAndEvents`).
2. **ESPN o 365 no responden:** la ficha abre con cabecera y canales, sin pestañas → test en Task 3 (`emptyJsonGivesNoTabs`) y verificación en Task 5.
3. **Nombres escritos distinto** ("U. Católica" / "Universidad Católica", "Tottenham" / "Tottenham Hotspur") → test en Task 1 (`pickMatchesAbbreviatedNames`).
4. **Otro partido del mismo equipo a la misma hora** ("Tottenham vs Chelsea" en otro canal, o "Arsenal Women") no entra → test en Task 1 (`pickNeedsBothTeams`).
5. **Partido en vivo con la ficha abierta:** al refrescarse cada 60 s, el foco y la pestaña elegida no se pierden → verificación en Task 5, paso 3.

---

### Task 1: Regla nueva de canales por partido

**Files:**
- Create: `data/MatchChannels.kt`
- Modify: `data/Agenda.kt` (agregar `fun isReplay(title: String): Boolean = replayRx.containsMatchIn(title)`)
- Modify: `ui/MainViewModel.kt` en `gamesChannels`: el bucle `for (g in games)` usa `MatchChannels.pick`
- Test: `app/src/test/java/com/danilo/fluxiptv/data/MatchChannelsTest.kt`

**Interfaces:**
- Produces: `object MatchChannels { const val BEFORE_MS = 3 * 3_600_000L; const val AFTER_MS = 90 * 60_000L; fun pick(g: Leagues.Game, guideAndWeb: List<ProgramHit>, events: List<ProgramHit>): List<ProgramHit> }`
  - `guideAndWeb`: programas de la guía y de la página. Entran si cumplen la ventana BEFORE/AFTER, nombran a los dos equipos y no son repetición.
  - `events`: canales-evento. Entran a ±3 h, como hoy.
  - Para saber si un título nombra a los dos equipos se usa la misma `belongs` de hoy (`Agenda.sameTeams` contra "$h vs $a" con `g.home.take(3)` × `g.away.take(3)`).
  - Devuelve un renglón por (playlistId, streamId): el de `|start - g.start|` mínimo.
  - El orden lo sigue poniendo `gamesChannels`.

- [ ] **Step 1: Escribir los tests.** Usar los títulos reales del 06/12 (ver el diseño). Kickoff 13:30 America/Santiago; `Game(home = listOf("Tottenham Hotspur","Tottenham"), away = listOf("Arsenal"))`.
  - `pickFindsAllTottenhamChannels`: con TNT 13:00 ("Tottenham Hotspur vs. Arsenal, Fecha 14, …"), ESPN 2 CO 13:20, Dazn 1 (ES) 13:20 ("DIRECTO Jornada 14: Tottenham - Arsenal T26/27 · Premier League"), Arena 1 13:30 ("Fudbal - Engleska liga: Tottenham - Arsenal"), y ESPN SUR / ESPN AR / ESPN LATINOAMERICA / DAZN 1 ES a las 14:20 → `assertEquals(8, pick(...).size)`, una entrada por canal.
  - `pickDropsLateReplay`: "ESPN CO" a las 21:00 con el mismo título → no está.
  - `pickKeepsNearestPerChannel`: Arena 1 con un programa a las 13:00 ("Klasici Premijer Lige: Tottenham - Arsenal 2015/16") y otro a las 13:30 → queda uno solo, el de las 13:30.
  - `pickNeedsBothTeams`: "Tottenham Hotspur vs. Chelsea" a las 13:30 → no está.
  - `pickMatchesAbbreviatedNames`: `Game(home = listOf("Universidad Católica","U. Católica"), away = listOf("Universidad de Concepción"))` con el título "U. Católica vs U. de Concepción" → está.
  - `pickKeepsWebAndEvents`: un hit con `channelEpgId = Agenda.WEB_EPG` a la hora exacta y un canal-evento (`EVENT_EPG`) 2 h antes → los dos están.
  - `pickSkipsReplayTitles`: "Tottenham vs. Arsenal (R)" a las 13:40 → no está.
- [ ] **Step 2: Correr y ver que fallan.** `./gradlew -q testDebugUnitTest --tests '*MatchChannelsTest*'` → FAIL, `MatchChannels` no existe.
- [ ] **Step 3: Implementar `MatchChannels.pick` y `Agenda.isReplay`.** En `gamesChannels`, reemplazar los dos bucles de `epg + web` y `events` por `list += MatchChannels.pick(g, epg + web, events)`; el bloque `bare` queda igual. El `from` de `titleLike` pasa a ser `minOf(now, games.minOf { it.start }) - MatchChannels.BEFORE_MS` cuando es hoy.
- [ ] **Step 4: Correr todo.** `./gradlew -q testDebugUnitTest` → PASS (incluye `SportsFillTest`, `AgendaMergeTest`).
- [ ] **Step 5: Commit.** `git commit -m "Canales por partido: guía de 3 h antes a 90 min después, un renglón por canal"`

### Task 2: Las tarjetas usan la misma búsqueda

**Files:**
- Modify: `data/SportsBoard.kt`: agregar `fun merge(cards: List<Card>, found: Map<String, List<ProgramHit>>): List<Card>`
- Modify: `ui/moderna/SportsScreen.kt` (el bloque "partidos sin canal en la lista en uso", ~líneas 133-142)
- Modify: `ui/HomeScreen.kt` (las tarjetas de Tu equipo y de partidos de hoy)
- Test: `app/src/test/java/com/danilo/fluxiptv/data/SportsFillTest.kt` (agregar casos)

**Interfaces:**
- Consumes: `MainViewModel.gamesChannels(games, dayOffset, guide = true)` (Task 1).
- Produces: `SportsBoard.merge`:
  - como `fill`, pero también suma los canales a las tarjetas que ya tienen `item`;
  - sin repetir (playlistId, streamId);
  - si la tarjeta no tenía `item`, lo crea igual que `fill`.

- [ ] **Step 1: Tests en `SportsFillTest`.**
  - `mergeAddsChannelsToCardWithItem`: una tarjeta con item de 4 canales + `found` con 8 (4 iguales) → 8 canales.
  - `mergeCreatesItemWhenMissing`: igual que el caso de `fill`.
  - `mergeLeavesCardsWithoutGame`: una tarjeta sin `game` no cambia.
- [ ] **Step 2: Correr y ver que fallan.** `--tests '*SportsFillTest*'` → FAIL, falta `merge`.
- [ ] **Step 3: Implementar `merge`.** En SportsScreen, Hoy y Próximos:
  - buscar con `guide = true` para **todas** las tarjetas con `game` no terminado (no solo las sin canal), agrupadas por día como hoy;
  - aplicar `merge` en vez de `fill`, después de mostrar la pantalla, como hoy;
  - guardar en `vm.sportsChannels`.

  En HomeScreen:
  - para las tarjetas cuyo `MatchArt.find` da un `game`, llamar `vm.gamesChannels(games, 0, guide = true)` una vez por carga (en el mismo `LaunchedEffect` que arma la fila, fuera del hilo de la pantalla);
  - sumar los canales al `AgendaItem` de cada tarjeta (o crearlo con `SportsBoard.merge`);
  - anotar `Log.i("FluxBuf", "canales de la guía: N partidos en X ms")`.
- [ ] **Step 4: Correr todo.** `./gradlew -q testDebugUnitTest` → PASS.
- [ ] **Step 5: Commit.** `git commit -m "Tarjetas del Inicio y Deportes con todos los canales de la guía"`

### Task 3: Datos de la ficha (ESPN y 365Scores)

**Files:**
- Create: `data/MatchDetail.kt`
- Create fixtures:
  - `app/src/test/resources/espn_summary_eng1.json` (`curl "https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/summary?event=401879213&lang=es&region=cl"`, recortado a `header`, `lastFiveGames`, `rosters`, `boxscore`, `standings`);
  - `s365_game.json`, `s365_stats.json`, `s365_table.json` (gameId 4650500, competition 135, mismos parámetros que `Scores365`, recortados a lo usado).
- Test: `app/src/test/java/com/danilo/fluxiptv/data/MatchDetailTest.kt`

**Interfaces:**
- Produces:
  ```kotlin
  object MatchDetail {
      data class Side(val record: String?, val form: List<Char>, val formation: String?, val lineup: List<Player>)
      data class Player(val number: String?, val name: String, val line: Char)   // line: 'G','D','M','F'
      data class Stat(val label: String, val home: String, val away: String, val homeShare: Float) // 0..1
      data class Row(val pos: Int, val team: String, val logo: String?, val pj: Int, val g: Int, val e: Int, val p: Int, val dg: Int, val pts: Int, val zone: Int?, val highlight: Boolean)
      data class Detail(val home: Side, val away: Side, val stats: List<Stat>, val table: List<Row>, val tableName: String?)
      fun parseEspn(json: String, homeId: String?, awayId: String?): Detail
      fun parse365(game: String, stats: String?, table: String?): Detail
      suspend fun load(g: Leagues.Game): Detail?   // null si no hay fuente o falla; caché 60 s en vivo, 10 min si no
  }
  ```
- Detalles:
  - `form` usa 'G','E','P'. ESPN ya da G/E/P en `gameResult`. En 365, `recentMatches` son ids de partidos: se resuelven con el arreglo `games` de la misma respuesta, si viene; si no, `form` queda vacío.
  - `line` sale de la posición: ESPN `position.abbreviation` (A/G→G, D*→D, M*→M, el resto→F); 365 `position.shortName`/name (Goalkeeper→G, Defender→D, Midfielder→M, Attacker/Forward→F).
  - Solo los titulares (`starter` en ESPN; `status == 1` en 365).
  - `highlight` = la fila es de uno de los dos equipos del partido.
  - `load` elige ESPN si `g.id` no empieza con "365:" y `Leagues.uidToId[g.league]` existe:
    - URL: `https://site.api.espn.com/apis/site/v2/sports/{soccer|basketball}/{liga}/summary?event={id}&lang=es&region=cl`.
    - `basketball` si la liga es "nba".
  - Si `g.id` empieza con "365:", usa los tres endpoints de 365 del diseño.
  - Timeout 12 s; User-Agent como `Scores365`.

- [ ] **Step 1: Bajar y recortar los fixtures** con los comandos de arriba (en el scratchpad, después copiar el recorte a `app/src/test/resources/`).
- [ ] **Step 2: Tests.**
  - `espnRecordsAndForm`: Chelsea `record == "7-1-6"`, `form == listOf('G','P','P','P','G')`; Liverpool `"7-4-3"`, `listOf('G','G','G','E','G')`.
  - `espnLineups`: las dos formaciones `"4-2-3-1"`, 11 titulares cada uno, el primero `Player("1","Emiliano Martínez",'G')`.
  - `espnStats`: hay "Posesión" con home "53.9%" (o el texto que dé la fuente) y `homeShare` entre 0.53 y 0.55; hay remates 23 vs 9.
  - `espnTable`: primera fila Arsenal, pts 30; las filas de Chelsea y Liverpool tienen `highlight = true`.
  - `s365LineupsAndTable`: formaciones "4-2-3-1" y "3-5-2"; la tabla empieza con Colo Colo, pj 29, pts 65, `zone == 1`.
  - `s365Stats`: "Posesión" con "43%" para el equipo de id 8629, del lado que corresponda.
  - `emptyJsonGivesNoTabs`: `parseEspn("{}", null, null)` → `stats`, `table` y las dos `lineup` vacías, sin excepción. Lo mismo `parse365("{}", null, null)`.
- [ ] **Step 3: Correr y ver que fallan.** `--tests '*MatchDetailTest*'` → FAIL.
- [ ] **Step 4: Implementar `MatchDetail`.**
- [ ] **Step 5: Correr todo.** `./gradlew -q testDebugUnitTest` → PASS.
- [ ] **Step 6: Commit.** `git commit -m "Datos de la ficha de partido: récord, racha, alineación, estadísticas y tabla"`

### Task 4: Pantalla `MatchScreen`

**Files:**
- Create: `ui/moderna/MatchScreen.kt`
- Modify: `ui/AgendaScreen.kt`: `channelName` y `versionLabel` pasan a `internal`; `MatchDialog` se borra cuando nadie la use.
- Modify: `ui/HomeScreen.kt`: `teamDetail` abre `MatchScreen`; todos los `onClick` de tarjetas abren la ficha (se va `playMatch` desde las tarjetas).
- Modify: `ui/moderna/SportsScreen.kt`: `open(c)` abre la ficha siempre, salvo en Mosaico:
  - también Ayer, terminados y sin canal;
  - el long-click queda igual que OK.
- Test: `app/src/test/java/com/danilo/fluxiptv/ui/MatchRowsTest.kt`

**Interfaces:**
- Consumes: `MatchDetail.load` y sus tipos (Task 3); `SportsBoard.merge` / `gamesChannels` (Task 2); `channelScore`, `bestChannel`, `sourceLabel`, `RecordButton`, `Reminders` (ya existen).
- Produces:
  - `@Composable fun MatchScreen(vm: MainViewModel, item: AgendaItem?, game: Leagues.Game?, onClose: () -> Unit)`: `Dialog` con `usePlatformDefaultWidth = false`, pantalla completa.
  - Función pura para los renglones de canales: `internal fun channelRows(hits: List<ProgramHit>, activeId: Long?, listOrder: Map<Long, Int>): List<Pair<Long, List<List<ProgramHit>>>>`.
    - Agrupa por lista (la activa primero, después `listOrder`).
    - Dentro de cada lista, agrupa las versiones con `Variants.base`, cada grupo ordenado por `Variants.rank` descendente, y los grupos por `channelScore` descendente.

- Contenido de la pantalla, de arriba abajo:
  1. **Cabecera:**
     - escudos (`game.homeLogo` / `awayLogo`, `AsyncImage` como en `MatchCard`) y nombres;
     - al medio, el logo de la liga (`Leagues.leagueLogo(game.league)`) y la hora (`hhmm`), o el marcador y `game.detail` si está en vivo o terminó;
     - debajo de cada equipo, `Side.record` y la racha en cuadritos (G verde `FluxColors.Good`, E gris, P rojo);
     - botón "Seguir" / "Siguiendo": suma o saca el nombre del equipo en `prefs.myTeams` con `vm.prefs.update { it.copy(myTeams = …) }`, como `ManageSportsScreen.saveTeams`; "Siguiendo" si `MyTeam.matches` ya lo reconoce.
     - Sin `game`: el título del `AgendaItem` y la hora.
  2. **"En tus canales":**
     - un renglón por grupo de `channelRows`, con logo (`sLogo`), `channelName`, botones de versión (`versionLabel`) y el programa de la guía `"${hhmm(start)} · ${title}"`, o `sourceLabel` si no es de la guía;
     - si hay varias listas, un título por lista (`vm.playlistName`);
     - OK en una versión: `PlayerActivity.startStream` como en `MatchDialog.play`;
     - al abrir, el foco va al primer botón del mejor canal (`FocusRequester`);
     - debajo, `RecordButton` y "🔔 Recordarme" sobre `bestChannel`, como hoy;
     - sin canales: el texto "No le encontré canal en tus listas" y un botón "Buscar" que hace lo que hoy hace `open()` para "sin canal" (`vm.query`, `Section.SEARCH`) y cierra.
     - Al abrir, si hay `game` y no terminó: `vm.gamesChannels(listOf(game), día, guide = true)` y sumar sin repetir.
  3. **Pestañas** (`Pill` de SportsScreen o equivalente), solo las que tienen datos:
     - "Estadísticas": un renglón por `Stat` con barras enfrentadas;
     - "Alineación": dos columnas, formación arriba, jugadores por línea G/D/M/F con número y nombre;
     - "Tabla": columnas # Equipo PJ G E P DG Pts; las filas `highlight` con fondo de acento y `zone` como barrita de color a la izquierda (1 = acento, 2 = verde, último número = rojo).
- Cuándo se recargan los datos: `MatchDetail.load(game)` en un `LaunchedEffect(game.id)`; si `game.live`, de nuevo cada 60 s.
  - El estado de la pestaña y el foco viven en `remember` fuera de lo que se recarga, para que no se reinicien.

- [ ] **Step 1: Tests de `channelRows` en `MatchRowsTest`.**
  - `activeListFirst`: hits de las listas 4 y 10 con la activa 10 → el primer par es la 10.
  - `versionsGroupedBestFirst`: "TNT *FHD", "TNT *HD", "TNT *LQ" en la misma lista → un grupo, con FHD primero.
  - `chileBeforeOthers`: "ESPN 2 CO *HD" y "ESPN SUR *FHD" → ESPN SUR primero (`channelScore`).
- [ ] **Step 2: Correr y ver que fallan.** `--tests '*MatchRowsTest*'` → FAIL.
- [ ] **Step 3: Implementar `channelRows` y `MatchScreen`, y conectar Inicio y Deportes. Borrar `MatchDialog`.**
- [ ] **Step 4: Build completo.** `./gradlew -q testDebugUnitTest assembleRelease` → sin errores.
- [ ] **Step 5: Commit.** `git commit -m "Ficha de partido de pantalla completa como la de Lume"`

### Task 5: Prueba en la tele

**Files:** ninguno (si algo falla, se corrige en el archivo de la task que corresponda, con su test).

- [ ] **Step 1: Instalar.** Buscar las TVs (puerto 5555, `getprop ro.product.model`) y revisar la pantalla en un comando aparte (`dumpsys activity activities | grep -m1 ResumedActivity`). Si está en `PlayerActivity`, preguntar antes. Después:
  - `adb install -r app/build/outputs/apk/release/app-release.apk`;
  - `cmd package compile -m speed -f com.danilo.fluxiptv2`;
  - volver con `am start -a android.intent.action.VIEW -d "flux2://last"`.
- [ ] **Step 2: Canales.** En Deportes, abrir un partido grande del día (de la Premier, LaLiga o Chile). Comparar con los programas de la guía de ese partido. La ficha debe mostrar los canales de todas las horas de la ventana. Anotar en el registro `FluxBuf` cuánto tarda la búsqueda; con más de 3 s en la Mi Box S, avisar.
- [ ] **Step 3: En vivo.** Con un partido en juego y la ficha abierta en la pestaña Estadísticas, esperar 2 min (con `Monitor` o un bucle corto, no `sleep` largo). El marcador cambia, la pestaña sigue elegida y el foco no salta.
- [ ] **Step 4: Sin datos.** Abrir un partido de "Otros partidos" (sin ESPN). Debe mostrar cabecera y canales, sin pestañas. Abrir uno de Ayer: resultado, estadísticas y tabla.
- [ ] **Step 5: Atrás** cierra la ficha y vuelve a la misma tarjeta.
