# Más canales por partido (diseño corto)

## Para qué
Que cada partido o evento muestre más canales para elegir, así hay respaldo cuando uno se corta.

## Hoy
- `WebAgenda.all()` junta futbolenvivochile.com con FotMob, pero solo FotMob de **Chile** (`country=CL`).
- `MainViewModel.webHits()` busca cada canal en la lista por nombre (`WebChannel.key`).
  - Si hay canal de Chile, descarta los de otros países.
  - Deja **3** versiones por canal y por lista.
- La ventana del partido (`AgendaScreen`) muestra 4 canales por lista (si hay varias listas) o 10 (si hay una).
- Medido hoy en FotMob: 297 partidos distintos entre CL, AR, BR, MX, US y ES; **146 no tienen canal en Chile**. Para un mismo partido, los canales cambian por país (Vélez–Independiente: CL ESPN 2, AR TNT Sports Premium, BR ESPN 4).

## Caminos considerados
- **A, sin IA:** sacar topes y mostrar también los canales de otros países. Rápido, no inventa nada. Puede mostrar un canal extranjero que a esa hora pasa otra cosa.
- **B, FotMob por país:** saber qué canal lo pasa en cada país, así lo extranjero es confiable.
- **C, IA (Gemini):** emparejar nombres raros. Se deja para después.
- **Elegido por el usuario: A + B.**

## Diseño
1. **FotMob de varios países:** CL, AR, BR, MX, US y ES.
   - Seis pedidos cada 3 h, de ~60 KB cada uno. Se guardan como hoy.
   - Si un país falla, queda lo último guardado de ese país.
2. **Canales con país:** cada partido guarda, además de sus canales de Chile, los de cada país.
   - Ejemplo: `abroad = {AR: [TNT Sports Premium], BR: [ESPN 4]}`.
   - El mismo partido de varios países se junta en uno: mismos equipos, a ±30 min, como `merge` hoy.
   - Un partido sin canal en Chile entra igual, solo con sus canales de afuera.
3. **Búsqueda en la lista:**
   - Chile, como hoy, pero sin el tope de 3 (todas las versiones, la mejor primero).
   - Otros países: solo canales cuyo nombre o categoría diga **ese** país. El ESPN de Argentina no se confunde con el de Chile, y el ESPN 4 de Brasil no se confunde con el ESPN 4 chileno.
   - En el detalle sale de dónde viene: «según FotMob (Argentina)».
4. **Guías de las listas:** se siguen sumando los canales cuya guía muestra el partido. Revisar que ya pasa y que no se cortan.
5. **Pantalla del partido:**
   - Primero Chile, después «Otros países».
   - Se suben los topes: 10 canales por lista si hay varias listas, 20 si hay una.

## Queda al implementador
- Nombres de país en las listas (AR/ARG/ARGENTINA, BR/BRA/BRASIL, MX/MEX, US/USA, ES/ESP/ESPAÑA). Se reconoce el país por el nombre del canal o por su categoría.
- Los canales globales (DAZN, Disney+ Premium, Fanatiz) sin país en el nombre se tratan como hoy.

## No se hace
- No se usa IA.
- No se inventan canales: todo canal sale de una fuente (página, FotMob o la guía).
