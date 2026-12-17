# Portal Stalker (canales en vivo) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Agregar listas «Portal (MAC)» en Flux con sus canales en vivo, pidiendo el enlace de cada canal al portal al abrir el video.

**Architecture:** `StalkerApi` (puro + cliente con sesión) lee el portal y arma `Category`/`Stream` con `url = "stalker://<pid>/<cmd>"`. `StalkerLinks` resuelve esa dirección: los tres reproductores lo hacen solos vía `ResolvingDataSource` en `PlayerFactory.build`, y los demás usos llaman a `Repository.realUrl`. La pantalla «Agregar lista» y el formulario QR del celular suman el tipo nuevo.

**Tech Stack:** Kotlin, Room, OkHttp, Media3 (ExoPlayer), Compose for TV, `org.json` (en Android viene incluido; en pruebas ya está como `testImplementation`).

**Spec:** `docs/superpowers/specs/2026-12-16-portal-stalker-design.md`

## Global Constraints

- La MAC, el token y la dirección del portal nunca van a logcat, mensajes ni repo público; los registros nombran solo el host. Las pruebas usan MAC `00:1A:79:00:00:01` y host `portal.test`.
- User-Agent de los pedidos al portal: `Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3`.
- **Nunca** se envía el encabezado `X-User-Agent` (cuelga el portal de prueba).
- Cookie: `mac=<MAC>; stb_lang=en; timezone=America/Santiago`; tras el saludo, `Authorization: Bearer <token>`. Todas las direcciones llevan `&JsHttpRequest=1-xml`.
- Endpoints a probar en orden: `<raíz>/portal.php`, `<raíz>/c/portal.php`, `<raíz>/server/load.php`, `<raíz>/stalker_portal/server/load.php`.
- Respuesta 5xx (incluido `522` de Cloudflare) o tiempo agotado: hasta 2 reintentos (pausas 1 s y 2 s). Tiempo límite por pedido: 15 s para listas, 10 s para `create_link`.
- Las listas Xtream y M3U no cambian de camino: todo lo nuevo se activa solo con `type == "stalker"` o con `url` que empieza con `stalker://`.
- Textos de error exactos: «No se pudo conectar al portal», «El portal no acepta esta MAC», «La cuenta está bloqueada», «La MAC debe tener 12 caracteres (0-9 y A-F)».
- Pruebas: `./gradlew -q testDebugUnitTest`; en la TV, `assembleRelease` + `cmd package compile -m speed -f`.

## Review Focus

1. Token vencido a mitad de uso (la TV estuvo horas en pausa): `create_link` debe repetir el saludo y responder, no fallar el canal. → prueba `expiredTokenRedoesHandshake` (Task 2).
2. Portal que responde `522` una vez: el canal abre igual. → prueba `retriesOn522` (Task 2).
3. MAC escrita en minúsculas, sin `:` o con `-`: se guarda como `00:1A:79:…`. → prueba `macIsNormalized` (Task 1).
4. Dirección con `/c/`, `/c`, `:80`, sin `http://`: se encuentra el portal. → prueba `baseUrlVariants` (Task 1).
5. Canal con `cmd` que contiene espacios, `&` o `?`: la ida y vuelta por `stalker://` lo deja igual. → prueba `stalkerUrlRoundTrip` (Task 1).

---

### Task 1: Lectura del portal (funciones puras)

**Files:**
- Create: `app/src/main/java/com/danilo/fluxiptv/data/StalkerApi.kt`
- Create: `app/src/test/resources/stalker_genres.json`, `stalker_channels.json`, `stalker_link.json`, `stalker_profile.json` (recortados del portal real, con host `portal.test`, sin MAC ni tokens; 3 categorías incluida «All» con id `*`, 4 canales: uno con nombre `|CL| CDF HD ₄₁₀₁₅₉`, uno con `tv_genre_id` inexistente, uno sin `xmltv_id`, uno con `&#127937;` en su categoría)
- Test: `app/src/test/java/com/danilo/fluxiptv/data/StalkerApiTest.kt`

**Interfaces:**
- Produces (en `object StalkerApi`):
  - `fun normalizeMac(input: String): String?` → `"00:1A:79:00:00:02"` o null si no son 12 hex.
  - `fun rootOf(portal: String): String` → `"http://host[:puerto]"` (sin `/c/`, sin `/` final, agrega `http://` si falta).
  - `fun endpoints(portal: String): List<String>` → las 4 direcciones de Global Constraints.
  - `fun cleanName(name: String): String` → sin dígitos ₀–₉, espacios colapsados, recortado.
  - `fun readToken(json: String): String?`; `fun readProfile(json: String): ProfileInfo` con `data class ProfileInfo(val status: Int, val blocked: Boolean)`; `fun readExpiry(json: String): String?` (campo `js.phone`, o `js.end_date`).
  - `fun readGenres(json: String): List<Pair<String, String>>` (id, título decodificado; sin `*`).
  - `fun readChannels(json: String): List<RawChannel>` con `data class RawChannel(val id: String, val name: String, val number: Int, val genreId: String, val cmd: String, val logo: String?, val xmltvId: String?)`.
  - `fun readLink(json: String): String?` → URL sin prefijo `ffmpeg `.
  - `fun isAuthFailure(code: Int, body: String): Boolean` → true con 401/403, cuerpo sin `"js"`, o texto `Authorization failed`.
  - `fun toLibrary(pid: Long, gen: Long, genres: List<Pair<String,String>>, channels: List<RawChannel>): Pair<List<Category>, List<Stream>>` — categorías en orden + «Otros» (id `__otros__`) solo si algún canal no tiene categoría válida; `Stream(kind = Kind.LIVE, streamId = id, name = cleanName, num = number, sortOrder = índice, epgId = xmltvId?.lowercase(), url = linkUrl(pid, cmd), ext = null, …)`.
  - `fun linkUrl(pid: Long, cmd: String): String` = `"stalker://$pid/" + URLEncoder(cmd)`; `fun parseLinkUrl(url: String): Pair<Long, String>?`.

- [ ] **Step 1: Write the failing tests** — `macIsNormalized` (`"00-1a-79-00-00-02"`, `"001A79000002"`, `" 00:1a:79:00:00:02 "` → `"00:1A:79:00:00:02"`; `"00:1A:79"` y `"ZZ1A79000002"` → null), `baseUrlVariants` (`"http://portal.test:80/c/"` → `"http://portal.test:80"`; `"portal.test/c"` → `"http://portal.test"`; `endpoints(...)[0] == "http://portal.test/portal.php"`), `cleanNameRemovesSubscriptDigits` (`"|CL| CDF HD ₄₁₀₁₅₉"` → `"|CL| CDF HD"`; `"ESPN HDᴾ₄₀₀₂₄₆"` → `"ESPN HDᴾ"`), `genresSkipAllAndDecode`, `channelsAndLinkFromFixtures` (`readLink` → `"http://portal.test:80/play/abc?ext=.ts"`), `libraryPutsOrphansInOtros` (4 canales, «Otros» al final, `epgId` en minúsculas, `url` empieza con `stalker://7/`), `stalkerUrlRoundTrip` (`cmd = "ffmpeg http://localhost/ch/263037_?a=1&b=2"`), `profileBlocked` y `authFailureDetected` (401 → true; `"error code: 522"` con 522 → false; `{"js":[]}` con 200 → false).
- [ ] **Step 2:** `./gradlew -q testDebugUnitTest --tests '*StalkerApiTest*'` → FAIL (no compila: `StalkerApi` no existe).
- [ ] **Step 3:** Implementar en `StalkerApi.kt` con `org.json.JSONObject` (las listas pueden venir como `js` arreglo o `js.data`). Decodificar entidades `&#NNN;` con una regex.
- [ ] **Step 4:** Mismo comando → PASS.
- [ ] **Step 5:** Commit `"Portal Stalker: lectura de respuestas del portal"`.

### Task 2: Sesión con el portal

**Files:**
- Modify: `app/src/main/java/com/danilo/fluxiptv/data/StalkerApi.kt` (agregar `class StalkerSession`)
- Test: `app/src/test/java/com/danilo/fluxiptv/data/StalkerSessionTest.kt`

**Interfaces:**
- Consumes: todo lo de Task 1.
- Produces:
  - `fun interface PortalHttp { fun get(url: String, headers: Map<String, String>, timeoutMs: Long): Pair<Int, String> }` y `val okHttpPortal: PortalHttp` (sobre `Net.api` con `callTimeout`).
  - `class StalkerSession(val portal: String, val mac: String, private val http: PortalHttp = okHttpPortal, private val sleep: (Long) -> Unit = Thread::sleep)` con:
    - `fun call(query: String, timeoutMs: Long = 15_000): String` — descubre endpoint y token la primera vez; ante `isAuthFailure` repite el saludo una vez; reintentos de Global Constraints; lanza `StalkerException(mensaje)` con los textos exactos.
    - `fun check(): String?` → null si saludo + `get_profile` (`type=stb&action=get_profile&hd=1&sn=&stb_type=MAG250&device_id=&device_id2=&signature=`) dicen activa; si no, el texto de error.
    - `fun createLink(cmd: String): String` (`type=itv&action=create_link&cmd=<enc>&series=&forced_storage=0&disable_ad=0&download=0`, 10 s).
  - `object StalkerSessions { @Volatile var http: PortalHttp = okHttpPortal; fun get(p: Playlist): StalkerSession; fun clear() }` — una sesión por `p.id` en memoria, creada con `http`; se rehace si cambia `url` o `username`. Las pruebas de Task 3 asignan un `http` falso y llaman `clear()`.

- [ ] **Step 1: Write the failing tests** con un `PortalHttp` falso que registra pedidos: `findsSecondEndpoint` (el primero da 404 → usa `c/portal.php`), `neverSendsXUserAgent` (ningún pedido registrado tiene esa clave), `sendsCookieAndBearer`, `expiredTokenRedoesHandshake` (`create_link` da 401 una vez → 2 saludos en total y devuelve el enlace), `retriesOn522` (522 y luego 200 → ok; `sleep` recibió 1000), `gives up after 3` (3×522 → `StalkerException("No se pudo conectar al portal")`), `checkReportsBlocked` (`blocked: "1"` → «La cuenta está bloqueada»), `checkReportsRejectedMac` (saludo sin token → «El portal no acepta esta MAC»).
- [ ] **Step 2:** `./gradlew -q testDebugUnitTest --tests '*StalkerSessionTest*'` → FAIL.
- [ ] **Step 3:** Implementar. El registro (`Log.i("FluxSync", …)`) solo nombra el host y la acción.
- [ ] **Step 4:** Mismo comando → PASS.
- [ ] **Step 5:** Commit `"Portal Stalker: sesión con reintentos y token"`.

### Task 3: Tipo de lista y carga en la biblioteca

**Files:**
- Modify: `data/Entities.kt` (`PlaylistType.STALKER = "stalker"`), `data/Repository.kt`, `data/StalkerApi.kt` (`object StalkerLinks`)
- Test: `app/src/test/java/com/danilo/fluxiptv/data/StalkerLinksTest.kt`

**Interfaces:**
- Consumes: `StalkerApi.toLibrary`, `parseLinkUrl`, `StalkerSessions.get`, `StalkerSession.check/call/createLink`.
- Produces:
  - `object StalkerLinks { @Volatile var playlistOf: (Long) -> Playlist? ; fun resolve(url: String): String }` — si no es `stalker://` la devuelve igual; si lo es, busca la lista y llama `createLink`. Repository asigna `playlistOf` en su `init` (con `runBlocking { db.playlists().get(id) }`).
  - `fun Repository.realUrl(url: String): String = StalkerLinks.resolve(url)` (bloqueante; solo desde IO).
  - `Repository.test(p)`: rama `STALKER` → `StalkerSessions.get(p).check()`.
  - `Repository.refreshStalker(p: Playlist, gen: Long)`: `get_genres` + `get_all_channels`, `toLibrary`, inserta y borra lo viejo de LIVE con el mismo esquema de `refreshXtream`; mensaje «Cargando TV en vivo… N».
  - `refreshLists`: rama `STALKER`. `refreshEpg`: sin URL propia, solo `p.epgUrl`. `accountInfo`: rama `STALKER` → `AuthInfo(error = null, timezone = null, expires = <epoch de readExpiry o null>)`. `canCatchup`: ya es falso (exige XTREAM).
  - `addPlaylist`: no pasa por `preferXtream` si es STALKER.
- [ ] **Step 1: Write the failing tests** — `plainUrlUntouched` (`"http://x/y.ts"` igual), `stalkerUrlResolvedWithItsPlaylist` (con `playlistOf` falso y una sesión falsa inyectada vía `StalkerSessions` con `PortalHttp` falso → devuelve el enlace), `unknownPlaylistThrows`.
- [ ] **Step 2:** `--tests '*StalkerLinksTest*'` → FAIL.
- [ ] **Step 3:** Implementar lo de Interfaces.
- [ ] **Step 4:** `./gradlew -q testDebugUnitTest` → todo PASS (379 + nuevas).
- [ ] **Step 5:** Commit `"Portal Stalker: tipo de lista y carga de canales"`.

### Task 4: Reproducir canales del portal

**Files:**
- Modify: `player/PlayerFactory.kt`, `player/PlayerActivity.kt` (`openInVlc` ~l.245, prueba de formato ~l.1772), `player/PlayerCast.kt` (`castUrl`), `data/Recorder.kt` (~l.191), `ui/DiagnosticsScreen.kt` (~l.82), `data/ChannelScanner.kt` (~l.58)

**Interfaces:**
- Consumes: `StalkerLinks.resolve`, `Repository.realUrl`.
- [ ] **Step 1:** En `PlayerFactory.build`, envolver `anySource` con `ResolvingDataSource.Factory(anySource) { spec -> if (spec.uri.scheme == "stalker") spec.withUri(Uri.parse(StalkerLinks.resolve(spec.uri.toString()))) else spec }`. Al `MediaItem` de un `stalker://` se le da `MimeTypes.VIDEO_MP2T` cuando `StreamHint.AUTO` (el enlace es `.ts`; sin esto ExoPlayer no sabe la extensión).
- [ ] **Step 2:** En los otros 6 usos, pasar la dirección por `app.repo.realUrl(...)` en hilo de IO (Recorder, Diagnóstico y ChannelScanner ya corren en IO; `openInVlc` y `castUrl` se envuelven en `lifecycleScope.launch { withContext(IO) { … } }`).
- [ ] **Step 3:** `./gradlew -q testDebugUnitTest assembleRelease` → PASS y compila.
- [ ] **Step 4:** Commit `"Portal Stalker: reproducir pidiendo el enlace al abrir"`.

### Task 5: Agregar el portal (TV y celular) y demás pantallas

**Files:**
- Modify: `ui/AddPlaylistScreen.kt`, `data/TransferServer.kt`, `data/ConfigTransfer.kt`, y revisar los usos de `PlaylistType.XTREAM/M3U` en `ui/SettingsScreen.kt`, `ui/moderna/ModernSettingsScreen.kt`, `ui/SearchScreen.kt`, `ui/DiagnosticsScreen.kt`, `data/Plugins.kt`, `data/ChannelScanner.kt`
- Test: `app/src/test/java/com/danilo/fluxiptv/data/StalkerApiTest.kt` (agregar `formBuildsStalkerPlaylist`)

**Interfaces:**
- Consumes: `StalkerApi.normalizeMac`, `Repository.test`, `PlaylistType.STALKER`.
- Produces: `fun StalkerApi.playlistFromForm(name: String, portal: String, mac: String, epg: String): Result<Playlist>` (falla con «La MAC debe tener 12 caracteres (0-9 y A-F)»; nombre vacío → «Portal»).
- [ ] **Step 1:** Test `formBuildsStalkerPlaylist` (MAC `001a79000001` → `username = "00:1A:79:00:00:01"`, `password = ""`, `type = "stalker"`; MAC corta → falla con el texto exacto). Correr → FAIL; implementar; → PASS.
- [ ] **Step 2:** `AddPlaylistScreen`: chip «Portal (MAC)»; campos «Dirección del portal» y «MAC (ej. 00:1A:79:…)»; botón habilitado con dirección y MAC; usa `playlistFromForm`. Texto de ayuda: «La MAC que te dio el proveedor. Se guarda solo en este equipo.»
- [ ] **Step 3:** `TransferServer`: tercer formulario `/portal` (dirección, MAC, nombre) que usa `playlistFromForm` + `test` + `addPlaylist`.
- [ ] **Step 4:** Revisar cada uso de `PlaylistType.XTREAM/M3U` listado: donde significa «tiene películas/series», «catch-up», «convertir a Xtream» o «formato TS/HLS», STALKER cae en el no; `ConfigTransfer` exporta/importa el tipo tal cual.
- [ ] **Step 5:** `./gradlew -q testDebugUnitTest assembleRelease` → PASS. Commit `"Portal Stalker: agregar desde la TV y el celular"`.

### Task 6: Prueba en la Mi Box

- [ ] **Step 1:** Mirar la pantalla de la TV antes de instalar (si reproduce, preguntar). Instalar release, `compile -m speed`, abrir.
- [ ] **Step 2:** «Agregar lista» → «Portal (MAC)» → escribir la dirección del portal. **La MAC la escribe el usuario** (control o QR).
- [ ] **Step 3:** Comprobar: carga ~3319 canales; CDF HD abre; 5 cambios de canal seguidos; vista previa en Inicio; nombre sin subíndices; logcat `FluxSync` sin MAC ni token.
- [ ] **Step 4:** Abrir un canal de una lista Xtream y cambiar de canal: igual que antes.
- [ ] **Step 5:** Agregar a la spec la sección «Probado en la Mi Box» con lo visto. Commit.
