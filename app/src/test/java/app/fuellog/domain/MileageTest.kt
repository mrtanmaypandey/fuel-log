package app.fuellog.domain

import app.fuellog.data.FuelEntry
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MileageTest {
    private var n = 0
    private fun e(day: Long, odo: Double, litres: Double, light: Boolean = false, full: Boolean = false, amount: Double = litres * 100) =
        FuelEntry(
            id = "e${n++}", vehicleId = "v", dateTime = day * DAY, odometer = odo, amount = amount,
            pricePerUnit = 100.0, litres = litres, isTankFull = full, isFuelLightOn = light,
            station = null, note = null, enteredByDeviceId = "d", enteredByName = "P", createdAt = 0, updatedAt = 0,
        )

    @Test fun fuelLightSegmentCountsFuelFromFirstUpToSecond() {
        // Light on at 1000, add 5 L; add 2 L at 1150; light on again at 1350.
        val s = MileageEngine.exactSegments(listOf(e(1, 1000.0, 5.0, light = true), e(3, 1150.0, 2.0), e(5, 1350.0, 4.0, light = true)))
        assertEquals(1, s.size)
        assertEquals(MileageMethod.FUEL_LIGHT, s[0].method)
        assertEquals(350.0 / 7.0, s[0].kmpl, 1e-9)
    }

    @Test fun tankFullSegmentCountsFuelAfterFirstThroughSecond() {
        val s = MileageEngine.exactSegments(listOf(e(1, 1000.0, 20.0, full = true), e(3, 1200.0, 5.0), e(5, 1400.0, 15.0, full = true)))
        assertEquals(1, s.size)
        assertEquals(MileageMethod.TANK_FULL, s[0].method)
        assertEquals(400.0 / 20.0, s[0].kmpl, 1e-9)
    }

    @Test fun unsortedInputIsHandled() {
        val s = MileageEngine.exactSegments(listOf(e(5, 1350.0, 4.0, light = true), e(1, 1000.0, 5.0, light = true)))
        assertEquals(350.0 / 5.0, s.single().kmpl, 1e-9)
    }

    @Test fun estimateNeedsThreeRefuels() {
        assertNull(MileageEngine.estimate(listOf(e(1, 1000.0, 5.0), e(2, 1200.0, 5.0))))
        // 3 refuels of 5 L, 400 km covered by the first two fills.
        assertEquals(40.0, MileageEngine.estimate(listOf(e(1, 1000.0, 5.0), e(2, 1200.0, 5.0), e(3, 1400.0, 5.0)))!!, 1e-9)
    }

    @Test fun rollingPointsStartAtThirdRefuel() {
        val list = (0 until 8).map { e(it.toLong(), 1000.0 + it * 200, 5.0) }
        val pts = MileageEngine.rollingPoints(list, window = 6)
        assertEquals(6, pts.size)
        pts.forEach { assertEquals(40.0, it.kmpl, 1e-9) }
    }

    @Test fun statsPreferExactAverage() {
        val list = listOf(e(1, 1000.0, 5.0, light = true), e(2, 1200.0, 5.0), e(3, 1400.0, 4.0, light = true), e(4, 1600.0, 5.0))
        val st = MileageEngine.stats(list, tankCapacity = 5.3, reserve = 1.0)
        assertTrue(st.averageExact)
        assertEquals(400.0 / 10.0, st.average!!, 1e-9)
        assertEquals(1, st.exactCount)
        assertFalse(st.latestExact) // last refuel isn't a reference point
        assertEquals(600.0, st.distance, 1e-9)
        assertEquals((500.0 + 500 + 400) / 600.0, st.fuelCostPerKm!!, 1e-9)
    }

    @Test fun statsFallBackToEstimate() {
        val list = (0 until 4).map { e(it.toLong(), 1000.0 + it * 250, 5.0) }
        val st = MileageEngine.stats(list, null, null)
        assertFalse(st.averageExact)
        assertEquals(50.0, st.average!!, 1e-9)
        assertEquals(250.0, st.avgKmBetween!!, 1e-9)
    }

    @Test fun rangeFilterUsesPreviousRefuelAsStart() {
        val list = (0 until 6).map { e(it * 10L, 1000.0 + it * 200, 5.0) }
        val st = MileageEngine.stats(list, null, null, from = 30 * DAY)
        assertEquals(3, st.entryCount)
        assertEquals(600.0, st.distance, 1e-9) // from the day-20 refuel to the day-50 one
        assertEquals(1500.0, st.totalSpent, 1e-9)
    }

    @Test fun missedRefuelEndsAnExactStretch() {
        val list = listOf(
            e(1, 1000.0, 20.0, full = true), e(2, 1400.0, 20.0, full = true),
            e(3, 2200.0, 20.0, full = true).copy(missedBefore = true), e(4, 2600.0, 20.0, full = true),
        )
        assertEquals(listOf(20.0, 20.0), MileageEngine.exactSegments(list).map { it.kmpl })
        val st = MileageEngine.stats(list, null, null)
        assertEquals(20.0, st.average!!, 1e-9)
        assertEquals(1600.0, st.distance, 1e-9) // still driven
        assertEquals(5.0, st.fuelCostPerKm!!, 1e-9)
        assertEquals(400.0, st.avgKmBetween!!, 1e-9)
    }

    @Test fun missedRefuelIsLeftOutOfEstimates() {
        val list = listOf(e(1, 1000.0, 5.0), e(2, 1200.0, 5.0), e(3, 2000.0, 5.0).copy(missedBefore = true), e(4, 2200.0, 5.0))
        assertEquals(40.0, MileageEngine.estimate(list)!!, 1e-9)
    }

    @Test fun nextRefuelAfterFixedAmount() {
        val nr = MileageEngine.nextRefuel(e(1, 5000.0, 4.0, light = true), 50.0, 5.3, 1.0)
        assertEquals(200.0, nr.rangeKm, 1e-9)
        assertEquals(5200.0, nr.atOdometer, 1e-9)
        assertTrue(nr.untilLight)
    }

    @Test fun nextRefuelAfterFullTankUsesCapacityAboveReserve() {
        val nr = MileageEngine.nextRefuel(e(1, 5000.0, 20.0, full = true), 20.0, 28.0, 4.0)
        assertEquals(480.0, nr.rangeKm, 1e-9)
        assertTrue(nr.untilLight)
    }

    @Test fun monthlyFillsGapsAndAssignsDistanceToLaterMonth() {
        fun day(y: Int, m: Int, d: Int) = LocalDate.of(y, m, d).atStartOfDay(ZoneOffset.UTC).toEpochSecond() * 1000 / DAY
        val list = listOf(e(day(2026, 1, 10), 1000.0, 5.0), e(day(2026, 1, 25), 1200.0, 5.0), e(day(2026, 3, 5), 1500.0, 5.0))
        val months = MileageEngine.monthly(list, ZoneOffset.UTC)
        assertEquals(listOf(YearMonth.of(2026, 1), YearMonth.of(2026, 2), YearMonth.of(2026, 3)), months.map { it.month })
        assertEquals(1000.0, months[0].spent, 1e-9)
        assertEquals(200.0, months[0].km, 1e-9)
        assertEquals(0.0, months[1].km, 1e-9)
        assertEquals(300.0, months[2].km, 1e-9)
    }

    private companion object { const val DAY = 86_400_000L }
}
