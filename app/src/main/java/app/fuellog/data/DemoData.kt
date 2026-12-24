package app.fuellog.data

import kotlin.random.Random

/**
 * Six months of realistic refuels for two demo vehicles, for testing the charts.
 * Only reachable in debuggable builds (see MainActivity). Simulates the tank level so
 * "fuel light was on" is ticked exactly when the level is at or below reserve.
 */
object DemoData {
    private const val DAY = 86_400_000L

    suspend fun seed(repo: Repository) {
        val now = System.currentTimeMillis()
        val start = now - 180 * DAY
        seedVehicle(repo, "Demo car", VehicleType.CAR, 28.0, 4.0, 0, 45_120.0, amount = 1000.0, kmpl = 19.5, kmPerDay = 32.0, start, now, Random(7))
        seedVehicle(repo, "Demo scooter", VehicleType.SCOOTER, 5.3, 1.1, 1, 18_400.0, amount = 200.0, kmpl = 47.0, kmPerDay = 22.0, start, now, Random(11))
    }

    private suspend fun seedVehicle(
        repo: Repository, name: String, type: VehicleType, tank: Double, reserve: Double, color: Int,
        odoStart: Double, amount: Double, kmpl: Double, kmPerDay: Double, start: Long, end: Long, rnd: Random,
    ) {
        val v = repo.saveVehicle(
            Vehicle(
                id = "", name = name, type = type, fuelType = FuelType.PETROL, tankCapacityL = tank, reserveL = reserve,
                startOdometer = odoStart, colorIndex = color, createdAt = 0, updatedAt = 0, deviceId = "",
            )
        )
        var t = start
        var odo = odoStart
        var level = reserve * 0.9
        while (t < end) {
            val price = when {
                t < start + 60 * DAY -> 102.0
                t < start + 130 * DAY -> 103.5
                else -> 104.72
            }
            val lightOn = level <= reserve
            val litres = amount / price
            repo.saveEntry(
                FuelEntry(
                    id = "", vehicleId = v.id, dateTime = t, odometer = Math.round(odo).toDouble(), amount = amount,
                    pricePerUnit = price, litres = litres, isTankFull = false, isFuelLightOn = lightOn,
                    station = null, note = null, enteredByDeviceId = "", enteredByName = "", createdAt = 0, updatedAt = 0,
                )
            )
            level += litres
            // Drive until the level falls to somewhere around the reserve mark, then refuel again.
            val target = reserve * (0.75 + rnd.nextDouble() * 0.9)
            val trueKmpl = kmpl * (0.92 + rnd.nextDouble() * 0.16)
            val km = ((level - target) * trueKmpl).coerceAtLeast(15.0)
            level -= km / trueKmpl
            odo += km
            t += (km / kmPerDay * DAY).toLong().coerceAtLeast(DAY / 2)
        }
    }
}
