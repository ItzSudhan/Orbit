package dev.orbit.android.data

import android.content.Context
import android.os.Build
import android.provider.Settings as SysSettings
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "orbit_settings")

/** App settings. The core does not persist these; they are passed in NodeConfig on every start. */
data class OrbitSettings(
    val deviceName: String,
    val relayUrl: String = "",
    val autoAcceptFiles: Boolean = true,
    val clipboardAutoSend: Boolean = false,
    val bleEnabled: Boolean = false,
    val batteryReporting: Boolean = true,
    val notificationMirroring: Boolean = true,
    val mirrorMedia: Boolean = true,
    val telephony: Boolean = true,
    val blockedApps: Set<String> = emptySet(),
    val dynamicColor: Boolean = false,
    val onboardingDone: Boolean = false,
    val openUrlsDirectly: Boolean = true,
    val debugAutoAcceptPairing: Boolean = false,
    /** Serve phone files to the Mac (fs.*). */
    val fsSharing: Boolean = true,
    /** Let the Mac view / control this phone (screen stream, remote input, camera). */
    val remoteControl: Boolean = true,
    /** Answer SMS / contacts requests. */
    val smsSync: Boolean = true,
    /** Check GitHub Releases for a newer Orbit (on open, at most every 6 h, plus a daily job). */
    val autoUpdateCheck: Boolean = true,
    /** Live screen viewer: resolution (480 / 720 / 1080, 0 = native), frame rate and JPEG quality. */
    val streamResolution: Int = 1080,
    val streamFps: Int = 15,
    val streamQuality: Int = 60,
)

class SettingsStore(private val context: Context) {
    private object K {
        val name = stringPreferencesKey("device_name")
        val relay = stringPreferencesKey("relay_url")
        val autoAccept = booleanPreferencesKey("auto_accept_files")
        val clipAuto = booleanPreferencesKey("clipboard_auto_send")
        val ble = booleanPreferencesKey("ble_enabled")
        val battery = booleanPreferencesKey("battery_reporting")
        val notif = booleanPreferencesKey("notification_mirroring")
        val media = booleanPreferencesKey("mirror_media")
        val tel = booleanPreferencesKey("telephony")
        val blocked = stringSetPreferencesKey("blocked_apps")
        val dyn = booleanPreferencesKey("dynamic_color")
        val onboard = booleanPreferencesKey("onboarding_done")
        val openUrls = booleanPreferencesKey("open_urls_directly")
        val debugPair = booleanPreferencesKey("debug_auto_accept_pairing")
        val fs = booleanPreferencesKey("fs_sharing")
        val remote = booleanPreferencesKey("remote_control")
        val sms = booleanPreferencesKey("sms_sync")
        val autoUpdate = booleanPreferencesKey("auto_update_check")
        val streamRes = intPreferencesKey("stream_resolution")
        val streamFps = intPreferencesKey("stream_fps")
        val streamQuality = intPreferencesKey("stream_quality")
    }

    val defaultName: String = runCatching {
        SysSettings.Global.getString(context.contentResolver, SysSettings.Global.DEVICE_NAME)
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: Build.MODEL

    val flow: Flow<OrbitSettings> = context.dataStore.data.map { p ->
        OrbitSettings(
            deviceName = p[K.name]?.takeIf { it.isNotBlank() } ?: defaultName,
            relayUrl = p[K.relay] ?: "",
            autoAcceptFiles = p[K.autoAccept] ?: true,
            clipboardAutoSend = p[K.clipAuto] ?: false,
            bleEnabled = p[K.ble] ?: false,
            batteryReporting = p[K.battery] ?: true,
            notificationMirroring = p[K.notif] ?: true,
            mirrorMedia = p[K.media] ?: true,
            telephony = p[K.tel] ?: true,
            blockedApps = p[K.blocked] ?: emptySet(),
            dynamicColor = p[K.dyn] ?: false,
            onboardingDone = p[K.onboard] ?: false,
            openUrlsDirectly = p[K.openUrls] ?: true,
            debugAutoAcceptPairing = p[K.debugPair] ?: false,
            fsSharing = p[K.fs] ?: true,
            remoteControl = p[K.remote] ?: true,
            smsSync = p[K.sms] ?: true,
            autoUpdateCheck = p[K.autoUpdate] ?: true,
            streamResolution = p[K.streamRes] ?: 1080,
            streamFps = p[K.streamFps] ?: 15,
            streamQuality = p[K.streamQuality] ?: 60,
        )
    }

    fun current(): OrbitSettings = runBlocking { flow.first() }

    suspend fun update(transform: (OrbitSettings) -> OrbitSettings) {
        context.dataStore.edit { p ->
            val cur = OrbitSettings(
                deviceName = p[K.name] ?: defaultName,
                relayUrl = p[K.relay] ?: "",
                autoAcceptFiles = p[K.autoAccept] ?: true,
                clipboardAutoSend = p[K.clipAuto] ?: false,
                bleEnabled = p[K.ble] ?: false,
                batteryReporting = p[K.battery] ?: true,
                notificationMirroring = p[K.notif] ?: true,
                mirrorMedia = p[K.media] ?: true,
                telephony = p[K.tel] ?: true,
                blockedApps = p[K.blocked] ?: emptySet(),
                dynamicColor = p[K.dyn] ?: false,
                onboardingDone = p[K.onboard] ?: false,
                openUrlsDirectly = p[K.openUrls] ?: true,
                debugAutoAcceptPairing = p[K.debugPair] ?: false,
                fsSharing = p[K.fs] ?: true,
                remoteControl = p[K.remote] ?: true,
                smsSync = p[K.sms] ?: true,
            autoUpdateCheck = p[K.autoUpdate] ?: true,
                streamResolution = p[K.streamRes] ?: 1080,
                streamFps = p[K.streamFps] ?: 15,
                streamQuality = p[K.streamQuality] ?: 60,
            )
            val n = transform(cur)
            p[K.name] = n.deviceName
            p[K.relay] = n.relayUrl
            p[K.autoAccept] = n.autoAcceptFiles
            p[K.clipAuto] = n.clipboardAutoSend
            p[K.ble] = n.bleEnabled
            p[K.battery] = n.batteryReporting
            p[K.notif] = n.notificationMirroring
            p[K.media] = n.mirrorMedia
            p[K.tel] = n.telephony
            p[K.blocked] = n.blockedApps
            p[K.dyn] = n.dynamicColor
            p[K.onboard] = n.onboardingDone
            p[K.openUrls] = n.openUrlsDirectly
            p[K.debugPair] = n.debugAutoAcceptPairing
            p[K.fs] = n.fsSharing
            p[K.remote] = n.remoteControl
            p[K.sms] = n.smsSync
            p[K.autoUpdate] = n.autoUpdateCheck
            p[K.streamRes] = n.streamResolution
            p[K.streamFps] = n.streamFps
            p[K.streamQuality] = n.streamQuality
        }
    }
}
