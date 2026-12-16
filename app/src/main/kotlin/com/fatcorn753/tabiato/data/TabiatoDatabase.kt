package com.fatcorn753.tabiato.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [VisitedCellEntity::class, TrackPointEntity::class, PhotoPinEntity::class],
    version = 2,
    exportSchema = true,
)
abstract class TabiatoDatabase : RoomDatabase() {

    abstract fun visitDao(): VisitDao

    companion object {
        @Volatile
        private var instance: TabiatoDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `photo_pin` (
                        `content_uri` TEXT NOT NULL,
                        `latitude` REAL NOT NULL,
                        `longitude` REAL NOT NULL,
                        `cell_key` INTEGER NOT NULL,
                        `taken_at` INTEGER NOT NULL,
                        `display_name` TEXT NOT NULL,
                        PRIMARY KEY(`content_uri`)
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_pin_cell_key` ON `photo_pin` (`cell_key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_photo_pin_taken_at` ON `photo_pin` (`taken_at`)")
            }
        }

        fun get(context: Context): TabiatoDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TabiatoDatabase::class.java,
                    "tabiato.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}
