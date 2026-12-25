# Perfiles compartidos entre equipos

Estado: el dueño pidió hacerlo con las tres formas de conectar, a elección de cada persona (25/12/2026).

## Para qué
Cada persona tiene su perfil y sigue viendo lo suyo en cualquier TV o en el celular, desde el mismo minuto.
Flux ya tiene perfiles (nombre, color, infantil), pero cada equipo guarda los suyos.

## Cómo se usa
1. Ajustes → Perfiles → «Compartir entre mis equipos». Cada persona elige una de tres formas:
   - **Código:** el primer equipo muestra 8 letras y números; en el otro se escriben una vez. Vence a los 10 minutos.
   - **Google:** la TV muestra un código corto y un QR; se aprueba desde el celular. No se escribe la clave en la TV.
   - **Correo y clave:** se crea la cuenta o se entra; incluye «Olvidé mi clave».
2. Quien partió con código puede agregar Google o correo después, para recuperar todo si pierde sus equipos.
3. Al abrir Flux, «¿Quién está viendo?» muestra los mismos perfiles en todos.
4. «Dejar de compartir» desconecta ese equipo; lo que ya tenía guardado queda en él.

Si los dos equipos ya tenían perfiles: el Principal se junta con el Principal y los de igual nombre se juntan;
los demás se suman. No se borra nada al conectar.

## Qué se comparte, por perfil
Nombre, color, infantil, avance de películas y episodios, vistos, próximo episodio, favoritos y canales recientes.

## Qué no se comparte
- (Cambio pedido el 25-12: «como Netflix».) Las listas sí van en la cuenta, con dirección, usuario, clave o MAC, en `homes/{h}/lists`, junto con ajustes personales y el PIN revuelto en `homes/{h}/config/app`; solo los leen los equipos de la casa. En avances, favoritos y recientes siguen sin ir direcciones ni claves.
- Pantalla de entrada en equipos sin listas: Google, correo, código o usar sin cuenta. Una lista solo se quita de la cuenta si alguien la elimina a mano.
- El PIN, los ajustes del equipo y las grabaciones.

El otro equipo necesita la misma lista. Si no la tiene, ese título no sale en su «Sigue viendo».
Para reconocer que es la misma lista se sube una huella (SHA-256 de tipo, servidor y usuario, mezclados con el
identificador secreto del hogar), que no permite leer esos datos.

## Formas consideradas
Una sola forma o las tres. Se eligió las tres: todas terminan en el mismo «hogar», así que la sincronización se hace una vez.
- **Código:** lo más rápido con el control. Sin cuenta agregada, si se pierden todos los equipos se pierde lo compartido.
- **Google:** se recupera siempre. Se usa el acceso para televisores (aprobar en el celular), que no necesita los
  servicios de Google en la TV.
- **Correo y clave:** se recupera siempre y sirve en cualquier equipo; es lo más incómodo de escribir.

## Cómo se hace
- Proyecto Firebase nuevo en la cuenta personal del dueño, plan gratis: Firestore y acceso anónimo, con Google y con correo.
- Conexión por REST con OkHttp, que la app ya usa: no suma librerías de Firebase, que pesarían en las TVs lentas.
- La identificación del proyecto va en un archivo fuera del repositorio público y entra al compilar.
- Datos: `homes/{hogar}/members/{equipo}`, `homes/{hogar}/profiles/{perfil}` y, bajo cada perfil, `progress`, `favorites`
  y `recents`. `pairs/{código}` guarda el hogar y el vencimiento.
- `accounts/{cuenta}` dice cuál es el hogar de quien entra con Google o correo. Solo esa cuenta lo lee.
- La clave nunca se guarda en el equipo ni en los registros; se guarda solo el permiso de Firebase, cifrado.
- Reglas: solo los miembros leen y escriben su hogar. Un equipo se agrega a sí mismo solo con un código vigente de ese
  hogar. Los códigos los crea un miembro y no se pueden listar.
- Se guarda en el equipo primero, como hoy. Se sube al pausar, al salir y cada 2 minutos viendo; se baja al abrir la
  app, al elegir perfil y al volver al Inicio.
- Sin internet queda en una cola y se sube después. Si dos equipos cambiaron lo mismo, gana lo más reciente.
  Lo borrado se marca como borrado, para que otro equipo no lo devuelva.
- Los números internos de lista y de perfil cambian en cada equipo: se traducen al subir y al bajar, también en la
  lista maestra (`12~345`).

## Casos que hay que probar
- Reloj de la TV mal puesto: no puede ganar siempre (se usa la hora del servidor).
- Código vencido, mal escrito o usado sin internet: mensaje claro y nada cambia.
- Perfil borrado en un equipo mientras otro lo está usando: pasa al Principal sin cerrar la app.
- Perfil infantil: sigue siendo infantil en todos los equipos.
- Mismo perfil viendo dos cosas a la vez en dos TVs: no se pisan.
- Actualizar desde la 0.31 sin conectar nada: todo sigue igual.
- Entrar con una cuenta que ya tiene hogar desde un equipo que ya estaba en otro: se pregunta antes de juntar.
- Google cancelado o sin aprobar, y clave equivocada: mensaje claro y nada cambia.
- Las reglas rechazan a un equipo que no es miembro.

## Fuera de esta etapa
Pasar las listas por la nube, y aviso de episodio nuevo.

## Dos apps (25/12/2026)
El dueño decidió que las cuentas vayan en una app aparte, solo para quien él invite, y mejorar las dos a la vez.

- Un solo código, dos ediciones en `app/build.gradle.kts`: `publica` (Flux Reproductor, sin cuentas ni claves) y `familia` (Flux Familia, `com.danilo.fluxfamilia`).
  Conviven en la misma TV: enlaces, nombre en la red y puertos distintos.
- Compilar: `./gradlew testPublicaDebugUnitTest testFamiliaDebugUnitTest assemblePublicaRelease assembleFamiliaRelease`.
- Invitados: colección `invited/{correo}`; lo exigen las reglas. Cada hogar guarda el correo de quien lo creó y se cierra, con todos
  sus equipos, si ese correo deja de estar invitado. El correo tiene que estar comprobado (con clave se manda un enlace).
- Quien tiene `admin: true` invita y quita desde Ajustes → Perfiles → Mi familia. Ese permiso solo se da en la consola de Firebase.
- Publicar la familiar: publicación fija con etiqueta `familia`, archivo `Flux-Familia.apk` y título «Flux Familia 0.N».
  Siempre con `--latest=false`: si quedara como la última, Flux Reproductor dejaría de encontrar sus actualizaciones.
