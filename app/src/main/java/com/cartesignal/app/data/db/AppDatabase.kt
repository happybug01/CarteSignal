package com.cartesignal.app.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SessionEntity::class,
        SampleEntity::class,
        WifiScanEntity::class,
        BtScanEntity::class,
        OfflineMapEntity::class,
        TransportEventEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun sessionDao(): SessionDao
    abstract fun sampleDao(): SampleDao
    abstract fun wifiDao(): WifiDao
    abstract fun btDao(): BtDao
    abstract fun offlineMapDao(): OfflineMapDao
    abstract fun transportEventDao(): TransportEventDao

    companion object {
        const val SCHEMA_VERSION = 4
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN mode TEXT NOT NULL DEFAULT 'GPS'")
                db.execSQL("ALTER TABLE sessions ADD COLUMN transportLineId TEXT")
                db.execSQL("ALTER TABLE sessions ADD COLUMN transportLineName TEXT")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS transport_events (" +
                        "id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "sessionId INTEGER NOT NULL, " +
                        "timestamp INTEGER NOT NULL, " +
                        "stationIndex INTEGER NOT NULL, " +
                        "stationName TEXT NOT NULL, " +
                        "lat REAL NOT NULL, " +
                        "lon REAL NOT NULL, " +
                        "kind TEXT NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transport_events_sessionId ON transport_events(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_transport_events_timestamp ON transport_events(timestamp)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN operatorFilter TEXT")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE sessions ADD COLUMN measuredDistanceMeters REAL NOT NULL DEFAULT 0")
            }
        }

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun get(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            Room.databaseBuilder(
                context.applicationContext,
                AppDatabase::class.java,
                "cartesignal.db"
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .build()
                .also { INSTANCE = it }
        }
    }
}
