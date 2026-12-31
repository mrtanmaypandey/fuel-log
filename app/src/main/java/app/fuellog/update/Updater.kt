package app.fuellog.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.fuellog.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** A version on GitHub: its number, the "What's new" lines, and the app file. */
data class Release(val version: String, val notes: List<String>, val apkUrl: String, val size: Long)

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val release: Release) : UpdateState
    data class Downloading(val release: Release, val percent: Int) : UpdateState
    /** The file is with Android, which asks before it installs. */
    data class Installing(val release: Release) : UpdateState
    data class Failed(val reason: Reason, val release: Release?) : UpdateState
    enum class Reason { NoInternet, Storage, Refused }
}

/**
 * Looks on GitHub for a newer Fuel Log and installs it. Each release must be tagged v1.2.3 and hold a file
 * FuelLog-1.2.3.apk. Android itself refuses a file that isn't signed with the same key as this app.
 */
object Updater {
    /** Debug builds can look elsewhere for testing: ./gradlew assembleDebug -PupdateFrom=http://localhost:8000/ */
    private val API = BuildConfig.UPDATE_FROM.ifEmpty { "https://api.github.com/repos/mrtanmaypandey/fuel-log/releases/latest" }
    private const val DAY = 24 * 60 * 60 * 1000L

    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    val current: String get() = BuildConfig.VERSION_NAME

    /** Looks at most once a day by itself, and never while a download is on. */
    suspend fun checkIfDue(ctx: Context) {
        val sp = prefs(ctx)
        if (!sp.getBoolean("auto", true)) return
        if (System.currentTimeMillis() - sp.getLong("checked", 0) < DAY) return
        check(ctx)
    }

    suspend fun check(ctx: Context) {
        val now = _state.value
        if (now is UpdateState.Checking || now is UpdateState.Downloading || now is UpdateState.Installing) return
        _state.value = UpdateState.Checking
        _state.value = try {
            val r = withContext(Dispatchers.IO) { parse(get(API)) }
            prefs(ctx).edit().putLong("checked", System.currentTimeMillis()).apply()
            if (r != null && newer(r.version, current)) UpdateState.Available(r) else UpdateState.UpToDate
        } catch (e: Exception) {
            UpdateState.Failed(UpdateState.Reason.NoInternet, null)
        }
    }

    /** The pop-up stays away for 3 days after Later, then asks again. Settings always shows it. */
    fun snoozed(ctx: Context, r: Release): Boolean {
        val sp = prefs(ctx)
        return sp.getString("laterFor", null) == r.version && System.currentTimeMillis() < sp.getLong("laterUntil", 0)
    }
    fun later(ctx: Context, r: Release) {
        prefs(ctx).edit().putString("laterFor", r.version).putLong("laterUntil", System.currentTimeMillis() + 3 * DAY).apply()
    }

    fun autoCheck(ctx: Context) = prefs(ctx).getBoolean("auto", true)
    fun setAutoCheck(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("auto", on).apply()

    suspend fun install(ctx: Context, r: Release) {
        if (_state.value is UpdateState.Downloading) return
        val c = ctx.applicationContext
        // Android's question was closed, perhaps to allow installs from Fuel Log first: ask again with the file it already has.
        if (askAgain(c)) { _state.value = UpdateState.Installing(r); return }
        _state.value = UpdateState.Downloading(r, 0)
        _state.value = try {
            withContext(Dispatchers.IO) { download(c, r) }
            UpdateState.Installing(r)
        } catch (e: IOException) {
            val space = e.message?.contains("space", true) == true || e.message?.contains("ENOSPC") == true
            UpdateState.Failed(if (space) UpdateState.Reason.Storage else UpdateState.Reason.NoInternet, r)
        }
    }

    /** True if a whole download is still with Android and has been handed over again. Anything else left over is thrown away. */
    private fun askAgain(c: Context): Boolean {
        val installer = c.packageManager.packageInstaller
        var again = false
        for (old in installer.mySessions) {
            runCatching {
                // Android counts writing as 0 to 0.8 of an install.
                if (!again && old.progress > 0.79f) { installer.openSession(old.sessionId).use { commit(c, it) }; again = true }
                else installer.abandonSession(old.sessionId)
            }
        }
        return again
    }

    private fun commit(c: Context, s: PackageInstaller.Session) {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        s.commit(PendingIntent.getBroadcast(c, 0, Intent(c, Answer::class.java), flags).intentSender)
    }

    private fun download(c: Context, r: Release) {
        val installer = c.packageManager.packageInstaller
        val h = open(r.apkUrl)
        var id = -1
        try {
            h.inputStream.use { input ->
                val size = h.contentLengthLong.takeIf { it > 0 } ?: r.size
                if (size <= 0) throw IOException("No size")
                val p = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                p.setAppPackageName(c.packageName)
                p.setSize(size)
                if (Build.VERSION.SDK_INT >= 31) p.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_REQUIRED)
                id = installer.createSession(p)
                installer.openSession(id).use { s ->
                    s.openWrite("app", 0, size).use { out ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var shown = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            val pct = (done * 100 / size).toInt().coerceAtMost(100)
                            if (pct != shown) { shown = pct; _state.value = UpdateState.Downloading(r, pct) }
                        }
                        if (done != size) throw IOException("Download cut short")
                        s.fsync(out)
                    }
                    commit(c, s)
                    id = -1
                }
            }
        } finally {
            h.disconnect()
            if (id >= 0) runCatching { installer.abandonSession(id) }
        }
    }

    private fun get(url: String): String {
        val h = open(url)
        try {
            if (h.responseCode != 200) throw IOException("GitHub answered ${h.responseCode}")
            return h.inputStream.use { String(it.readBytes(), Charsets.UTF_8) }
        } finally { h.disconnect() }
    }

    private fun open(url: String): HttpURLConnection = (URL(url).openConnection() as HttpURLConnection).apply {
        connectTimeout = 20_000
        readTimeout = 20_000
        setRequestProperty("User-Agent", "FuelLog") // Else Android sends the phone's model.
        setRequestProperty("Accept", "application/vnd.github+json")
    }

    private fun prefs(c: Context) = c.getSharedPreferences("updates", Context.MODE_PRIVATE)

    /** Reads GitHub's answer about the newest release. Null when it holds no Fuel Log file. */
    fun parse(json: String): Release? {
        val o = Json.parseToJsonElement(json).jsonObject
        val version = o["tag_name"]?.jsonPrimitive?.content?.removePrefix("v") ?: return null
        val asset = o["assets"]?.jsonArray?.map { it.jsonObject }
            ?.firstOrNull { it.str("name") == "FuelLog-$version.apk" } ?: return null
        return Release(
            version, notes(o.str("body").orEmpty()),
            asset.str("browser_download_url") ?: return null,
            asset["size"]?.jsonPrimitive?.longOrNull ?: 0,
        )
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content

    /** The list under "What's new", as plain text: no **bold** and no [links](...). */
    fun notes(body: String): List<String> = body.lines()
        .map { it.trim() }
        .filter { it.startsWith("- ") }
        .map {
            it.removePrefix("- ")
                .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
                .replace("**", "").replace("`", "")
        }

    /** 1.10.0 is newer than 1.9.2. Anything after the numbers, like -beta, is ignored. */
    fun newer(there: String, here: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(there); val b = parts(here)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Android's answers while installing. Not exported, so no other app can send one. */
    class Answer : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val r = (_state.value as? UpdateState.Installing)?.release
            when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
                PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                    @Suppress("DEPRECATION")
                    val ask = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                    c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
                PackageInstaller.STATUS_SUCCESS -> _state.value = UpdateState.Idle // This app is replaced and restarted.
                PackageInstaller.STATUS_FAILURE_ABORTED -> _state.value = r?.let { UpdateState.Available(it) } ?: UpdateState.Idle
                PackageInstaller.STATUS_FAILURE_STORAGE -> _state.value = UpdateState.Failed(UpdateState.Reason.Storage, r)
                else -> _state.value = UpdateState.Failed(UpdateState.Reason.Refused, r)
            }
        }
    }
}
