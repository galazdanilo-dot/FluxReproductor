# FluxIPTV2 — Etapa 1: copia, identidad propia y base visual — Plan de implementación

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tener FluxIPTV2 instalable al lado de Flux IPTV, sin choques entre ambas, con el estilo visual nuevo y los menús tipo píldora (arriba en TV, abajo en celular), mostrando por ahora las pantallas viejas dentro.

**Architecture:** Copia completa de `~/Documents/FluxIPTV` en `~/Documents/FluxIPTV2` con repo git propio (sin remoto). Se cambia solo lo que hace chocar a las dos apps (applicationId, puertos, servicio de red, esquema `flux://`, actualizaciones). La interfaz nueva vive en el paquete `com.danilo.fluxiptv.ui.moderna`; `AppRoot` usa `ModernScaffold` en lugar de `MainScaffold`. Las pantallas de contenido se rehacen en etapas 2–6 (planes aparte).

**Tech Stack:** Kotlin, Jetpack Compose (BOM 2024.12.01), Material3, Media3 1.9.4, JUnit 4 para pruebas de lógica pura.

**Spec:** `docs/superpowers/specs/2026-11-22-fluxiptv2-design.md` (en el repo FluxIPTV2 tras la Tarea 1)

## Global Constraints

- Nunca modificar nada dentro de `~/Documents/FluxIPTV` (la app en uso). Todo trabajo ocurre en `~/Documents/FluxIPTV2`.
- `applicationId = "com.danilo.fluxiptv2"`; nombre visible `Flux IPTV 2`; `versionCode = 1`, `versionName = "0.1"`.
- El paquete Kotlin `com.danilo.fluxiptv` y el `namespace` no cambian.
- Puertos: control remoto `RemoteServer.PORT = 8794`, `CastRelay.PORT = 8795` (Flux usa 8790/8791). Servicio de red `_flux2tv._tcp.`, nombre `Flux 2 · <modelo>`. Esquema de enlaces `flux2://`.
- Actualizaciones automáticas apagadas: `Updater.DEFAULT_URL = ""`; `publicar.sh` no publica.
- Sin nombre, logo ni gráficos de Lume en ningún texto, recurso o comentario visible.
- Colores (tokens de `ModernColors`): fondo azul `#0B1A33 → #05070C`, fondo pizarra `#2B3A3F → #121A1D`, negro `#000000`; texto `#FFFFFF`, texto tenue `#FFFFFF` al 60 %, superficie `#FFFFFF` al 10 %, superficie con foco `#FFFFFF` (texto `#0B0B0C`); acento azul `#0A84FF`; en directo `#FF3B30`.
- Letra: Inter (Regular 400, Medium 500, SemiBold 600, Bold 700) en `res/font/inter_*.ttf`. **Antes de descargarla, pedir permiso a Danilo** (archivos `.ttf` de la versión oficial en github.com/rsms/inter, licencia OFL). Si dice que no, usar `FontFamily.SansSerif`.
- En `Perf.lite` no hay translucidez: las superficies translúcidas pasan a sólidos (`#1C2430` sobre fondo azul, `#26302F` sobre pizarra).

## Review Focus

- Las dos apps instaladas en la misma tele con el control remoto activado en ambas: las dos deben abrir sus servidores sin fallar en silencio (`RemoteServerPortTest`, Tarea 2).
- Una tarjeta de la fila de inicio de Android TV creada por Flux no debe abrir Flux 2, ni al revés (`DeepLinkSchemeTest`, Tarea 2).
- En Flux 2, "Buscar actualizaciones" manual debe decir que están desactivadas, no ofrecer el APK de Flux (`UpdaterDisabledTest`, Tarea 2).
- Con el control remoto de la TV, el foco debe poder llegar a la píldora de arriba desde el contenido (tecla arriba) y volver (tecla abajo) sin quedar atrapado (verificación manual en Tarea 5, paso de emulador).
- Secciones viejas que no tienen pestaña propia (Guía, Ligas, Favoritos) deben marcar la pestaña que las contiene (`tabFor` en `ModernNavTest`, Tarea 4).

---

### Task 1: Copia independiente con repo propio

**Files:**
- Create: `~/Documents/FluxIPTV2/` (copia)
- Create: `~/Documents/FluxIPTV2/docs/superpowers/specs/2026-11-22-fluxiptv2-design.md` (desde el scratchpad)
- Create: `~/Documents/FluxIPTV2/docs/superpowers/plans/2026-11-22-fluxiptv2-etapa1.md` (este plan)

- [ ] **Step 1: Copiar sin builds**

```bash
rsync -a --exclude 'build/' --exclude '.gradle/' --exclude '.kotlin/' --exclude 'app/build/' ~/Documents/FluxIPTV/ ~/Documents/FluxIPTV2/
```

- [ ] **Step 2: Cortar el remoto de Flux**

Run: `cd ~/Documents/FluxIPTV2 && git remote remove origin && git remote -v`
Expected: sin salida (ningún remoto). El historial se conserva.

- [ ] **Step 3: Verificar que Flux original sigue intacto**

Run: `cd ~/Documents/FluxIPTV && git status --short && git remote -v`
Expected: igual que antes (`M .idea/gradle.xml` y origin a FluxIPTV.git).

- [ ] **Step 4: Copiar diseño y plan al repo nuevo y commitear**

```bash
git add docs && git commit -m "Flux 2: diseño y plan de la etapa 1"
```

---

### Task 2: Identidad propia (que no choque con Flux)

**Files:**
- Modify: `app/build.gradle.kts` (applicationId, versionCode, versionName, `testImplementation("junit:junit:4.13.2")`)
- Modify: `app/src/main/res/values/strings.xml` (`app_name`)
- Modify: `app/src/main/java/com/danilo/fluxiptv/data/RemoteServer.kt:29`, `player/CastRelay.kt:25`, `player/FluxLink.kt:24,37`
- Modify: `app/src/main/java/com/danilo/fluxiptv/data/Updater.kt:22`, `ui/MainViewModel.kt:491-505` (`checkUpdates`)
- Modify: `app/src/main/AndroidManifest.xml:71` (`android:scheme`), `data/TvHome.kt:28`
- Create: `app/src/main/java/com/danilo/fluxiptv/AppIdentity.kt`
- Modify: `publicar.sh`
- Modify: `app/src/main/res/drawable/ic_launcher_foreground.xml` (insignia), Create: `app/src/main/res/drawable/banner2.xml`; Manifest `android:banner="@drawable/banner2"`
- Test: `app/src/test/java/com/danilo/fluxiptv/AppIdentityTest.kt`

**Interfaces:**
- Produces: `object AppIdentity { const val DEEP_LINK_SCHEME = "flux2"; const val NSD_TYPE = "_flux2tv._tcp."; const val NSD_NAME_PREFIX = "Flux 2 · " }` — TvHome, FluxLink y el manifiesto (vía valor literal igual) lo usan.

- [ ] **Step 1: Escribir las pruebas que fallan**

```kotlin
class AppIdentityTest {
    @Test fun remoteServerPortTest() { assertEquals(8794, RemoteServer.PORT) }
    @Test fun deepLinkSchemeTest() { assertEquals("flux2", AppIdentity.DEEP_LINK_SCHEME) }
    @Test fun nsdTypeIsOwn() { assertEquals("_flux2tv._tcp.", AppIdentity.NSD_TYPE) }
    @Test fun updaterDisabledTest() { assertEquals("", Updater.DEFAULT_URL) }
}
```

(Agregar `testImplementation("junit:junit:4.13.2")` en el mismo paso.)

- [ ] **Step 2: Ver que fallan**

Run: `./gradlew :app:testDebugUnitTest --tests '*AppIdentityTest*'`
Expected: FAIL (`AppIdentity` no existe / 8790 ≠ 8794).

- [ ] **Step 3: Cambiar identidad**

- `build.gradle.kts`: valores de Global Constraints.
- `strings.xml`: `Flux IPTV 2`.
- `RemoteServer.PORT = 8794`; `CastRelay.PORT = 8795`.
- Crear `AppIdentity.kt` con la interfaz de arriba; `FluxLink.TYPE = AppIdentity.NSD_TYPE`, `serviceName = AppIdentity.NSD_NAME_PREFIX + modelo`; `TvHome` usa `.scheme(AppIdentity.DEEP_LINK_SCHEME)`; manifiesto `android:scheme="flux2"`.
- `Updater.DEFAULT_URL = ""`. En `checkUpdates`: si `url.isBlank()`, cuando `manual` poner `updateMsg.value = "Las actualizaciones están desactivadas en Flux 2"` y salir; si no es manual, salir sin hacer nada.
- `publicar.sh`: reemplazar el cuerpo por un `echo "Flux 2 aún no publica versiones" >&2; exit 1`.
- Ícono: en `ic_launcher_foreground.xml` agregar un círculo `#0A84FF` de radio 14 en la esquina inferior derecha (zona segura 108×108: centro 74,74). `banner2.xml`: `layer-list` con `@drawable/banner` + óvalo `#0A84FF` 48×48 con `gravity="bottom|end"` y margen 16.

- [ ] **Step 4: Ver que pasan y que compila**

Run: `./gradlew :app:testDebugUnitTest --tests '*AppIdentityTest*' :app:assembleDebug`
Expected: 4 tests PASS, BUILD SUCCESSFUL.

- [ ] **Step 5: Verificar que nada siga apuntando a Flux**

Run: `grep -rn "fluxiptv-releases\|\"flux\"\|scheme(\"flux\")\|_fluxtv\._tcp\|8790\|8791" app/src publicar.sh`
Expected: solo coincidencias en comentarios o en el placeholder de `TransferServer.kt:191` (texto de ejemplo).

- [ ] **Step 6: Commit** — `git commit -am "Flux 2: identidad propia (id, puertos, enlaces, sin actualizaciones)"`

---

### Task 3: Tema moderno (colores, letra, fondos, foco)

**Files:**
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/ModernTheme.kt`
- Create: `app/src/main/res/font/inter_regular.ttf`, `inter_medium.ttf`, `inter_semibold.ttf`, `inter_bold.ttf` (tras permiso)
- Modify: `app/src/main/java/com/danilo/fluxiptv/MainActivity.kt:50` (`FluxTheme` → `ModernTheme`). `PlayerActivity` y `MultiViewActivity` siguen con `FluxTheme` hasta la etapa 6.
- Test: `app/src/test/java/com/danilo/fluxiptv/ui/moderna/ModernColorsTest.kt`

**Interfaces:**
- Produces:
  - `object ModernColors` con los tokens de Global Constraints: `Text`, `TextDim`, `Surface`, `SurfaceFocused`, `OnFocused`, `Accent`, `Live`, y `fun surface(lite: Boolean, backdrop: Backdrop): Color`.
  - `enum class Backdrop { BLUE, SLATE, BLACK }` y `fun Backdrop.brush(lite: Boolean): Brush` (en `lite`, `SolidColor` del primer color del degradé).
  - `object ModernFonts { val Inter: FontFamily }`.
  - `@Composable fun ModernTheme(content: @Composable () -> Unit)` — `darkColorScheme` con estos tokens y tipografía Inter; además fija `FluxColors.Accent = ModernColors.Accent` para que las pantallas viejas armonicen.
  - `@Composable fun ModernBackground(backdrop: Backdrop, content: @Composable BoxScope.() -> Unit)`.

- [ ] **Step 1: Prueba que falla**

```kotlin
class ModernColorsTest {
    @Test fun liteSurfaceIsOpaque() {
        assertEquals(1f, ModernColors.surface(lite = true, backdrop = Backdrop.BLUE).alpha)
        assertEquals(1f, ModernColors.surface(lite = true, backdrop = Backdrop.SLATE).alpha)
    }
    @Test fun fullSurfaceIsTranslucent() {
        assertTrue(ModernColors.surface(lite = false, backdrop = Backdrop.BLUE).alpha < 0.2f)
    }
    @Test fun accentIsSystemBlue() { assertEquals(Color(0xFF0A84FF), ModernColors.Accent) }
}
```

- [ ] **Step 2: Ver que falla** — `./gradlew :app:testDebugUnitTest --tests '*ModernColorsTest*'` → FAIL (no existe).

- [ ] **Step 3: Pedir permiso a Danilo para descargar Inter** (4 archivos `.ttf`, ~300 KB c/u, de github.com/rsms/inter). Descargar en un directorio nuevo del scratchpad, revisar que sean TTF (`file *.ttf`), y copiarlos con nombres en minúscula a `res/font/`.

- [ ] **Step 4: Implementar `ModernTheme.kt`** según Interfaces. Fondos con `Brush.verticalGradient`.

- [ ] **Step 5: Ver que pasa y compila** — `./gradlew :app:testDebugUnitTest :app:assembleDebug` → PASS, BUILD SUCCESSFUL.

- [ ] **Step 6: Commit** — `git commit -am "Flux 2: tema moderno (colores, Inter, fondos)"`

---

### Task 4: Navegación (pestañas y mapeo a secciones)

**Files:**
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/ModernNav.kt`
- Test: `app/src/test/java/com/danilo/fluxiptv/ui/moderna/ModernNavTest.kt`

**Interfaces:**
- Consumes: `enum class Section` (`ui/MainViewModel.kt:35`).
- Produces:
  - `enum class ModernTab(val label: String) { SEARCH("Buscar"), HOME("Inicio"), MOVIES("Películas"), SERIES("Serie"), LIVE("TV en directo"), SPORTS("Deportes"), SETTINGS("Ajustes"), MORE("Más") }`
  - `val ModernTab.section: Section?` — SEARCH→SEARCH, HOME→HOME, MOVIES→MOVIES, SERIES→SERIES, LIVE→LIVE, SPORTS→AGENDA, SETTINGS→SETTINGS, MORE→null.
  - `fun tvTabs(): List<ModernTab>` = SEARCH, HOME, MOVIES, SERIES, LIVE, SPORTS, SETTINGS.
  - `fun phoneTabs(): List<ModernTab>` = HOME, MOVIES, SERIES, SEARCH, MORE.
  - `fun moreItems(): List<ModernTab>` = LIVE, SPORTS, SETTINGS.
  - `fun tabFor(section: Section, phone: Boolean): ModernTab` — GUIDE→LIVE, LEAGUES→SPORTS, FAVORITES→HOME; en celular, LIVE/GUIDE/AGENDA/LEAGUES/SETTINGS → MORE.

- [ ] **Step 1: Pruebas que fallan**

```kotlin
class ModernNavTest {
    @Test fun tvOrder() = assertEquals(listOf(SEARCH, HOME, MOVIES, SERIES, LIVE, SPORTS, SETTINGS), tvTabs())
    @Test fun phoneOrder() = assertEquals(listOf(HOME, MOVIES, SERIES, SEARCH, MORE), phoneTabs())
    @Test fun moreHolds() = assertEquals(listOf(LIVE, SPORTS, SETTINGS), moreItems())
    @Test fun sportsOpensAgenda() = assertEquals(Section.AGENDA, SPORTS.section)
    @Test fun guideMarksLiveOnTv() = assertEquals(LIVE, tabFor(Section.GUIDE, phone = false))
    @Test fun leaguesMarksSportsOnTv() = assertEquals(SPORTS, tabFor(Section.LEAGUES, phone = false))
    @Test fun favoritesMarksHome() = assertEquals(HOME, tabFor(Section.FAVORITES, phone = true))
    @Test fun settingsMarksMoreOnPhone() = assertEquals(MORE, tabFor(Section.SETTINGS, phone = true))
}
```

- [ ] **Step 2: Ver que fallan** — `./gradlew :app:testDebugUnitTest --tests '*ModernNavTest*'` → FAIL.
- [ ] **Step 3: Implementar `ModernNav.kt`** según Interfaces.
- [ ] **Step 4: Ver que pasan** — mismo comando → 8 PASS.
- [ ] **Step 5: Commit** — `git commit -am "Flux 2: pestañas y mapeo de secciones"`

---

### Task 5: Menús píldora y armazón (TV arriba, celular abajo + "Más")

**Files:**
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/TopPillBar.kt`
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/BottomPillBar.kt`
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/MoreScreen.kt`
- Create: `app/src/main/java/com/danilo/fluxiptv/ui/moderna/ModernScaffold.kt`
- Modify: `app/src/main/java/com/danilo/fluxiptv/ui/AppRoot.kt` (llamar `ModernScaffold` en vez de `MainScaffold`; `NeonBackdrop` → `ModernBackground(Backdrop.BLUE)`; `SyncBar` pasa a `internal` para reutilizarla)

**Interfaces:**
- Consumes: Tarea 3 (`ModernColors`, `ModernFonts`, `Backdrop`, `ModernBackground`), Tarea 4 (`ModernTab`, `tvTabs`, `phoneTabs`, `moreItems`, `tabFor`, `.section`), `isWide()` (`ui/Components.kt:59`), `MainViewModel.section`.
- Produces:
  - `@Composable fun TopPillBar(selected: ModernTab, onSelect: (ModernTab) -> Unit, modifier: Modifier = Modifier)` — píldora centrada, fondo `ModernColors.surface(Perf.lite, backdrop)`, alto 56 dp, radio 28 dp; SEARCH y SETTINGS solo ícono (lupa, engranaje en círculo); pestaña activa = píldora blanca con texto `OnFocused`; pestaña con foco y no activa = fondo blanco al 25 %. Enfocable con D-pad; abajo entrega el foco al contenido.
  - `@Composable fun BottomPillBar(selected: ModernTab, onSelect: (ModernTab) -> Unit, modifier: Modifier = Modifier)` — píldora flotante `#1C1C1E`, radio 32 dp, 5 ítems con ícono arriba y texto abajo (12 sp); el activo en `Accent` con fondo `#000000` en píldora interna.
  - `@Composable fun MoreScreen(onOpen: (ModernTab) -> Unit)` — título "Más" centrado, filas con ícono `Accent` (antena, cancha, engranaje), texto 22 sp, flecha `›`, separadores finos.
  - `@Composable fun ModernScaffold(vm: MainViewModel, section: Section, content: @Composable (Section) -> Unit)` — TV (`isWide()`): `TopPillBar` flotando sobre el contenido (el contenido arranca con padding superior 80 dp), `SyncBar` debajo. Celular: contenido a pantalla completa con fondo `Backdrop.BLACK`, `BottomPillBar` abajo con `navigationBarsPadding`; tocar MORE muestra `MoreScreen` (estado local, Atrás lo cierra). Mantiene la transición entre secciones de `MainScaffold` (`AppRoot.kt:226-245`).

- [ ] **Step 1: Implementar los cuatro composables** según Interfaces, con `@Preview` de TV (1920×1080) y celular para cada barra.
- [ ] **Step 2: Conectar en `AppRoot`** y compilar — `./gradlew :app:testDebugUnitTest :app:assembleDebug` → todo PASS, BUILD SUCCESSFUL.
- [ ] **Step 3: Probar en emulador de TV** (`Television_1080p`): instalar, cargar una lista, y verificar con capturas:
  - píldora arriba centrada; la pestaña activa blanca;
  - con el control: arriba lleva el foco a la píldora, izquierda/derecha recorre pestañas, OK cambia de sección, abajo vuelve al contenido;
  - Guía y Ligas (si se abren desde pantallas viejas) marcan TV en directo / Deportes.
- [ ] **Step 4: Probar en emulador de celular** (`Pixel_8_Pro`): barra abajo con 5 ítems; "Más" abre la lista con TV en directo, Deportes y Ajustes; Atrás cierra "Más".
- [ ] **Step 5: Convivencia**: no se compila nada en `~/Documents/FluxIPTV`. La prueba de convivencia la hace Danilo en su TV box, donde Flux ya está instalada: dos íconos distintos, ambas abren, y el control remoto desde el celular funciona en las dos.
- [ ] **Step 6: Commit** — `git commit -am "Flux 2: menús píldora en TV y celular"`
- [ ] **Step 7: Generar APK de release para la tele** — `./gradlew :app:assembleRelease`; entregar la ruta del APK a Danilo para instalarlo en su TV box.
