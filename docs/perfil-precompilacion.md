# Perfil de precompilación (baseline-prof.txt)

`app/src/main/baseline-prof.txt` le dice a Android qué funciones de la app conviene precompilar.
Va dentro del APK (`assets/dexopt/baseline.prof`). Cuando la app se instala a mano (Downloader),
Android lo aplica en su optimización nocturna. Ayuda sobre todo la primera vez que se abre cada
pantalla después de esa optimización.

Medido en la Mi Box, abriendo cada sección por primera vez tras la optimización:
Películas 135 → 98 ms y Serie 121 → 98 ms (el cuadro más lento).

## Cómo regenerarlo (cuando cambien mucho las pantallas)

1. `./gradlew assembleProfiling`: es igual al release, pero sin ofuscar los nombres.
2. Instalar con `adb install -r app/build/outputs/apk/profiling/app-profiling.apk`. Se instala
   encima sin borrar datos, porque tiene la misma firma.
3. Empezar de cero:
   - `adb shell cmd package compile --reset com.danilo.fluxiptv2`
   - `adb shell cmd package art clear-app-profiles com.danilo.fluxiptv2`
4. Abrir la app y recorrer con el control todas las secciones: Inicio, Películas (abrir una), Serie,
   TV en directo (Lista y Guía), Deportes, Ajustes y Buscar.
5. Pedir la lista de funciones usadas:
   `adb shell pm dump-profiles --dump-classes-and-methods com.danilo.fluxiptv2`
6. Bajar el resultado con `adb pull /data/misc/profman/com.danilo.fluxiptv2-primary.prof.txt`.
7. Limpiarlo para `app/src/main/baseline-prof.txt`:
   - quitar todo lo que va desde `+]` en cada línea;
   - dejar solo las líneas `[HSP]*L...;` y `...;->metodo(...)`.

No usar el módulo de Gradle "baselineprofile" con la TV principal: al terminar puede desinstalar la
app y se pierden las listas.
