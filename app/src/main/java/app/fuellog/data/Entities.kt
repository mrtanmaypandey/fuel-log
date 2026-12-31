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
    /** When the owner bought it, if known. Parts fitted at the factory count from here. Added in schema 5. */
    val purchaseDate: Long? = null,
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
    PARKING_TOLL("Parking / toll", R.string.expense_parking_toll), FASTAG("FASTag", R.string.expense_fastag),
    CHALLAN("Challan", R.string.expense_challan), OTHER("Other", R.string.expense_other),
    /** Money that came in (a reimbursement, a ride share). Subtracted from running costs, never counted as spend. */
    INCOME("Money received", R.string.expense_income),
    ;

    val isIncome: Boolean get() = this == INCOME
}

enum class PaymentMethod(val label: String, @StringRes val labelRes: Int) {
    UPI("UPI", R.string.pay_upi), CASH("Cash", R.string.pay_cash), CARD("Card", R.string.pay_card),
    FASTAG("FASTag", R.string.pay_fastag), OTHER("Other", R.string.pay_other),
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
    // Added in schema 3.
    val paymentMethod: PaymentMethod? = null,
    /** A label the owner made up, e.g. "Office trip" or "Highway". */
    val tag: String? = null,
    /** File name of a receipt or job-card photo in the app's private photos folder. Stays on this device. */
    val photo: String? = null,
)

/** Spend counts positive, money received negative: sum this for a net running cost. */
val Expense.signedAmount: Double get() = if (category.isIncome) -amount else amount

/** An odometer reading taken between refuels, so estimates (fuel left, service due) stay current. Schema 3. */
@Serializable
@Entity(tableName = "odometer_readings", indices = [Index("vehicleId")])
data class OdometerReading(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val date: Long,
    val odometer: Double,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
)

/**
 * Wear parts. Typical life by vehicle type; the owner can change it.
 * [carKm]/[carMonths] for cars, [twoWheelerKm]/[twoWheelerMonths] for scooters and bikes; null means "not measured that way".
 */
enum class PartKind(
    val label: String, @StringRes val labelRes: Int,
    val carKm: Int?, val carMonths: Int?, val twoWheelerKm: Int?, val twoWheelerMonths: Int?,
) {
    BATTERY("Battery", R.string.part_battery, null, 48, null, 30),
    TYRES("Tyres", R.string.part_tyres, 40_000, 60, 20_000, 48),
    BRAKE_PADS("Brake pads", R.string.part_brake_pads, 30_000, null, 15_000, null),
    WIPER_BLADES("Wiper blades", R.string.part_wipers, null, 12, null, null),
    CLUTCH("Clutch plate", R.string.part_clutch, 60_000, null, 30_000, null),
    SPARK_PLUGS("Spark plugs", R.string.part_spark_plugs, 20_000, null, 10_000, null),
    AIR_FILTER("Air filter", R.string.part_air_filter, 10_000, 12, 12_000, 12),
    DRIVE_BELT("Drive belt / chain", R.string.part_belt_chain, 60_000, null, 20_000, null),
    OTHER("Other", R.string.part_other, null, null, null, null),
    ;

    fun lifeKm(type: VehicleType): Int? = if (type == VehicleType.CAR) carKm else twoWheelerKm
    fun lifeMonths(type: VehicleType): Int? = if (type == VehicleType.CAR) carMonths else twoWheelerMonths
}

/** One fitted part. Replacing it sets [replacedAt] here and adds a new row, so the history stays. Schema 3. */
@Serializable
@Entity(tableName = "parts", indices = [Index("vehicleId")])
data class Part(
    @PrimaryKey val id: String,
    val vehicleId: String,
    val kind: PartKind,
    val customName: String?,
    val brand: String?,
    val fittedDate: Long,
    val fittedOdometer: Double?,
    val lifeKm: Double?,
    val lifeMonths: Int?,
    val warrantyUntil: Long?,
    val note: String?,
    val replacedAt: Long? = null,
    /** Bill or warranty card photo, like [Expense.photo]. */
    val photo: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val deviceId: String,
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
