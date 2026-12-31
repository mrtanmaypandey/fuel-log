package app.fuellog.domain

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/**
 * Distance units for display and input. Everything is stored in km; this converts at the edges,
 * so backups, sync and the car provider stay in km whatever a phone shows.
 */
object Units {
    const val KM_PER_MILE = 1.609344

    /** Snapshot state, so every screen reformats as soon as the setting changes. */
    var miles: Boolean by androidx.compose.runtime.mutableStateOf(false)

    /** Fuel volume for miles users. Ignored in km, where litres are always used. */
    enum class Volume(val litres: Double) { LITRE(1.0), US_GALLON(3.785411784), UK_GALLON(4.54609) }
    var volume: Volume by androidx.compose.runtime.mutableStateOf(Volume.LITRE)

    /** Gallons in use: only together with miles. */
    val gallons: Boolean get() = miles && volume != Volume.LITRE
    private val litresPerUnit: Double get() = if (gallons) volume.litres else 1.0

    val distLabel: String get() = if (miles) "mi" else "km"
    val volLabel: String get() = if (gallons) "gal" else "L"
    val effLabel: String get() = when { gallons -> "mpg"; miles -> "mi/l"; else -> "km/l" }

    /** km → shown unit. Also for km/l → mi/l, since both divide by the same factor. */
    fun dist(km: Double): Double = if (miles) km / KM_PER_MILE else km
    /** Shown unit → km. */
    fun toKm(v: Double): Double = if (miles) v * KM_PER_MILE else v
    /** Litres → shown volume. */
    fun vol(litres: Double): Double = litres / litresPerUnit
    fun toLitres(v: Double): Double = v * litresPerUnit
    /** Price per litre → price per shown volume, and back. */
    fun pricePerUnit(perLitre: Double): Double = perLitre * litresPerUnit
    fun toPricePerLitre(v: Double): Double = v / litresPerUnit
    /** km/l → mi/l or mpg. */
    fun eff(kmpl: Double): Double = dist(kmpl) * litresPerUnit
    /** Mileage for a fuel: CNG (km/kg) only changes distance, never volume. */
    fun effFor(v: Double, fuel: app.fuellog.data.FuelType): Double = if (fuel == app.fuellog.data.FuelType.CNG) dist(v) else eff(v)
    /** Price for a fuel: CNG is per kg whatever the volume unit. */
    fun priceFor(perUnit: Double, fuel: app.fuellog.data.FuelType): Double = if (fuel == app.fuellog.data.FuelType.CNG) perUnit else pricePerUnit(perUnit)

    /** Cost per km → cost per shown unit. */
    fun perDist(perKm: Double): Double = if (miles) perKm * KM_PER_MILE else perKm

    private fun word(w: String) = Regex("(?<![\\p{L}])$w(?![\\p{L}])")
    private val swaps = listOf(
        word("km") to "mi",
        word("litres") to "gallons", word("Litres") to "Gallons",
        word("litre") to "gallon", word("Litre") to "Gallon",
        word("लीटर") to "गैलन", word("L") to "gal",
    )
    /** Swaps the unit words in fixed text ("km", "litre", "L"), in English and Hindi alike. */
    fun swap(text: String): String {
        if (!miles) return text
        var t = text.replace(swaps[0].first, swaps[0].second)
        if (gallons) swaps.drop(1).forEach { (r, w) -> t = t.replace(r, w) }
        return t
    }
}
