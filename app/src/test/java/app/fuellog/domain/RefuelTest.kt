package app.fuellog.domain

import app.fuellog.data.FuelEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelMathTest {
    @Test fun litresFromAmountAndPrice() {
        assertEquals(4.7032, FuelMath.solve(Field.LITRES, 500.0, 106.31, null)!!, 0.0001)
    }

    @Test fun priceFromAmountAndLitres() {
        assertEquals(100.0, FuelMath.solve(Field.PRICE, 500.0, null, 5.0)!!, 0.0001)
    }

    @Test fun amountFromPriceAndLitres() {
        assertEquals(531.55, FuelMath.solve(Field.AMOUNT, null, 106.31, 5.0)!!, 0.0001)
    }

    @Test fun zeroPriceGivesNothing() {
        assertNull(FuelMath.solve(Field.LITRES, 500.0, 0.0, null))
    }

    @Test fun computedFieldIsTheOneNotRecentlyEdited() {
        assertEquals(Field.LITRES, FuelMath.computedField(listOf(Field.AMOUNT, Field.PRICE)))
        assertEquals(Field.PRICE, FuelMath.computedField(listOf(Field.LITRES, Field.AMOUNT, Field.PRICE)))
        assertEquals(Field.AMOUNT, FuelMath.computedField(listOf(Field.PRICE, Field.LITRES)))
        assertEquals(Field.LITRES, FuelMath.computedField(emptyList()))
        assertEquals(Field.LITRES, FuelMath.computedField(listOf(Field.PRICE)))
    }
}

class RefuelValidatorTest {
    private fun entry(day: Long, odo: Double, price: Double = 100.0) = FuelEntry(
        id = "e$day", vehicleId = "v", dateTime = day * DAY, odometer = odo, amount = 500.0,
        pricePerUnit = price, litres = 5.0, isTankFull = false, isFuelLightOn = false,
        station = null, note = null, enteredByDeviceId = "d", enteredByName = "Phone",
        createdAt = 0, updatedAt = 0,
    )

    private val history = listOf(entry(1, 1000.0), entry(5, 1200.0), entry(9, 1400.0), entry(13, 1600.0))

    private fun check(odo: Double?, day: Long, litres: Double? = 5.0, price: Double? = 100.0, tank: Double? = 28.0) =
        RefuelValidator.check(odo, day * DAY, litres, price, 900.0, tank, history, null)

    @Test fun cleanEntryHasNoIssues() {
        assertEquals(emptyList<RefuelIssue>(), check(1800.0, 17))
    }

    @Test fun odometerLowerThanPreviousBlocks() {
        val issues = check(1550.0, 17)
        assertTrue(issues.any { it is RefuelIssue.BelowPrevious && it.blocking })
    }

    @Test fun backdatedEntryAboveNextBlocks() {
        val issues = check(1450.0, 7)
        assertTrue(issues.any { it is RefuelIssue.AboveNext })
    }

    @Test fun backdatedEntryInRangeIsFine() {
        assertEquals(emptyList<RefuelIssue>(), check(1300.0, 7))
    }

    @Test fun belowStartBlocks() {
        assertTrue(RefuelValidator.check(800.0, DAY, 5.0, 100.0, 900.0, null, emptyList(), null)
            .any { it is RefuelIssue.BelowStart })
    }

    @Test fun litresOverTankWarns() {
        val issue = check(1800.0, 17, litres = 30.0).single()
        assertTrue(issue is RefuelIssue.OverTank && !issue.blocking)
    }

    @Test fun priceJumpWarns() {
        val issue = check(1800.0, 17, price = 120.0).single() as RefuelIssue.PriceJump
        assertEquals(20, issue.percent)
    }

    @Test fun smallPriceChangeIsFine() {
        assertEquals(emptyList<RefuelIssue>(), check(1800.0, 17, price = 110.0))
    }

    @Test fun longGapWarns() {
        val issue = check(2300.0, 17).single() as RefuelIssue.LongGap
        assertEquals(700.0, issue.distance, 0.0)
        assertEquals(200.0, issue.usual, 0.0)
    }

    @Test fun noGapCheckWithFewEntries() {
        val two = history.take(2)
        assertEquals(emptyList<RefuelIssue>(),
            RefuelValidator.check(5000.0, 17 * DAY, 5.0, 100.0, 900.0, 28.0, two, null))
    }

    @Test fun usesFallbackPriceWhenNoEarlierEntry() {
        val issues = RefuelValidator.check(1000.0, DAY, 5.0, 130.0, 900.0, null, emptyList(), 100.0)
        assertTrue(issues.single() is RefuelIssue.PriceJump)
    }

    private companion object { const val DAY = 86_400_000L }
}
