# Flux IPTV

Reproductor IPTV para **Android TV y celular** (Kotlin + Jetpack Compose + Media3/ExoPlayer).
Soporta **Xtream Codes**, **M3U/M3U8** y **EPG XMLTV**.

## Cómo compilar
1. Abre la carpeta `FluxIPTV` en Android Studio (Ladybug o más nuevo).
2. Espera a que Gradle sincronice (descarga Gradle 8.9 y las dependencias).
3. Run ▶ en tu TV box / celular, o `Build > Build APK(s)`.
   - El release se firma con la clave debug para que puedas instalarlo directo.

## Qué hace mejor que un reproductor típico

### Contra los cortes / buffering
- **Reconexión automática** con espera creciente (0,5 s → 8 s, hasta 15 intentos) sin salir del canal.
- **Cambio automático TS ↔ HLS** en canales Xtream cada 3 fallos (lo que más arregla cortes del lado del servidor).
- **Detección de formato**: si el servidor manda HLS sin extensión o TS raro, prueba otro contenedor solo.
- **Vigilante de congelamiento**: si queda "cargando" más de 15 s, recarga el stream.
- **Reconecta apenas vuelve el internet** (escucha cambios de red).
- **4 perfiles de buffer**: Bajo (zapping rápido), Normal, Alto, Máximo (internet inestable).
- **OkHttp** para el video: sigue redirecciones http↔https (falla clásica de ExoPlayer) y reutiliza conexiones.
- **User-Agent configurable** (VLC por defecto, que casi ningún proveedor bloquea), también por lista y por canal en M3U.
- **Decodificador de respaldo** si el de hardware falla; TS con detección de keyframes no-IDR (arranca más rápido).
- Logos y carátulas con caché en disco (300 MB) y pocas conexiones paralelas para **no robarle ancho de banda al video**.

### Carga de listas rápida
- **Caché local (Room)**: después de la primera vez la app abre **al instante**; la actualización corre en segundo plano.
- **Lectura en streaming**: Xtream (JSON), M3U y XMLTV se procesan mientras se descargan, sin cargar todo en memoria.
- **Descarga en paralelo** de canales, películas y series en Xtream.
- Si la actualización falla, **se conserva la lista anterior** (no te quedas sin canales).
- EPG filtrada: solo guarda programas de tus canales y de -3 h a +48 h (una guía de 200 MB queda liviana). Acepta `.xml.gz`.

## Funciones
- TV en vivo con categorías, número de canal, logo y programa actual con barra de progreso.
- Panel de guía del canal enfocado (pantallas grandes), estilo TiviMate.
- Películas y series en cuadrícula, temporadas y episodios, **continuar viendo**, siguiente episodio automático.
- Favoritos (mantener presionado), búsqueda global, varias listas.
- Imagen en imagen en celular.

## Control remoto en el reproductor
| Tecla | Acción |
|---|---|
| Arriba / Abajo | Canal anterior / siguiente |
| OK o Izquierda | Lista de canales |
| Derecha | Info del canal (ahora / después) |
| Números | Ir al canal por número |
| CH+ / CH− | Cambiar canal |
| Menú / Info | Controles (pistas de audio y subtítulos) |
| Botón rojo | Formato de imagen (ajustar / zoom / estirar) |
| Atrás | Cerrar panel / salir |

En celular: toca la pantalla para ver controles; arriba aparecen botones de canal anterior/siguiente, lista y formato.

## Estructura
```
data/      Room (entidades, DAOs), parsers Xtream/M3U/XMLTV, repositorio, preferencias
player/    PlayerActivity (reconexión, zapping, banner), PlayerFactory (buffer, red), overlays
ui/        Pantallas Compose: vivo, películas/series, favoritos, búsqueda, ajustes, agregar lista
```

## Publicar una actualización (la app se actualiza sola)
1. En `app/build.gradle.kts` sube `versionCode` (por ejemplo de 1 a 2) y `versionName` ("1.1").
2. En Android Studio: **Build → Build APK(s)**. Compila siempre en el mismo Mac (misma firma), si no Android no deja actualizar.
3. Crea un repositorio público en GitHub (por ejemplo `flux-updates`) y sube:
   - el APK (`app/build/outputs/apk/debug/app-debug.apk`) renombrado a `flux.apk`
   - un archivo `version.json`:
     ```json
     { "versionCode": 2, "versionName": "1.1",
       "apk": "https://github.com/TU_USUARIO/flux-updates/raw/main/flux.apk",
       "notes": "Qué hay de nuevo en esta versión" }
     ```
4. En la app: **Ajustes → Actualizaciones** pega la URL
   `https://raw.githubusercontent.com/TU_USUARIO/flux-updates/main/version.json` y toca *Guardar URL*.
   Desde ahí cada equipo revisa solo (cada 12 h al abrir) y ofrece instalar la nueva versión.
   La primera vez Android pedirá permitir "instalar apps de esta fuente".

## Plugins

En **Ajustes → Listas → 🧩 Plugins y canales gratis** hay un catálogo de fuentes gratuitas y legales
(TV abierta de Chile, Pluto TV, canales en español, noticias) y un campo para instalar plugins propios.

Un plugin es un archivo JSON publicado en cualquier URL (GitHub, Drive con enlace directo, etc.):

```json
{
  "name": "Mi plugin",
  "description": "Canales de mi casa",
  "sources": [
    { "name": "Mis canales", "url": "https://ejemplo.com/lista.m3u", "epg": "https://ejemplo.com/guia.xml.gz" }
  ]
}
```

Cada fuente se agrega como una lista M3U más (con su guía si trae `epg`).
