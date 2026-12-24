package app.fuellog.domain

import app.fuellog.data.DocumentType
import app.fuellog.data.Reminder
import app.fuellog.data.VehicleDocument
import java.time.LocalDate
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RemindersTest {
    private val zone = ZoneOffset.UTC
    private val jan1 = LocalDate.of(2026, 1, 1)
    private fun ms(d: LocalDate) = d.atStartOfDay(zone).toInstant().toEpochMilli()

    private fun reminder(km: Double?, months: Int?, lastOdo: Double = 10_000.0, last: LocalDate = jan1) = Reminder(
        id = "r", vehicleId = "v", title = "Oil", intervalKm = km, intervalMonths = months,
        lastDoneOdometer = lastOdo, lastDoneDate = ms(last), createdAt = 0, updatedAt = 0, deviceId = "d",
    )

    @Test fun okWhenFarFromBothLimits() {
        val s = Reminders.state(reminder(3_000.0, 6), 11_000.0, jan1.plusDays(30), zone)
        assertEquals(DueStatus.OK, s.status)
        assertEquals(2_000.0, s.kmLeft!!, 0.0)
        assertEquals(LocalDate.of(2026, 7, 1), s.dueDate)
    }

    @Test fun dueSoonByKm() {
        val s = Reminders.state(reminder(3_000.0, 6), 12_800.0, jan1.plusDays(30), zone)
        assertEquals(DueStatus.DUE_SOON, s.status)
        assertEquals(200.0, s.kmLeft!!, 0.0)
    }

    @Test fun overdueByDateEvenIfKmIsFine() {
        val s = Reminders.state(reminder(3_000.0, 6), 10_500.0, LocalDate.of(2026, 7, 2), zone)
        assertEquals(DueStatus.OVERDUE, s.status)
        assertEquals(-1L, s.daysLeft)
    }

    @Test fun overdueByKm() {
        val s = Reminders.state(reminder(3_000.0, null), 13_120.0, jan1, zone)
        assertEquals(DueStatus.OVERDUE, s.status)
        assertEquals(-120.0, s.kmLeft!!, 0.0)
        assertNull(s.dueDate)
    }

    @Test fun dateOnlyReminder() {
        val s = Reminders.state(reminder(null, 24), 99_999.0, LocalDate.of(2027, 12, 10), zone)
        assertEquals(DueStatus.DUE_SOON, s.status)
        assertNull(s.kmLeft)
    }

    private fun doc(expiry: LocalDate) = VehicleDocument(
        id = "d", vehicleId = "v", type = DocumentType.PUC, customName = null, expiryDate = ms(expiry),
        note = null, createdAt = 0, updatedAt = 0, deviceId = "d",
    )

    @Test fun documentStates() {
        assertEquals(DueStatus.OK, Reminders.documentState(doc(jan1.plusDays(31)), jan1, zone).status)
        assertEquals(DueStatus.DUE_SOON, Reminders.documentState(doc(jan1.plusDays(30)), jan1, zone).status)
        assertEquals(DueStatus.OVERDUE, Reminders.documentState(doc(jan1.minusDays(1)), jan1, zone).status)
    }

    @Test fun documentMilestones() {
        assertNull(Reminders.documentMilestone(45))
        assertEquals(30L, Reminders.documentMilestone(30))
        assertEquals(30L, Reminders.documentMilestone(12))
        assertEquals(7L, Reminders.documentMilestone(5))
        assertEquals(1L, Reminders.documentMilestone(1))
        assertEquals(0L, Reminders.documentMilestone(0))
        assertEquals(-1L, Reminders.documentMilestone(-3))
    }
}
