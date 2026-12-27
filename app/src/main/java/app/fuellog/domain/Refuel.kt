package app.fuellog.domain

import app.fuellog.data.FuelEntry
import kotlin.math.abs
import kotlin.math.roundToInt

/** The three linked numbers of a refuel. Any two give the third. */
enum class Field { AMOUNT, PRICE, LITRES }

object FuelMath {
    /** Which field gets calculated, given the user's edits, most recent first. */
    fun computedField(recentEdits: List<Field>): Field {
        val kept = recentEdits.distinct().take(2)
        return listOf(Field.LITRES, Field.AMOUNT, Field.PRICE).first { it !in kept }
    }

    /** Solves the missing field from the other two. Null when the inputs aren't usable. */
    fun solve(missing: Field, amount: Double?, price: Double?, litres: Double?): Double? = when (missing) {
        Field.LITRES -> if (amount != null && price != null && price > 0) amount / price else null
        Field.AMOUNT -> if (price != null && litres != null) price * litres else null
        Field.PRICE -> if (amount != null && litres != null && litres > 0) amount / litres else null
    }
}

/** Problems found in a refuel before saving. Blocking ones stop the save unless overridden. */
sealed interface RefuelIssue {
    val blocking: Boolean

    data class BelowStart(val startOdometer: Double) : RefuelIssue { override val blocking = true }
    data class BelowPrevious(val odometer: Double, val dateTime: Long) : RefuelIssue { override val blocking = true }
    data class AboveNext(val odometer: Double, val dateTime: Long) : RefuelIssue { override val blocking = true }
    data class OverTank(val litres: Double, val capacity: Double) : RefuelIssue { override val blocking = false }
    data class PriceJump(val reference: Double, val percent: Int) : RefuelIssue { override val blocking = false }
    data class LongGap(val distance: Double, val usual: Double) : RefuelIssue { override val blocking = false }
}

object RefuelValidator {
    const val PRICE_JUMP_LIMIT = 0.15
    const val GAP_MULTIPLIER = 3.0
    const val MIN_GAPS_FOR_CHECK = 3

    /**
     * @param others the vehicle's other live entries (not the one being edited), any order.
     * @param sameFuel whether an entry's price can be compared with this one, for vehicles that take two fuels.
     * @param fallbackPrice last known price for this fuel type, used when there's no earlier entry.
     */
    fun check(
        odometer: Double?,
        dateTime: Long,
        litres: Double?,
        price: Double?,
        startOdometer: Double,
        tankCapacity: Double?,
        others: List<FuelEntry>,
        fallbackPrice: Double?,
        sameFuel: (FuelEntry) -> Boolean = { true },
    ): List<RefuelIssue> {
        val issues = mutableListOf<RefuelIssue>()
        val sorted = others.sortedBy { it.dateTime }
        val prev = sorted.lastOrNull { it.dateTime <= dateTime }
        val next = sorted.firstOrNull { it.dateTime > dateTime }

        if (odometer != null) {
            if (odometer < startOdometer) issues += RefuelIssue.BelowStart(startOdometer)
            if (prev != null && odometer < prev.odometer) {
                issues += RefuelIssue.BelowPrevious(prev.odometer, prev.dateTime)
            }
            if (next != null && odometer > next.odometer) {
                issues += RefuelIssue.AboveNext(next.odometer, next.dateTime)
            }
            if (prev != null && odometer > prev.odometer) {
                val gaps = sorted.zipWithNext { a, b -> b.odometer - a.odometer }.filter { it > 0 }
                if (gaps.size >= MIN_GAPS_FOR_CHECK) {
                    val usual = median(gaps)
                    val distance = odometer - prev.odometer
                    if (usual > 0 && distance > usual * GAP_MULTIPLIER) {
                        issues += RefuelIssue.LongGap(distance, usual)
                    }
                }
            }
        }

        if (litres != null && tankCapacity != null && tankCapacity > 0 && litres > tankCapacity) {
            issues += RefuelIssue.OverTank(litres, tankCapacity)
        }

        val reference = sorted.lastOrNull { it.dateTime <= dateTime && sameFuel(it) }?.pricePerUnit ?: fallbackPrice
        if (price != null && price > 0 && reference != null && reference > 0) {
            val change = abs(price - reference) / reference
            if (change > PRICE_JUMP_LIMIT) {
                issues += RefuelIssue.PriceJump(reference, (change * 100).roundToInt())
            }
        }
        return issues
    }

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        val mid = s.size / 2
        return if (s.size % 2 == 0) (s[mid - 1] + s[mid]) / 2 else s[mid]
    }
}
