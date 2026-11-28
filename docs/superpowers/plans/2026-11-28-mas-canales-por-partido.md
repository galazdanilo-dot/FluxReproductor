# Más canales por partido — plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Cada partido muestra más canales: todas las versiones de los de Chile, y los de Argentina, Brasil, México, EE.UU. y España según FotMob de cada país.

**Architecture:**
- `WebAgenda.Match` gana `abroad: Map<String, List<String>>` (país → canales).
- `FotMob` baja 6 países y los guarda por separado.
- `WebAgenda.forChannels()` junta todo, incluidos los partidos que solo tienen canales de afuera; solo lo usa `webHits`.
- `WebAgenda.all()` sigue como hoy, así Deportes y «repeticiones» no cambian.
- `webHits` busca los canales de afuera exigiendo que el canal de la lista diga ese país.
- `MatchDialog` sube sus topes y ordena: Chile primero.

**Tech Stack:** Kotlin, org.json, JUnit 4 (pruebas en `app/src/test`).

**Spec:** `docs/superpowers/specs/2026-11-28-mas-canales-por-partido.md`

## Global Constraints
- Países: CL (principal), AR, BR, MX, US, ES.
- FotMob: `https://www.fotmob.com/api/data/tvguide?country=XX`, cada 3 h (`MAX_AGE`). Si un país falla, se queda con lo guardado de ese país.
- No se usa IA y no se inventan canales.
- Etiqueta de fuente de un canal de afuera: `según FotMob (Argentina)` (o Brasil, México, EE.UU., España): un solo trozo, porque `sourceLabel` corta por « · ».
- Topes de `MatchDialog`: 10 canales por lista si hay varias listas, 20 si hay una.

## Review Focus
- Un canal de Chile sin país en el nombre («ESPN 4») no debe entrar como el ESPN 4 de Brasil. Los de afuera exigen país explícito en el nombre o en la categoría.
- Un partido igual en CL y AR (Everton–Liverpool) debe quedar uno solo, con sus canales de Chile y su `abroad`.
- Datos guardados con el formato viejo (sin `ab`) se tienen que seguir leyendo.
- Un país que devuelve error no debe borrar lo guardado de ese país.
- Deportes (`SportsScreen`) no debe ganar filas nuevas: usa `all()`, que no trae los partidos que solo tienen canales de afuera.

---

### Task 1: Canales de afuera en los datos (WebAgenda)

**Files:**
- Modify: `app/src/main/java/com/danilo/fluxiptv/data/WebAgenda.kt`
- Test: `app/src/test/java/com/danilo/fluxiptv/data/FotMobAbroadTest.kt`

**Interfaces:**
- Produces:
  - `Match.abroad: Map<String, List<String>> = emptyMap()`
  - `WebAgenda.COUNTRIES = listOf("AR","BR","MX","US","ES")`
  - `WebAgenda.countryName(code): String` → "Argentina", "Brasil", "México", "EE.UU.", "España"
  - `WebAgenda.FotMob.parseAbroad(json, country): List<Match>` (canales en `abroad[country]`, `channels` vacío)
  - `WebAgenda.mergeAbroad(base, abroad: List<Match>): List<Match>` (junta por mismos equipos ±30 min; los que no calzan se agregan)
  - `WebAgenda.forChannels(ctx): List<Match>` = `mergeAbroad(all(ctx), FotMob.cachedAbroad(ctx))`
  - `toJson` / `fromJson` guardan y leen `"ab"`.

- [ ] Write the failing tests in `FotMobAbroadTest`:
  - `parseAbroad_putsChannelsUnderCountry`: con el JSON de FotMobTest, `parseAbroad(json,"AR")` → el de Brugge tiene `channels == emptyList()` y `abroad == mapOf("AR" to listOf("ESPN 2","Disney+ Premium"))`.
  - `mergeAbroad_joinsSameMatch`: base Colo Colo–U. Católica con `["TNT Sports Premium"]`, abroad «Colo-Colo vs Universidad Católica» AR `["ESPN"]` a la misma hora → 1 partido, `channels == ["TNT Sports Premium"]`, `abroad["AR"] == ["ESPN"]`.
  - `mergeAbroad_twoCountriesAccumulate`: AR y BR del mismo partido → `abroad.keys == setOf("AR","BR")`.
  - `mergeAbroad_addsMatchWithoutChile`: un partido que no está en la base queda agregado con `channels` vacío.
  - `json_roundTripKeepsAbroad` y `json_oldFormatWithoutAb_readsEmptyAbroad`.
- [ ] Run `./gradlew -q testDebugUnitTest --tests '*FotMobAbroadTest*'`. Expected: falla la compilación.
- [ ] Implement. `FotMob` guarda cada país en `fm_json_XX` / `fm_at_XX`. `refresh` baja CL como hoy y los demás en serie, cada uno con 20 s de timeout. `cachedAbroad` lee lo guardado.
- [ ] Run the tests. Expected: pasan, y FotMobTest sigue pasando.
- [ ] Commit.

### Task 2: Buscar los canales de afuera en la lista (webHits)

**Files:**
- Modify: `app/src/main/java/com/danilo/fluxiptv/data/WebChannel.kt`
- Modify: `app/src/main/java/com/danilo/fluxiptv/ui/MainViewModel.kt` (`webHits`, `webDesc`)
- Test: `app/src/test/java/com/danilo/fluxiptv/data/WebChannelCountryTest.kt`

**Interfaces:**
- Consumes: `Match.abroad`, `WebAgenda.forChannels`, `WebAgenda.countryName`
- Produces: `WebChannel.countryOf(name: String, category: String): String?` → código CL/AR/BR/MX/US/ES, o null si no dice país.

- [ ] Write the failing tests:
  - `countryOf("AR| ESPN 2 HD","")=="AR"`; `countryOf("ESPN 4 BR *HD","")=="BR"`; `countryOf("ESPN 4","Brasil")=="BR"`.
  - `countryOf("TNT SPORTS PREMIUM CHILE","")=="CL"`; `countryOf("ESPN 4","")==null`; `countryOf("ESPN 4","Deportes")==null`.
  - `countryOf("ESPN MX","")=="MX"`; `countryOf("US: FOX","")=="US"`; `countryOf("DAZN 1 ES","")=="ES"`; `countryOf("ESPN","ARGENTINA")=="AR"`.
- [ ] Run. Expected: falla la compilación.
- [ ] Implement `countryOf` (mira primero el nombre y después la categoría). Sinónimos: AR/ARG/ARGENTINA, BR/BRA/BRASIL/BRAZIL, MX/MEX/MEXICO/MÉXICO, US/USA/EEUU, ES/ESP/ESPAÑA/SPAIN, CL/CHI/CHILE.
- [ ] En `webHits`:
  - Cambiar `WebAgenda.all` por `forChannels` (cuando `given == null`).
  - Sacar `.take(3)`.
  - Por cada `(c, chans)` de `m.abroad`, cada canal busca `byKey[key]` filtrado a `countryOf(s.name, names[s.categoryId]) == c`.
  - `desc` = `"${m.competition} · según FotMob (${countryName(c)})"`.
- [ ] Run the whole suite. Expected: pasa.
- [ ] Commit.

### Task 3: Ventana del partido (MatchDialog)

**Files:**
- Modify: `app/src/main/java/com/danilo/fluxiptv/ui/AgendaScreen.kt`

- [ ] Topes: `take(if (byList.size > 1) 10 else 20)`.
- [ ] `channelScore` ya pone Chile primero y otros países después. Verificar que «según FotMob (Argentina)» sale entero como fuente.
- [ ] Compile `assembleRelease`, instalar en el onn y abrir un partido con canales de afuera. Expected: aparecen canales con «según FotMob (Argentina)».
- [ ] Commit.
