package app.flexmate.data

import android.content.Context
import androidx.room.*
import androidx.room.migration.Migration
import app.flexmate.ride.RideTotals
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "rides")
data class Ride(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val start: Long, val end: Long, val distanceKm: Double, val maxSpeedKmh: Double,
    val energyWh: Double, val regenWh: Double, val movingMs: Long,
    val batteryStart: Int, val batteryEnd: Int, val maxControllerTemp: Int, val maxMotorTemp: Int,
    val ongoing: Boolean, val demo: Boolean,
    /** Speed mode most of the ride was in: 0 Eco, 1 Comfort, 2 Sport. Unknown for rides from before version 1.3. */
    val gear: Int? = null,
) {
    val avgSpeedKmh get() = if (movingMs > 0) distanceKm / (movingMs / 3_600_000.0) else 0.0
    val whPerKm get() = if (distanceKm >= 0.1) energyWh / distanceKm else null
}

fun RideTotals.toRide(id: Long, ongoing: Boolean, demo: Boolean, gear: Int?) = Ride(
    id, start, end, distanceKm, maxSpeedKmh, energyWh, regenWh, movingMs, batteryStart, batteryEnd,
    maxControllerTemp, maxMotorTemp, ongoing, demo, gear,
)

/** One second of a ride: scooter readings plus the phone's position when it had a good fix. */
@Entity(
    tableName = "samples", primaryKeys = ["rideId", "time"],
    foreignKeys = [ForeignKey(Ride::class, ["id"], ["rideId"], onDelete = ForeignKey.CASCADE)],
)
data class Sample(
    val rideId: Long, val time: Long, val speedKmh: Double, val powerW: Double, val battery: Int, val voltage: Double,
    val controllerTemp: Int, val motorTemp: Int, val lat: Double?, val lon: Double?, val alt: Double?,
)

data class LatLon(val lat: Double, val lon: Double)

@Dao
interface RideDao {
    @Insert suspend fun insert(ride: Ride): Long
    @Update suspend fun update(ride: Ride)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insertSamples(samples: List<Sample>)
    @Query("SELECT * FROM rides WHERE ongoing = 0 ORDER BY start DESC") fun rides(): Flow<List<Ride>>
    @Query("SELECT * FROM rides WHERE id = :id") suspend fun ride(id: Long): Ride?
    @Query("SELECT * FROM samples WHERE rideId = :id ORDER BY time") suspend fun samples(id: Long): List<Sample>
    @Query("SELECT lat, lon FROM samples WHERE rideId = :id AND lat IS NOT NULL AND lon IS NOT NULL ORDER BY time") suspend fun points(id: Long): List<LatLon>
    @Query("DELETE FROM samples WHERE rideId = :id AND time > :end") suspend fun trimSamples(id: Long, end: Long)
    @Query("DELETE FROM rides WHERE id = :id") suspend fun delete(id: Long)
    @Query("DELETE FROM rides WHERE demo = 1") suspend fun deleteDemo()
    /** After a crash or reboot: keep what was stored of an interrupted ride. */
    @Query("DELETE FROM rides WHERE ongoing = 1 AND distanceKm < 0.05") suspend fun deleteEmptyInterrupted()
    @Query("UPDATE rides SET ongoing = 0 WHERE ongoing = 1") suspend fun closeInterrupted()
}

@Database(entities = [Ride::class, Sample::class], version = 2, exportSchema = false)
abstract class Db : RoomDatabase() {
    abstract fun rides(): RideDao
    companion object {
        fun open(c: Context) = Room.databaseBuilder(c, Db::class.java, "flexmate.db").addMigrations(GEAR).build()
        private val GEAR = Migration(1, 2) { it.execSQL("ALTER TABLE rides ADD COLUMN gear INTEGER") }
    }
}
