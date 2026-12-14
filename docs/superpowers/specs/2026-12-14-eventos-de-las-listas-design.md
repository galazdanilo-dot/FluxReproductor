# Leer mejor los eventos de las listas (diseño corto)

**Para qué:** que los partidos que las listas publican como "canales de evento" salgan en Deportes e Inicio con su hora correcta y un título limpio, aunque ESPN, 365Scores o la página no los conozcan.

**Hoy:** Flux toma la hora del nombre solo si trae fecha y hora juntas en formato día/mes con reloj de 24 h. Cuando el nombre trae solo la hora, el partido sale únicamente si alguna fuente ya lo conoce (se empareja por equipos, sin hora). El reloj de 12 h y la zona horaria elegida para cada lista en Ajustes no se usan.

**Formatos reales vistos (14/12/2026, onn, 9 listas):**
- `8:00 a. m. || PSV vs. Telstar` / `3:40 p. m. || Crystal Palace vs. Manchester United` (Xdplayer, Danilo)
- `12/13 Soccer 7:30am Bochum vs Heidenheim = FOX SPORTS 2 ARGENTINA` (Latinostream; mes/día, hora del Este de EE.UU.)
- `12/13 04:00 PM | LIDOM | Gigantes del Cibao @ Estrellas Orientales [EN]` (Zonacero)
- `EPL 09ⓧ: Crystal Palace vs. Manchester United | Sunday, 13 December 2026 19:00` (Xdplayer; hora de Londres)
- `ARGENTINA VS URUGUAY | 20:00 CL`, `12:00 76ers vs Bucks P` (Redworld)
- `EVENTO E$PN 2  9:00 Internazionale vs Torino`, `12:00 º Boston Bruins Vs Carolina Hurricanes º NHL º ENG•HD º`, `(01) ⏰ 21:00 • Atlanta Hawks x Los Angeles Lakers •` (Daleplay)
- `06:15 ◘ PSV vs. Telstar ◘ Eredivisie ◘` (Tvstreamind)
- `08:00 SERIE A Inter vs Torino`, `08:30 Holanda - Eredivisie de Países Bajos - 2026/2027 FC Groningen vs Feyenoord` (1tvstreamind)
- Ya se leían: `13/12 18:00 CDMX. LMP. Mayos de Navojoa @ Venados de Mazatlán`, `05/12 - 18:00 - Palestino vs Everton`

**Diseño (aprobado por el usuario):**
1. **Hora:** reloj de 24 h y de 12 h (`am`, `pm`, `a. m.`, `p. m.`, `AM`, `PM`); hora sola o con fecha. Las fechas pueden venir como día/mes, mes/día o con el formato largo en inglés (`Sunday, 13 December 2026 19:00`).
2. **Hora sola:** se toma el día más cercano a ahora (ayer, hoy o mañana). Solo cuenta si el título tiene forma de partido (`vs`, `v`, `x` o `@`), para no confundir programas como «Inicio 20:00HRS - La Granja VIP».
3. **Zona horaria**, en este orden:
   - la que diga el nombre (ET, CDMX, CL, …);
   - la que el usuario eligió para esa lista en Ajustes («Hora escrita en los nombres»);
   - la propia del formato: mes/día con am/pm → Este de EE.UU.; fecha larga en inglés → Londres;
   - la hora de la app.
4. **Título limpio:**
   - De lo que queda a cada lado de la hora, se usa el lado que tiene el partido.
   - Se cortan los tramos separados por `||`, `|`, `º`, `◘`, `•`, `·`, `=` y se deja el tramo del partido.
   - Se quitan las etiquetas como `[EN]`, `(HD)`, `ⓧ`, una letra suelta al final, la temporada `2026/2027` y el deporte en inglés al comienzo («Soccer»).
   - Se quita la competición en mayúsculas al comienzo («SERIE A Inter vs Torino» → «Inter vs Torino»), salvo cuando todo el título va en mayúsculas.
5. **Deportes:** la fila de partidos sin ficha de ESPN pasa a llamarse «De tus listas».

**Enfoques considerados:**
- Lector nuevo y aparte (`EventName`), probado con los nombres reales. **Elegido**: se prueba sin Android y los formatos nuevos no ensucian `Agenda`.
- Estirar la expresión `dateTimeRx` de `Agenda`. Descartado: ya es difícil de leer y no cubre la hora sola ni la fecha larga.

**Fuera de alcance:** adivinar la zona horaria de una lista que no la dice (por ejemplo «EVENTO E$PN 11:30 Coventry vs Aston Villa», que viene en hora de Colombia). Para esos casos ya existe el ajuste por lista.

## Agregado tras probar en la Mi Box (14/12/2026)

**Horario aprendido por categoría.** Flux compara la hora del nombre con la hora real de los mismos partidos (ESPN, 365Scores, la página) y aprende el horario de cada categoría de cada lista (`EventShift`).
- Se hace por categoría porque una misma lista puede mezclar horarios. Daleplay pone el fútbol en hora de Colombia (+2) y la NBA en la de Chile (0).
- La corrección cambia solo cuando al menos 3 partidos coinciden y son mayoría. Se redondea a horas enteras.
- No se aplica si el usuario eligió la zona de la lista en Ajustes ni a los nombres que dicen su zona.

**Eventos viejos con hora sola.** Flux recuerda desde cuándo existe cada uno (`EventSeen`).
- En Inicio y Deportes solo cuentan los que aparecieron después de empezar a llevar la cuenta y hace menos de 20 h.
- Así un canal viejo como «COLOMBIA VS CHILE | 21:00 CL» ya no sale como partido de hoy.
- La búsqueda de canales para un partido que ESPN sí conoce no usa este filtro.

**Android.** La expresión `[:h]` hacía cerrarse Flux en Android: ICU lee `[:` como el comienzo de una propiedad Unicode. Se cambió por `[h:]`.
