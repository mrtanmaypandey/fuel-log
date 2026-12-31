package app.fuellog.ui.home

import androidx.annotation.StringRes
import app.fuellog.R

/** The tiles the home screen can show, in their default order. */
enum class HomeTile(@StringRes val titleRes: Int, val defaultFull: Boolean) {
    FUEL_LEFT(R.string.tile_fuel_left, true),
    MILEAGE(R.string.tile_mileage, false),
    MONTH_SPEND(R.string.tile_month_spend_short, false),
    NEXT_REFUEL(R.string.tile_next_refuel, false),
    COST_PER_KM(R.string.main_cost_per_km, false),
    SERVICE(R.string.tile_service, false),
    DOCUMENTS(R.string.tile_documents, false),
    PARTS(R.string.tile_parts, false),
    PRICE(R.string.tile_price_short, false),
}

data class TileSlot(val tile: HomeTile, val full: Boolean, val visible: Boolean)

/**
 * Stored as "FUEL_LEFT:F,MILEAGE,-PRICE": order, ":F" for full width, "-" for hidden.
 * Tiles the string doesn't mention (added in a later version) go at the end, shown.
 */
object HomeLayout {
    fun parse(stored: String?): List<TileSlot> {
        val out = mutableListOf<TileSlot>()
        stored?.split(',')?.forEach { raw ->
            val body = raw.trim().removePrefix("-")
            val tile = HomeTile.entries.firstOrNull { it.name == body.substringBefore(':') } ?: return@forEach
            if (out.none { it.tile == tile }) out += TileSlot(tile, body.endsWith(":F"), !raw.trim().startsWith("-"))
        }
        HomeTile.entries.filter { t -> out.none { it.tile == t } }.forEach { out += TileSlot(it, it.defaultFull, true) }
        return out
    }

    fun serialize(slots: List<TileSlot>): String =
        slots.joinToString(",") { (if (it.visible) "" else "-") + it.tile.name + (if (it.full) ":F" else "") }

    /** Visible tiles in rows: a full tile alone, half tiles in pairs (a lone half keeps half width). */
    fun rows(slots: List<TileSlot>): List<List<TileSlot>> {
        val rows = mutableListOf<List<TileSlot>>()
        var pending: TileSlot? = null
        for (s in slots.filter { it.visible }) {
            if (s.full) {
                pending?.let { rows += listOf(it); pending = null }
                rows += listOf(s)
            } else if (pending == null) pending = s
            else { rows += listOf(pending!!, s); pending = null }
        }
        pending?.let { rows += listOf(it) }
        return rows
    }

    fun move(slots: List<TileSlot>, index: Int, by: Int): List<TileSlot> {
        val to = index + by
        if (index !in slots.indices || to !in slots.indices) return slots
        return slots.toMutableList().apply { add(to, removeAt(index)) }
    }
}
