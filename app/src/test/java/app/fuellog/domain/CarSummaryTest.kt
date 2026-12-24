package app.fuellog.domain

import app.fuellog.data.*
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.*
import org.junit.Test

class CarSummaryTest {
    private val zone = ZoneOffset.UTC
    private val today = LocalDate.of(2026, 12, 23)
    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()
    private var n = 0

    private fun car(id: String = "v", type: VehicleType = VehicleType.CAR, cap: Double? = 28.0, reserve: Double? = 4.0, created: Long = 0, archived: Boolean = false) =
        Vehicle(id, id, type, FuelType.PETROL, cap, reserve, 900.0, 0, archived, created, 0, null, "d")
    private fun fill(d: LocalDate, odo: Double, litres: Double, light: Boolean = false, full: Boolean = false) = FuelEntry(
        "e${n++}", "v", ms(d), odo, litres * 100, 100.0, litres, full, light, null, null, "d", "P", 0, 0)
    private fun cost(d: LocalDate, amount: Double, odo: Double?) =
        Expense("x${n++}", "v", ms(d), ExpenseCategory.SERVICE, amount, odo, null, "d", "P", 0, 0)
    private fun build(v: Vehicle, f: List<FuelEntry>, x: List<Expense> = emptyList(), r: List<Reminder> = emptyList(), d: List<VehicleDocument> = emptyList()) =
        CarSummary.build(v, f, x, r, d, ms(today), zone)

    // Two full tanks, 400 km on 20 L: exactly 20 km/l.
    private val fulls = listOf(fill(today.minusDays(40), 1000.0, 20.0, full = true), fill(today.minusDays(6), 1400.0, 20.0, full = true))

    @Test fun fullTankGivesWholeTankOfRange() {
        val s = build(car(), fulls)
        assertEquals(28.0, s.litresLeft!!, 1e-9)
        assertTrue(s.litresKnown)
        assertEquals(560.0, s.rangeKm!!, 1e-9)
        assertEquals(ms(today.minusDays(6)), s.lastFill)
    }

    @Test fun partFillAddsToWhatWasLeft() {
        // 200 km after the full tank burns 10 L: 18 left, plus 5.
        val s = build(car(), fulls + fill(today.minusDays(1), 1600.0, 5.0))
        assertEquals(23.0, s.litresLeft!!, 1e-9)
    }

    @Test fun fuelLightMeansReservePlusFill() =
        assertEquals(9.0, build(car(), fulls + fill(today, 1900.0, 5.0, light = true)).litresLeft!!, 1e-9)

    @Test fun neverMoreThanTheTankNorLessThanTheLastFill() {
        assertEquals(28.0, build(car(), fulls + fill(today, 1420.0, 25.0)).litresLeft!!, 1e-9)
        assertEquals(5.0, build(car(), fulls + fill(today, 5000.0, 5.0)).litresLeft!!, 1e-9)
    }

    @Test fun laterServiceReadingMovesTheStartingPoint() {
        val s = build(car(), fulls, listOf(cost(today.minusDays(2), 1500.0, 1500.0)))
        assertEquals(1500.0, s.odometer, 0.0)
        assertEquals(ms(today.minusDays(2)), s.asOf)
        assertEquals(23.0, s.litresLeft!!, 1e-9)
    }

    @Test fun firstRefuelHasNoRangeYet() {
        val s = build(car(), listOf(fill(today, 1000.0, 10.0)))
        assertEquals(10.0, s.litresLeft!!, 1e-9)
        assertFalse(s.litresKnown)
        assertNull(s.kmpl); assertNull(s.rangeKm)
    }

    @Test fun newCarWithNothingLogged() {
        val s = build(car(), emptyList())
        assertNull(s.litresLeft); assertNull(s.asOf); assertNull(s.lastFill); assertNull(s.service); assertNull(s.document)
        assertEquals(900.0, s.odometer, 0.0)
        assertEquals(0.0, s.monthTotal, 0.0)
    }

    @Test fun monthCountsOnlyThisMonth() {
        val s = build(car(), fulls, listOf(cost(today, 300.0, null), cost(today.minusMonths(1), 999.0, null)))
        assertEquals(2000.0, s.monthFuel, 0.0)
        assertEquals(2300.0, s.monthTotal, 0.0)
    }

    @Test fun mostUrgentServiceAndDocument() {
        fun rem(t: String, km: Double) = Reminder(t, "v", t, km, null, 1000.0, ms(today), 0, 0, null, "d")
        fun doc(t: DocumentType, d: LocalDate) = VehicleDocument(t.name, "v", t, null, ms(d), null, 0, 0, null, "d")
        val s = build(car(), fulls, r = listOf(rem("Tyres", 10_000.0), rem("Oil", 1040.0)),
            d = listOf(doc(DocumentType.INSURANCE, today.plusDays(90)), doc(DocumentType.PUC, today.plusDays(12))))
        assertEquals("Oil", s.service!!.title)
        assertEquals(640.0, s.service!!.kmLeft!!, 1e-9)
        assertEquals("PUC certificate", s.document!!.title)
        assertEquals(12L, s.document!!.daysLeft)
    }

    @Test fun picksTheCarNotTheScooter() {
        val scooter = car("s", VehicleType.SCOOTER)
        val car1 = car("k", created = 5); val other = car("o", created = 9); val old = car("a", archived = true)
        assertEquals("k", CarSummary.pick(listOf(scooter, car1, other, old), "s")!!.id)
        assertEquals("o", CarSummary.pick(listOf(scooter, car1, other), "o")!!.id)
        assertEquals("s", CarSummary.pick(listOf(scooter), null)!!.id)
        assertNull(CarSummary.pick(emptyList(), null))
    }
}
