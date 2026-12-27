package app.fuellog.domain

import app.fuellog.data.BackupCodec
import app.fuellog.data.BackupData
import app.fuellog.data.BackupFormatException
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DualFuelTest {
    private val day = 86_400_000L
    private var n = 0
    private fun car(second: FuelType? = FuelType.CNG, fuel: FuelType = FuelType.PETROL, kg: Double? = 9.0) =
        Vehicle("v", "Car", VehicleType.CAR, fuel, 28.0, 4.0, 0.0, 0, createdAt = 0, updatedAt = 0, deviceId = "d", secondFuel = second, cngCapacityKg = kg)
    private fun e(d: Int, odo: Double, qty: Double, fuel: FuelType?, price: Double = if (fuel == FuelType.CNG) 80.0 else 100.0, full: Boolean = fuel == FuelType.CNG) =
        FuelEntry("e${n++}", "v", d * day, odo, qty * price, price, qty, full, false, null, null, "d", "P", 0, 0, fuel = fuel)

    /** Drives with known mileage: [share] of each stretch on petrol, CNG filled to the top every 200 km, 5 L of petrol when it runs low. */
    private fun drive(share: Double, kmpkg: Double, kmpl: Double, stretches: Int = 60, startDay: Int = 0, startOdo: Double = 1000.0): List<FuelEntry> {
        val out = mutableListOf(e(startDay, startOdo, 8.0, FuelType.CNG), e(startDay, startOdo, 5.0, FuelType.PETROL))
        var burned = 0.0
        for (i in 1..stretches) {
            val odo = startOdo + i * 200
            burned += 200 * share / kmpl
            out += e(startDay + i * 5, odo, 200 * (1 - share) / kmpkg, FuelType.CNG)
            if (burned >= 5) { out += e(startDay + i * 5, odo, burned, FuelType.PETROL); burned = 0.0 }
        }
        return out
    }

    @Test fun findsTheTrueCngMileage() {
        listOf(0.03, 0.10, 0.25).forEach { share ->
            val s = MileageEngine.stats(car(), drive(share, 26.0, 19.0))
            assertEquals("share $share", 26.0, s.average!!, 26.0 * 0.02)
            assertEquals(FuelType.CNG, s.fuel)
            assertFalse(s.averageExact)
            assertTrue(s.dual!!.petrolCounted)
        }
    }

    @Test fun costPerKmAddsBothFuels() {
        val s = MileageEngine.stats(car(), drive(0.10, 26.0, 19.0))
        assertEquals(0.9 / 26 * 80 + 0.1 / 19 * 100, s.fuelCostPerKm!!, 0.05)
        assertEquals(s.fuelCostPerKm!!, s.dual!!.cngCostPerKm!! + s.dual!!.petrolCostPerKm!!, 1e-9)
        assertEquals(12_000.0, s.distance, 1e-9)
        assertEquals(s.totalSpent, s.dual!!.cngSpent + s.dual!!.petrolSpent, 1e-6)
    }

    @Test fun petrolMileageFromBeforeTheKitIsUsed() {
        // A thirsty car: 12 km/l on petrol, which the usual ratio would miss.
        val before = (0..5).map { e(it * 5, 1000.0 + it * 240, 20.0, null) }
        val s = MileageEngine.stats(car(), before + drive(0.2, 24.0, 12.0, startDay = 40, startOdo = 2400.0))
        assertEquals(12.0, s.dual!!.petrolMileage!!, 1e-9)
        assertEquals(24.0, s.average!!, 0.5)
    }

    @Test fun petrolOnlyUntilTheFirstCngFill() {
        val petrol = (0..3).map { e(it * 5, 1000.0 + it * 300, 15.0, null) }
        val s = MileageEngine.stats(car(), petrol)
        assertNull(s.dual)
        assertEquals(FuelType.PETROL, s.fuel)
        assertEquals(MileageEngine.stats(car(null), petrol), s)
    }

    @Test fun oneFillOrNoPetrolYet() {
        val first = MileageEngine.stats(car(), listOf(e(0, 1000.0, 8.0, FuelType.CNG)))
        assertNull(first.average)
        assertNotNull(first.dual)
        val s = MileageEngine.stats(car(), listOf(e(0, 1000.0, 8.0, FuelType.CNG), e(5, 1208.0, 8.0, FuelType.CNG)))
        assertEquals(26.0, s.average!!, 1e-9)
        assertFalse(s.dual!!.petrolCounted)
        assertEquals(1208.0 + 9 * 26, s.nextRefuel!!.atOdometer, 1e-9)
    }

    @Test fun nextFillCountsFromTheLastCngOne() {
        val s = MileageEngine.stats(car(), drive(0.1, 26.0, 19.0, 10) + e(52, 3050.0, 5.0, FuelType.PETROL))
        assertEquals(3000.0, s.nextRefuel!!.after.odometer, 1e-9)
        assertEquals(3000.0 + 9 * 26 / 0.9, s.nextRefuel!!.atOdometer, 1e-6)
    }

    @Test fun homeScreenShowsCng() {
        val now = 52 * day
        fun build(v: Vehicle, l: List<FuelEntry>) = CarSummary.build(v, l, emptyList(), emptyList(), emptyList(), now)
        val list = drive(0.1, 26.0, 19.0, 10) + e(52, 3052.0, 5.0, FuelType.PETROL)
        val s = build(car(), list)
        assertEquals(3052.0, s.odometer, 1e-9)
        assertEquals(9.0, s.tankLitres!!, 1e-9)
        assertEquals(9.0 - 52 / s.kmpl!!, s.litresLeft!!, 1e-9)
        assertTrue(s.litresKnown)
        assertEquals(8.0, build(car(kg = null), list).tankLitres!!, 1e-9)
        assertEquals("kg", s.fuelUnit)
        assertEquals("kg", build(car(null, FuelType.CNG), listOf(e(0, 1000.0, 8.0, null))).fuelUnit)
        assertEquals("L", build(car(), listOf(e(0, 1000.0, 20.0, FuelType.PETROL))).fuelUnit)
    }

    @Test fun priceIsComparedWithTheSameFuel() {
        val v = car()
        val others = listOf(e(0, 1000.0, 5.0, FuelType.PETROL), e(1, 1100.0, 8.0, FuelType.CNG))
        fun jump(price: Double, fuel: FuelType) = RefuelValidator.check(1200.0, 2 * day, 5.0, price, 0.0, null, others, null) { it.fuelFor(v) == fuel }
        assertEquals(0, jump(101.0, FuelType.PETROL).size)
        assertEquals(1, jump(101.0, FuelType.CNG).size)
    }

    /** Older apps read a backup unless it has a car they would get wrong. */
    @Test fun olderAppsAreOnlyKeptOutWhenNeeded() {
        val plain = BackupData(exportedAt = 1, deviceName = "x", vehicles = listOf(car(null)))
        val dual = plain.copy(vehicles = listOf(car()), fuelEntries = listOf(e(0, 1.0, 1.0, FuelType.CNG)), schema = BackupData.DUAL_FUEL_SCHEMA)
        assertEquals(2, plain.schema)
        assertEquals(3, BackupData(exportedAt = 1, deviceName = "x", vehicles = listOf(car())).schema)
        assertEquals(dual, BackupCodec.decode(BackupCodec.encode(dual)))
        // The fuel names an older app knows stay the only ones in the main field, so it gets as far as "update the app".
        assertTrue("\"fuelType\":\"PETROL\"" in BackupCodec.encode(dual))
        try { BackupCodec.decode(BackupCodec.encode(dual.copy(schema = 4))); org.junit.Assert.fail() } catch (e: BackupFormatException) { }
    }

    @Test fun correctingASingleFuelVehicleIgnoresTheMark() {
        assertEquals(FuelType.DIESEL, e(0, 1.0, 1.0, FuelType.CNG).fuelFor(car(null, FuelType.DIESEL)))
        assertEquals(FuelType.PETROL, e(0, 1.0, 1.0, null).fuelFor(car()))
    }
}
