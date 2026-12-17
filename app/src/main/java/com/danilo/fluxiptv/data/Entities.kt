package com.danilo.fluxiptv.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

object Kind {
    const val LIVE = "live"
    const val MOVIE = "movie"
    const val SERIES = "series"
    /** Episodio de una serie armada desde una lista M3U (categoryId = id de su serie; ext = "temporada:episodio") */
    const val EPISODE = "episode"
}

object PlaylistType {
    const val XTREAM = "xtream"
    const val M3U = "m3u"
    /** Lista maestra: junta varias listas. url = "master:1,3,5" (ids de las listas miembro) */
    const val MASTER = "master"
    /** Portal Stalker/Ministra: url = dirección del portal, username = MAC. Solo TV en vivo. */
    const val STALKER = "stalker"
}

/** Ids de las listas que forman una lista maestra */
fun Playlist.masterMembers(): List<Long> =
    if (type != PlaylistType.MASTER) emptyList()
    else url.removePrefix("master:").split(',').mapNotNull { it.trim().toLongOrNull() }

/** "12~345" -> (12, "345"): de qué lista viene un canal copiado en la lista maestra */
fun splitMasterId(id: String): Pair<Long, String>? {
    val i = id.indexOf('~')
    if (i <= 0) return null
    val pid = id.substring(0, i).toLongOrNull() ?: return null
    return pid to id.substring(i + 1)
}

/** Categorías virtuales que no existen en el servidor */
object VirtualCat {
    const val ALL = "__all__"
    const val FAV = "__fav__"
    const val RECENT = "__recent__"
}

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val type: String,
    /** Xtream: servidor (http://host:puerto). M3U: URL de la lista. */
    val url: String,
    val username: String = "",
    val password: String = "",
    /** Opcional. En Xtream si queda vacío se usa xmltv.php del servidor. */
    val epgUrl: String = "",
    val userAgent: String = "",
    val lastUpdated: Long = 0,
    val lastEpgUpdated: Long = 0,
)

@Entity(
    tableName = "categories",
    primaryKeys = ["playlistId", "kind", "categoryId"],
)
data class Category(
    val playlistId: Long,
    val kind: String,
    val categoryId: String,
    val name: String,
    val sortOrder: Int,
    val gen: Long,
)

/** Canal en vivo, película o serie (según kind). */
@Entity(
    tableName = "streams",
    primaryKeys = ["playlistId", "kind", "streamId"],
    indices = [
        Index(value = ["playlistId", "kind", "categoryId", "sortOrder"]),
        Index(value = ["playlistId", "kind", "num"]),
        Index(value = ["playlistId", "gen"]),
        // la agenda une cada programa de la guía con su canal por el id de guía
        Index(value = ["playlistId", "kind", "epgId"]),
    ],
)
data class Stream(
    val playlistId: Long,
    val kind: String,
    val streamId: String,
    val name: String,
    val logo: String?,
    val categoryId: String,
    /** URL directa (M3U). En Xtream es null y se arma al reproducir. */
    val url: String?,
    /** id de EPG en minúsculas */
    val epgId: String?,
    val num: Int,
    val sortOrder: Int,
    /** extensión del contenedor (VOD Xtream) */
    val ext: String?,
    val plot: String?,
    val rating: String?,
    val userAgent: String?,
    val gen: Long,
    /** días de catch-up (TV archivo) del canal; 0 = no tiene */
    @ColumnInfo(defaultValue = "0") val archiveDays: Int = 0,
    /** géneros que informa el panel ("Drama, Crimen"), para las filas automáticas por género */
    val genre: String? = null,
    /** cuándo se agregó al panel (segundos; en series, el último episodio nuevo). 0 = no se sabe */
    @ColumnInfo(defaultValue = "0") val added: Long = 0,
)

@Entity(tableName = "favorites", primaryKeys = ["profileId", "playlistId", "kind", "streamId"])
data class Favorite(
    val playlistId: Long,
    val kind: String,
    val streamId: String,
    val addedAt: Long,
    /** perfil dueño del favorito (0 = perfil principal) */
    @ColumnInfo(defaultValue = "0") val profileId: Long = 0,
)

@Entity(
    tableName = "programs",
    indices = [
        Index(value = ["playlistId", "channelEpgId", "start"]),
        Index(value = ["playlistId", "stop"]),
        // la agenda busca por hora de inicio en un día (con "stop" recorría toda la semana)
        Index(value = ["playlistId", "start"]),
    ],
)
data class Program(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val playlistId: Long,
    val channelEpgId: String,
    val start: Long,
    val stop: Long,
    val title: String,
    val desc: String?,
    val gen: Long,
)

/** Para "continuar viendo" en películas y episodios */
@Entity(tableName = "progress", primaryKeys = ["playlistId", "key"])
data class WatchProgress(
    val playlistId: Long,
    val key: String,
    val title: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
)
