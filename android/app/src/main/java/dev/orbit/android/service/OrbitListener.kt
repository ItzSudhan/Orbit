package dev.orbit.android.service

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dev.orbit.android.BuildConfig
import dev.orbit.android.data.ClipDirection
import dev.orbit.android.data.ClipEntry
import dev.orbit.android.data.MediaState
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.RemoteCommand
import dev.orbit.android.data.TAG
import dev.orbit.android.feature.ClipboardBridge
import dev.orbit.android.feature.FileStore
import dev.orbit.android.feature.NotificationMirrorService
import dev.orbit.android.feature.PhoneMediaBridge
import dev.orbit.android.feature.Ringer
import kotlinx.coroutines.flow.update
import org.json.JSONObject
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.LogLevel
import uniffi.orbit_core.NodeListener
import uniffi.orbit_core.PairOutcome
import uniffi.orbit_core.PairRequest
import uniffi.orbit_core.PairResult
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState

/**
 * Receives core events on the `orbit-events` thread. State goes straight into the repository's
 * StateFlows (thread-safe); anything touching platform UI hops to the main thread.
 */
class OrbitListener(private val ctx: Context, private val onConnected: (DeviceInfo) -> Unit) : NodeListener {
    private val repo = OrbitRepository
    private val main = Handler(Looper.getMainLooper())

    private fun appInForeground() =
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)

    override fun onDeviceAdded(device: DeviceInfo) {
        Log.i(TAG, "device added ${device.name} ${device.id} paired=${device.paired} connected=${device.connected}")
        val was = repo.devices.value[device.id]
        repo.upsertDevice(device)
        if (device.paired && device.connected && was?.connected != true) onConnected(device)
        Notifier.updateService(ctx)
    }

    override fun onDeviceChanged(device: DeviceInfo) {
        val was = repo.devices.value[device.id]
        repo.upsertDevice(device)
        if (was?.connected != device.connected || was?.paired != device.paired || was?.activeTransport != device.activeTransport) {
            Log.i(TAG, "device changed ${device.name} connected=${device.connected} paired=${device.paired} transport=${device.activeTransport} transports=${device.transports}")
            Notifier.updateService(ctx)
        }
        if (device.identityMismatch && was?.identityMismatch != true) {
            repo.emit("${device.name} presented a different key. Unpair and pair again if you trust it.", true)
        }
        if (device.paired && device.connected && (was?.connected != true || was.paired != true)) onConnected(device)
    }

    override fun onDeviceRemoved(deviceId: String) {
        repo.removeDevice(deviceId)
        Notifier.updateService(ctx)
    }

    override fun onPairRequest(request: PairRequest) {
        Log.i(TAG, "pair request from ${request.device.name} incoming=${request.incoming} sas=${request.sas}")
        if (repo.qrPairing.value == request.device.id && !request.incoming) {
            // QR flow: no user action needed on the phone.
            repo.pairRequest.value = request
            return
        }
        repo.pairRequest.value = request
        if (request.incoming) {
            if (BuildConfig.DEBUG && repo.cfg.debugAutoAcceptPairing) {
                Log.i(TAG, "debug auto-accept pairing with ${request.device.name}")
                repo.call("Accept pairing") { it.acceptPairing(request.device.id) }
                return
            }
            Notifier.pairRequest(ctx, request)
        }
    }

    override fun onPairResult(result: PairResult) {
        Log.i(TAG, "pair result ${result.deviceName}: ${result.outcome} ${result.message ?: ""}")
        if (repo.pairRequest.value?.device?.id == result.deviceId) repo.pairRequest.value = null
        if (repo.qrPairing.value == result.deviceId) repo.qrPairing.value = null
        Notifier.cancelPair(ctx, result.deviceId)
        when (result.outcome) {
            PairOutcome.PAIRED -> {
                repo.emit("Paired with ${result.deviceName}")
                repo.selectedDeviceId.value = result.deviceId
            }
            PairOutcome.REJECTED -> repo.emit("${result.deviceName} rejected pairing", true)
            PairOutcome.UNPAIRED -> {
                repo.emit("Unpaired ${result.deviceName}")
                repo.macMedia.update { it - result.deviceId }
                repo.commands.update { it - result.deviceId }
                if (repo.selectedDeviceId.value == result.deviceId) repo.selectedDeviceId.value = null
            }
            PairOutcome.FAILED -> repo.emit("Pairing with ${result.deviceName} failed${result.message?.let { ": $it" } ?: ""}", true)
        }
        Notifier.updateService(ctx)
    }

    override fun onPacket(deviceId: String, packetType: String, bodyJson: String) {
        Log.i(TAG, "packet <- $packetType ${bodyJson.take(160)}")
        repo.touch(deviceId)
        val body = runCatching { JSONObject(bodyJson) }.getOrElse { JSONObject() }
        val device = repo.devices.value[deviceId]
        val name = device?.name ?: "Mac"
        try {
            route(deviceId, name, packetType, body)
        } catch (e: Exception) {
            Log.e(TAG, "handling $packetType failed", e)
        }
    }

    private fun route(deviceId: String, name: String, type: String, body: JSONObject) {
        when (type) {
            "ping" -> Notifier.event(ctx, "Ping from $name", body.optString("message").ifEmpty { "Ping!" })
            "battery" -> Unit // folded into DeviceInfo.battery by the core
            "clipboard" -> {
                val text = body.optString("text")
                repo.addClip(ClipEntry(text, ClipDirection.RECEIVED, name))
                main.post { ClipboardBridge.setFromRemote(ctx, text) }
            }
            "share.url" -> {
                val url = body.optString("url")
                if (url.isEmpty()) return
                if (appInForeground() && repo.cfg.openUrlsDirectly) {
                    main.post {
                        runCatching {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }.onFailure { Notifier.sharedUrl(ctx, name, url) }
                    }
                } else Notifier.sharedUrl(ctx, name, url)
            }
            "share.text" -> {
                val text = body.optString("text")
                repo.addClip(ClipEntry(text, ClipDirection.RECEIVED, name))
                main.post { ClipboardBridge.setFromRemote(ctx, text) }
                Notifier.event(ctx, "Text from $name", text.take(200) + "\nCopied to clipboard")
            }
            "findmyphone" -> main.post { Ringer.start(ctx, name) }
            "findmyphone.stop" -> main.post { Ringer.stop(ctx) }
            "notification.dismiss" -> NotificationMirrorService.instance?.dismiss(body.optString("id"))
                ?: Log.w(TAG, "notification.dismiss but listener not connected")
            "notification.reply" -> NotificationMirrorService.instance?.reply(body.optString("id"), body.optString("text"))
                ?: Log.w(TAG, "notification.reply but listener not connected")
            "notification.action" -> NotificationMirrorService.instance?.action(body.optString("id"), body.optString("action"))
                ?: Log.w(TAG, "notification.action but listener not connected")
            "media.state" -> repo.macMedia.update { it + (deviceId to MediaState.fromJson(body, it[deviceId])) }
            "media.request" -> PhoneMediaBridge.sendState(deviceId, force = true)
            "media.action" -> main.post { PhoneMediaBridge.handleAction(ctx, body) }
            "command.list" -> {
                val arr = body.optJSONArray("commands")
                val list = buildList {
                    if (arr != null) for (i in 0 until arr.length()) {
                        val c = arr.optJSONObject(i) ?: continue
                        add(RemoteCommand(c.optString("id"), c.optString("name"), c.optString("icon")))
                    }
                }
                repo.commands.update { it + (deviceId to list) }
            }
            else -> Log.d(TAG, "unhandled packet $type")
        }
    }

    override fun onTransfer(transfer: TransferInfo) {
        if (transfer.state != TransferState.IN_PROGRESS) {
            Log.i(TAG, "transfer ${transfer.direction} ${transfer.name} ${transfer.state} ${transfer.bytesTransferred}/${transfer.size} ${transfer.error ?: ""} path=${transfer.path}")
        }
        val prev = repo.transfers.value[transfer.id]?.info
        repo.upsertTransfer(transfer)
        Notifier.transfer(ctx, transfer, repo.transfers.value[transfer.id]?.bytesPerSec ?: 0.0)
        if (transfer.direction == TransferDirection.INCOMING && transfer.state == TransferState.COMPLETED && prev?.state != TransferState.COMPLETED) {
            FileStore.publish(ctx, transfer)
        }
    }

    override fun onPairingQrChanged(uri: String?) = Unit

    override fun onLog(level: LogLevel, message: String) {
        when (level) {
            LogLevel.ERROR -> Log.e(TAG, "core: $message")
            LogLevel.WARN -> Log.w(TAG, "core: $message")
            LogLevel.INFO -> Log.i(TAG, "core: $message")
            LogLevel.DEBUG -> Log.d(TAG, "core: $message")
        }
        repo.log(level.name, message)
    }
}
