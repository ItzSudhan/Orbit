package dev.orbit.android.update

import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import dev.orbit.android.BuildConfig
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.service.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.text.DateFormat
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException

private const val TAG = "OrbitUpdater"

data class ReleaseAsset(val name: String, val size: Long, val url: String)

data class Release(
    val version: String,
    val tag: String,
    val name: String,
    val body: String,
    val publishedAt: String,
    val htmlUrl: String,
    val draft: Boolean,
    val prerelease: Boolean,
    /** The `*-Android.apk` asset, if this release has one. */
    val apk: ReleaseAsset?,
)

sealed interface InstallState {
    data object Idle : InstallState
    /** Android's "Install unknown apps" switch is off for Orbit. */
    data object NeedsPermission : InstallState
    data class Downloading(val read: Long, val total: Long) : InstallState
    /** Handed to PackageInstaller; waiting for the user / system. */
    data object Installing : InstallState
    data class Failed(val message: String) : InstallState
}

data class UpdateUi(
    val checking: Boolean = false,
    /** Last successful check (ms since epoch), 0 = never. */
    val lastChecked: Long = 0,
    /** Newest stable release on the feed (null = none published / not fetched). */
    val latest: Release? = null,
    /** Recent stable releases, newest first. */
    val history: List<Release> = emptyList(),
    val error: String? = null,
    val dismissed: String? = null,
    val install: InstallState = InstallState.Idle,
    /** Last message from the installer (e.g. "Update cancelled"). */
    val installNote: String? = null,
    val sheet: Boolean = false,
) {
    val available: Release? get() = latest?.takeIf { Updater.isNewer(it.version, BuildConfig.VERSION_NAME) }
}

/**
 * GitHub Releases updater (shared spec with the Mac and Windows apps).
 *
 * Network is only touched when the app comes to the foreground (at most every 6 h), from a
 * daily JobScheduler job with a network constraint, or when the user taps "Check now".
 */
object Updater {
    const val REPO = "ItzSudhan/Orbit"
    private const val SIX_HOURS = 6 * 60 * 60 * 1000L
    private const val JOB_ID = 7301
    private const val ACTION_STATUS = "dev.orbit.android.UPDATE_INSTALL_STATUS"

    private val feed = BuildConfig.UPDATE_FEED.trim().trimEnd('/')
    private val latestUrl = if (feed.isEmpty()) "https://api.github.com/repos/$REPO/releases/latest" else "$feed/latest.json"
    private val historyUrl = if (feed.isEmpty()) "https://api.github.com/repos/$REPO/releases?per_page=10" else "$feed/releases.json"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private var downloadJob: Job? = null
    /** PackageInstaller's confirmation intent, kept so the sheet can reopen it. */
    @Volatile var confirmIntent: Intent? = null
        private set

    private val _state = MutableStateFlow(UpdateUi())
    val state: StateFlow<UpdateUi> = _state.asStateFlow()

    @Synchronized
    fun init(ctx: Context) {
        if (::app.isInitialized) return
        app = ctx.applicationContext
        prefs = app.getSharedPreferences("orbit_updates", Context.MODE_PRIVATE)
        _state.value = UpdateUi(
            lastChecked = prefs.getLong("last_checked", 0),
            latest = prefs.getString("latest", null)?.let { runCatching { parseRelease(JSONObject(it)) }.getOrNull() }?.takeUnless { it.draft || it.prerelease },
            history = prefs.getString("history", null)?.let { runCatching { parseList(it) }.getOrNull() }.orEmpty(),
            dismissed = prefs.getString("dismissed", null),
        )
        // A finished update leaves its APK in the cache; drop it once we're running that version.
        scope.launch { if (_state.value.available == null) File(app.cacheDir, "updates").deleteRecursively() }
        scope.launch {
            OrbitRepository.settingsState.map { it.autoUpdateCheck }.distinctUntilChanged().collect { syncSchedule(it) }
        }
    }

    // ------------------------------------------------------------------ version compare

    fun parseVersion(v: String): List<Int> =
        v.trim().removePrefix("v").removePrefix("V").substringBefore('-').substringBefore('+')
            .split('.').map { it.trim().toIntOrNull() ?: 0 }.let { it + List((3 - it.size).coerceAtLeast(0)) { 0 } }

    fun compareVersions(a: String, b: String): Int {
        val x = parseVersion(a); val y = parseVersion(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val d = x.getOrElse(i) { 0 }.compareTo(y.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    fun isNewer(candidate: String, current: String) = compareVersions(candidate, current) > 0

    // ------------------------------------------------------------------ checking

    /** Called from MainActivity.onStart. */
    fun onForeground() {
        if (!OrbitRepository.cfg.autoUpdateCheck) return
        if (System.currentTimeMillis() - prefs.getLong("last_attempt", 0) < SIX_HOURS) return
        // Two small requests at most every 6 h: latest + the "What's new" list.
        scope.launch { check(withHistory = true) }
    }

    /** "Check now" in Settings. */
    fun checkNow() { scope.launch { check(withHistory = true) } }

    /** Settings opened: fill "What's new" if we have nothing recent (respects the 6 h budget). */
    fun refreshHistoryIfStale() {
        if (!OrbitRepository.cfg.autoUpdateCheck) return
        val s = _state.value
        if (s.history.isNotEmpty() && System.currentTimeMillis() - prefs.getLong("history_at", 0) < SIX_HOURS) return
        scope.launch { check(withHistory = true) }
    }

    suspend fun check(withHistory: Boolean) = withContext(Dispatchers.IO) {
        if (_state.value.checking) return@withContext
        _state.update { it.copy(checking = true) }
        prefs.edit().putLong("last_attempt", System.currentTimeMillis()).apply()
        try {
            val latestResp = get(latestUrl)
            val latest = when (latestResp.code) {
                200 -> parseRelease(JSONObject(latestResp.body)).takeUnless { it.draft || it.prerelease }
                404 -> null // no releases published yet
                else -> throw HttpFailure(latestResp)
            }
            var history = _state.value.history
            if (withHistory) {
                val h = get(historyUrl)
                when (h.code) {
                    200 -> {
                        history = parseList(h.body)
                        prefs.edit().putString("history", h.body).putLong("history_at", System.currentTimeMillis()).apply()
                    }
                    404 -> { history = emptyList(); prefs.edit().remove("history").putLong("history_at", System.currentTimeMillis()).apply() }
                    else -> throw HttpFailure(h)
                }
            }
            val now = System.currentTimeMillis()
            prefs.edit().putLong("last_checked", now).putString("latest", if (latest != null) latestResp.body else null).apply()
            _state.update { it.copy(checking = false, lastChecked = now, latest = latest, history = history, error = null) }
            Log.i(TAG, "checked: latest=${latest?.version} current=${BuildConfig.VERSION_NAME}")
        } catch (e: CancellationException) {
            _state.update { it.copy(checking = false) }
            throw e
        } catch (e: Throwable) {
            Log.w(TAG, "update check failed", e)
            _state.update { it.copy(checking = false, error = friendlyError(e)) }
        }
    }

    private class Resp(val code: Int, val body: String, val rateRemaining: String?, val rateReset: Long?)
    private class HttpFailure(val r: Resp) : IOException("HTTP ${r.code}")

    private fun open(url: String, accept: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Orbit-Updater")
            setRequestProperty("Accept", accept)
        }

    private fun get(url: String): Resp {
        val c = open(url, "application/vnd.github+json")
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val body = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Resp(code, body, c.getHeaderField("X-RateLimit-Remaining"), c.getHeaderField("X-RateLimit-Reset")?.toLongOrNull())
        } finally {
            c.disconnect()
        }
    }

    private fun friendlyError(e: Throwable): String = when {
        e is HttpFailure && (e.r.code == 403 || e.r.code == 429) && (e.r.rateRemaining == "0" || e.r.code == 429) -> {
            val at = e.r.rateReset?.let { DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(it * 1000)) }
            "GitHub is limiting update checks right now. " + (at?.let { "Try again after $it." } ?: "Try again in a little while.")
        }
        e is HttpFailure && e.r.code == 403 -> "GitHub declined the request. Try again later."
        e is HttpFailure && e.r.code >= 500 -> "GitHub isn't responding right now. Try again later."
        e is HttpFailure -> "Couldn't check for updates (HTTP ${e.r.code})."
        e is UnknownHostException || e is java.net.ConnectException || e is java.net.NoRouteToHostException ->
            "You seem to be offline. Orbit will check again later."
        e is SocketTimeoutException -> "The connection timed out. Try again in a moment."
        e is org.json.JSONException -> "The update feed returned something unexpected."
        else -> "Couldn't check for updates. Try again later."
    }

    private fun parseList(json: String): List<Release> {
        val a = JSONArray(json)
        return (0 until a.length()).map { parseRelease(a.getJSONObject(it)) }.filter { !it.draft && !it.prerelease }
    }

    private fun parseRelease(o: JSONObject): Release {
        val tag = o.optString("tag_name")
        val assets = o.optJSONArray("assets") ?: JSONArray()
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.optString("name").endsWith("-Android.apk", ignoreCase = true) }
            ?.let { ReleaseAsset(it.optString("name"), it.optLong("size"), it.optString("browser_download_url")) }
        return Release(
            version = tag.trim().removePrefix("v").removePrefix("V"),
            tag = tag,
            name = o.optString("name").takeIf { it.isNotBlank() && it != "null" } ?: tag,
            body = o.optString("body").takeIf { it != "null" }.orEmpty(),
            publishedAt = o.optString("published_at").takeIf { it != "null" }.orEmpty(),
            htmlUrl = o.optString("html_url"),
            draft = o.optBoolean("draft"),
            prerelease = o.optBoolean("prerelease"),
            apk = apk,
        )
    }

    // ------------------------------------------------------------------ UI actions

    fun openSheet() = _state.update { it.copy(sheet = true) }
    fun closeSheet() = _state.update { it.copy(sheet = false, installNote = null, install = if (it.install is InstallState.Downloading || it.install is InstallState.Installing) it.install else InstallState.Idle) }

    fun dismiss(version: String) {
        prefs.edit().putString("dismissed", version).apply()
        _state.update { it.copy(dismissed = version) }
    }

    // ------------------------------------------------------------------ background job

    private fun syncSchedule(enabled: Boolean) {
        val js = app.getSystemService(JobScheduler::class.java) ?: return
        if (!enabled) { js.cancel(JOB_ID); return }
        if (js.getPendingJob(JOB_ID) != null) return
        val info = JobInfo.Builder(JOB_ID, ComponentName(app, UpdateJobService::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setPeriodic(24 * 60 * 60 * 1000L)
            .setPersisted(true)
            .build()
        runCatching { js.schedule(info) }.onFailure { Log.w(TAG, "schedule failed", it) }
    }

    /** Daily job body: refresh if the foreground check hasn't recently, then notify once per version. */
    suspend fun runDailyJob() {
        if (!OrbitRepository.cfg.autoUpdateCheck) return
        if (System.currentTimeMillis() - prefs.getLong("last_attempt", 0) >= SIX_HOURS) check(withHistory = false)
        val r = _state.value.available ?: return
        if (prefs.getString("notified", null) == r.version) return
        // Only "use up" this version's notification if it can actually be shown.
        if (!androidx.core.app.NotificationManagerCompat.from(app).areNotificationsEnabled()) return
        prefs.edit().putString("notified", r.version).apply()
        Notifier.updateAvailable(app, r.version)
    }

    // ------------------------------------------------------------------ download + install

    fun canInstall(ctx: Context) = ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))

    /** "Update now". */
    fun startUpdate(ctx: Context) {
        val r = _state.value.available ?: return
        val asset = r.apk ?: return
        if (downloadJob?.isActive == true) return
        if (!canInstall(ctx)) { _state.update { it.copy(install = InstallState.NeedsPermission, installNote = null) }; return }
        _state.update { it.copy(install = InstallState.Downloading(0, asset.size), installNote = null) }
        downloadJob = scope.launch {
            try {
                val apk = download(asset)
                verify(apk)
                install(apk)
            } catch (e: CancellationException) {
                _state.update { it.copy(install = InstallState.Idle) }
            } catch (e: Throwable) {
                Log.w(TAG, "update failed", e)
                _state.update { it.copy(install = InstallState.Failed(e.message?.takeIf { e is UpdateError } ?: friendlyDownloadError(e))) }
            }
        }
    }

    fun cancelDownload() { downloadJob?.cancel() }

    /** MainActivity.onResume: continue after the user came back from "Install unknown apps". */
    fun onResume(ctx: Context) {
        if (_state.value.install == InstallState.NeedsPermission && canInstall(ctx)) startUpdate(ctx)
    }

    private class UpdateError(msg: String) : Exception(msg)

    private fun friendlyDownloadError(e: Throwable) = when (e) {
        is UnknownHostException, is java.net.ConnectException -> "You seem to be offline. Connect and try again."
        is SocketTimeoutException -> "The download timed out. Try again."
        is IOException -> "The download was interrupted. Try again."
        else -> "Couldn't install the update. Try again."
    }

    private suspend fun download(asset: ReleaseAsset): File = withContext(Dispatchers.IO) {
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        val safeName = asset.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        dir.listFiles()?.forEach { if (it.name != safeName) it.delete() }
        val out = File(dir, safeName)
        if (out.exists() && out.length() == asset.size) return@withContext out
        val part = File(dir, "$safeName.part")
        val c = open(asset.url, "application/octet-stream")
        try {
            val code = c.responseCode
            if (code !in 200..299) throw UpdateError(if (code == 404) "The download is no longer available on GitHub." else "The download failed (HTTP $code). Try again.")
            var read = 0L
            var lastEmit = 0L
            c.inputStream.use { input ->
                part.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        read += n
                        val now = System.currentTimeMillis()
                        if (now - lastEmit > 120) {
                            lastEmit = now
                            _state.update { it.copy(install = InstallState.Downloading(read, asset.size)) }
                        }
                    }
                }
            }
            _state.update { it.copy(install = InstallState.Downloading(read, asset.size)) }
        } finally {
            c.disconnect()
        }
        if (part.length() != asset.size) {
            val got = part.length()
            part.delete()
            throw UpdateError("The download was incomplete ($got of ${asset.size} bytes). Try again.")
        }
        if (!part.renameTo(out)) throw UpdateError("Couldn't save the update.")
        out
    }

    private fun verify(apk: File) {
        val pm = app.packageManager
        val info = pm.getPackageArchiveInfo(apk.path, 0)
        if (info == null || info.packageName != app.packageName) {
            apk.delete()
            throw UpdateError("The downloaded file isn't an Orbit update.")
        }
    }

    private fun install(apk: File) {
        _state.update { it.copy(install = InstallState.Installing) }
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("orbit.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(app, id, Intent(app, InstallReceiver::class.java).setAction(ACTION_STATUS).setPackage(app.packageName), flags)
            session.commit(pi.intentSender)
        }
    }

    /** From [InstallReceiver]. */
    internal fun onInstallStatus(ctx: Context, status: Int, message: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                confirmIntent = confirm
                _state.update { it.copy(install = InstallState.Installing) }
                openInstaller(ctx)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                confirmIntent = null
                _state.update { it.copy(install = InstallState.Idle, installNote = "Updated.") }
            }
            PackageInstaller.STATUS_FAILURE_ABORTED -> {
                confirmIntent = null
                _state.update { it.copy(install = InstallState.Idle, installNote = "Update cancelled. You can try again any time.") }
            }
            else -> {
                confirmIntent = null
                val msg = when (status) {
                    PackageInstaller.STATUS_FAILURE_CONFLICT -> "The update is signed differently from the installed app, so Android refused it."
                    PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "This update isn't compatible with your phone."
                    PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough storage to install the update."
                    PackageInstaller.STATUS_FAILURE_BLOCKED -> "Android blocked the install."
                    else -> "Android couldn't install the update" + (message?.let { " ($it)" } ?: "") + "."
                }
                _state.update { it.copy(install = InstallState.Failed(msg)) }
            }
        }
    }

    /** Opens (or reopens) Android's install confirmation. */
    fun openInstaller(ctx: Context) {
        val i = confirmIntent ?: return
        runCatching { ctx.startActivity(Intent(i).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Log.w(TAG, "couldn't open installer", it) }
    }
}
