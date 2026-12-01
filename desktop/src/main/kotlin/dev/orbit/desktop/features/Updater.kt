package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.objs
import dev.orbit.desktop.model.str
import dev.orbit.desktop.platform.Autostart
import dev.orbit.desktop.platform.Os
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.time.Instant

/** One GitHub release, reduced to what the updater needs. */
data class Release(
    val tag: String,
    val version: String,
    val name: String,
    val body: String,
    val publishedAt: Long?,
    val htmlUrl: String,
    val msiUrl: String?,
    val msiName: String?,
    val msiSize: Long?,
)

/**
 * Auto-update from GitHub Releases (unauthenticated):
 *  - checks ~15 s after launch, then every 12 h (only if enabled in Settings);
 *  - "Update now" downloads `Orbit-<v>-Windows.msi` to %TEMP%, verifies its size, runs
 *    `msiexec /i … /passive /norestart && start "" Orbit.exe` detached and exits. The MSI upgrades in
 *    place through the fixed upgradeUuid. On non-Windows dev runs it opens the release page instead.
 */
class Updater(private val model: AppModel) {
    companion object {
        const val REPO = "ItzSudhan/Orbit"
        private const val API = "https://api.github.com/repos/$REPO/releases"
        private const val FIRST_DELAY_MS = 15_000L
        private const val INTERVAL_MS = 12 * 3600_000L
        private const val ASSET_SUFFIX = "-Windows.msi"

        /** Numeric semver compare; "v" prefix and pre-release/build suffixes are ignored. */
        fun compare(a: String, b: String): Int {
            fun parts(v: String) = v.trim().removePrefix("v").substringBefore('-').substringBefore('+').split('.').map { it.toIntOrNull() ?: 0 }
            val x = parts(a); val y = parts(b)
            for (i in 0 until maxOf(x.size, y.size)) {
                val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
                if (c != 0) return c
            }
            return 0
        }
    }

    val current: String = AppModel.APP_VERSION

    var checking by mutableStateOf(false); private set
    var lastChecked by mutableStateOf<Long?>(model.settings.data.lastUpdateCheck.takeIf { it > 0 }); private set
    var error by mutableStateOf<String?>(null); private set
    var latest by mutableStateOf<Release?>(null); private set
    var history by mutableStateOf<List<Release>>(emptyList()); private set
    var historyLoading by mutableStateOf(false); private set
    /** Newer release than this build, if any. */
    val available: Release? get() = latest?.takeIf { compare(it.version, current) > 0 }

    var showSheet by mutableStateOf(false)
    var bannerDismissedFor by mutableStateOf<String?>(null)
    var downloading by mutableStateOf(false); private set
    var progress by mutableStateOf(0f); private set
    var installError by mutableStateOf<String?>(null); private set

    private var loop: Job? = null
    private val http: HttpClient by lazy {
        HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build()
    }

    fun start() {
        if (model.demo) { fakeForDemo(); return }
        if (loop != null) return
        loop = model.scope.launch {
            delay(FIRST_DELAY_MS)
            while (isActive) {
                if (model.settings.data.autoUpdateCheck) check(manual = false)
                delay(INTERVAL_MS)
            }
        }
    }

    // MARK: Checking

    private class HttpFailure(message: String) : Exception(message)

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val req = HttpRequest.newBuilder(URI(url))
            .timeout(Duration.ofSeconds(20))
            .header("User-Agent", "Orbit-Updater")
            .header("Accept", "application/vnd.github+json")
            .GET().build()
        val r = http.send(req, HttpResponse.BodyHandlers.ofString())
        when {
            r.statusCode() == 200 -> r.body()
            r.statusCode() == 404 -> throw HttpFailure("No releases published yet")
            r.statusCode() == 403 || r.statusCode() == 429 -> throw HttpFailure("GitHub rate limit reached. Try again later.")
            else -> throw HttpFailure("GitHub answered ${r.statusCode()}")
        }
    }

    private fun describe(e: Throwable): String = when (e) {
        is HttpFailure -> e.message ?: "Update check failed"
        is java.net.ConnectException, is java.net.UnknownHostException, is java.net.http.HttpConnectTimeoutException -> "You're offline"
        is IOException -> "Couldn't reach GitHub (${e.message ?: e.javaClass.simpleName})"
        else -> e.message ?: e.toString()
    }

    private fun parse(o: JsonObject): Release? {
        if (o.bool("draft") == true || o.bool("prerelease") == true) return null
        val tag = o.str("tag_name") ?: return null
        val asset = o.objs("assets").firstOrNull { it.str("name")?.endsWith(ASSET_SUFFIX) == true }
        return Release(
            tag = tag,
            version = tag.removePrefix("v"),
            name = o.str("name")?.ifBlank { null } ?: tag,
            body = o.str("body") ?: "",
            publishedAt = o.str("published_at")?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() },
            htmlUrl = o.str("html_url") ?: "https://github.com/$REPO/releases",
            msiUrl = asset?.str("browser_download_url"),
            msiName = asset?.str("name"),
            msiSize = asset?.num("size")?.toLong(),
        )
    }

    /** One request to `/releases/latest`. Manual checks also refresh the history list. */
    fun checkNow() = model.scope.launch { check(manual = true); loadHistory(force = true) }

    suspend fun check(manual: Boolean) {
        if (checking) return
        checking = true
        error = null
        try {
            val r = parse(dev.orbit.desktop.model.J.parse(get("$API/latest")))
            latest = r
            val now = System.currentTimeMillis()
            lastChecked = now
            model.settings.update { it.copy(lastUpdateCheck = now) }
            val a = available
            Log.info("update check: latest ${r?.version ?: "-"}, running $current")
            if (a != null && model.settings.data.updateNotifiedVersion != a.version) {
                model.settings.update { it.copy(updateNotifiedVersion = a.version) }
                model.notifier.post("Orbit ${a.version} is available", "Open Orbit to see what's new and update.", Section.Settings, force = true)
            }
            if (manual && a == null) model.toast("check", "Orbit is up to date", "You're on $current", Tint.Success)
        } catch (e: Throwable) {
            error = describe(e)
            Log.warn("update check failed: $error")
            if (manual) model.toast("warning", "Update check failed", error, Tint.Warning)
        } finally {
            checking = false
        }
    }

    /** `/releases?per_page=10` for the "What's new" list (Settings). */
    fun loadHistory(force: Boolean = false) {
        if (model.demo || historyLoading || (!force && history.isNotEmpty())) return
        historyLoading = true
        model.scope.launch {
            try {
                val arr = dev.orbit.desktop.model.J.json.parseToJsonElement(get("$API?per_page=10")) as? JsonArray
                history = arr.orEmpty().mapNotNull { runCatching { parse(it.jsonObject) }.getOrNull() }
            } catch (e: Throwable) {
                if (error == null) error = describe(e)
            } finally {
                historyLoading = false
            }
        }
    }

    // MARK: Installing

    fun install(r: Release) {
        installError = null
        if (!Os.isWindows || model.demo) {
            Os.openUrl(r.htmlUrl)
            return
        }
        val url = r.msiUrl
        val size = r.msiSize
        if (url == null || size == null) {
            installError = "This release has no Windows installer"
            Os.openUrl(r.htmlUrl)
            return
        }
        if (downloading) return
        downloading = true
        progress = 0f
        model.scope.launch {
            try {
                val msi = withContext(Dispatchers.IO) { download(url, r.msiName ?: "Orbit-${r.version}-Windows.msi", size) }
                launchInstaller(msi)
                Log.info("installer started for ${r.version}; exiting")
                delay(300)
                model.requestExit()
            } catch (e: Throwable) {
                installError = describe(e)
                Log.warn("update install failed: $installError")
            } finally {
                downloading = false
            }
        }
    }

    private fun download(url: String, name: String, size: Long): File {
        val out = File(System.getProperty("java.io.tmpdir"), name)
        val req = HttpRequest.newBuilder(URI(url)).header("User-Agent", "Orbit-Updater").timeout(Duration.ofMinutes(10)).GET().build()
        val resp = http.send(req, HttpResponse.BodyHandlers.ofInputStream())
        if (resp.statusCode() != 200) throw HttpFailure("Download failed (${resp.statusCode()})")
        var done = 0L
        var lastUi = 0L
        resp.body().use { input ->
            out.outputStream().buffered().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    o.write(buf, 0, n)
                    done += n
                    val now = System.currentTimeMillis()
                    if (now - lastUi > 100) {
                        lastUi = now
                        val p = (done.toDouble() / size).toFloat().coerceIn(0f, 1f)
                        model.scope.launch { progress = p }
                    }
                }
            }
        }
        model.scope.launch { progress = 1f }
        if (out.length() != size) {
            out.delete()
            throw HttpFailure("Download was incomplete (${out.length()} of $size bytes)")
        }
        return out
    }

    /**
     * `cmd /c msiexec /i "<msi>" /passive /norestart && start "" "<Orbit.exe>"`, detached. Written to a
     * .cmd next to the MSI so cmd's quoting rules don't apply to the paths; it waits two seconds so
     * this process has exited before msiexec replaces its files.
     */
    private fun launchInstaller(msi: File) {
        val exe = Autostart.exePath
        val script = File(msi.parentFile, "orbit-update.cmd")
        val relaunch = if (exe != null) " && start \"\" \"$exe\"" else ""
        script.writeText(
            "@echo off\r\n" +
                "timeout /t 2 /nobreak >nul\r\n" +
                "msiexec /i \"${msi.absolutePath}\" /passive /norestart$relaunch\r\n",
        )
        ProcessBuilder("cmd.exe", "/c", "start", "\"Orbit update\"", "/min", "cmd.exe", "/c", script.absolutePath)
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start()
    }

    // MARK: Demo

    private fun fakeForDemo() {
        val now = System.currentTimeMillis()
        fun rel(v: String, daysAgo: Int, body: String) = Release(
            "v$v", v, "Orbit $v", body, now - daysAgo * 86_400_000L, "https://github.com/$REPO/releases/tag/v$v",
            "https://github.com/$REPO/releases/download/v$v/Orbit-$v-Windows.msi", "Orbit-$v-Windows.msi", 98_400_000,
        )
        val next = rel(
            "0.1.0", 1,
            "## Highlights\n- **Phone screen** now streams at up to 30 fps\n- Reply to notifications with **quick replies**\n- New [Periwinkle](https://github.com/$REPO) icons\n\n### Fixes\n- Clipboard sync no longer echoes images\n- Transfers resume after Wi-Fi changes",
        )
        latest = next
        history = listOf(
            next,
            rel("0.0.2", 9, "### Fixes\n- Tray menu shows the connected phone\n- Lower idle memory when closed to the tray"),
            rel("0.0.1", 20, "## First release\n- Pairing with QR code and numeric comparison\n- Clipboard, notifications, files, media and more"),
        )
        lastChecked = now - 4 * 60_000
    }
}
