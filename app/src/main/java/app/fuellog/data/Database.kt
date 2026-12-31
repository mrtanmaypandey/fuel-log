package app.fuellog.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface VehicleDao {
    @Query("SELECT * FROM vehicles WHERE deletedAt IS NULL ORDER BY createdAt")
    fun observeAll(): Flow<List<Vehicle>>

    @Query("SELECT * FROM vehicles WHERE deletedAt IS NULL")
    suspend fun listAll(): List<Vehicle>

    @Query("SELECT * FROM vehicles WHERE id = :id")
    suspend fun get(id: String): Vehicle?

    @Upsert
    suspend fun upsert(vehicle: Vehicle)

    @Query("SELECT * FROM vehicles")
    suspend fun everything(): List<Vehicle>

    @Upsert
    suspend fun upsertAll(rows: List<Vehicle>)

    @Query("DELETE FROM vehicles")
    suspend fun deleteAll()
}

@Dao
interface FuelEntryDao {
    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId AND deletedAt IS NULL ORDER BY dateTime DESC")
    fun observeForVehicle(vehicleId: String): Flow<List<FuelEntry>>

    @Query("SELECT * FROM fuel_entries WHERE vehicleId = :vehicleId AND deletedAt IS NULL ORDER BY dateTime")
    suspend fun listForVehicle(vehicleId: String): List<FuelEntry>

    @Query("SELECT * FROM fuel_entries WHERE deletedAt IS NULL")
    fun observeAll(): Flow<List<FuelEntry>>

    @Query("SELECT MAX(odometer) FROM fuel_entries WHERE vehicleId = :vehicleId AND deletedAt IS NULL")
    suspend fun maxOdometer(vehicleId: String): Double?

    @Query("SELECT * FROM fuel_entries WHERE id = :id")
    suspend fun get(id: String): FuelEntry?

    /** Latest price paid for this fuel type across all vehicles ("price memory"). */
    @Query(
        """SELECT fe.pricePerUnit FROM fuel_entries fe JOIN vehicles v ON v.id = fe.vehicleId
           WHERE (CASE WHEN v.secondFuel IS NULL THEN v.fuelType ELSE COALESCE(fe.fuel, v.fuelType) END) = :fuelType
             AND fe.deletedAt IS NULL
           ORDER BY fe.dateTime DESC LIMIT 1"""
    )
    suspend fun lastPrice(fuelType: String): Double?

    /** The amounts this vehicle is refuelled with most often, for the quick-pick chips. */
    @Query(
        """SELECT amount FROM fuel_entries WHERE vehicleId = :vehicleId AND deletedAt IS NULL
           GROUP BY amount ORDER BY COUNT(*) DESC, MAX(dateTime) DESC LIMIT 3"""
    )
    suspend fun commonAmounts(vehicleId: String): List<Double>

    @Upsert
    suspend fun upsert(entry: FuelEntry)

    @Query("SELECT * FROM fuel_entries")
    suspend fun everything(): List<FuelEntry>

    @Upsert
    suspend fun upsertAll(rows: List<FuelEntry>)

    @Query("DELETE FROM fuel_entries")
    suspend fun deleteAll()
}

@Dao
interface ExpenseDao {
    @Query("SELECT * FROM expenses WHERE vehicleId = :vehicleId AND deletedAt IS NULL ORDER BY date DESC")
    fun observeForVehicle(vehicleId: String): Flow<List<Expense>>

    @Query("SELECT * FROM expenses WHERE deletedAt IS NULL")
    fun observeAll(): Flow<List<Expense>>

    @Query("SELECT MAX(odometer) FROM expenses WHERE vehicleId = :vehicleId AND deletedAt IS NULL")
    suspend fun maxOdometer(vehicleId: String): Double?

    @Query("SELECT * FROM expenses WHERE id = :id")
    suspend fun get(id: String): Expense?

    @Upsert
    suspend fun upsert(expense: Expense)

    @Query("SELECT * FROM expenses")
    suspend fun everything(): List<Expense>

    @Upsert
    suspend fun upsertAll(rows: List<Expense>)

    @Query("DELETE FROM expenses")
    suspend fun deleteAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM reminders WHERE deletedAt IS NULL ORDER BY createdAt")
    fun observeAll(): Flow<List<Reminder>>

    @Query("SELECT * FROM reminders WHERE deletedAt IS NULL")
    suspend fun listAll(): List<Reminder>

    @Query("SELECT * FROM reminders WHERE id = :id")
    suspend fun get(id: String): Reminder?

    @Upsert
    suspend fun upsert(reminder: Reminder)

    @Query("SELECT * FROM reminders")
    suspend fun everything(): List<Reminder>

    @Upsert
    suspend fun upsertAll(rows: List<Reminder>)

    @Query("DELETE FROM reminders")
    suspend fun deleteAll()
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM documents WHERE deletedAt IS NULL ORDER BY expiryDate")
    fun observeAll(): Flow<List<VehicleDocument>>

    @Query("SELECT * FROM documents WHERE deletedAt IS NULL")
    suspend fun listAll(): List<VehicleDocument>

    @Query("SELECT * FROM documents WHERE id = :id")
    suspend fun get(id: String): VehicleDocument?

    @Upsert
    suspend fun upsert(document: VehicleDocument)

    @Query("SELECT * FROM documents")
    suspend fun everything(): List<VehicleDocument>

    @Upsert
    suspend fun upsertAll(rows: List<VehicleDocument>)

    @Query("DELETE FROM documents")
    suspend fun deleteAll()
}

@Dao
interface OdometerReadingDao {
    @Query("SELECT * FROM odometer_readings WHERE deletedAt IS NULL ORDER BY date DESC")
    fun observeAll(): Flow<List<OdometerReading>>

    @Query("SELECT * FROM odometer_readings WHERE vehicleId = :vehicleId AND deletedAt IS NULL")
    suspend fun listForVehicle(vehicleId: String): List<OdometerReading>

    @Query("SELECT MAX(odometer) FROM odometer_readings WHERE vehicleId = :vehicleId AND deletedAt IS NULL")
    suspend fun maxOdometer(vehicleId: String): Double?

    @Upsert
    suspend fun upsert(r: OdometerReading)

    @Query("SELECT * FROM odometer_readings")
    suspend fun everything(): List<OdometerReading>

    @Upsert
    suspend fun upsertAll(rows: List<OdometerReading>)

    @Query("DELETE FROM odometer_readings")
    suspend fun deleteAll()
}

@Dao
interface PartDao {
    @Query("SELECT * FROM parts WHERE deletedAt IS NULL ORDER BY fittedDate DESC")
    fun observeAll(): Flow<List<Part>>

    @Query("SELECT * FROM parts WHERE deletedAt IS NULL")
    suspend fun listAll(): List<Part>

    @Query("SELECT * FROM parts WHERE id = :id")
    suspend fun get(id: String): Part?

    @Upsert
    suspend fun upsert(p: Part)

    @Query("SELECT * FROM parts")
    suspend fun everything(): List<Part>

    @Upsert
    suspend fun upsertAll(rows: List<Part>)

    @Query("DELETE FROM parts")
    suspend fun deleteAll()
}

@Database(
    entities = [
        Vehicle::class, FuelEntry::class, Expense::class, Reminder::class, VehicleDocument::class,
        OdometerReading::class, Part::class,
    ],
    version = 5,
    exportSchema = true,
    // 4 -> 5 only adds tables (odometer readings, parts) and nullable columns, so existing rows are untouched.
    autoMigrations = [
        AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4), AutoMigration(from = 4, to = 5),
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun vehicles(): VehicleDao
    abstract fun fuel(): FuelEntryDao
    abstract fun expenses(): ExpenseDao
    abstract fun reminders(): ReminderDao
    abstract fun documents(): DocumentDao
    abstract fun readings(): OdometerReadingDao
    abstract fun parts(): PartDao
}
