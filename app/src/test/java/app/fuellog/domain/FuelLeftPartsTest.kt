package app.fuellog.domain

import app.fuellog.data.*
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class FuelLeftPartsTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 31)
    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    private var n = 0

    private fun car(type: VehicleType = VehicleType.CAR, cap: Double? = 28.0) =
        Vehicle("v", "v", type, FuelType.PETROL, cap, 4.0, 900.0, 0, false, 0, 0, null, "d")
    private fun fill(d: LocalDate, odo: Double, litres: Double, full: Boolean = false) = FuelEntry(
        "e${n++}", "v", ms(d), odo, litres * 100, 100.0, litres, full, false, null, null, "d", "P", 0, 0)
    private fun reading(d: LocalDate, odo: Double) = OdometerReading("r${n++}", "v", ms(d), odo, 0, 0, null, "d")

    @Test fun fullTankThenUpdateSubtractsDriven() {
        // Full tank (28 L) at 1000 km, 20 km/l assumed; an update at 1200 km today means 10 L burned.
        val f = listOf(fill(today.minusDays(10), 1000.0, 28.0, full = true))
        val est = FuelLeft.estimate(car(), f, emptyList(), listOf(reading(today, 1200.0)), 20.0, ms(today))!!
        assertTrue(est.known)
        assertEquals(18.0, est.litres, 1e-6)
        assertEquals(360.0, est.rangeKm!!, 1e-6)
        assertEquals(0.0, est.projectedKm, 1e-6) // reading is from today
    }

    @Test fun projectsUsualDailyDistance() {
        // 30 km/day history; last reading 5 days ago -> 150 km projected -> 7.5 L at 20 km/l.
        val f = listOf(
            fill(today.minusDays(25), 1000.0, 10.0),
            fill(today.minusDays(15), 1300.0, 28.0, full = true),
        )
        val r = listOf(reading(today.minusDays(5), 1600.0))
        val est = FuelLeft.estimate(car(), f, emptyList(), r, 20.0, ms(today))!!
        assertEquals(30.0, est.kmPerDay!!, 1e-6)
        assertEquals(150.0, est.projectedKm, 1e-6)
        assertEquals(28.0 - 15.0 - 7.5, est.litres, 1e-6)
        assertEquals(1750.0, est.estimatedOdometer, 1e-6)
    }

    @Test fun neverProjectsBelowEmpty() {
        val f = listOf(fill(today.minusDays(200), 1000.0, 28.0, full = true), fill(today.minusDays(100), 3000.0, 28.0, full = true))
        val est = FuelLeft.estimate(car(), f, emptyList(), emptyList(), 20.0, ms(today))!!
        assertEquals(0.0, est.litres, 1e-9)
        assertTrue(est.projectedKm <= 28.0 * 20.0 + 1e-6)
    }

    @Test fun noRefuelsNoEstimate() =
        assertNull(FuelLeft.estimate(car(), emptyList(), emptyList(), emptyList(), 20.0, ms(today)))

    @Test fun moneyReceivedIsNegative() {
        val x = Expense("x", "v", 0, ExpenseCategory.INCOME, 500.0, null, null, "d", "P", 0, 0)
        assertEquals(-500.0, x.signedAmount, 0.0)
        assertEquals(500.0, x.copy(category = ExpenseCategory.CHALLAN).signedAmount, 0.0)
    }

    private fun part(fitted: LocalDate, odo: Double?, km: Double?, months: Int?, warranty: LocalDate? = null) = Part(
        id = "p", vehicleId = "v", kind = PartKind.TYRES, customName = null, brand = null, fittedDate = ms(fitted),
        fittedOdometer = odo, lifeKm = km, lifeMonths = months, warrantyUntil = warranty?.let { ms(it) }, note = null,
        createdAt = 0, updatedAt = 0, deviceId = "d")

    @Test fun partWearUsesWhicheverComesFirst() {
        // 36,000 of 40,000 km (90%) but only 12 of 60 months: due soon by km.
        val s = Parts.state(part(today.minusMonths(12), 10_000.0, 40_000.0, 60), 46_000.0, today, zone)
        assertEquals(36_000.0, s.ageKm!!, 1e-6)
        assertEquals(DueStatus.DUE_SOON, s.status)
        assertEquals(4_000.0, s.kmLeft!!, 1e-6)
    }

    @Test fun partOverdueByAge() {
        val s = Parts.state(part(today.minusMonths(50), null, null, 48), 0.0, today, zone)
        assertEquals(DueStatus.OVERDUE, s.status)
        assertNull(s.ageKm)
    }

    @Test fun warrantyDaysLeft() {
        val s = Parts.state(part(today.minusMonths(1), 0.0, null, null, warranty = today.plusDays(20)), 0.0, today, zone)
        assertEquals(20L, s.warrantyDaysLeft)
        assertEquals(DueStatus.OK, s.status)
        assertNull(s.used)
    }

    @Test fun typicalLifeByVehicleType() {
        assertEquals(40_000, PartKind.TYRES.lifeKm(VehicleType.CAR))
        assertEquals(20_000, PartKind.TYRES.lifeKm(VehicleType.SCOOTER))
        assertNull(PartKind.WIPER_BLADES.lifeMonths(VehicleType.SCOOTER))
    }

    @Test fun replacedPartsAreNotCurrent() {
        val a = part(today.minusYears(3), 0.0, 40_000.0, null).copy(id = "a", replacedAt = ms(today))
        val b = part(today, 30_000.0, 40_000.0, null).copy(id = "b")
        assertEquals(listOf("b"), Parts.current(listOf(a, b), "v").map { it.id })
    }
}
