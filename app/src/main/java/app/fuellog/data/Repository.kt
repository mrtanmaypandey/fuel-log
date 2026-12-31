package app.fuellog.data

import android.content.Context
import android.os.Build
import androidx.room.withTransaction
import app.fuellog.domain.Merge
import app.fuellog.domain.MergeCount
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Small per-device settings. Not synced: each device has its own id and name. */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("fuellog", Context.MODE_PRIVATE)

    val deviceId: String =
        sp.getString(KEY_DEVICE_ID, null) ?: UUID.randomUUID().toString().also {
            sp.edit().putString(KEY_DEVICE_ID, it).apply()
        }

    private val _deviceName = MutableStateFlow(sp.getString(KEY_DEVICE_NAME, null) ?: defaultDeviceName())
    val deviceName: StateFlow<String> = _deviceName
    fun setDeviceName(name: String) {
        val clean = name.trim().ifEmpty { defaultDeviceName() }
        _deviceName.value = clean
        sp.edit().putString(KEY_DEVICE_NAME, clean).apply()
    }

    private val _currency = MutableStateFlow(sp.getString(KEY_CURRENCY, null) ?: "₹")
    val currency: StateFlow<String> = _currency
    fun setCurrency(symbol: String) {
        val clean = symbol.trim().ifEmpty { "₹" }
        _currency.value = clean
        sp.edit().putString(KEY_CURRENCY, clean).apply()
    }

    /** "system", "light" or "dark". */
    private val _theme = MutableStateFlow(sp.getString(KEY_THEME, null) ?: "system")
    val theme: StateFlow<String> = _theme
    fun setTheme(v: String) { _theme.value = v; sp.edit().putString(KEY_THEME, v).apply() }

    /** Liquid Glass: see-through layered panels. Off gives plain solid cards. */
    private val _glass = MutableStateFlow(sp.getBoolean("glass", true))
    val glass: StateFlow<Boolean> = _glass
    fun setGlass(v: Boolean) { _glass.value = v; sp.edit().putBoolean("glass", v).apply() }

    /** Ambient light: the soft coloured glow behind every screen. */
    private val _ambient = MutableStateFlow(sp.getBoolean("ambient", true))
    val ambient: StateFlow<Boolean> = _ambient
    fun setAmbient(v: Boolean) { _ambient.value = v; sp.edit().putBoolean("ambient", v).apply() }

    /** Distances in miles instead of km. Stored data stays in km. */
    private val _miles = MutableStateFlow(sp.getBoolean("miles", false).also { app.fuellog.domain.Units.miles = it })
    val miles: StateFlow<Boolean> = _miles
    fun setMiles(v: Boolean) { _miles.value = v; app.fuellog.domain.Units.miles = v; sp.edit().putBoolean("miles", v).apply() }

    /** Fuel volume when using miles: litres, US gallons or UK gallons. Stored data stays in litres. */
    private val _volume = MutableStateFlow(
        (sp.getString("volume", null)?.let { n -> app.fuellog.domain.Units.Volume.entries.firstOrNull { it.name == n } } ?: app.fuellog.domain.Units.Volume.LITRE)
            .also { app.fuellog.domain.Units.volume = it },
    )
    val volume: StateFlow<app.fuellog.domain.Units.Volume> = _volume
    fun setVolume(v: app.fuellog.domain.Units.Volume) { _volume.value = v; app.fuellog.domain.Units.volume = v; sp.edit().putString("volume", v.name).apply() }

    /** App language: "" follows the phone, otherwise a language tag such as "en" or "hi". */
    var language: String
        get() = sp.getString(KEY_LANGUAGE, null) ?: ""
        set(v) = sp.edit().putString(KEY_LANGUAGE, v).commit().let { }

    /** Folder (a document tree URI) for automatic weekly backups, or null when off. */
    var autoBackupFolder: String?
        get() = sp.getString(KEY_AUTO_FOLDER, null)
        set(v) = sp.edit().putString(KEY_AUTO_FOLDER, v).apply()

    var lastAutoBackup: Long
        get() = sp.getLong(KEY_AUTO_LAST, 0L)
        set(v) = sp.edit().putLong(KEY_AUTO_LAST, v).apply()

    /** Payment method last used for an expense, offered first next time. */
    var lastPayment: String?
        get() = sp.getString("lastPayment", null)
        set(v) { sp.edit().putString("lastPayment", v).apply() }

    /** Home tiles in order, "ID" for half width or "ID:F" for full width; null means the default layout. */
    private val _homeTiles = MutableStateFlow(sp.getString("homeTiles", null))
    val homeTiles: StateFlow<String?> = _homeTiles
    fun setHomeTiles(v: String?) { _homeTiles.value = v; sp.edit().putString("homeTiles", v).apply() }

    var selectedVehicleId: String?
        get() = sp.getString(KEY_SELECTED, null)
        set(v) = sp.edit().putString(KEY_SELECTED, v).apply()

    private fun defaultDeviceName(): String =
        Build.MODEL?.takeIf { it.isNotBlank() } ?: "This device"

    private companion object {
        const val KEY_DEVICE_ID = "deviceId"
        const val KEY_DEVICE_NAME = "deviceName"
        const val KEY_CURRENCY = "currency"
        const val KEY_SELECTED = "selectedVehicle"
        const val KEY_AUTO_FOLDER = "autoBackupFolder"
        const val KEY_AUTO_LAST = "autoBackupLast"
        const val KEY_THEME = "theme"
        const val KEY_LANGUAGE = "language"
    }
}

class Repository(private val db: AppDatabase, val prefs: Prefs) {
    /** Called after anything that can change a reminder's status (new odometer reading, edited reminder). */
    var onDataChanged: () -> Unit = {}

    fun vehicles(): Flow<List<Vehicle>> = db.vehicles().observeAll()
    suspend fun vehicle(id: String): Vehicle? = db.vehicles().get(id)

    suspend fun saveVehicle(v: Vehicle): Vehicle {
        val now = System.currentTimeMillis()
        val stamped = v.copy(
            id = v.id.ifEmpty { UUID.randomUUID().toString() },
            createdAt = if (v.createdAt == 0L) now else v.createdAt,
            updatedAt = now,
            deviceId = prefs.deviceId,
        )
        db.vehicles().upsert(stamped)
        return stamped
    }

    /** Writes down which fuel the vehicle's refuels so far were, before it becomes a two-fuel vehicle with another main fuel. */
    suspend fun markFuel(vehicleId: String, fuel: FuelType) {
        val now = System.currentTimeMillis()
        db.fuel().upsertAll(db.fuel().listForVehicle(vehicleId).filter { it.fuel == null }.map { it.copy(fuel = fuel, updatedAt = now) })
    }

    suspend fun setArchived(v: Vehicle, archived: Boolean) {
        saveVehicle(v.copy(archived = archived))
    }

    fun entries(vehicleId: String): Flow<List<FuelEntry>> = db.fuel().observeForVehicle(vehicleId)
    fun allEntries(): Flow<List<FuelEntry>> = db.fuel().observeAll()
    suspend fun entriesOldestFirst(vehicleId: String): List<FuelEntry> = db.fuel().listForVehicle(vehicleId)
    suspend fun entry(id: String): FuelEntry? = db.fuel().get(id)
    suspend fun lastPrice(fuelType: FuelType): Double? = db.fuel().lastPrice(fuelType.name)
    suspend fun commonAmounts(vehicleId: String): List<Double> = db.fuel().commonAmounts(vehicleId)

    suspend fun saveEntry(e: FuelEntry) {
        val now = System.currentTimeMillis()
        val isNew = e.id.isEmpty()
        db.fuel().upsert(
            e.copy(
                id = if (isNew) UUID.randomUUID().toString() else e.id,
                createdAt = if (isNew) now else e.createdAt,
                updatedAt = now,
                enteredByDeviceId = if (isNew) prefs.deviceId else e.enteredByDeviceId,
                enteredByName = if (isNew) prefs.deviceName.value else e.enteredByName,
            )
        )
        onDataChanged()
    }

    /** Soft delete so the deletion can be undone now and synced to other devices later. */
    suspend fun setEntryDeleted(e: FuelEntry, deleted: Boolean) {
        db.fuel().upsert(
            e.copy(
                deletedAt = if (deleted) System.currentTimeMillis() else null,
                updatedAt = System.currentTimeMillis(),
            )
        )
    }

    // ---- Expenses ----
    fun expenses(vehicleId: String): Flow<List<Expense>> = db.expenses().observeForVehicle(vehicleId)
    fun allExpenses(): Flow<List<Expense>> = db.expenses().observeAll()
    suspend fun expense(id: String): Expense? = db.expenses().get(id)

    suspend fun saveExpense(e: Expense) {
        val now = System.currentTimeMillis()
        val isNew = e.id.isEmpty()
        db.expenses().upsert(
            e.copy(
                id = if (isNew) UUID.randomUUID().toString() else e.id,
                createdAt = if (isNew) now else e.createdAt,
                updatedAt = now,
                enteredByDeviceId = if (isNew) prefs.deviceId else e.enteredByDeviceId,
                enteredByName = if (isNew) prefs.deviceName.value else e.enteredByName,
            )
        )
        onDataChanged()
    }

    suspend fun setExpenseDeleted(e: Expense, deleted: Boolean) {
        val now = System.currentTimeMillis()
        db.expenses().upsert(e.copy(deletedAt = if (deleted) now else null, updatedAt = now))
    }

    // ---- Reminders and documents ----
    fun reminders(): Flow<List<Reminder>> = db.reminders().observeAll()
    fun documents(): Flow<List<VehicleDocument>> = db.documents().observeAll()
    suspend fun reminder(id: String): Reminder? = db.reminders().get(id)
    suspend fun document(id: String): VehicleDocument? = db.documents().get(id)
    suspend fun allRemindersNow(): List<Reminder> = db.reminders().listAll()
    suspend fun allDocumentsNow(): List<VehicleDocument> = db.documents().listAll()
    suspend fun allVehiclesNow(): List<Vehicle> = db.vehicles().listAll()

    suspend fun saveReminder(r: Reminder) {
        val now = System.currentTimeMillis()
        val isNew = r.id.isEmpty()
        db.reminders().upsert(
            r.copy(
                id = if (isNew) UUID.randomUUID().toString() else r.id,
                createdAt = if (isNew) now else r.createdAt,
                updatedAt = now, deviceId = prefs.deviceId,
            )
        )
        onDataChanged()
    }

    suspend fun deleteReminder(r: Reminder) {
        val now = System.currentTimeMillis()
        db.reminders().upsert(r.copy(deletedAt = now, updatedAt = now, deviceId = prefs.deviceId))
    }

    suspend fun saveDocument(d: VehicleDocument) {
        val now = System.currentTimeMillis()
        val isNew = d.id.isEmpty()
        db.documents().upsert(
            d.copy(
                id = if (isNew) UUID.randomUUID().toString() else d.id,
                createdAt = if (isNew) now else d.createdAt,
                updatedAt = now, deviceId = prefs.deviceId,
            )
        )
        onDataChanged()
    }

    suspend fun deleteDocument(d: VehicleDocument) {
        val now = System.currentTimeMillis()
        db.documents().upsert(d.copy(deletedAt = now, updatedAt = now, deviceId = prefs.deviceId))
    }

    /** Latest known odometer reading for a vehicle: from refuels, expenses, odometer updates, or the start. */
    suspend fun currentOdometer(v: Vehicle): Double {
        val fuel = db.fuel().maxOdometer(v.id) ?: 0.0
        val expense = db.expenses().maxOdometer(v.id) ?: 0.0
        val reading = db.readings().maxOdometer(v.id) ?: 0.0
        return maxOf(v.startOdometer, fuel, expense, reading)
    }

    // ---- Odometer updates between refuels ----
    fun readings(): Flow<List<OdometerReading>> = db.readings().observeAll()
    suspend fun readingsFor(vehicleId: String): List<OdometerReading> = db.readings().listForVehicle(vehicleId)

    suspend fun saveReading(vehicleId: String, odometer: Double, date: Long = System.currentTimeMillis()) {
        val now = System.currentTimeMillis()
        db.readings().upsert(OdometerReading(UUID.randomUUID().toString(), vehicleId, date, odometer, now, now, null, prefs.deviceId))
        onDataChanged()
    }

    // ---- Parts and warranty ----
    fun parts(): Flow<List<Part>> = db.parts().observeAll()
    suspend fun part(id: String): Part? = db.parts().get(id)
    suspend fun allPartsNow(): List<Part> = db.parts().listAll()

    suspend fun savePart(p: Part) {
        val now = System.currentTimeMillis()
        val isNew = p.id.isEmpty()
        db.parts().upsert(
            p.copy(
                id = if (isNew) UUID.randomUUID().toString() else p.id,
                createdAt = if (isNew) now else p.createdAt,
                updatedAt = now, deviceId = prefs.deviceId,
            )
        )
        onDataChanged()
    }

    /** Marks [old] replaced on [date] and fits [replacement] (same kind) in its place. */
    suspend fun replacePart(old: Part, replacement: Part) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.parts().upsert(old.copy(replacedAt = replacement.fittedDate, updatedAt = now, deviceId = prefs.deviceId))
            db.parts().upsert(replacement.copy(id = UUID.randomUUID().toString(), replacedAt = null, createdAt = now, updatedAt = now, deviceId = prefs.deviceId))
        }
        onDataChanged()
    }

    suspend fun deletePart(p: Part) {
        val now = System.currentTimeMillis()
        db.parts().upsert(p.copy(deletedAt = now, updatedAt = now, deviceId = prefs.deviceId))
    }

    // ---- Backup, restore, sync files ----

    /** Every row, deleted ones included, so deletions survive a merge on another device. */
    suspend fun snapshot(): BackupData = BackupData(
        exportedAt = System.currentTimeMillis(),
        deviceName = prefs.deviceName.value,
        vehicles = db.vehicles().everything(),
        fuelEntries = db.fuel().everything(),
        expenses = db.expenses().everything(),
        reminders = db.reminders().everything(),
        documents = db.documents().everything(),
        readings = db.readings().everything(),
        parts = db.parts().everything(),
    )

    /** Newest version of each record wins. Returns what changed. */
    suspend fun merge(data: BackupData): MergeReport {
        val report = db.withTransaction {
            val v = Merge.plan(db.vehicles().everything(), data.vehicles, { it.id }, { it.updatedAt }, { it.deletedAt })
            val f = Merge.plan(db.fuel().everything(), data.fuelEntries, { it.id }, { it.updatedAt }, { it.deletedAt })
            val e = Merge.plan(db.expenses().everything(), data.expenses, { it.id }, { it.updatedAt }, { it.deletedAt })
            val r = Merge.plan(db.reminders().everything(), data.reminders, { it.id }, { it.updatedAt }, { it.deletedAt })
            val d = Merge.plan(db.documents().everything(), data.documents, { it.id }, { it.updatedAt }, { it.deletedAt })
            val o = Merge.plan(db.readings().everything(), data.readings, { it.id }, { it.updatedAt }, { it.deletedAt })
            val p = Merge.plan(db.parts().everything(), data.parts, { it.id }, { it.updatedAt }, { it.deletedAt })
            db.readings().upsertAll(o.toWrite)
            db.parts().upsertAll(p.toWrite)
            db.vehicles().upsertAll(v.toWrite)
            db.fuel().upsertAll(f.toWrite)
            db.expenses().upsertAll(e.toWrite)
            db.reminders().upsertAll(r.toWrite)
            db.documents().upsertAll(d.toWrite)
            // Parts are reported with reminders and documents; odometer updates are too small to mention.
            MergeReport(v.count, f.count, e.count, r.count + d.count + p.count)
        }
        onDataChanged()
        return report
    }

    /** Throws away everything on this device and loads [data] instead. */
    suspend fun replaceAll(data: BackupData) {
        db.withTransaction {
            db.vehicles().deleteAll(); db.fuel().deleteAll(); db.expenses().deleteAll()
            db.reminders().deleteAll(); db.documents().deleteAll()
            db.readings().deleteAll(); db.parts().deleteAll()
            db.vehicles().upsertAll(data.vehicles)
            db.fuel().upsertAll(data.fuelEntries)
            db.expenses().upsertAll(data.expenses)
            db.reminders().upsertAll(data.reminders)
            db.documents().upsertAll(data.documents)
            db.readings().upsertAll(data.readings)
            db.parts().upsertAll(data.parts)
        }
        prefs.selectedVehicleId = null
        onDataChanged()
    }

    // ---- Import from another app ----

    /**
     * Adds [refuels] and [costs] to the vehicle [intoId], or to a new one made from [file] when it is null.
     * All or nothing. Afterwards that vehicle is the selected one.
     */
    suspend fun importFuelio(
        file: FuelioFile, intoId: String?, refuels: List<FuelioRefuel>, costs: List<FuelioCost>, categoryOf: (FuelioCost) -> ExpenseCategory,
    ): ImportDone {
        val now = System.currentTimeMillis()
        val me = prefs.deviceId
        val name = prefs.deviceName.value
        val previousSelection = prefs.selectedVehicleId
        val done = db.withTransaction {
            val lowest = (refuels.map { it.odometer } + costs.mapNotNull { it.odometer }).minOrNull()
            val before = intoId?.let { db.vehicles().get(it) ?: error("The vehicle is gone") }
            val vehicle = when {
                before == null -> Vehicle(
                    id = UUID.randomUUID().toString(), name = file.vehicleName, type = VehicleType.CAR, fuelType = file.fuelType,
                    tankCapacityL = file.tankCapacityL, reserveL = null, startOdometer = lowest ?: 0.0,
                    colorIndex = db.vehicles().listAll().size % 8, createdAt = now, updatedAt = now, deviceId = me,
                    secondFuel = file.secondFuel, cngCapacityKg = file.cngCapacityKg,
                )
                else -> {
                    // Older refuels than this vehicle started with: it now starts at the oldest of them.
                    val start = minOf(lowest ?: before.startOdometer, before.startOdometer)
                    val second = before.secondFuel ?: file.secondFuel.takeIf { before.fuelType == FuelType.PETROL }
                    val changed = before.copy(startOdometer = start, secondFuel = second, cngCapacityKg = before.cngCapacityKg ?: file.cngCapacityKg.takeIf { second != null })
                    if (changed == before) before else changed.copy(updatedAt = now, deviceId = me)
                }
            }
            if (vehicle != before) db.vehicles().upsert(vehicle)
            val entries = refuels.map {
                FuelEntry(
                    id = UUID.randomUUID().toString(), vehicleId = vehicle.id, dateTime = it.dateTime, odometer = it.odometer,
                    amount = it.amount, pricePerUnit = it.pricePerUnit, litres = it.litres, isTankFull = it.isTankFull,
                    isFuelLightOn = false, station = it.station, note = it.note, enteredByDeviceId = me, enteredByName = name,
                    createdAt = now, updatedAt = now, missedBefore = it.missedBefore,
                    fuel = if (vehicle.isDual) it.fuel else null,
                )
            }
            val expenses = costs.map {
                val category = categoryOf(it)
                Expense(
                    id = UUID.randomUUID().toString(), vehicleId = vehicle.id, date = it.date, category = category, amount = it.amount,
                    odometer = it.odometer, note = Fuelio.note(it, category), enteredByDeviceId = me, enteredByName = name,
                    createdAt = now, updatedAt = now,
                )
            }
            db.fuel().upsertAll(entries)
            db.expenses().upsertAll(expenses)
            ImportDone(vehicle, before, entries.map { it.id }, expenses.map { it.id }, previousSelection)
        }
        prefs.selectedVehicleId = done.vehicle.id
        onDataChanged()
        return done
    }

    /** Takes an import back. Rows are soft-deleted, like any deletion, so a synced phone drops them too. */
    suspend fun undoImport(done: ImportDone) {
        val now = System.currentTimeMillis()
        db.withTransaction {
            db.fuel().upsertAll(done.refuelIds.mapNotNull { db.fuel().get(it) }.map { it.copy(deletedAt = now, updatedAt = now) })
            db.expenses().upsertAll(done.expenseIds.mapNotNull { db.expenses().get(it) }.map { it.copy(deletedAt = now, updatedAt = now) })
            val v = db.vehicles().get(done.vehicle.id)
            if (v != null && done.before == null) db.vehicles().upsert(v.copy(deletedAt = now, updatedAt = now))
            else if (v != null) {
                val b = done.before!!
                val back = v.copy(startOdometer = b.startOdometer, secondFuel = b.secondFuel, cngCapacityKg = b.cngCapacityKg)
                if (back != v) db.vehicles().upsert(back.copy(updatedAt = now))
            }
        }
        prefs.selectedVehicleId = done.previousSelection
        onDataChanged()
    }
}

/** What an import added, so it can be undone. [before] is the vehicle as it was, or null when the import made it. */
data class ImportDone(
    val vehicle: Vehicle, val before: Vehicle?, val refuelIds: List<String>, val expenseIds: List<String>, val previousSelection: String?,
)

data class MergeReport(val vehicles: MergeCount, val refuels: MergeCount, val expenses: MergeCount, val reminders: MergeCount) {
    val changed get() = vehicles.changed + refuels.changed + expenses.changed + reminders.changed
    fun describe(res: android.content.res.Resources): String {
        if (changed == 0) return res.getString(app.fuellog.R.string.sync_report_none)
        fun part(c: MergeCount, new: Int, updated: Int, removed: Int) = buildList {
            if (c.added > 0) add(res.getQuantityString(new, c.added, c.added))
            if (c.updated > 0) add(res.getQuantityString(updated, c.updated, c.updated))
            if (c.removed > 0) add(res.getQuantityString(removed, c.removed, c.removed))
        }
        val parts = part(vehicles, app.fuellog.R.plurals.sync_vehicles_new, app.fuellog.R.plurals.sync_vehicles_updated, app.fuellog.R.plurals.sync_vehicles_removed) +
            part(refuels, app.fuellog.R.plurals.sync_refuels_new, app.fuellog.R.plurals.sync_refuels_updated, app.fuellog.R.plurals.sync_refuels_removed) +
            part(expenses, app.fuellog.R.plurals.sync_expenses_new, app.fuellog.R.plurals.sync_expenses_updated, app.fuellog.R.plurals.sync_expenses_removed) +
            part(reminders, app.fuellog.R.plurals.sync_reminders_new, app.fuellog.R.plurals.sync_reminders_updated, app.fuellog.R.plurals.sync_reminders_removed)
        return res.getString(app.fuellog.R.string.sync_report_sentence, parts.joinToString(res.getString(app.fuellog.R.string.sync_report_separator)))
    }
}
