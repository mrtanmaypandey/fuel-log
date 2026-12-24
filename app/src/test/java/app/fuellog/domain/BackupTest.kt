package app.fuellog.domain

import app.fuellog.data.BackupCodec
import app.fuellog.data.BackupData
import app.fuellog.data.BackupFormatException
import app.fuellog.data.Csv
import app.fuellog.data.ExpenseCategory
import app.fuellog.data.Expense
import app.fuellog.data.FuelEntry
import app.fuellog.data.FuelType
import app.fuellog.data.SyncCrypto
import app.fuellog.data.Vehicle
import app.fuellog.data.VehicleType
import app.fuellog.data.WrongCodeException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val v = Vehicle("v1", "CAR1", VehicleType.CAR, FuelType.PETROL, 28.0, 4.0, 45_000.0, 0, false, 1, 2, null, "d")
    private fun e(id: String, updated: Long, deleted: Long? = null, note: String? = null) = FuelEntry(
        id, "v1", 1_700_000_000_000, 45_100.0, 500.0, 103.5, 4.83, false, true, "HP, Main Rd", note, "d", "Car phone", 1, updated, deleted,
    )

    @Test fun jsonRoundTrip() {
        val data = BackupData(
            exportedAt = 5, deviceName = "Phone", vehicles = listOf(v), fuelEntries = listOf(e("a", 3, note = "said \"hi\"")),
            expenses = listOf(Expense("x", "v1", 9, ExpenseCategory.SERVICE, 2850.0, null, null, "d", "P", 1, 1)),
        )
        assertEquals(data, BackupCodec.decode(BackupCodec.encode(data)))
    }

    @Test(expected = BackupFormatException::class)
    fun rejectsOtherJson() { BackupCodec.decode("""{"hello":1}""") }

    @Test fun rejectsNewerSchema() {
        val text = BackupCodec.encode(BackupData(exportedAt = 1, deviceName = "x")).replace("\"schema\":2", "\"schema\":99")
        val msg = runCatching { BackupCodec.decode(text) }.exceptionOrNull()!!.message!!
        assertTrue(msg.contains("newer version"))
    }

    @Test fun encryptRoundTripAndWrongCode() {
        val plain = BackupCodec.encode(BackupData(exportedAt = 1, deviceName = "x", fuelEntries = List(50) { e("e$it", 1) })).toByteArray()
        val enc = SyncCrypto.encrypt(plain, "test-2026")
        assertTrue(SyncCrypto.isSyncFile(enc))
        assertFalse(String(enc).contains("Car phone")) // not readable without the code
        assertArrayEquals(plain, SyncCrypto.decrypt(enc, "test-2026"))
        assertTrue(runCatching { SyncCrypto.decrypt(enc, "wrong-code") }.exceptionOrNull() is WrongCodeException)
    }

    @Test fun mergeAddsNewerAndKeepsLocalWhenNewer() {
        val local = listOf(e("a", 10), e("b", 50), e("c", 10))
        val incoming = listOf(e("a", 20, note = "edited"), e("b", 40), e("d", 5), e("c", 30, deleted = 30))
        val plan = Merge.plan(local, incoming, { it.id }, { it.updatedAt }, { it.deletedAt })
        assertEquals(listOf("a", "d", "c"), plan.toWrite.map { it.id })
        assertEquals(MergeCount(added = 1, updated = 1, removed = 1), plan.count)
    }

    @Test fun mergeIsIdempotent() {
        val rows = listOf(e("a", 10), e("b", 20))
        assertEquals(0, Merge.plan(rows, rows, { it.id }, { it.updatedAt }, { it.deletedAt }).toWrite.size)
    }

    @Test fun csvEscapesAndSkipsDeleted() {
        val csv = Csv.refuels(listOf(e("a", 1, note = "Full, \"premium\""), e("b", 1, deleted = 2)), mapOf("v1" to v))
        val lines = csv.trim().lines()
        assertEquals(2, lines.size)
        assertTrue(lines[1].startsWith("CAR1,"))
        assertTrue(lines[1].contains("\"HP, Main Rd\""))
        assertTrue(lines[1].contains("\"Full, \"\"premium\"\"\""))
        assertTrue(lines[1].contains(",500.00,103.50,4.830,no,yes,"))
    }
}
