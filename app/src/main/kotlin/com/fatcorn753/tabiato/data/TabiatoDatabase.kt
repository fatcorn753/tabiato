package com.fatcorn753.tabiato.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [VisitedCellEntity::class, TrackPointEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TabiatoDatabase : RoomDatabase() {

    abstract fun visitDao(): VisitDao

    companion object {
        @Volatile
        private var instance: TabiatoDatabase? = null

        fun get(context: Context): TabiatoDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    TabiatoDatabase::class.java,
                    "tabiato.db",
                ).build().also { instance = it }
            }
    }
}
