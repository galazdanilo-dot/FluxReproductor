# Eventos de las listas: plan

**Spec:** docs/superpowers/specs/2026-12-14-eventos-de-las-listas-design.md

### Task 1: `EventName.parse` (data/EventName.kt)
- `data class Parsed(val start: Long, val title: String)`
- `fun parse(name: String, now: Long, listZone: String = ""): Parsed?`
- Pruebas en `EventNameTest`: cada formato real del spec da la hora (en milisegundos, en su zona) y el título limpio que se espera. Los nombres que no son partidos («Inicio 20:00HRS - La Granja VIP», «Live || Longines…», «ESPN 2 HD») dan null.

### Task 2: `Agenda.events` usa `EventName` y la zona de la lista
- `events(streams, from, dayStart, dayEnd, listZone: String = "")`; quien la llama pasa `store.nameTz(p.id)`.
- Siguen pasando las pruebas de `EventZoneTest`, y se agrega una de hora sola de 12 h.

### Task 3: Deportes, fila «De tus listas»
- `SportsBoard.rows`: el título "Otros partidos" pasa a "De tus listas" (la prueba que lo nombra se actualiza).

Verificación: `./gradlew -q testDebugUnitTest assembleRelease`, y en la TV, Deportes muestra partidos de Xdplayer con «p. m.».
