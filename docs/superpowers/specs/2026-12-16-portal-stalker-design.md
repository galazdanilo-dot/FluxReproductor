# Listas por portal Stalker (solo canales en vivo)

## Para qué

Hay cuentas IPTV que el proveedor entrega solo como **portal + MAC** (formato de las cajas MAG), sin usuario ni
contraseña Xtream. Hoy Flux no puede usarlas. Con esto, una cuenta así se agrega en «Agregar lista» y queda
como cualquier otra lista: categorías y canales en «En vivo», favoritos, búsqueda, Deportes, Inicio y la
guía prestada de otras listas.

## Metas

- Tercera opción en «Agregar lista»: **Portal (MAC)**, con dirección del portal y MAC.
- Al agregar: comprobar la cuenta y mostrar un error claro si el portal no acepta la MAC.
- Cargar las categorías y canales en vivo del portal.
- Reproducir: el enlace del canal se pide al portal **al abrir el video** (decidido con el usuario).
- Funciona en todo lo que reproduce: reproductor, vista previa de Inicio, pantalla dividida, grabar,
  Diagnóstico, revisar canales y enviar a otra pantalla.

## Fuera de alcance (por ahora)

- Películas y series del portal (formato muy distinto; segunda etapa si hace falta).
- Repetición de programas pasados (el portal de prueba no tiene archivo en ningún canal).
- Guía propia del portal (ver «Guía» abajo).

## Lo que no puede pasar

- Que la MAC o la dirección del portal queden en el repositorio público, en los registros (logcat) o en
  mensajes de error. Los registros nombran solo el host.
- Que agregar el portal empeore el cambio de canal en las listas Xtream y M3U (no se tocan sus caminos).
- Que un portal lento deje la app colgada: todo pedido al portal tiene tiempo límite.

## Lo que se midió en el portal de prueba (16/12/2026)

- Saludo: `GET <base>/portal.php?type=stb&action=handshake&token=&JsHttpRequest=1-xml` con cookie
  `mac=<MAC>; stb_lang=en; timezone=America/Santiago` y User-Agent de MAG
  (`Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3`)
  → `{"js":{"token":"…"}}`. Los pedidos siguientes llevan `Authorization: Bearer <token>`.
- **El encabezado `X-User-Agent: Model: MAG250; Link: WiFi` hace que este portal no responda** (20 s sin
  respuesta). No se envía.
- La dirección que da el proveedor es `http://host:80/c/`. Responden `<host>/portal.php`,
  `<host>/c/portal.php` y `<host>/server/load.php` (este último con redirección 302). Orden a probar:
  `portal.php` en la raíz, `c/portal.php`, `server/load.php`, `stalker_portal/server/load.php`.
- `type=stb&action=get_profile` (status 0 = cuenta activa); `type=account_info&action=get_main_info`
  trae el vencimiento en el campo `phone` («July 9, 2027, 12:32 pm»).
- `type=itv&action=get_genres` → 88 categorías; la primera es «All» (id `*`) y se descarta.
- `type=itv&action=get_all_channels` → 3319 canales en una respuesta de ~4 MB. Campos usados: `id`,
  `name`, `number`, `tv_genre_id`, `cmd` (`ffmpeg http://localhost/ch/263037_`), `logo`, `xmltv_id`
  (1226 de 3319 lo traen). 11 canales tienen una categoría que no existe.
- `type=itv&action=create_link&cmd=<cmd url-encoded>&series=&forced_storage=0&disable_ad=0&download=0`
  → `js.cmd = "ffmpeg http://host:80/play/<token>?ext=.ts"`. Respondió en ~0,5 s. El enlace sirvió dos
  veces seguidas, redirige (302) al video y funciona con otro User-Agent.
- Una vez respondió `error code: 522` (Cloudflare: el servidor tardó). Hay que reintentar.
- `get_epg_info` (guía completa) llega vacía; `get_short_epg` (por canal) sí trae programas.

## Formas consideradas

1. **Pedir el enlace al abrir el video (elegida).** Cada canal se guarda con una dirección propia
   `stalker://<playlistId>/<cmd codificado>` en `Stream.url`. Los tres reproductores se crean en
   `PlayerFactory.build`; ahí la fuente de datos se envuelve con `ResolvingDataSource` de Media3, que cambia
   esa dirección por el enlace del portal al abrir, en el hilo de carga. Lo demás que usa la dirección
   (grabar, Diagnóstico, revisar canales, enviar a otra pantalla, la prueba de formato del reproductor)
   llama a una función que hace lo mismo. Toca poco de lo que ya funciona.
2. **Pedir el enlace antes de cada uso.** Las 7 partes que reproducen piden el enlace antes de usarlo.
   Igual resultado, pero hay que reescribir el cambio rápido de canal y más partes que hoy andan bien.
3. **Servidor local en la TV que redirige.** Descartada: otra pieza más que mantener viva, sin ventaja
   sobre la 1.

## Diseño

### Datos
- `PlaylistType.STALKER = "stalker"`. `Playlist.url` = dirección del portal tal como la escribe el usuario;
  `Playlist.username` = MAC en mayúsculas con `:`; `password` vacío. Sin cambios de base de datos.
- Categorías: `Category(kind = LIVE, categoryId = genre.id, name = title)`, en el orden del portal, sin «All».
  Canales sin categoría válida van a una categoría «Otros».
- Canales: `Stream(kind = LIVE, streamId = id, name = limpio, num = number, logo, categoryId,
  epgId = xmltv_id, url = "stalker://<playlistId>/<cmd>")`.
- Nombre limpio: se quitan los dígitos subíndice (₀–₉) y los espacios que sobran
  («|CL| CDF HD ₄₁₀₁₅₉» → «|CL| CDF HD»). Las letras pequeñas (ᴸᴬᵀᴵᴺᴼ) se dejan.
- Entidades HTML en categorías (`&#127937;`) se decodifican.

### Cliente del portal (`data/StalkerApi.kt`, nuevo)
- Normaliza la dirección (quita `/c/`, `:80` se deja) y encuentra el endpoint que responde al saludo
  (orden de arriba); lo recuerda en memoria por lista.
- Token por lista en memoria. Si un pedido vuelve sin `js`, con texto de autorización fallida o 401,
  repite el saludo una vez y reintenta.
- Errores 5xx/522 y tiempo agotado: hasta 2 reintentos con pausa corta.
- `resolve(playlist, cmd): String` → enlace reproducible (quita el prefijo `ffmpeg `). Tiempo límite 10 s.
- Funciones puras (probadas sin red): normalizar dirección, leer saludo/perfil/categorías/canales/enlace,
  limpiar nombres, armar y leer `stalker://`.

### Reproducción
- `PlayerFactory.build`: la fuente queda `ResolvingDataSource(anySource) { spec -> si es stalker:// →
  spec con la URI resuelta }`. Cubre reproductor, vista previa y pantalla dividida.
- `Repository.realUrl(url): String` (bloqueante, para hilos de IO): resuelve si es `stalker://`, si no la
  devuelve igual. La usan grabar, Diagnóstico, revisar canales, enviar a otra pantalla y la prueba de
  formato del reproductor (`probe`).
- El cambio de formato TS/HLS de Xtream no aplica: el enlace es el que da el portal.

### Agregar y actualizar
- `AddPlaylistScreen`: chip «Portal (MAC)». Campos: dirección del portal, MAC (se acepta con o sin `:`, se
  valida que sean 12 hex), nombre. URL de guía opcional igual que en M3U.
- Prueba al guardar: saludo + perfil. Mensajes: «No se pudo conectar al portal», «El portal no acepta esta
  MAC», «La cuenta está bloqueada».
- `Repository.refreshStalker(p, gen)`: categorías y canales con el mismo esquema de generaciones que
  Xtream (se borra lo viejo solo si llegó completo). Los demás lugares que preguntan por `XTREAM`/`M3U`
  (29 en 12 archivos) se revisan uno por uno: lo que es «tiene películas/series», «catch-up» o «convertir a
  Xtream» queda en no para Stalker.
- Datos de la cuenta (`accountInfo`): vencimiento desde `get_main_info`.
- En el reproductor, los caminos que hoy miran `stream.url == null && type == XTREAM` (formato TS/HLS,
  reconexión de Xtream, enviar a otra pantalla) ya dejan fuera a los canales con `url`; no hace falta
  cambiarlos.
- Copias de seguridad y traspaso de configuración (`ConfigTransfer`, `RemoteServer`, `TransferServer`)
  deben aceptar el tipo nuevo. Una lista maestra con un portal adentro funciona porque `stalker://` lleva
  el id de la lista real.
- Muchos portales aceptan una sola conexión a la vez: la pantalla dividida con dos canales del mismo
  portal puede fallar. No se intenta evitar; el error que muestra el reproductor basta.

### Guía
- `epgId` = `xmltv_id` del portal, así el préstamo de guía desde otras listas que ya existe funciona, y una
  URL de guía escrita por el usuario también.
- Sin guía propia del portal en esta etapa (la completa viene vacía; por canal serían 3319 pedidos).

## Pruebas

- Unitarias (sin red): normalizar dirección y MAC, leer cada respuesta con JSON real recortado del portal de
  prueba (sin MAC ni tokens), limpiar nombres, categoría «All» descartada y «Otros», ida y vuelta de
  `stalker://`, reintento ante token vencido.
- En la Mi Box, con release: agregar el portal (el usuario escribe la MAC en la TV), que carguen los 3319
  canales, abrir CDF HD y cambiar de canal varias veces, vista previa en Inicio, pantalla dividida, y que
  una lista Xtream siga cambiando de canal igual que antes.

## Lo que decide quien construye

- Tiempo límite y pausas exactas de reintento.
- Si guarda el endpoint encontrado en `Prefs`/`UserStore` además de memoria.
- Textos finales de los mensajes, mientras digan lo de arriba.

## Probado en la Mi Box (16/12/2026, release)

- El portal de prueba cargó 3319 canales en 88 categorías, con nombres limpios y «Vence» con la fecha correcta.
- Se vieron The Weather Channel (720p) y |CL| TNT SPORTS; este último corrió 10 minutos sin cortes ni reconexiones.
- Algunos canales dan 404 en el propio portal (también desde otro equipo): Flux muestra «el servidor no tiene este
  canal» o pasa a la misma señal en otra lista.
- El portal deja colgado ~1 de cada 5 pedidos unos 20 s (a veces 522 de Cloudflare). Decidido: pedidos chicos
  (saludo, perfil, enlace) cortan a los 3 s y reintentan al tiro hasta 5 veces; un 4xx es error, no lista vacía.
- El registro de la TV no muestra la MAC ni el token.
- Quedó sin probar: pantalla dividida y vista previa en Inicio con un canal del portal.
