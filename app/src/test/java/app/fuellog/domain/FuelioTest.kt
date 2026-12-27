package app.fuellog.domain

import app.fuellog.data.Expense
import app.fuellog.data.ExpenseCategory
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.Fuelio
import app.fuellog.data.FuelioRefuel
import app.fuellog.data.NotFuelioException
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleType
import java.time.Instant
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FuelioTest {
    private val utc = ZoneOffset.UTC
    private fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(utc).toLocalDate().toString()

    private fun file(
        log: String, dist: Int = 0, fuel: Int = 0, type: Int = 100, tank: String = "28.0", format: String = "yyyy-MM-dd", costs: String = "",
    ) = """
"## Vehicle"
"Name","Description","DistUnit","FuelUnit","ConsumptionUnit","ImportCSVDateFormat","VIN","Insurance","Plate","Make","Model","Year","TankCount","Tank1Type","Tank2Type","Active","Tank1Capacity","Tank2Capacity"
"Family car","","$dist","$fuel","0","$format","","","","","","2018","1","$type","0","1","$tank","0.0"
"## Log"
"Data","Odo (km)","Fuel (litres)","Full","Price (optional)","l/100km (optional)","latitude (optional)","longitude (optional)","City (optional)","Notes (optional)","Missed","TankNumber","FuelType","VolumePrice","StationID (optional)","ExcludeDistance","UniqueId","TankCalc"
$log
$costs""".trim()

    /** One log row. Fuelio writes the newest first. */
    private fun row(date: String, odo: String, l: String, price: String, full: Int = 1, missed: Int = 0, tank: Int = 1, unit: String = "0.0", city: String = "", note: String = "") =
        "\"$date\",\"$odo\",\"$l\",\"$full\",\"$price\",\"0.0\",\"0\",\"0\",\"$city\",\"$note\",\"$missed\",\"$tank\",\"0\",\"$unit\",\"0\",\"0\",\"1\",\"0.0\""

    @Test fun readsVehicleAndRefuelsOldestFirst() {
        val f = Fuelio.read(file(row("2026-12-14", "48210", "28.5", "2707.5", city = "HP, Main \"\"Rd\"\"", note = "two\nlines") + "\n" + row("2026-11-27 18:30", "47752", "25", "2375", full = 0)), utc)
        assertEquals("Family car", f.vehicleName)
        assertEquals(FuelType.PETROL, f.fuelType)
        assertTrue(f.fuelTypeKnown)
        assertEquals(28.0, f.tankCapacityL!!, 1e-9)
        assertEquals(listOf(47752.0, 48210.0), f.refuels.map { it.odometer })
        val last = f.refuels[1]
        assertEquals("2026-12-14", day(last.dateTime))
        assertEquals(2707.5, last.amount, 1e-9)
        assertEquals(95.0, last.pricePerUnit, 1e-9)
        assertEquals("HP, Main \"Rd\"", last.station)
        assertEquals("two\nlines", last.note)
        assertTrue(last.isTankFull)
        assertFalse(f.refuels[0].isTankFull)
        assertEquals("2026-11-27T18:30:00Z", Instant.ofEpochMilli(f.refuels[0].dateTime).toString())
    }

    /** The older layout: headings padded with commas, no quotes, dates with dots, no tank sizes. */
    @Test fun readsOlderLayout() {
        val text = "\uFEFF## Vehicle,,,,,,,,,,,,,,\r\nName,Description,DistUnit,FuelUnit,ConsumptionUnit,ImportCSVDateFormat,VIN,Insurance,Plate,Make,Model,Year,TankCount,Tank1Type,Tank2Type,Active\r\n" +
            "\"Old car\",,0,0,0,dd.MM.yyyy,,,,,,,1,200,,1\r\n## Log,,,,,,,,,,,,,\r\n" +
            "Data,Odo(km),Fuel(litres),Full,Price(optional),l/100km(optional),latitude(optional),longitude(optional),City(optional),Notes(optional),Missed,TankNumber,FuelType,VolumePrice\r\n" +
            "03.04.2021,1200,20.5,1,1845,,,,,,0,1,,90\r\n"
        val f = Fuelio.read(text, utc)
        assertEquals("Old car", f.vehicleName)
        assertEquals(FuelType.DIESEL, f.fuelType)
        assertNull(f.tankCapacityL)
        assertEquals("2021-04-03", day(f.refuels.single().dateTime))
        assertEquals(90.0, f.refuels.single().pricePerUnit, 1e-9)
    }

    /** The layout Fuelio writes in late 2026: times on dates, guid and weather columns, sections after the costs. */
    @Test fun readsCurrentLayout() {
        val text = """
"## Vehicle"
"Name","Description","DistUnit","FuelUnit","ConsumptionUnit","ImportCSVDateFormat","VIN","Insurance","Plate","Make","Model","Year","TankCount","Tank1Type","Tank2Type","Active","Tank1Capacity","Tank2Capacity","FuelUnitTank2","FuelConsumptionTank2","guid","lastupdated"
"Car","","0","0","0","yyyy-MM-dd HH:mm","","","","","",,"1","0","0","1","28.0","0.0","0","0","g1","1775101020000"
"## Log"
"Data","Odo (km)","Fuel (litres)","Full","Price (optional)","l/100km (optional)","latitude (optional)","longitude (optional)","City (optional)","Notes (optional)","Missed","TankNumber","FuelType","VolumePrice","StationID (optional)","ExcludeDistance","UniqueId","TankCalc","Weather","guid","lastupdated"
"2026-12-14 18:15","48210.0","28.5","1","2707.5",,"0.0","0.0","Pump, Town","","0","1","210","95.0","1","0.0","2","0.0",,"g2","1"
"2026-11-27 09:05","47752.0","25.0","1","2375.0","","0.0","0.0","","","0","1","210","95.0","0","0.0","1","0.0","","g3","1"
"## CostCategories"
"CostTypeID","Name","priority","color","guid","lastupdated"
"8","Tickets/Fines","0","","g4","1"
"## Costs"
"CostTitle","Date","Odo","CostTypeID","Notes","Cost","flag","idR","read","RemindOdo","RemindDate","isTemplate","RepeatOdo","RepeatMonths","isIncome","UniqueId","guid","lastupdated"
"Fine","2026-12-01 10:00","0","8","","500.0","0","0","0","0","2011-01-01","0","0","0","0","1","g5","1"
"## FavStations"
"NameBrand","Latitude","Longitude","StationID","Description","CountryCode","guid","lastupdated"
"Pump","0.0","0.0","1","","IN","g6","1"
"## Category"
"IdCategory","Name","guid","lastupdated"
"1","Trip","g7","1"
""".trim()
        val f = Fuelio.read(text, utc)
        assertEquals(FuelType.DIESEL, f.fuelType) // the vehicle has none, the refuels do
        assertTrue(f.fuelTypeKnown)
        assertEquals(2, f.refuelsFound)
        assertEquals(listOf(47752.0, 48210.0), f.refuels.map { it.odometer })
        assertEquals(listOf(false, false), f.refuels.map { it.missedBefore })
        assertEquals("2026-12-14T18:15:00Z", Instant.ofEpochMilli(f.refuels[1].dateTime).toString())
        assertEquals(500.0, f.costs.single().amount, 0.0)
        assertNull(f.costs.single().odometer)
        assertEquals(mapOf("Tickets/Fines" to 1), f.unknownCategories)
    }

    private fun dualFile(t1: Int = 100, t2: Int = 500) = file(listOf(
        row("2026-01-20", "1600", "8", "640", tank = 2), row("2026-01-20", "1600", "5", "500"), row("2026-01-10", "1300", "8.5", "680", tank = 2),
        row("2026-01-01", "1000", "20", "2000")).joinToString("\n"), type = t1).replace("\"$t1\",\"0\",\"1\",\"28.0\",\"0.0\"", "\"$t1\",\"$t2\",\"1\",\"28.0\",\"9.0\"")

    @Test fun readsPetrolAndCng() {
        val f = Fuelio.read(dualFile(), utc)
        assertEquals(FuelType.PETROL to FuelType.CNG, f.fuelType to f.secondFuel)
        assertEquals(28.0 to 9.0, f.tankCapacityL to f.cngCapacityKg)
        assertEquals(0, f.secondTank)
        assertEquals(listOf(8.0, 8.5), f.refuels.filter { it.fuel == FuelType.CNG }.map { it.litres }.sorted())
        assertEquals(4, f.refuelsFound)
        assertTrue(f.refuels.none { it.missedBefore })
        // CNG as the first tank is the same car; the petrol tank is then the second one.
        val swapped = Fuelio.read(dualFile(500, 100), utc)
        assertEquals(FuelType.PETROL to FuelType.CNG, swapped.fuelType to swapped.secondFuel)
        assertEquals(9.0 to 28.0, swapped.tankCapacityL to swapped.cngCapacityKg)
        assertEquals(2, swapped.refuels.count { it.fuel == FuelType.CNG })
        // Petrol + LPG can't be kept: the LPG stays out.
        val lpg = Fuelio.read(dualFile(100, 400), utc)
        assertNull(lpg.secondFuel)
        assertEquals(2, lpg.secondTank)
    }

    @Test fun petrolAndCngBoughtTogetherAreTwoRefuels() {
        val f = Fuelio.read(dualFile(), utc)
        fun car(fuel: FuelType, second: FuelType?) = Vehicle("v", "C", VehicleType.CAR, fuel, null, null, 0.0, 0, createdAt = 0, updatedAt = 0, deviceId = "d", secondFuel = second)
        fun saved(list: List<FuelioRefuel>, mark: Boolean) = list.map { FuelEntry("x", "v", it.dateTime, it.odometer, it.amount, it.pricePerUnit, it.litres, true, false, null, null, "d", "P", 0, 0, fuel = it.fuel.takeIf { mark }) }
        val petrolSoFar = saved(f.refuels.filter { it.fuel == FuelType.PETROL }, mark = false)
        // Only petrol is there yet: both CNG fills are new, also the one on the same day and odometer as petrol.
        assertEquals(listOf(8.5, 8.0), Fuelio.newRefuels(f, petrolSoFar, car(FuelType.PETROL, null), utc).map { it.litres })
        assertEquals(0, Fuelio.newRefuels(f, saved(f.refuels, true), car(FuelType.PETROL, FuelType.CNG), utc).size)
        assertEquals(2, Fuelio.newRefuels(f, emptyList(), car(FuelType.CNG, null), utc).size)
        assertEquals(4, Fuelio.newRefuels(f, emptyList(), null, utc).size)
    }

    @Test fun convertsMilesAndGallons() {
        val us = Fuelio.read(file(row("2026-01-01", "1000", "10", "40"), dist = 1, fuel = 1, tank = "12"), utc)
        assertEquals(1609.344, us.refuels[0].odometer, 1e-6)
        assertEquals(37.85411784, us.refuels[0].litres, 1e-6)
        assertEquals(40 / 37.85411784, us.refuels[0].pricePerUnit, 1e-9)
        assertEquals(45.42494, us.tankCapacityL!!, 1e-4)
        assertEquals(45.4609, Fuelio.read(file(row("2026-01-01", "1000", "10", "40"), fuel = 2), utc).refuels[0].litres, 1e-6)
    }

    @Test fun leavesOutRefuelsWithoutPriceAndMarksTheGap() {
        val f = Fuelio.read(file(listOf(row("2026-01-30", "1900", "20", "2000"), row("2026-01-20", "1600", "20", "0"), row("2026-01-10", "1300", "20", "2000"), row("2026-01-01", "1000", "20", "2000")).joinToString("\n")), utc)
        assertEquals(4, f.refuelsFound)
        assertEquals(1, f.withoutPrice)
        assertEquals(listOf(false, false, true), f.refuels.map { it.missedBefore })
        assertEquals(0, f.markedMissed)
    }

    @Test fun usesUnitPriceWhenTotalIsMissing() {
        val f = Fuelio.read(file(row("2026-01-01", "1000", "20", "0", unit = "95")), utc)
        assertEquals(1900.0, f.refuels.single().amount, 1e-9)
    }

    @Test fun unreadableRowsAreCountedNotFatal() {
        val f = Fuelio.read(file(listOf(row("2026-01-20", "1600", "20", "2000"), row("soon", "1300", "20", "2000"), row("2026-01-01", "1000", "20", "2000")).joinToString("\n")), utc)
        assertEquals(1, f.unreadable)
        assertEquals(listOf(false, true), f.refuels.map { it.missedBefore })
    }

    @Test fun missedFlagAndSecondTank() {
        val f = Fuelio.read(file(listOf(row("2026-01-20", "1600", "20", "2000", missed = 1), row("2026-01-10", "1300", "8", "700", tank = 2), row("2026-01-01", "1000", "20", "2000")).joinToString("\n")), utc)
        assertEquals(1, f.markedMissed)
        assertEquals(1, f.secondTank)
        assertEquals(listOf(false, true), f.refuels.map { it.missedBefore })
    }

    @Test fun fuelTypesWithoutAMatchAreFlagged() {
        assertEquals(FuelType.CNG, Fuelio.read(file(row("2026-01-01", "1", "1", "1"), type = 501), utc).fuelType)
        assertFalse(Fuelio.read(file(row("2026-01-01", "1", "1", "1"), type = 400), utc).fuelTypeKnown)
        assertFalse(Fuelio.read(file(row("2026-01-01", "1", "1", "1"), type = 0), utc).fuelTypeKnown)
    }

    private val costs = """
"## CostCategories"
"CostTypeID","Name","priority","color"
"1","Service","0",""
"5","Parking","0",""
"50","Accessories","0",""
"## Costs"
"CostTitle","Date","Odo","CostTypeID","Notes","Cost","flag","idR","read","RemindOdo","RemindDate","isTemplate","RepeatOdo","RepeatMonths","isIncome","UniqueId"
"Seat covers","2026-02-02","1500","50","red","1500","0","0","1","0","2011-01-01","0","0","0","0","1"
"Mall","2026-02-03","0","5","","50","0","0","1","0","2011-01-01","0","0","0","0","2"
"Mall","2026-02-03","0","5","","50","0","0","1","0","2011-01-01","0","0","0","0","3"
"Oil","2026-06-01","9000","1","","0","0","0","1","9000","2026-06-01","1","0","0","0","4"
"Sold rack","2026-03-01","0","1","","900","0","0","1","0","2011-01-01","0","0","0","1","5"
""".trim()

    @Test fun readsCostsWithoutTemplatesAndIncome() {
        val f = Fuelio.read(file(row("2026-01-01", "1000", "20", "2000"), costs = costs), utc)
        assertEquals(3, f.costs.size)
        assertEquals(mapOf("Accessories" to 1), f.unknownCategories)
        assertEquals("Seat covers · Accessories · red", Fuelio.note(f.costs[0], ExpenseCategory.OTHER))
        assertNull(f.costs[1].odometer)
    }

    @Test fun categoriesByName() {
        assertEquals(ExpenseCategory.PARKING_TOLL, Fuelio.category("Parking"))
        assertEquals(ExpenseCategory.PARTS, Fuelio.category("Spare parts"))
        assertEquals(ExpenseCategory.SERVICE, Fuelio.category("Maintenance"))
        assertNull(Fuelio.category("Tickets/Fines"))
        assertNull(Fuelio.category("Party"))
    }

    @Test fun secondImportOfTheSameFileAddsNothing() {
        val f = Fuelio.read(file(row("2026-01-20", "1600", "20", "2000") + "\n" + row("2026-01-01", "1000", "20", "2000"), costs = costs), utc)
        val entries = f.refuels.map { FuelEntry("x${it.odometer}", "v", it.dateTime, it.odometer, it.amount, it.pricePerUnit, it.litres, true, false, null, null, "d", "P", 1, 1) }
        val expenses = f.costs.mapIndexed { i, c -> Expense("c$i", "v", c.date, ExpenseCategory.OTHER, c.amount, null, null, "d", "P", 1, 1) }
        assertEquals(0, Fuelio.newRefuels(f, entries, zone = utc).size)
        assertEquals(1, Fuelio.newRefuels(f, entries.drop(1), zone = utc).size)
        assertEquals(0, Fuelio.newCosts(f, expenses, utc).size)
        // Two equal parking costs on one day, only one of them here already: the other is still new.
        assertEquals(1, Fuelio.newCosts(f, expenses.drop(2), utc).filter { it.title == "Mall" }.size)
    }

    @Test fun otherFilesAreRefused() {
        listOf("", "Date,Amount\n2026-01-01,500\n", "{\"format\":\"fuellog-backup\"}", "## Vehicle\nName\nCar\n", "PK\u0003\u0004\u0000\u0000").forEach {
            assertTrue(it, runCatching { Fuelio.read(it, utc) }.exceptionOrNull() is NotFuelioException)
        }
    }

    @Test fun bigFileIsQuick() {
        val rows = (1..20_000).joinToString("\n") { row("2026-01-01", "${100_000 - it}", "20", "2000") }
        val start = System.nanoTime()
        assertEquals(20_000, Fuelio.read(file(rows), utc).refuels.size)
        assertTrue((System.nanoTime() - start) / 1e9 < 5)
    }
}
