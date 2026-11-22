# Etapa 5: Ajustes (diseño corto)

Parte de `2026-11-22-fluxiptv2-design.md`. Danilo aprobó la propuesta en la conversación ("Yes, build it").

## Pantalla
- **TV:** panel redondeado a la izquierda con las secciones (al recorrerlas cambia el contenido). A la derecha, grupos con título en MAYÚSCULAS chicas y gris, filas sobre una superficie redondeada y una nota gris al pie.
  - Sí/No: OK cambia entre «Activado» y «Desactivado».
  - Varias opciones: la fila muestra el valor en gris con ›; OK abre una lista corta con ✓ en la actual. Atrás vuelve.
  - Textos (claves de TMDB y OpenSubtitles, User-Agent): la fila abre un cuadro con el campo. En la tele, el teclado no se abre solo.
  - La fila enfocada se pinta blanca con texto oscuro.
- **Celular:** primero la lista de secciones (como Ajustes de iOS). Al tocar una se abre a pantalla completa con «‹ Ajustes» para volver.

## Secciones y qué va en cada una
- **Perfiles:** perfiles y control parental (PIN, ocultar contenido de adultos).
- **Listas:** la lista en uso y sus acciones; canales que fallan y ocultos; ordenar favoritos; borrar recientes; mis listas, agregar, plugins; cada cuánto se actualiza.
- **Guía de TV:** actualizar la guía; corregir su hora; hora escrita en los nombres; cada cuánto se actualiza; hora de Chile o la del equipo.
- **Inicio:** las filas (como estaban) y qué mostrar al abrir la app.
- **TV en directo:** vista previa, formato, cambio rápido, respaldo automático, cambiar formato si se corta, retraso del vivo, volver al vivo, pausar TV en vivo.
- **Deportes:** «Mis equipos y ligas ›» abre Gestionar.
- **Reproductor:** buffer, AFR, volumen parejo, subtítulos y clave de OpenSubtitles, clave de TMDB, User-Agent, DNS, diagnóstico.
- **Grabaciones:** ver las grabaciones.
- **Rendimiento y almacenamiento:** modo liviano; espacio de la caché de imágenes y «Vaciar caché de imágenes».
- **Información:** versión, control remoto desde el celular, pasar a otro equipo, informe de errores, botones del control.

## Decisiones mías (revisar)
- Se quita «Tema de color»: Flux 2 siempre usa su aspecto azul.
- La clave de TMDB va en Reproductor (Biblioteca habría tenido una sola fila); la sección de caché se llama «Rendimiento y almacenamiento».
- En el celular, las opciones se abren en un cuadro abajo de la pantalla con ✓ (no una hoja que se arrastra).
