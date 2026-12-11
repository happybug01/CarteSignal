package com.cartesignal.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        SessionEntity::class,
        SampleEntity::class,
        WifiScanEntity::class,
        BtScanEntity::class,
        OfflineMapEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun sampleDao(): SampleDao
    abstract fun wifiDao(): WifiDao
    abstract fun btDao(): BtDao
    abstract fun offlineMapDao(): OfflineMapDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "cartesignal.db"
            ).build().also { INSTANCE = it }
        }
    }
}
