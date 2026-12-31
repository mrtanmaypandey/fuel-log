package app.fuellog.domain

import app.fuellog.ui.home.HomeLayout
import app.fuellog.ui.home.HomeTile
import org.junit.Assert.*
import org.junit.Test

class HomeLayoutTest {
    @Test fun defaultHasEveryTileVisible() {
        val l = HomeLayout.parse(null)
        assertEquals(HomeTile.entries.toList(), l.map { it.tile })
        assertTrue(l.all { it.visible })
    }

    @Test fun roundTripKeepsOrderWidthAndHidden() {
        val s = "PRICE:F,-MILEAGE,FUEL_LEFT"
        val l = HomeLayout.parse(s)
        assertEquals(listOf(HomeTile.PRICE, HomeTile.MILEAGE, HomeTile.FUEL_LEFT), l.take(3).map { it.tile })
        assertTrue(l[0].full); assertFalse(l[1].visible); assertFalse(l[2].full)
        // Tiles not mentioned are appended, shown, at their default width.
        assertEquals(HomeTile.entries.size, l.size)
        assertEquals(s, HomeLayout.serialize(l).split(',').take(3).joinToString(","))
    }

    @Test fun unknownAndDuplicateNamesAreIgnored() {
        val l = HomeLayout.parse("NOPE,PRICE,PRICE:F")
        assertEquals(1, l.count { it.tile == HomeTile.PRICE })
        assertFalse(l.first().full)
    }

    @Test fun rowsPairHalvesAndKeepFullAlone() {
        val l = HomeLayout.parse("MILEAGE,FUEL_LEFT:F,COST_PER_KM,SERVICE,-DOCUMENTS,PARTS,PRICE:F,MONTH_SPEND,NEXT_REFUEL")
        val rows = HomeLayout.rows(l).map { r -> r.map { it.tile } }
        assertEquals(
            listOf(
                listOf(HomeTile.MILEAGE), listOf(HomeTile.FUEL_LEFT), listOf(HomeTile.COST_PER_KM, HomeTile.SERVICE),
                listOf(HomeTile.PARTS), listOf(HomeTile.PRICE), listOf(HomeTile.MONTH_SPEND, HomeTile.NEXT_REFUEL),
            ),
            rows,
        )
    }

    @Test fun moveStaysInBounds() {
        val l = HomeLayout.parse(null)
        assertEquals(l, HomeLayout.move(l, 0, -1))
        assertEquals(l[1].tile, HomeLayout.move(l, 0, 1)[0].tile)
    }
}
