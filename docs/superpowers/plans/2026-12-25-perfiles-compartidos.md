# Perfiles compartidos: plan de trabajo

**Meta:** los perfiles, el avance, los favoritos y los recientes iguales en todos los equipos de una casa.
**Diseño:** docs/superpowers/specs/2026-12-25-perfiles-compartidos-design.md
**Ejecución:** en esta sesión, prueba primero en cada paso.

## Reglas para todo
- Nunca sube usuario, clave, dirección, MAC ni enlace. En M3U el id de un título ES el enlace con la clave: va su huella.
- Sin `flux.fb.key` en local.properties la función no aparece y la app compila igual.
- Sin conectar nada, la app se comporta como la 0.31.

## Tareas
1. **Reglas y proyecto** (`firebase/`): hecho; `rules_test.py` (28 casos) y `live_test.py`.
2. **`data/cloud/Portable.kt`** (sin Android): `listPrint(home, playlist, all)`, `toRef(id)` / `fromRef(ref, ids)`,
   `linkOf(url, lists)` / `urlOf(link, lists)`, `docId`, `safeLogo`. Pruebas: ninguna salida contiene usuario, clave ni
   servidor; ida y vuelta en Xtream, M3U y lista maestra; lista que el otro equipo no tiene -> null.
3. **`data/cloud/SyncPlan.kt`** (sin Android): dado lo local, lo último sincronizado y lo remoto, qué escribir en cada lado.
   Pruebas: gana lo más reciente, reloj corrido, borrado que no vuelve, lista quitada no borra nada en la nube, juntar
   perfiles por nombre, infantil se conserva.
4. **`data/cloud/CloudApi.kt`**: acceso anónimo, correo, Google para televisores, renovar permiso, leer, consultar y
   escribir. Pruebas con un servidor local simulado y los errores en español.
5. **`data/cloud/CloudShare.kt`**: une todo; estado para la pantalla, cuándo subir y bajar, dejar de compartir.
6. **`ui/ShareProfilesScreen.kt`** y entrada en Ajustes → Perfiles.
7. **Prueba real** entre dos equipos: avance en uno, retomar en el otro; sin internet; dejar de compartir.

## Lo que más puede fallar
- TV con la hora mal: se corrige con la hora del servidor.
- Quitar una lista en un equipo: no debe borrar favoritos en los demás.
- Dos equipos con la misma cuenta comparten identidad: al salir uno no puede dejar fuera al otro.
- Perfil borrado en otro equipo mientras se usa: pasa al Principal.
