package app.fuellog.ui.refuel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Repository
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleType
import app.fuellog.domain.Field
import app.fuellog.domain.FuelMath
import app.fuellog.domain.RefuelIssue
import app.fuellog.domain.RefuelValidator
import app.fuellog.ui.common.Fmt
import kotlinx.coroutines.launch

data class RefuelForm(
    val loaded: Boolean = false,
    val vehicle: Vehicle? = null,
    val fuel: FuelType = FuelType.PETROL,
    val original: FuelEntry? = null,
    val dateTime: Long = System.currentTimeMillis(),
    val odometer: String = "",
    val amount: String = "",
    val price: String = "",
    val litres: String = "",
    /** The money/price/litres fields the user typed in, most recent first. */
    val recent: List<Field> = emptyList(),
    val tankFull: Boolean = false,
    val fuelLight: Boolean = false,
    val missedBefore: Boolean = false,
    val station: String = "",
    val note: String = "",
    val presets: List<Double> = emptyList(),
    val lastOdometer: Double? = null,
    val issues: List<RefuelIssue> = emptyList(),
    val override: Boolean = false,
    val showErrors: Boolean = false,
    val done: Boolean = false,
) {
    /** Petrol + CNG mileage is measured between CNG fills, so only those are asked about the level. Marks made earlier stay editable. */
    val asksLight: Boolean get() = vehicle?.isDual != true || original?.isFuelLightOn == true
    val asksFull: Boolean get() = vehicle?.isDual != true || fuel == FuelType.CNG || original?.isTankFull == true
    val computed: Field get() = FuelMath.computedField(recent)
    val hasBlocking: Boolean get() = issues.any { it.blocking }

    /** The three numbers with the calculated one at full precision (the text field shows it rounded). */
    val numbers: Triple<Double?, Double?, Double?>
        get() {
            // Price and volume to per-litre and litres; the sum works the same in any unit.
            var a = Fmt.parse(amount)
            var p = Fmt.parsePrice(price, fuel)
            var l = Fmt.parseVol(litres, fuel)
            val solved = FuelMath.solve(computed, a, p, l)
            when (computed) {
                Field.AMOUNT -> a = solved?.let { Math.round(it * 100) / 100.0 }
                Field.PRICE -> p = solved
                Field.LITRES -> l = solved
            }
            return Triple(a, p, l)
        }

    val odometerValue: Double? get() = Fmt.parseDist(odometer)
    val odometerError get() = odometerValue == null
    val amountError get() = numbers.first?.let { it <= 0 } ?: true
    val priceError get() = numbers.second?.let { it <= 0 } ?: true
    val litresError get() = numbers.third?.let { it <= 0 } ?: true
    val fieldsValid get() = !odometerError && !amountError && !priceError && !litresError
}

class RefuelViewModel(
    private val repo: Repository,
    private val vehicleId: String,
    private val entryId: String?,
) : ViewModel() {
    var form by mutableStateOf(RefuelForm())
        private set

    private var others: List<FuelEntry> = emptyList()
    private var fuelPrice: Double? = null

    init {
        viewModelScope.launch {
            val v = repo.vehicle(vehicleId)
            if (v == null) { form = form.copy(done = true); return@launch }
            val e = entryId?.let { repo.entry(it) }
            others = repo.entriesOldestFirst(vehicleId).filter { it.id != entryId }
            // A new refuel is most likely the fuel of the last one; for a car that takes CNG, CNG if there is none yet.
            val fuel = (e ?: others.lastOrNull())?.fuelFor(v) ?: v.secondFuel ?: v.fuelType
            fuelPrice = repo.lastPrice(fuel)
            val presets = presets(v, fuel)
            val lastOdo = others.lastOrNull()?.odometer

            form = if (e == null) {
                RefuelForm(
                    loaded = true, vehicle = v, fuel = fuel, tankFull = v.isDual && fuel == FuelType.CNG,
                    price = fuelPrice?.let { Fmt.inputPrice(it, fuel = fuel) } ?: "",
                    recent = if (fuelPrice != null) listOf(Field.PRICE) else emptyList(),
                    presets = presets, lastOdometer = lastOdo,
                )
            } else {
                RefuelForm(
                    loaded = true, vehicle = v, fuel = fuel, original = e, dateTime = e.dateTime,
                    odometer = Fmt.inputDist(e.odometer, 1), amount = Fmt.input(e.amount),
                    price = Fmt.inputPrice(e.pricePerUnit, fuel = fuel), litres = Fmt.inputVol(e.litres, fuel = fuel),
                    recent = listOf(Field.AMOUNT, Field.PRICE),
                    tankFull = e.isTankFull, fuelLight = e.isFuelLightOn, missedBefore = e.missedBefore,
                    station = e.station ?: "", note = e.note ?: "",
                    presets = presets, lastOdometer = lastOdo,
                )
            }
            revalidate()
        }
    }

    /** For a new refuel this brings in the fuel's last price and usual amounts. Correcting an old one leaves its numbers alone. */
    fun setFuel(fuel: FuelType) {
        val v = form.vehicle ?: return
        if (fuel == form.fuel) return
        viewModelScope.launch {
            fuelPrice = repo.lastPrice(fuel)
            form = form.copy(fuel = fuel, tankFull = fuel == FuelType.CNG, presets = presets(v, fuel))
            if (form.original == null) setNumber(Field.PRICE, fuelPrice?.let { Fmt.input(it) } ?: "") else revalidate()
        }
    }

    private suspend fun presets(v: Vehicle, fuel: FuelType): List<Double> {
        val common = if (!v.isDual) repo.commonAmounts(v.id)
        else others.filter { it.fuelFor(v) == fuel }.groupingBy { it.amount }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return (common + defaultAmounts(v.type)).distinct().take(3).sorted()
    }

    fun setOdometer(text: String) { form = form.copy(odometer = text); revalidate() }
    fun setDateTime(ms: Long) { form = form.copy(dateTime = ms); revalidate() }
    fun setTankFull(on: Boolean) { form = form.copy(tankFull = on) }
    fun setFuelLight(on: Boolean) { form = form.copy(fuelLight = on) }
    fun setMissedBefore(on: Boolean) { form = form.copy(missedBefore = on) }
    fun setStation(text: String) { form = form.copy(station = text) }
    fun setNote(text: String) { form = form.copy(note = text) }
    fun setOverride(on: Boolean) { form = form.copy(override = on) }

    /** User typed into amount, price or litres: keep it, recalculate whichever field is now derived. */
    fun setNumber(field: Field, text: String) {
        var f = when (field) {
            Field.AMOUNT -> form.copy(amount = text)
            Field.PRICE -> form.copy(price = text)
            Field.LITRES -> form.copy(litres = text)
        }
        f = f.copy(recent = listOf(field) + f.recent.filter { it != field })
        val c = f.computed
        val solved = FuelMath.solve(c, Fmt.parse(f.amount), Fmt.parse(f.price), Fmt.parse(f.litres))
        val shown = solved?.let { Fmt.input(it) } ?: ""
        f = when (c) {
            Field.AMOUNT -> f.copy(amount = shown)
            Field.PRICE -> f.copy(price = shown)
            Field.LITRES -> f.copy(litres = shown)
        }
        form = f
        revalidate()
    }

    private fun revalidate() {
        val f = form
        val v = f.vehicle ?: return
        val (_, price, litres) = f.numbers
        val issues = RefuelValidator.check(
            odometer = f.odometerValue, dateTime = f.dateTime, litres = litres, price = price,
            startOdometer = v.startOdometer, tankCapacity = if (v.isDual && f.fuel == FuelType.CNG) v.cngCapacityKg else v.tankCapacityL,
            others = others, fallbackPrice = fuelPrice, sameFuel = { it.fuelFor(v) == f.fuel },
        )
        form = f.copy(issues = issues, override = f.override && issues.any { it.blocking })
    }

    fun save(): Boolean {
        val f = form
        val v = f.vehicle ?: return false
        if (!f.fieldsValid || (f.hasBlocking && !f.override)) { form = f.copy(showErrors = true); return false }
        val (amount, price, litres) = f.numbers
        val base = f.original ?: FuelEntry(
            id = "", vehicleId = v.id, dateTime = 0, odometer = 0.0, amount = 0.0, pricePerUnit = 0.0,
            litres = 0.0, isTankFull = false, isFuelLightOn = false, station = null, note = null,
            enteredByDeviceId = "", enteredByName = "", createdAt = 0, updatedAt = 0,
        )
        viewModelScope.launch {
            repo.saveEntry(
                base.copy(
                    dateTime = f.dateTime, odometer = f.odometerValue!!,
                    amount = amount!!, pricePerUnit = price!!, litres = litres!!,
                    isTankFull = f.tankFull, isFuelLightOn = f.fuelLight && f.asksLight && !(v.isDual && f.fuel == FuelType.CNG), missedBefore = f.missedBefore,
                    fuel = if (v.isDual) f.fuel else base.fuel,
                    station = f.station.trim().ifEmpty { null }, note = f.note.trim().ifEmpty { null },
                )
            )
            form = form.copy(done = true)
        }
        return true
    }

    fun delete() {
        val e = form.original ?: return
        viewModelScope.launch {
            repo.setEntryDeleted(e, true)
            form = form.copy(done = true)
        }
    }

    private fun defaultAmounts(type: VehicleType): List<Double> = when (type) {
        VehicleType.SCOOTER, VehicleType.BIKE -> listOf(100.0, 200.0, 500.0)
        VehicleType.CAR, VehicleType.OTHER -> listOf(500.0, 1000.0, 2000.0)
    }
}
