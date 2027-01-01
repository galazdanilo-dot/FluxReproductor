package com.danilo.fluxiptv.data

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY id")
    fun observeAll(): Flow<List<Playlist>>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: Long): Playlist?

    @Query("SELECT * FROM playlists ORDER BY id")
    suspend fun all(): List<Playlist>

    @Insert
    suspend fun insert(p: Playlist): Long

    @Upsert
    suspend fun upsert(p: Playlist)

    @Query("UPDATE playlists SET lastUpdated = :t WHERE id = :id")
    suspend fun setUpdated(id: Long, t: Long)

    @Query("UPDATE playlists SET lastEpgUpdated = :t WHERE id = :id")
    suspend fun setEpgUpdated(id: Long, t: Long)

    @Query("UPDATE playlists SET epgUrl = :epg WHERE id = :id AND epgUrl = ''")
    suspend fun setEpgUrlIfEmpty(id: Long, epg: String)

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface LibraryDao {
    // ---------- Categorías ----------
    @Query("SELECT * FROM categories WHERE playlistId = :p AND kind = :kind ORDER BY sortOrder")
    fun observeCategories(p: Long, kind: String): Flow<List<Category>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCategories(list: List<Category>)

    @Query("SELECT * FROM categories WHERE playlistId = :p AND kind = :kind ORDER BY sortOrder")
    suspend fun categoriesOf(p: Long, kind: String): List<Category>

    @Query("DELETE FROM categories WHERE playlistId = :p AND kind = :kind AND gen <> :gen")
    suspend fun deleteStaleCategories(p: Long, kind: String, gen: Long)

    // ---------- Streams ----------
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertStreams(list: List<Stream>)

    @Query("DELETE FROM streams WHERE playlistId = :p AND kind = :kind AND gen <> :gen")
    suspend fun deleteStaleStreams(p: Long, kind: String, gen: Long)

    // ---------- Lista maestra: copia categorías y canales de otra lista (con prefijo "id~") ----------
    @Query(
        "INSERT OR REPLACE INTO categories (playlistId, kind, categoryId, name, sortOrder, gen) " +
            "SELECT :dst, kind, :pfx || categoryId, :namePfx || name, sortOrder + :orderOffset, :gen FROM categories WHERE playlistId = :src"
    )
    suspend fun copyCategories(dst: Long, src: Long, pfx: String, namePfx: String, orderOffset: Int, gen: Long)

    @Query(
        "INSERT OR REPLACE INTO streams (playlistId, kind, streamId, name, logo, categoryId, url, epgId, num, sortOrder, ext, plot, rating, userAgent, gen, archiveDays) " +
            "SELECT :dst, kind, :pfx || streamId, name, logo, :pfx || categoryId, url, epgId, " +
            "CASE WHEN num > 0 THEN num + :numOffset ELSE num END, sortOrder, ext, plot, rating, userAgent, :gen, archiveDays " +
            "FROM streams WHERE playlistId = :src"
    )
    suspend fun copyStreams(dst: Long, src: Long, pfx: String, numOffset: Int, gen: Long)

    @Query("DELETE FROM categories WHERE playlistId = :p AND gen <> :gen")
    suspend fun deleteStaleCategoriesAll(p: Long, gen: Long)

    @Query("DELETE FROM streams WHERE playlistId = :p AND gen <> :gen")
    suspend fun deleteStaleStreamsAll(p: Long, gen: Long)

    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind AND categoryId = :cat ORDER BY sortOrder")
    fun observeByCategory(p: Long, kind: String, cat: String): Flow<List<Stream>>

    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind ORDER BY sortOrder")
    fun observeAllOfKind(p: Long, kind: String): Flow<List<Stream>>

    @Query(
        """SELECT s.* FROM streams s INNER JOIN favorites f
           ON f.playlistId = s.playlistId AND f.kind = s.kind AND f.streamId = s.streamId
           WHERE s.playlistId = :p AND s.kind = :kind AND f.profileId = :prof ORDER BY f.addedAt"""
    )
    fun observeFavorites(p: Long, kind: String, prof: Long): Flow<List<Stream>>

    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind AND categoryId = :cat ORDER BY sortOrder")
    suspend fun listByCategory(p: Long, kind: String, cat: String): List<Stream>

    /** Los últimos agregados al panel (por fecha; si el panel no la informa, por número de id) */
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind ORDER BY added DESC, CAST(streamId AS INTEGER) DESC LIMIT :n")
    suspend fun listNewest(p: Long, kind: String, n: Int): List<Stream>

    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind ORDER BY sortOrder")
    suspend fun listAllOfKind(p: Long, kind: String): List<Stream>

    @Query(
        """SELECT s.* FROM streams s INNER JOIN favorites f
           ON f.playlistId = s.playlistId AND f.kind = s.kind AND f.streamId = s.streamId
           WHERE s.playlistId = :p AND s.kind = :kind AND f.profileId = :prof ORDER BY f.addedAt"""
    )
    suspend fun listFavorites(p: Long, kind: String, prof: Long): List<Stream>

    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind AND streamId IN (:ids)")
    suspend fun listByIds(p: Long, kind: String, ids: List<String>): List<Stream>

    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind AND name = :name LIMIT 1")
    suspend fun byName(p: Long, kind: String, name: String): Stream?

    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = :kind AND streamId IN (:ids)")
    fun observeByIds(p: Long, kind: String, ids: List<String>): Flow<List<Stream>>

    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind != 'episode' AND name LIKE '%' || :q || '%' ORDER BY kind, sortOrder LIMIT 300")
    suspend fun search(p: Long, q: String): List<Stream>

    /** Películas y series de TODAS las listas (para elegir dónde ver un título) */
    @Query("SELECT * FROM streams WHERE kind IN ('movie', 'series') AND name LIKE '%' || :q || '%' ORDER BY kind, sortOrder LIMIT 600")
    suspend fun searchVodAll(q: String): List<Stream>

    @Query("SELECT DISTINCT epgId FROM streams WHERE playlistId = :p AND kind = 'live' AND epgId IS NOT NULL AND epgId <> ''")
    suspend fun epgIds(p: Long): List<String>

    /** Episodios de una serie armada desde una lista M3U */
    @Query("SELECT * FROM streams WHERE playlistId = :p AND kind = 'episode' AND categoryId = :seriesId ORDER BY sortOrder")
    suspend fun episodesOf(p: Long, seriesId: String): List<Stream>

    @Query("SELECT streamId, epgId AS name FROM streams WHERE playlistId = :p AND kind = 'live' AND epgId LIKE 'flux:%'")
    suspend fun lentIds(p: Long): List<StreamName>

    @Query("UPDATE streams SET epgId = :epg WHERE playlistId = :p AND kind = 'live' AND streamId = :id")
    suspend fun setEpgId(p: Long, id: String, epg: String)

    /** Cuántos hay en cada categoría (lo responde el índice, sin leer los canales) */
    @Query("SELECT categoryId, COUNT(*) AS n FROM streams WHERE playlistId = :p AND kind = :kind GROUP BY categoryId")
    fun observeCategoryCounts(p: Long, kind: String): Flow<List<CategoryCount>>

    @Query("SELECT categoryId FROM streams WHERE playlistId = :p AND kind = :kind AND streamId IN (:ids)")
    suspend fun categoryIdsOf(p: Long, kind: String, ids: List<String>): List<String>

    @Query("SELECT COUNT(*) FROM streams WHERE playlistId = :p")
    suspend fun countStreams(p: Long): Int

    /** Solo id, género y categoría (liviano: para armar las filas por género) */
    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT streamId, genre, categoryId FROM streams WHERE playlistId = :p AND kind = :kind AND genre IS NOT NULL AND genre != '' ORDER BY sortOrder")
    suspend fun genresOfKind(p: Long, kind: String): List<StreamGenre>

    /** Id, género, categoría y nota de todo un tipo (liviano: para "Para ti") */
    @Transaction
    @Query("SELECT streamId, genre, categoryId, rating FROM streams WHERE playlistId = :p AND kind = :kind")
    suspend fun liteOfKind(p: Long, kind: String): List<StreamLite>

    /** Solo id y nombre (liviano: para cruzar nombres con TMDB sin cargar sinopsis de 17 mil títulos) */
    // lectura grande: dentro de una transacción para que la actualización de la lista no cambie
    // las filas a mitad de camino (13/11, TCL: "Couldn't read row 1688 from CursorWindow" y la app se cerró)
    @Transaction
    @Query("SELECT streamId, name FROM streams WHERE playlistId = :p AND kind = :kind")
    suspend fun namesOfKind(p: Long, kind: String): List<StreamName>

    @Query("SELECT COUNT(*) FROM streams WHERE playlistId = :p AND kind = :kind AND categoryId = :cat")
    suspend fun countIn(p: Long, kind: String, cat: String): Int

    @Query("SELECT categoryId FROM categories WHERE playlistId = :p AND kind = :kind")
    suspend fun categoryIds(p: Long, kind: String): List<String>

    @Query("SELECT COUNT(*) FROM streams WHERE playlistId = :p AND kind = :kind")
    suspend fun countOfKind(p: Long, kind: String): Int

    @Query("DELETE FROM streams WHERE playlistId = :p")
    suspend fun deleteAllStreams(p: Long)

    @Query("DELETE FROM categories WHERE playlistId = :p")
    suspend fun deleteAllCategories(p: Long)

    // ---------- Favoritos ----------
    @Query("SELECT streamId FROM favorites WHERE playlistId = :p AND kind = :kind AND profileId = :prof")
    fun observeFavoriteIds(p: Long, kind: String, prof: Long): Flow<List<String>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addFavorite(f: Favorite)

    @Query("DELETE FROM favorites WHERE playlistId = :p AND kind = :kind AND streamId = :id AND profileId = :prof")
    suspend fun removeFavorite(p: Long, kind: String, id: String, prof: Long)

    @Query("SELECT COUNT(*) FROM favorites WHERE playlistId = :p AND kind = :kind AND streamId = :id AND profileId = :prof")
    suspend fun isFavorite(p: Long, kind: String, id: String, prof: Long): Int

    @Query("DELETE FROM favorites WHERE playlistId = :p")
    suspend fun deleteAllFavorites(p: Long)

    @Query("SELECT * FROM favorites WHERE profileId = :prof ORDER BY addedAt")
    suspend fun allFavorites(prof: Long): List<Favorite>

    /** Ids de todo lo de una lista (para reconocer lo que llega de otro equipo). Fuera del hilo principal */
    @Query("SELECT streamId FROM streams WHERE playlistId = :p")
    fun allIds(p: Long): List<String>

    @Query("SELECT * FROM favorites WHERE playlistId = :p AND profileId = :prof ORDER BY addedAt")
    suspend fun favoritesOf(p: Long, prof: Long = 0): List<Favorite>
}

/** Resultado de búsqueda en la guía: el programa + el canal donde se emite */
data class ProgramHit(
    @Embedded val program: Program,
    val sStreamId: String,
    val sName: String,
    val sLogo: String?,
    val sNum: Int,
    val sCategoryId: String,
    val sArchiveDays: Int,
)

@Dao
interface EpgDao {
    /** Busca programas por título (desde lo que está en emisión en adelante, y lo pasado de hoy) */
    @Query(
        """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = :p AND p.stop > :from AND p.title LIKE '%' || :q || '%'
           GROUP BY p.id ORDER BY p.start LIMIT 200"""
    )
    suspend fun search(p: Long, q: String, from: Long): List<ProgramHit>

    /** Candidatos para la agenda deportiva: "A vs B" / "A @ B" o palabras típicas de deportes */
    @Query(
        """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = :p AND p.start >= :from - 21600000 AND p.start < :to AND p.stop > :from AND (
                 p.title LIKE '% vs %' OR p.title LIKE '% vs. %' OR p.title LIKE '% v %' OR p.title LIKE '% x %'
              OR p.title LIKE '% @ %'
              OR p.title LIKE '%liga%' OR p.title LIKE '%copa%' OR p.title LIKE '%champions%' OR p.title LIKE '%premier%'
              OR p.title LIKE '%libertadores%' OR p.title LIKE '%sudamericana%' OR p.title LIKE '%laliga%'
              OR p.title LIKE '%serie a%' OR p.title LIKE '%bundesliga%' OR p.title LIKE '%primera divisi%'
              OR p.title LIKE '%fútbol%' OR p.title LIKE '%futbol%' OR p.title LIKE '%nba%' OR p.title LIKE '%nfl%'
              OR p.title LIKE '%mlb%' OR p.title LIKE '%f1%' OR p.title LIKE '%fórmula%' OR p.title LIKE '%formula 1%'
              OR p.title LIKE '%ufc%' OR p.title LIKE '%boxeo%' OR p.title LIKE '%tenis%' OR p.title LIKE '%atp%'
              OR p.title LIKE '%wta%' OR p.title LIKE '%rugby%' OR p.title LIKE '%motogp%')
           GROUP BY p.id ORDER BY p.start LIMIT 4000"""
    )
    suspend fun sportsCandidates(p: Long, from: Long, to: Long): List<ProgramHit>

    /**
     * "A - B" en los canales de deportes indicados (en el resto ese formato es de cualquier programa).
     * Va aparte y por id de guía: mezclarlo con el nombre del canal en la consulta de arriba hacía
     * que SQLite recorriera toda la guía por cada canal (minutos en la TV).
     */
    @Query(
        """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = :p AND p.channelEpgId IN (:epgIds) AND p.stop > :from AND p.start < :to
             AND p.title LIKE '% - %'
           GROUP BY p.id ORDER BY p.start LIMIT 2000"""
    )
    suspend fun dashCandidates(p: Long, epgIds: List<String>, from: Long, to: Long): List<ProgramHit>

    /** Programas cuyo título calza con [pattern] (LIKE), para buscar los partidos de "Mi equipo" en toda la semana */
    @Query(
        """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = :p AND p.start >= :from - 21600000 AND p.start < :to AND p.stop > :from AND p.title LIKE :pattern
           GROUP BY p.id ORDER BY p.start LIMIT 500"""
    )
    suspend fun titleLike(p: Long, from: Long, to: Long, pattern: String): List<ProgramHit>

    /** Guía de muchos equipos a la vez (ver MatchChannels.guideQuery) */
    @RawQuery
    suspend fun hitsRaw(q: androidx.sqlite.db.SupportSQLiteQuery): List<ProgramHit>

    @Insert
    suspend fun insertPrograms(list: List<Program>)

    @Query("DELETE FROM programs WHERE playlistId = :p AND gen <> :gen")
    suspend fun deleteStale(p: Long, gen: Long)

    /** Lista maestra: copia la guía de una lista miembro */
    @Query(
        "INSERT INTO programs (playlistId, channelEpgId, start, stop, title, `desc`, gen) " +
            "SELECT :dst, channelEpgId, start, stop, title, `desc`, :gen FROM programs WHERE playlistId = :src"
    )
    suspend fun copyPrograms(dst: Long, src: Long, gen: Long)

    // «+stop»: sin el signo SQLite elegía el índice por hora y recorría la guía entera de la lista por cada canal
    // (26/12/2026, Mi Box: 100 ms por canal, minutos en total)
    /** Guía prestada: los programas de un canal de otra lista, con el id de guía de este canal */
    @Query(
        "INSERT INTO programs (playlistId, channelEpgId, start, stop, title, `desc`, gen) " +
            "SELECT :dst, :dstEpg, start, stop, title, `desc`, :gen FROM programs WHERE playlistId = :src AND channelEpgId = :srcEpg AND +stop > :from"
    )
    suspend fun copyChannel(dst: Long, dstEpg: String, src: Long, srcEpg: String, gen: Long, from: Long)

    /** Ids de guía que tienen programas en la lista más allá de [until] (si se acaban antes, hay que volver a prestarles).
     *  Los de relleno no cuentan: ESPN tomaba guías que decían «To Be Announced» o «ESPN Colombia» todo el día (26/12/2026). */
    @Query(
        "SELECT channelEpgId FROM programs WHERE playlistId = :p AND stop > :now AND LOWER(TRIM(title)) NOT IN " +
            "('to be announced', 'tba', 'sin información', 'sin informacion', 'no information', 'no information available', 'no data', 'programa', 'programación', '') " +
            "GROUP BY channelEpgId HAVING MAX(stop) > :until AND COUNT(DISTINCT title) > 1"
    )
    suspend fun channelsWithPrograms(p: Long, now: Long, until: Long): List<String>

    /**
     * Guía recién bajada: se borra lo anterior, menos lo que falta por dar de los canales que esta guía no trae (la
     * prestada por otra lista: antes esos canales quedaban «Sin guía» hasta el próximo préstamo).
     */
    @Query(
        "DELETE FROM programs WHERE playlistId = :p AND gen <> :gen AND (stop < :now OR channelEpgId IN " +
            "(SELECT DISTINCT channelEpgId FROM programs WHERE playlistId = :p AND gen = :gen))"
    )
    suspend fun deleteReplaced(p: Long, gen: Long, now: Long)

    @Query("DELETE FROM programs WHERE playlistId = :p AND channelEpgId = :epg AND gen <> :gen")
    suspend fun deleteChannel(p: Long, epg: String, gen: Long)

    @Query("DELETE FROM programs WHERE playlistId = :p")
    suspend fun deleteAll(p: Long)

    @Query("DELETE FROM programs WHERE stop < :before")
    suspend fun deleteOld(before: Long)

    /** Todo lo que se está emitiendo ahora en la lista (pocas miles de filas) */
    @Query("SELECT * FROM programs WHERE playlistId = :p AND start <= :now AND stop > :now")
    suspend fun nowPlaying(p: Long, now: Long): List<Program>

    @Query("SELECT * FROM programs WHERE playlistId = :p AND channelEpgId = :epg AND +stop > :from ORDER BY start LIMIT :limit")
    suspend fun upcoming(p: Long, epg: String, from: Long, limit: Int): List<Program>

    @Query("SELECT COUNT(*) FROM programs WHERE playlistId = :p")
    suspend fun count(p: Long): Int
}

@Dao
interface ProgressDao {
    @Upsert
    suspend fun save(p: WatchProgress)

    @Query("SELECT * FROM progress")
    suspend fun everything(): List<WatchProgress>

    @Query("SELECT * FROM progress")
    fun observeAll(): Flow<List<WatchProgress>>

    @Query("SELECT * FROM progress WHERE playlistId = :p AND `key` = :key")
    suspend fun get(p: Long, key: String): WatchProgress?

    @Query("DELETE FROM progress WHERE playlistId = :p AND `key` = :key")
    suspend fun delete(p: Long, key: String)

    @Query("SELECT `key` FROM progress WHERE playlistId = :p")
    fun observeKeys(p: Long): Flow<List<String>>

    /** Avance de todo lo empezado o visto (para las barras y la marca "Visto") */
    @Query("SELECT `key`, positionMs, durationMs FROM progress WHERE playlistId = :p")
    fun observeFractions(p: Long): Flow<List<KeyPos>>

    @Query("DELETE FROM progress WHERE playlistId = :p")
    suspend fun deleteAll(p: Long)
}

/** Avance de un título (consulta liviana) */
data class KeyPos(val key: String, val positionMs: Long, val durationMs: Long)

data class CategoryCount(val categoryId: String, val n: Int)

/** id y nombre de un título (consulta liviana) */
data class StreamName(val streamId: String, val name: String)

/** id, género y categoría de un título (consulta liviana) */
data class StreamGenre(val streamId: String, val genre: String?, val categoryId: String)
