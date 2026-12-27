package app.fuellog.data

import androidx.annotation.StringRes
import androidx.room.ColumnInfo
import androidx.room.Entity
import app.fuellog.R
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

/** [label] is the English name kept for CSV export; screens show [labelRes]. */
enum class VehicleType(val label: String, @StringRes val labelRes: Int) {
    CAR("Car", R.string.vehicle_type_car), SCOOTER("Scooter", R.string.vehicle_type_scooter),
    BIKE("Bike", R.string.vehicle_type_bike), OTHER("Other", R.string.vehicle_type_other),
}

enum class FuelType(val label: String, @StringRes val labelRes: Int) {
    PETROL("Petrol", R.string.fuel_petrol), DIESEL("Diesel", R.string.fuel_diesel), CNG("CNG", R.string.fuel_cng);

    /** CNG is sold by weight. The "litres" of a CNG refuel are kilograms. */
    val unit: String get() = if (this == CNG) "kg" else "L"
}

/**
 * Every synced table carries: a global UUID id, updatedAt, deletedAt (soft delete) and the
 * id of the device that last wrote it. That is what the M5 device-to-device merge relies on.
 * Distances are stored in km and volumes in litres; units are only converted for display.
 */
@Serializable
@Entity(tableName = "vehicles")
data class Vehicle(
    @PrimaryKey val id: String,
    val name: String,
    val type: VehicleType,
    val fuelType: FuelType,
    val tankCapacityL: Double?,
    val reserveL: Double?,
    val startOdometer: Double,
    val colorIndex: Int,
    val archived: Boolean = false,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
    /** CNG for a car that runs on petrol and CNG ([fuelType] is then petrol, and the tank fields are the petrol tank's). */
    val secondFuel: FuelType? = null,
    val cngCapacityKg: Double? = null,
) {
    val isDual: Boolean get() = secondFuel != null
}

@Serializable
@Entity(
    tableName = "fuel_entries",
    indices = [Index("vehicleId"), Index("dateTime")],
)
data class FuelEntry(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val dateTime: Long,
    val odometer: Double,
    val amount: Double,
    val pricePerUnit: Double,
    val litres: Double,
    val isTankFull: Boolean,
    val isFuelLightOn: Boolean,
    val station: String?,
    val note: String?,
    val enteredByDeviceId: String,
    /** Copied in so other devices can show who entered it without knowing every device. */
    val enteredByName: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    /** At least one refuel before this one was never logged, so the fuel burned since the previous entry is unknown. */
    @ColumnInfo(defaultValue = "0") val missedBefore: Boolean = false,
    /** Which fuel, in a vehicle that takes two; null means its main one. Read it with [fuelFor]. */
    val fuel: FuelType? = null,
) {
    fun fuelFor(v: Vehicle): FuelType = if (v.isDual) fuel ?: v.fuelType else v.fuelType
}

enum class ExpenseCategory(val label: String, @StringRes val labelRes: Int) {
    SERVICE("Service", R.string.expense_service), REPAIR("Repair", R.string.expense_repair),
    PARTS("Parts", R.string.expense_parts), TYRES("Tyres", R.string.expense_tyres), WASH("Wash", R.string.expense_wash),
    INSURANCE("Insurance", R.string.expense_insurance), PUC("PUC", R.string.expense_puc),
    PARKING_TOLL("Parking / toll", R.string.expense_parking_toll), OTHER("Other", R.string.expense_other),
}

@Serializable
@Entity(tableName = "expenses", indices = [Index("vehicleId"), Index("date")])
data class Expense(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val date: Long,
    val category: ExpenseCategory,
    val amount: Double,
    val odometer: Double?,
    val note: String?,
    val enteredByDeviceId: String,
    val enteredByName: String,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
)

/** A service item due every [intervalKm] and/or every [intervalMonths], whichever comes first. */
@Serializable
@Entity(tableName = "reminders", indices = [Index("vehicleId")])
data class Reminder(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val title: String,
    val intervalKm: Double?,
    val intervalMonths: Int?,
    val lastDoneOdometer: Double,
    val lastDoneDate: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
)

enum class DocumentType(val label: String, @StringRes val labelRes: Int) {
    INSURANCE("Insurance", R.string.doc_insurance), PUC("PUC certificate", R.string.doc_puc),
    REGISTRATION("Registration (RC)", R.string.doc_registration), FITNESS("Fitness certificate", R.string.doc_fitness),
    LICENCE("Driving licence", R.string.doc_licence), OTHER("Other", R.string.doc_other),
}

@Serializable
@Entity(tableName = "documents", indices = [Index("vehicleId")])
data class VehicleDocument(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val type: DocumentType,
    val customName: String?,
    val expiryDate: Long,
    val note: String?,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
)

val VehicleDocument.displayName: String
    get() = if (type == DocumentType.OTHER) customName?.takeIf { it.isNotBlank() } ?: "Document" else type.label
