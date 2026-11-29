# TV en directo: ficha compacta — plan

> **For agentic workers:** REQUIRED SUB-SKILL: superpowers:executing-plans.

**Goal:** la ficha de TV en directo ocupa menos alto, tiene la vista previa chica a la izquierda y no muestra el tiempo restante en programas de relleno.
**Architecture:** solo cambia `ChannelHeader` y su uso en `LiveTvScreen` (`ui/moderna/LiveTvScreen.kt`), más una función pura `LiveTv.isFiller`.
**Tech Stack:** Kotlin, Compose, JUnit 4.
**Spec:** `docs/superpowers/specs/2026-11-28-tv-en-directo-ficha-compacta.md`

## Global Constraints
- Ficha de unos 110 dp de alto. Vista previa de 190×107 dp a la izquierda. Nombre en 22 sp, hasta 2 líneas.
- Relleno = programa de más de 6 h: sin barra y sin tiempo restante.

## Review Focus
- Un canal sin guía muestra «Sin guía de programación» y no deja la ficha vacía.
- Un nombre de canal muy largo no empuja la vista previa fuera de la ficha.
- Con la vista previa en video encendida, el video entra en el recuadro de 190 dp sin deformarse.

### Task 1: `LiveTv.isFiller` + ficha compacta
- [ ] Test `LiveTvFillerTest`:
  - un programa de 7 h → `isFiller == true`;
  - uno de 2 h → `false`;
  - uno de exactamente 6 h → `false`.
- [ ] Run: falla la compilación.
- [ ] Implementar `fun isFiller(p: Program): Boolean = p.stop - p.start > 6 * 3_600_000L`.
- [ ] Rehacer `ChannelHeader`:
  - fila con la vista previa (190×107) a la izquierda y la información a la derecha;
  - la altura que se le pasa baja de 172 a 110 dp.
- [ ] Run: la suite completa pasa. `assembleRelease` compila.
- [ ] Instalar en el onn: la ficha se ve compacta y aparecen 5 canales o más.
- [ ] Commit.
