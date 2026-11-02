package com.danilo.fluxiptv.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [Playlist::class, Category::class, Stream::class, Favorite::class, Program::class, WatchProgress::class],
    version = 3,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun playlists(): PlaylistDao
    abstract fun library(): LibraryDao
    abstract fun epg(): EpgDao
    abstract fun progress(): ProgressDao

    companion object {
        /** v3: favoritos por perfil (los existentes quedan en el perfil principal) */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `favorites_new` (`playlistId` INTEGER NOT NULL, `kind` TEXT NOT NULL, " +
                        "`streamId` TEXT NOT NULL, `addedAt` INTEGER NOT NULL, `profileId` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`profileId`, `playlistId`, `kind`, `streamId`))"
                )
                db.execSQL(
                    "INSERT OR REPLACE INTO `favorites_new` (`playlistId`, `kind`, `streamId`, `addedAt`, `profileId`) " +
                        "SELECT `playlistId`, `kind`, `streamId`, `addedAt`, 0 FROM `favorites`"
                )
                db.execSQL("DROP TABLE `favorites`")
                db.execSQL("ALTER TABLE `favorites_new` RENAME TO `favorites`")
            }
        }

        /** v2: columna de catch-up (se conservan listas, favoritos y progreso) */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE streams ADD COLUMN archiveDays INTEGER NOT NULL DEFAULT 0")
            }
        }

        fun build(ctx: Context): AppDatabase =
            Room.databaseBuilder(ctx, AppDatabase::class.java, "flux.db")
                .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .fallbackToDestructiveMigration()
                .build()
    }
}
