package app.fuellog.domain

import app.fuellog.data.BackupData
import app.fuellog.data.FuelEntry
import app.fuellog.data.MergeReport
import app.fuellog.data.sync.SyncError
import app.fuellog.data.sync.SyncException
import app.fuellog.data.sync.SyncLocal
import app.fuellog.data.sync.SyncProtocol
import app.fuellog.data.sync.SyncResult
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A phone in memory: refuels only, which is enough to exercise the protocol end to end. */
class FakePhone(override val deviceId: String, override val deviceName: String) : SyncLocal {
    val entries = mutableMapOf<String, FuelEntry>()
    val keys = mutableMapOf<String, ByteArray>()
    var synced = 0

    fun add(id: String, updated: Long = 1, deleted: Long? = null) {
        entries[id] = FuelEntry(id, "v", 1, 100.0, 500.0, 100.0, 5.0, false, false, null, null, deviceId, deviceName, 1, updated, deleted)
    }

    override suspend fun snapshot() = BackupData(exportedAt = 0, deviceName = deviceName, fuelEntries = entries.values.toList())
    override suspend fun merge(data: BackupData): MergeReport {
        val plan = Merge.plan(entries.values.toList(), data.fuelEntries, { it.id }, { it.updatedAt }, { it.deletedAt })
        plan.toWrite.forEach { entries[it.id] = it }
        return MergeReport(MergeCount(), plan.count, MergeCount(), MergeCount())
    }
    override fun pairedKey(peerId: String) = keys[peerId]
    override fun savePairing(peerId: String, peerName: String, key: ByteArray) { keys[peerId] = key }
    override fun markSynced(peerId: String, peerName: String) { synced++ }
}

class SyncProtocolTest {
    private class Outcome(val client: Result<SyncResult>, val host: Result<SyncResult?>)

    private fun session(host: FakePhone, client: FakePhone, clientCode: String?, hostCode: String?, onWrong: () -> Unit = {}): Outcome {
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        var hostResult: Result<SyncResult?>? = null
        val t = thread {
            server.accept().use { s ->
                hostResult = runCatching { runBlocking { SyncProtocol.host(s.getInputStream(), s.getOutputStream(), host, { hostCode }, onWrong) } }
            }
        }
        val clientResult = Socket(InetAddress.getLoopbackAddress(), server.localPort).use { s ->
            runCatching { runBlocking { SyncProtocol.client(s.getInputStream(), s.getOutputStream(), client, clientCode) } }
        }
        t.join(10_000)
        server.close()
        return Outcome(clientResult, hostResult!!)
    }

    private fun error(r: Result<*>) = (r.exceptionOrNull() as? SyncException)?.error

    @Test fun pairThenSyncBothWays() {
        val phone = FakePhone("aaa", "Cobalt").apply { add("p1"); add("p2") }
        val car = FakePhone("bbb", "Car phone").apply { add("c1") }

        val first = session(host = phone, client = car, clientCode = "482913", hostCode = "482913")
        val r = first.client.getOrThrow()
        assertTrue(r.newlyPaired)
        assertEquals("Cobalt", r.peerName)
        assertEquals(2, r.report.refuels.added) // the car got the phone's two
        assertEquals(1, first.host.getOrThrow()!!.report.refuels.added) // the phone got the car's one
        assertEquals(setOf("p1", "p2", "c1"), phone.entries.keys)
        assertEquals(setOf("p1", "p2", "c1"), car.entries.keys)
        assertTrue(phone.keys["bbb"]!!.contentEquals(car.keys["aaa"]!!))

        // Later: car logs a refuel and deletes one, no code needed; roles swapped.
        car.add("c2"); car.add("p1", updated = 9, deleted = 9)
        val second = session(host = car, client = phone, clientCode = null, hostCode = null)
        val r2 = second.client.getOrThrow()
        assertEquals(1, r2.report.refuels.added)
        assertEquals(1, r2.report.refuels.removed)
        assertEquals(9L, phone.entries["p1"]!!.deletedAt)

        // Nothing new: nothing changes.
        assertEquals(0, session(host = phone, client = car, clientCode = null, hostCode = null).client.getOrThrow().report.changed)
    }

    @Test fun wrongCodeIsRejectedAndCounted() {
        val phone = FakePhone("aaa", "Cobalt").apply { add("p1") }
        val car = FakePhone("bbb", "Car phone")
        var wrong = 0
        val o = session(host = phone, client = car, clientCode = "111111", hostCode = "482913") { wrong++ }
        assertEquals(SyncError.WRONG_CODE, error(o.client))
        assertEquals(SyncError.WRONG_CODE, error(o.host))
        assertEquals(1, wrong)
        assertTrue(car.entries.isEmpty())
        assertEquals(setOf("p1"), phone.entries.keys)
        assertTrue(phone.keys.isEmpty() && car.keys.isEmpty())
    }

    @Test fun codeNeededWhenNotPairingOrNotPaired() {
        val phone = FakePhone("aaa", "Cobalt")
        val car = FakePhone("bbb", "Car phone")
        assertEquals(SyncError.NOT_ACCEPTING, error(session(phone, car, clientCode = "123456", hostCode = null).client))
        car.keys["aaa"] = ByteArray(32) // the car thinks it's paired, but the phone forgot it
        assertEquals(SyncError.NOT_PAIRED, error(session(phone, car, clientCode = null, hostCode = null).client))
    }

    @Test fun mismatchedPairingKeysFail() {
        val phone = FakePhone("aaa", "Cobalt").apply { keys["bbb"] = ByteArray(32) { 1 } }
        val car = FakePhone("bbb", "Car phone").apply { keys["aaa"] = ByteArray(32) { 2 } }
        assertEquals(SyncError.WRONG_CODE, error(session(phone, car, clientCode = null, hostCode = null).client))
    }

    @Test fun probeReturnsIdentityWithoutSyncing() {
        val phone = FakePhone("aaa", "Cobalt").apply { add("p1") }
        val car = FakePhone("bbb", "Car phone")
        val server = ServerSocket(0, 1, InetAddress.getLoopbackAddress())
        var hostResult: SyncResult? = SyncResult("x", "x", MergeReport(MergeCount(), MergeCount(), MergeCount(), MergeCount()), false)
        val t = thread { server.accept().use { s -> hostResult = runBlocking { SyncProtocol.host(s.getInputStream(), s.getOutputStream(), phone, { null }, {}) } } }
        val info = Socket(InetAddress.getLoopbackAddress(), server.localPort).use { SyncProtocol.probe(it.getInputStream(), it.getOutputStream(), car) }
        t.join(5000); server.close()
        assertEquals("aaa", info.id); assertEquals("Cobalt", info.name)
        assertNull(hostResult)
        assertTrue(car.entries.isEmpty())
    }

    @Test fun codesAreSixDigits() {
        repeat(50) { assertTrue(SyncProtocol.newCode().matches(Regex("\\d{6}"))) }
    }
}
