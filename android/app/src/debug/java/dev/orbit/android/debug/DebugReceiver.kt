package dev.orbit.android.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import dev.orbit.android.feature.ClipboardBridge
import kotlinx.coroutines.launch

/**
 * Debug builds only. Drives the app from adb for integration tests:
 *   adb shell am broadcast -n dev.orbit.android/.debug.DebugReceiver -a dev.orbit.android.DEBUG --es cmd <cmd> [--es arg <arg>] [--es arg2 <arg2>]
 * cmds: autopair on|off, connect host:port, pair <id|first>, accept, ping, clip <text>, send <path>, ring, packet <type> <json>, pairqr <uri>, devices, unpair
 */
class DebugReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        OrbitRepository.init(context)
        val repo = OrbitRepository
        val cmd = intent.getStringExtra("cmd") ?: return
        val arg = intent.getStringExtra("arg")
        val arg2 = intent.getStringExtra("arg2")
        val target = { repo.primary()?.id ?: repo.devices.value.values.firstOrNull()?.id }
        Log.i(TAG, "debug cmd=$cmd arg=$arg")
        val result: Any? = when (cmd) {
            "autopair" -> { repo.scope.launch { repo.settings.update { it.copy(debugAutoAcceptPairing = arg != "off", onboardingDone = true) } }; "ok" }
            "connect" -> repo.call("connect") { it.connectAddress(arg!!) }
            "pair" -> {
                val id = if (arg == null || arg == "first") repo.devices.value.values.firstOrNull { !it.paired }?.id else arg
                id?.let { i -> repo.call("pair") { it.requestPairing(i) } }
            }
            "accept" -> repo.pairRequest.value?.let { r -> repo.call("accept") { it.acceptPairing(r.device.id) } }
            "ping" -> target()?.let { id -> repo.call("ping") { it.sendPing(id, arg ?: "debug ping") } }
            "clip" -> target()?.let { id -> repo.call("clip") { it.sendClipboard(id, arg ?: "debug clip") } }
            "send" -> target()?.let { id -> repo.call("send") { it.sendFile(id, arg!!) } }
            "ring" -> target()?.let { id -> repo.call("ring") { it.findMyPhone(id) } }
            "packet" -> target()?.let { id -> repo.call("packet") { it.sendPacket(id, arg!!, arg2 ?: "{}") } }
            "pairqr" -> repo.call("pairqr") { it.pairFromQr(arg!!) }?.also { repo.qrPairing.value = it }
            "unpair" -> target()?.let { id -> repo.call("unpair") { it.unpair(id) } }
            "readclip" -> ClipboardBridge.read(context)
            "devices" -> repo.devices.value.values.joinToString { "${it.name}(${it.id.take(8)} paired=${it.paired} conn=${it.connected} ${it.activeTransport})" }
            else -> "unknown"
        }
        Log.i(TAG, "debug cmd=$cmd -> $result")
    }
}
