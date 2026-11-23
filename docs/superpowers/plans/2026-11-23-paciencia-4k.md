# Paciencia con el 4K — plan

> Ejecución: inline (Danilo dijo «Sí, hazlo»). Pasos con TDD.

**Goal:** En canales 4K, preguntar antes de pasar a otra versión y volver al 4K antes y varias veces.
**Architecture:** Reglas puras en `player/Patience4k.kt` (probadas). `PlayerActivity` las usa en los tres puntos donde hoy deja el 4K; el aviso se dibuja en `PlayerOverlay` como el aviso de siguiente episodio (OK = cambiar, Atrás = seguir esperando).
**Spec:** `docs/superpowers/specs/2026-11-23-paciencia-4k.md`

## Global Constraints
- Cuenta atrás 10 s; tras «Seguir esperando», 2 min sin preguntar.
- Volver al 4K: 5 min sin cortes, luego 10, 20, 40, 80 (tope) por canal.
- Solo canales con `Variants.rank == 4`, con otra versión y `autoBackup` encendido.

## Review Focus
- Mientras está el aviso por «no responde», la reconexión no debe pararse.
- Cambiar de canal a mano debe cerrar el aviso y olvidar la pausa de 2 min.
- El aviso no debe quedar abierto si el 4K se recupera (reserva ≥ 10 s reproduciendo).
- Canales que no son 4K: comportamiento idéntico a hoy.
- Atrás con el aviso a la vista no debe salir del reproductor.

### Task 1: Reglas `Patience4k`
**Files:** Create `app/src/main/java/com/danilo/fluxiptv/player/Patience4k.kt`; Test `app/src/test/java/com/danilo/fluxiptv/player/Patience4kTest.kt`
**Produces:**
- `Patience4k.COUNTDOWN_S = 10`, `SNOOZE_MS = 120_000L`
- `fun retryAfterMs(returns: Int): Long` → 5 min × 2^returns, tope 80 min
- `fun shouldRetry(now: Long, lightAt: Long, lastStallAt: Long, returns: Int, aheadMs: Long): Boolean` → `aheadMs >= 10_000 && now - max(lightAt, lastStallAt) >= retryAfterMs(returns)`
- `fun recovered(playing: Boolean, aheadMs: Long): Boolean` → playing && ahead ≥ 10 s
- `fun label(targetName: String): String` → «FHD» / «HD» / «SD» según `Variants.rank`
- `fun askAt(attempt: Int): Boolean` → intento ≥ 3 y múltiplo de 3
Tests: retry 0→5 min, 1→10, 4→80, 9→80; shouldRetry falso con reserva 9 s, falso con corte reciente, verdadero a los 5 min; label de "X *FHD" = "FHD", "X HD" = "HD", "X SD" = "SD"; askAt(2)=false, 3, 6, 9 true, 4 false.
Run: `./gradlew :app:testDebugUnitTest --tests '*Patience4kTest*'`

### Task 2: Aviso y uso en el reproductor
**Files:** Modify `player/PlayerActivity.kt`, `player/PlayerOverlay.kt`
- `data class Ask4k(val reason: String, val target: String, val left: Int)`; `internal var ask4k`; `accept4k()`, `wait4k()`, `dismissAsk4k()`.
- `suspend fun ask4kFirst(reason): Boolean` (true = se encargó: preguntando o en pausa).
- `nextVariant()` sacado de `switchVariant`.
- Puntos: `check4k` (conexión lenta), `scheduleReconnect` (no responde, sin cortar la reconexión), `onRebuffer` (cortes en 4K). Volver al 4K con `shouldRetry` y un contador por canal en vez de `no4kRetry`.
- `play()` sin `variantSwitch`: cierra el aviso y borra la pausa.
- Teclas: como el aviso de partido (OK = cambiar, Atrás = seguir esperando).
Run: suite completa + `assembleRelease`; probar en la Mi Box.
