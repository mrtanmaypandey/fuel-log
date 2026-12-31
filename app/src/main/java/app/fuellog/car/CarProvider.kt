package app.fuellog.car

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import app.fuellog.FuelLogApp
import app.fuellog.domain.CarSummary
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

/**
 * Read-only figures for the car's home screen: content://fuellog.mileage.car/summary, one row, or none before a vehicle is added.
 * Guarded by fuellog.mileage.permission.READ_CAR, which only apps signed with the same key can hold.
 * Times are epoch millis, distances km, volumes in fuel_unit: litres, or kg for CNG. Unknown values are null.
 */
class CarProvider : ContentProvider() {
    override fun onCreate() = true

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor? {
        if (uri.path != "/summary") return null
        val repo = (context!!.applicationContext as FuelLogApp).repo
        return runBlocking {
            val out = MatrixCursor(COLUMNS)
            val v = CarSummary.pick(repo.allVehiclesNow(), repo.prefs.selectedVehicleId) ?: return@runBlocking out
            val s = CarSummary.build(
                v, repo.entriesOldestFirst(v.id), repo.expenses(v.id).first(),
                repo.allRemindersNow().filter { it.vehicleId == v.id },
                repo.allDocumentsNow().filter { it.vehicleId == v.id }, System.currentTimeMillis(),
                readings = repo.readingsFor(v.id),
            )
            out.addRow(
                arrayOf<Any?>(
                    s.vehicleName, repo.prefs.currency.value, s.asOf, s.odometer,
                    s.litresLeft, if (s.litresKnown) 1 else 0, s.tankLitres, s.kmpl, s.rangeKm, s.lastFill,
                    s.monthFuel, s.monthTotal,
                    s.service?.title, s.service?.kmLeft, s.service?.dueDate, s.service?.status?.name,
                    s.document?.title, s.document?.expiry, s.document?.daysLeft, s.document?.status?.name,
                    s.fuelUnit,
                )
            )
            out
        }
    }

    override fun getType(uri: Uri) = "vnd.android.cursor.item/vnd.fuellog.mileage.car"
    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("read-only")
    override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException("read-only")
    override fun delete(uri: Uri, s: String?, a: Array<out String>?): Int = throw UnsupportedOperationException("read-only")

    private companion object {
        val COLUMNS = arrayOf(
            "vehicle", "currency", "as_of", "odometer",
            "litres_left", "litres_known", "tank_litres", "kmpl", "range_km", "last_fill",
            "month_fuel", "month_total",
            "service_title", "service_km_left", "service_due", "service_status",
            "doc_title", "doc_expiry", "doc_days_left", "doc_status",
            "fuel_unit",
        )
    }
}
