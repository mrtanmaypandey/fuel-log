package app.fuellog.data.sync

import app.fuellog.data.BackupData
import app.fuellog.data.MergeReport
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PublicKey
import java.security.SecureRandom
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

enum class SyncError { WRONG_CODE, NOT_PAIRED, NOT_ACCEPTING, BUSY, VERSION, BROKEN }

class SyncException(val error: SyncError, message: String = error.name) : Exception(message)

/** The device on this end of a sync: what it has and what it remembers about pairings. */
interface SyncLocal {
    val deviceId: String
    val deviceName: String
    suspend fun snapshot(): BackupData
    suspend fun merge(data: BackupData): MergeReport
    fun pairedKey(peerId: String): ByteArray?
    fun savePairing(peerId: String, peerName: String, key: ByteArray)
    fun markSynced(peerId: String, peerName: String)
}

data class PeerInfo(val id: String, val name: String)
data class SyncResult(val peerId: String, val peerName: String, val report: MergeReport, val newlyPaired: Boolean)

@Serializable
data class Hello(
    val v: Int = SyncProtocol.VERSION,
    val deviceId: String = "",
    val deviceName: String = "",
    val pub: String = "",
    val mode: String = SyncProtocol.MODE_PAIRED,
    val error: String? = null,
)

@Serializable
data class SyncPayload(val from: String, val to: String, val data: BackupData, val newKey: String? = null)

/**
 * One sync over one connection. The client speaks first.
 *
 * 1. client → host: Hello (device id and name, an ephemeral ECDH public key, mode)
 * 2. host → client: Hello, or Hello with an error
 * 3. client → host: its data, encrypted
 * 4. host merges it, then host → client: its data after the merge (plus a new pairing key when pairing), encrypted
 * 5. client merges. Both now hold the same records.
 *
 * The session key is SHA-256 over the ECDH secret, a shared secret (the 6-digit code when pairing,
 * the stored 256-bit key afterwards) and both hellos. Someone watching the network can't brute-force
 * the code, because they don't have the ECDH secret; someone in the middle gets one guess per
 * connection, and the host replaces the code after a few wrong ones.
 */
object SyncProtocol {
    const val VERSION = 1
    const val SERVICE_TYPE = "_fuellog._tcp"
    const val DEFAULT_PORT = 47800
    const val MODE_PAIRED = "paired"
    const val MODE_CODE = "code"
    const val MODE_PROBE = "probe"
    const val CODE_LENGTH = 6
    private const val MAX_FRAME = 20 * 1024 * 1024
    private const val T_JSON: Int = 0
    private const val T_ENC: Int = 1
    private val C2H = "c2h".toByteArray()
    private val H2C = "h2c".toByteArray()
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val random = SecureRandom()

    fun newCode(): String = (0 until CODE_LENGTH).joinToString("") { random.nextInt(10).toString() }

    /** Asks a host who it is, without syncing. */
    fun probe(input: InputStream, output: OutputStream, local: SyncLocal): PeerInfo {
        val io = Io(input, output)
        io.sendJson(Hello(deviceId = local.deviceId, deviceName = local.deviceName, mode = MODE_PROBE))
        val h = io.readHello()
        return PeerInfo(h.deviceId, h.deviceName)
    }

    suspend fun client(input: InputStream, output: OutputStream, local: SyncLocal, code: String?): SyncResult {
        val io = Io(input, output)
        val kp = ephemeral()
        val myPub = kp.public.encoded
        io.sendJson(Hello(deviceId = local.deviceId, deviceName = local.deviceName, pub = hex(myPub), mode = if (code != null) MODE_CODE else MODE_PAIRED))
        val host = io.readHello()
        val secret = code?.toByteArray() ?: local.pairedKey(host.deviceId) ?: throw SyncException(SyncError.NOT_PAIRED)
        val hostPub = unhex(host.pub)
        val key = sessionKey(kp, hostPub, secret, local.deviceId, host.deviceId, myPub, hostPub)

        io.sendEnc(key, C2H, SyncPayload(local.deviceId, host.deviceId, local.snapshot()))
        val reply = io.readEnc(key, H2C)
        if (reply.from != host.deviceId || reply.to != local.deviceId) throw SyncException(SyncError.BROKEN, "Unexpected sender")
        checkSchema(reply.data)
        if (code != null && reply.newKey == null) throw SyncException(SyncError.BROKEN, "No pairing key")
        val report = local.merge(reply.data)
        reply.newKey?.let { local.savePairing(host.deviceId, host.deviceName, unhex(it)) }
        local.markSynced(host.deviceId, host.deviceName)
        return SyncResult(host.deviceId, host.deviceName, report, newlyPaired = reply.newKey != null)
    }

    /**
     * Serves one connection. [code] is the pairing code on screen right now, or null when not pairing.
     * Returns null for a probe.
     */
    suspend fun host(
        input: InputStream,
        output: OutputStream,
        local: SyncLocal,
        code: () -> String?,
        onWrongCode: () -> Unit,
        busy: Boolean = false,
    ): SyncResult? {
        val io = Io(input, output)
        val client = io.readHelloRaw()
        fun refuse(e: SyncError): Nothing {
            io.sendJson(Hello(deviceId = local.deviceId, deviceName = local.deviceName, error = e.name))
            throw SyncException(e)
        }
        if (client.v != VERSION) refuse(SyncError.VERSION)
        if (client.mode == MODE_PROBE) {
            io.sendJson(Hello(deviceId = local.deviceId, deviceName = local.deviceName))
            return null
        }
        if (busy) refuse(SyncError.BUSY)
        val pairing = client.mode == MODE_CODE
        val secret = if (pairing) (code()?.toByteArray() ?: refuse(SyncError.NOT_ACCEPTING))
        else local.pairedKey(client.deviceId) ?: refuse(SyncError.NOT_PAIRED)

        val kp = ephemeral()
        val myPub = kp.public.encoded
        io.sendJson(Hello(deviceId = local.deviceId, deviceName = local.deviceName, pub = hex(myPub)))
        val clientPub = unhex(client.pub)
        val key = sessionKey(kp, clientPub, secret, client.deviceId, local.deviceId, clientPub, myPub)

        val incoming = try {
            io.readEnc(key, C2H)
        } catch (e: SyncException) {
            if (e.error == SyncError.WRONG_CODE) {
                if (pairing) onWrongCode()
                runCatching { io.sendJson(Hello(deviceId = local.deviceId, error = SyncError.WRONG_CODE.name)) }
            }
            throw e
        }
        if (incoming.from != client.deviceId || incoming.to != local.deviceId) throw SyncException(SyncError.BROKEN, "Unexpected sender")
        checkSchema(incoming.data)
        val report = local.merge(incoming.data)
        val newKey = if (pairing) ByteArray(32).also(random::nextBytes) else null
        newKey?.let { local.savePairing(client.deviceId, client.deviceName, it) }
        io.sendEnc(key, H2C, SyncPayload(local.deviceId, client.deviceId, local.snapshot(), newKey?.let(::hex)))
        local.markSynced(client.deviceId, client.deviceName)
        return SyncResult(client.deviceId, client.deviceName, report, newlyPaired = pairing)
    }

    private fun checkSchema(d: BackupData) {
        if (d.schema > BackupData.SCHEMA) throw SyncException(SyncError.VERSION)
    }

    // ---- framing ----

    private class Io(input: InputStream, output: OutputStream) {
        private val inp = DataInputStream(input)
        private val out = DataOutputStream(output)

        fun send(type: Int, bytes: ByteArray) {
            out.writeByte(type); out.writeInt(bytes.size); out.write(bytes); out.flush()
        }

        fun read(): Pair<Int, ByteArray> {
            val type = inp.readUnsignedByte()
            val len = inp.readInt()
            if (len < 0 || len > MAX_FRAME) throw SyncException(SyncError.BROKEN, "Bad frame")
            return type to ByteArray(len).also { inp.readFully(it) }
        }

        fun sendJson(h: Hello) = send(T_JSON, json.encodeToString(Hello.serializer(), h).toByteArray())

        fun readHelloRaw(): Hello {
            val (t, b) = read()
            if (t != T_JSON) throw SyncException(SyncError.BROKEN, "Expected hello")
            return try {
                json.decodeFromString(Hello.serializer(), b.decodeToString())
            } catch (e: Exception) {
                throw SyncException(SyncError.BROKEN, "Bad hello")
            }
        }

        /** A hello from the other side, turning its error (if any) into an exception. */
        fun readHello(): Hello {
            val h = readHelloRaw()
            h.error?.let { throw SyncException(runCatching { SyncError.valueOf(it) }.getOrDefault(SyncError.BROKEN)) }
            if (h.v != VERSION) throw SyncException(SyncError.VERSION)
            return h
        }

        fun sendEnc(key: SecretKeySpec, aad: ByteArray, p: SyncPayload) {
            val plain = gzip(json.encodeToString(SyncPayload.serializer(), p).toByteArray())
            val iv = ByteArray(12).also(random::nextBytes)
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
            c.updateAAD(aad)
            send(T_ENC, iv + c.doFinal(plain))
        }

        fun readEnc(key: SecretKeySpec, aad: ByteArray): SyncPayload {
            val (t, b) = read()
            if (t == T_JSON) {
                val h = try { json.decodeFromString(Hello.serializer(), b.decodeToString()) } catch (e: Exception) { null }
                throw SyncException(h?.error?.let { runCatching { SyncError.valueOf(it) }.getOrNull() } ?: SyncError.BROKEN)
            }
            if (b.size < 28) throw SyncException(SyncError.BROKEN, "Short message")
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, b, 0, 12))
            c.updateAAD(aad)
            val plain = try {
                c.doFinal(b, 12, b.size - 12)
            } catch (e: AEADBadTagException) {
                throw SyncException(SyncError.WRONG_CODE)
            }
            return try {
                json.decodeFromString(SyncPayload.serializer(), gunzip(plain).decodeToString())
            } catch (e: Exception) {
                throw SyncException(SyncError.BROKEN, "Bad data")
            }
        }
    }

    // ---- crypto ----

    private fun ephemeral(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    private fun publicKey(bytes: ByteArray): PublicKey = try {
        KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(bytes))
    } catch (e: Exception) {
        throw SyncException(SyncError.BROKEN, "Bad key")
    }

    private fun sessionKey(
        mine: KeyPair, peerPub: ByteArray, secret: ByteArray,
        clientId: String, hostId: String, clientPub: ByteArray, hostPub: ByteArray,
    ): SecretKeySpec {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(mine.private)
        ka.doPhase(publicKey(peerPub), true)
        val md = MessageDigest.getInstance("SHA-256")
        for (part in listOf("fuellog-sync-v1".toByteArray(), ka.generateSecret(), secret, clientId.toByteArray(), hostId.toByteArray(), clientPub, hostPub)) {
            md.update(ByteBuffer.allocate(4).putInt(part.size).array())
            md.update(part)
        }
        return SecretKeySpec(md.digest(), "AES")
    }

    fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String): ByteArray = try {
        ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    } catch (e: Exception) {
        throw SyncException(SyncError.BROKEN, "Bad hex")
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
}
