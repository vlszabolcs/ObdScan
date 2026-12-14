package dev.obdscan.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/** One "Read codes" press. Code lists are stored comma-separated to keep the schema simple. */
@Entity
data class DtcLog(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestamp: Long,
    val vin: String?,
    val stored: String,
    val pending: String,
    val permanent: String,
    val milOn: Boolean,
    val freezeFrameDtc: String?,
    val cleared: Boolean = false,
)

@Entity
data class Trip(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    val endedAt: Long? = null,
    val vin: String?,
    val pids: String,
    val sampleCount: Int = 0,
    /** Number of GNSS fixes saved with the trip (0 = recorded without GPS). */
    @ColumnInfo(defaultValue = "0") val locationCount: Int = 0,
    /** Distance driven according to GPS, metres. */
    val distanceM: Double? = null,
)

/** One GNSS fix during a trip. Optional fields are null when the receiver didn't report them. */
@Entity(indices = [Index("tripId")])
data class TripLocation(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val t: Long,
    val lat: Double,
    val lon: Double,
    /** Metres above the WGS84 ellipsoid. */
    val altitude: Double? = null,
    /** m/s */
    val speed: Float? = null,
    /** Degrees, 0 = north. */
    val bearing: Float? = null,
    /** Horizontal accuracy radius, metres (68 %). */
    val accuracy: Float? = null,
    val satsUsed: Int? = null,
    val satsVisible: Int? = null,
)

@Entity(indices = [Index("tripId")])
data class TripSample(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tripId: Long,
    val t: Long,
    val pid: Int,
    val value: Double,
)

@Dao
interface DtcLogDao {
    @Insert suspend fun insert(log: DtcLog): Long
    @Query("SELECT * FROM DtcLog ORDER BY timestamp DESC") fun all(): Flow<List<DtcLog>>
    @Query("DELETE FROM DtcLog") suspend fun clear()
}

@Dao
interface TripDao {
    @Insert suspend fun insert(trip: Trip): Long
    @Insert suspend fun insertSamples(samples: List<TripSample>)
    @Insert suspend fun insertLocations(locations: List<TripLocation>)
    @Query("""UPDATE Trip SET endedAt = :end, distanceM = :distanceM,
        sampleCount = (SELECT COUNT(*) FROM TripSample WHERE tripId = :id),
        locationCount = (SELECT COUNT(*) FROM TripLocation WHERE tripId = :id) WHERE id = :id""")
    suspend fun finish(id: Long, end: Long, distanceM: Double?)
    @Query("SELECT * FROM Trip WHERE id = :id") suspend fun trip(id: Long): Trip?
    @Query("SELECT * FROM Trip WHERE endedAt IS NULL") suspend fun unfinished(): List<Trip>
    @Query("""SELECT MAX(t) FROM (SELECT MAX(t) AS t FROM TripSample WHERE tripId = :id
        UNION ALL SELECT MAX(t) AS t FROM TripLocation WHERE tripId = :id)""")
    suspend fun lastDataTime(id: Long): Long?
    @Query("SELECT * FROM TripLocation WHERE tripId = :id ORDER BY t") suspend fun locations(id: Long): List<TripLocation>
    @Query("DELETE FROM TripLocation WHERE tripId = :id") suspend fun deleteLocations(id: Long)
    @Query("SELECT * FROM Trip ORDER BY startedAt DESC") fun all(): Flow<List<Trip>>
    @Query("SELECT * FROM TripSample WHERE tripId = :id ORDER BY t") suspend fun samples(id: Long): List<TripSample>
    @Query("DELETE FROM TripSample WHERE tripId = :id") suspend fun deleteSamples(id: Long)
    @Query("DELETE FROM Trip WHERE id = :id") suspend fun deleteTrip(id: Long)
    /** Assign a trip to a car (null = no car). */
    @Query("UPDATE Trip SET vin = :vin WHERE id = :id") suspend fun setVin(id: Long, vin: String?)
    /** Give every trip recorded without a VIN to this car. */
    @Query("UPDATE Trip SET vin = :vin WHERE vin IS NULL OR vin = ''") suspend fun claimUnassigned(vin: String): Int
}

@Database(entities = [DtcLog::class, Trip::class, TripSample::class, TripLocation::class], version = 2, exportSchema = false)
abstract class AppDb : RoomDatabase() {
    abstract fun dtcLogs(): DtcLogDao
    abstract fun trips(): TripDao

    companion object {
        fun create(context: Context): AppDb =
            Room.databaseBuilder(context, AppDb::class.java, "obdscan.db").addMigrations(MIGRATION_1_2).build()

        /** v2: GNSS track for trips. Keeps existing trips and fault history. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `Trip` ADD COLUMN `locationCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `Trip` ADD COLUMN `distanceM` REAL")
                db.execSQL("CREATE TABLE IF NOT EXISTS `TripLocation` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                    "`tripId` INTEGER NOT NULL, `t` INTEGER NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, " +
                    "`altitude` REAL, `speed` REAL, `bearing` REAL, `accuracy` REAL, `satsUsed` INTEGER, `satsVisible` INTEGER)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_TripLocation_tripId` ON `TripLocation` (`tripId`)")
            }
        }
    }
}
