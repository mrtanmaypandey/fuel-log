package app.fuellog.data

import androidx.annotation.StringRes
import app.fuellog.R
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.security.SecureRandom
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Everything the app stores, including soft-deleted rows, so a merge can carry deletions.
 * The same payload is used for backups (plain JSON) and sync files (gzipped and encrypted).
 */
@Serializable
data class BackupData(
    val format: String = FORMAT,
    val version: Int = 1,
    val exportedAt: Long,
    val deviceName: String,
    val vehicles: List<Vehicle> = emptyList(),
    val fuelEntries: List<FuelEntry> = emptyList(),
    val expenses: List<Expense> = emptyList(),
    val reminders: List<Reminder> = emptyList(),
    val documents: List<VehicleDocument> = emptyList(),
    /** Odometer readings and parts: added in 1.4.0. Older apps skip these lists and keep everything else. */
    val readings: List<OdometerReading> = emptyList(),
    val parts: List<Part> = emptyList(),
    val schema: Int = if (vehicles.any { it.isDual }) DUAL_FUEL_SCHEMA else 2,
) {
    companion object {
        const val FORMAT = "fuellog-backup"
        /**
         * Newest data layout this app reads. A file with a higher number came from a newer app and is refused.
         * Data without a petrol + CNG vehicle is still written as 2, which older apps read (they can safely ignore
         * missedBefore). With one it is 3, because an older app would add litres and kilograms together.
         */
        const val DUAL_FUEL_SCHEMA = 3
        const val SCHEMA = DUAL_FUEL_SCHEMA
    }
}

/** [message] stays English for logs; the UI shows [messageRes]. */
class BackupFormatException(message: String, @StringRes val messageRes: Int) : Exception(message)
class WrongCodeException : Exception("Wrong sync code")

object BackupCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun encode(data: BackupData): String = json.encodeToString(BackupData.serializer(), data)

    fun decode(text: String): BackupData {
        val data = try {
            json.decodeFromString(BackupData.serializer(), text)
        } catch (e: Exception) {
            throw BackupFormatException("This isn't a Fuel Log backup file.", R.string.settings_err_not_backup)
        }
        if (data.format != BackupData.FORMAT) throw BackupFormatException("This isn't a Fuel Log backup file.", R.string.settings_err_not_backup)
        if (data.schema > BackupData.SCHEMA) throw BackupFormatException("This file was made by a newer version of Fuel Log. Update the app first.", R.string.settings_err_newer)
        return data
    }

    fun fileName(prefix: String, ext: String, now: Long = System.currentTimeMillis()): String =
        "$prefix-" + DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm").format(Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault())) + ".$ext"
}

/**
 * Sync files: gzip, then AES-256-GCM with a key derived from a code both people know (PBKDF2).
 * Layout: "FLSYNC1" | salt(16) | iv(12) | ciphertext+tag. PBKDF2-HMAC-SHA1 is used because it is
 * available on every Android version the app supports, so any two phones can read each other's files.
 */
object SyncCrypto {
    private val MAGIC = "FLSYNC1".toByteArray()
    private const val ITERATIONS = 120_000
    const val MIN_CODE_LENGTH = 6

    fun encrypt(plain: ByteArray, code: String): ByteArray {
        val rnd = SecureRandom()
        val salt = ByteArray(16).also(rnd::nextBytes)
        val iv = ByteArray(12).also(rnd::nextBytes)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(code, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        return MAGIC + salt + iv + cipher.doFinal(gzip(plain))
    }

    fun decrypt(bytes: ByteArray, code: String): ByteArray {
        if (bytes.size < MAGIC.size + 28 || !bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)) {
            throw BackupFormatException("This isn't a Fuel Log sync file.", R.string.settings_err_not_sync)
        }
        var p = MAGIC.size
        val salt = bytes.copyOfRange(p, p + 16); p += 16
        val iv = bytes.copyOfRange(p, p + 12); p += 12
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(code, salt), GCMParameterSpec(128, iv))
        cipher.updateAAD(MAGIC)
        val zipped = try {
            cipher.doFinal(bytes, p, bytes.size - p)
        } catch (e: AEADBadTagException) {
            throw WrongCodeException()
        }
        return gunzip(zipped)
    }

    fun isSyncFile(bytes: ByteArray) = bytes.size >= MAGIC.size && bytes.copyOfRange(0, MAGIC.size).contentEquals(MAGIC)

    private fun key(code: String, salt: ByteArray): SecretKeySpec {
        val spec = PBEKeySpec(code.trim().toCharArray(), salt, ITERATIONS, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun gzip(b: ByteArray): ByteArray = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(b) } }.toByteArray()
    private fun gunzip(b: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(b)).use { it.readBytes() }
}

/** CSV for spreadsheets. One row per record, all vehicles, a vehicle column first. */
object Csv {
    fun escape(v: String): String =
        if (v.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) "\"" + v.replace("\"", "\"\"") + "\"" else v

    private fun row(vararg cells: Any?): String = cells.joinToString(",") { escape(it?.toString() ?: "") }

    private fun date(ms: Long) = DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    private fun time(ms: Long) = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()))
    private fun num(v: Double, places: Int) = String.format(java.util.Locale.US, "%.${places}f", v)

    fun refuels(entries: List<FuelEntry>, vehicles: Map<String, Vehicle>): String = buildString {
        appendLine(row("vehicle", "date", "time", "odometer_km", "amount", "price_per_litre", "litres", "tank_full", "fuel_light_on", "petrol_pump", "note", "entered_by", "fuel"))
        entries.filter { it.deletedAt == null }.sortedWith(compareBy({ vehicles[it.vehicleId]?.name }, { it.dateTime })).forEach { e ->
            appendLine(row(
                vehicles[e.vehicleId]?.name, date(e.dateTime), time(e.dateTime), num(e.odometer, 1), num(e.amount, 2),
                num(e.pricePerUnit, 2), num(e.litres, 3), if (e.isTankFull) "yes" else "no", if (e.isFuelLightOn) "yes" else "no",
                e.station, e.note, e.enteredByName, vehicles[e.vehicleId]?.let { e.fuelFor(it).label },
            ))
        }
    }

    fun expenses(expenses: List<Expense>, vehicles: Map<String, Vehicle>): String = buildString {
        appendLine(row("vehicle", "date", "category", "amount", "odometer_km", "note", "entered_by", "payment", "tag"))
        expenses.filter { it.deletedAt == null }.sortedWith(compareBy({ vehicles[it.vehicleId]?.name }, { it.date })).forEach { e ->
            appendLine(row(vehicles[e.vehicleId]?.name, date(e.date), e.category.label, num(e.amount, 2), e.odometer?.let { num(it, 1) }, e.note, e.enteredByName, e.paymentMethod?.label, e.tag))
        }
    }
}
