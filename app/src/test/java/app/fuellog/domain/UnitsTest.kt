package app.fuellog.domain

import app.fuellog.ui.common.Fmt
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class UnitsTest {
    @After fun reset() { Units.miles = false; Units.volume = Units.Volume.LITRE }

    @Test fun kmIsUnchanged() {
        assertEquals("44,202 km", Fmt.kmWhole(44_202.0))
        assertEquals("16.4 km/l", Fmt.kmpl(16.4))
        assertEquals(44_202.0, Fmt.parseDist("44202")!!, 0.0)
    }

    @Test fun milesConvertForDisplayAndBack() {
        Units.miles = true
        assertEquals("10 mi", Fmt.kmWhole(16.09344))
        assertEquals("10.0 mi/l", Fmt.kmpl(16.09344))
        assertEquals("₹1.61/mi", Fmt.perKm("₹", 1.0))
        // Typed in miles, stored in km, shown again exactly as typed.
        val km = Fmt.parseDist("44202")!!
        assertEquals(71_136.22, km, 0.01)
        assertEquals("44202", Fmt.inputDist(km, 1))
    }

    @Test fun untouchedMilesFieldKeepsExactKm() {
        Units.miles = true
        val shown = Fmt.inputDist(44_202.0, 1)
        assertEquals("27465.8", shown)
        assertEquals(44_202.0, Fmt.parseDist(shown)!!, 0.0)
        // An edited value converts normally.
        assertEquals(27_465.9 * Units.KM_PER_MILE, Fmt.parseDist("27465.9")!!, 1e-9)
    }

    @Test fun swapsOnlyTheWordKm() {
        Units.miles = true
        assertEquals("Fuel cost per mi", Units.swap("Fuel cost per km"))
        assertEquals("ईंधन खर्च प्रति mi", Units.swap("ईंधन खर्च प्रति km"))
        assertEquals("kmh stays", Units.swap("kmh stays"))
    }

    @Test fun usGallonsGiveMpg() {
        Units.miles = true; Units.volume = Units.Volume.US_GALLON
        // 16.4 km/l is about 38.6 mpg (US).
        assertEquals("38.6 mpg", Fmt.kmpl(16.4))
        assertEquals("3.56 gal", Fmt.litres(13.49))
        assertEquals("₹392.93/gal", Fmt.price("₹", 103.80))
        assertEquals("Price per gallon", Units.swap("Price per litre"))
        assertEquals("%s is more than the 10 gal tank holds.", Units.swap("%s is more than the 10 L tank holds."))
        // Untouched fields give back the stored litres and price exactly.
        assertEquals(13.49, Fmt.parseVol(Fmt.inputVol(13.49))!!, 0.0)
        assertEquals(103.80, Fmt.parsePrice(Fmt.inputPrice(103.80))!!, 0.0)
    }

    @Test fun ukGallonAndKmIgnoresGallons() {
        Units.miles = true; Units.volume = Units.Volume.UK_GALLON
        assertEquals("46.3 mpg", Fmt.kmpl(16.4))
        Units.miles = false
        assertEquals("16.4 km/l", Fmt.kmpl(16.4))
        assertEquals("13.49 L", Fmt.litres(13.49))
    }
}
