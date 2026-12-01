package dev.orbit.desktop.model

import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.OrbitException
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState
import uniffi.orbit_core.Transport
import java.text.DecimalFormat
import java.util.UUID
import kotlin.math.abs

enum class Section(val title: String, val icon: String) {
    Home("Home", "home"),
    Devices("Devices", "devices"),
    Messages("Messages", "messages"),
    Files("Files", "folder"),
    Phone("Phone", "phone"),
    Notifications("Alerts", "bell"),
    Media("Media", "media"),
    Transfers("Transfers", "transfers"),
    Commands("Commands", "command"),
    Settings("Settings", "settings");

    companion object {
        val sidebar = listOf(Home, Devices, Messages, Files, Phone, Notifications, Media, Transfers, Commands)
    }
}

data class TransferItem(
    val info: TransferInfo,
    val speed: Double = 0.0,
    val lastBytes: ULong = 0u,
    val lastTime: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
) {
    val id get() = info.id
    val progress: Float get() = if (info.size == 0uL) (if (info.state == TransferState.COMPLETED) 1f else 0f) else (info.bytesTransferred.toDouble() / info.size.toDouble()).toFloat().coerceIn(0f, 1f)
    val isActive get() = info.state == TransferState.PENDING || info.state == TransferState.IN_PROGRESS
}

data class PhoneNotification(
    val deviceId: String,
    val id: String,
    val appId: String,
    val appName: String,
    val title: String,
    val text: String,
    val time: Long,
    val iconPng: ByteArray?,
    val dismissable: Boolean,
    val replyable: Boolean,
    val actions: List<String>,
) {
    val key get() = "$deviceId:$id"
    override fun equals(other: Any?) = other is PhoneNotification && other.key == key && other.time == time && other.text == text
    override fun hashCode() = key.hashCode()
}

enum class Tint { Accent, Success, Warning, Danger }

data class Toast(val icon: String, val title: String, val subtitle: String? = null, val tint: Tint = Tint.Accent, val id: String = UUID.randomUUID().toString())

data class CallInfo(val deviceId: String, val event: String, val number: String, val contact: String?, val at: Long = System.currentTimeMillis())

data class ClipEntry(val text: String, val fromDevice: String?, val at: Long = System.currentTimeMillis())

fun describe(e: Throwable): String = when (e) {
    is OrbitException -> e.message ?: e.javaClass.simpleName
    else -> e.message ?: e.toString()
}

object Net {
    /** Tailscale uses the CGNAT range 100.64.0.0/10. */
    fun isTailscale(addr: String): Boolean {
        val host = addr.substringBeforeLast(':')
        val p = host.split('.').mapNotNull { it.toIntOrNull() }
        return p.size == 4 && p[0] == 100 && p[1] in 64..127
    }
}

object Fmt {
    private val one = DecimalFormat("0.#")
    fun bytes(n: ULong): String = bytes(n.toLong())
    fun bytes(n: Long): String {
        val units = listOf("B", "KB", "MB", "GB", "TB")
        var v = n.toDouble()
        var i = 0
        while (v >= 1000 && i < units.size - 1) { v /= 1000; i++ }
        return if (i == 0) "$n B" else "${one.format(v)} ${units[i]}"
    }
    fun speed(bps: Double) = if (bps <= 0) "" else "${bytes(bps.toLong())}/s"
    fun duration(sec: Long): String = when {
        sec >= 86400 -> "${sec / 86400}d ${(sec % 86400) / 3600}h"
        sec >= 3600 -> "${sec / 3600}h ${(sec % 3600) / 60}m"
        else -> "${sec / 60}m"
    }
    fun ago(ms: Long?): String {
        if (ms == null) return "never"
        val d = (System.currentTimeMillis() - ms) / 1000
        return when {
            abs(d) < 10 -> "just now"
            d < 60 -> "${d}s ago"
            d < 3600 -> "${d / 60}m ago"
            d < 86400 -> "${d / 3600}h ago"
            else -> "${d / 86400}d ago"
        }
    }
    fun clock(ms: Long): String {
        val t = java.time.Instant.ofEpochMilli(ms).atZone(java.time.ZoneId.systemDefault())
        val now = java.time.LocalDate.now()
        return if (t.toLocalDate() == now) String.format("%02d:%02d", t.hour, t.minute)
        else "${t.month.name.take(3).lowercase().replaceFirstChar { it.uppercase() }} ${t.dayOfMonth}"
    }
    fun mmss(ms: Double): String {
        val s = (ms / 1000).toLong().coerceAtLeast(0)
        return "${s / 60}:${String.format("%02d", s % 60)}"
    }
    fun sas(s: String) = if (s.length == 6) "${s.take(3)} ${s.takeLast(3)}" else s
}

val Transport.label: String
    get() = when (this) {
        Transport.LAN -> "Wi-Fi"
        Transport.BLUETOOTH -> "Bluetooth"
        Transport.RELAY -> "Relay"
    }

/** "Wi-Fi" / "Tailscale" / "Bluetooth" / "Relay" for the link chip. */
fun DeviceInfo.linkLabel(): String? {
    val t = activeTransport ?: return null
    if (t == Transport.LAN && addresses.any { Net.isTailscale(it) } && addresses.none { !Net.isTailscale(it) && !it.startsWith("127.") }) return "Tailscale"
    return t.label
}

val DeviceInfo.glyph: String
    get() = when (deviceType) {
        DeviceType.PHONE -> "phone"
        DeviceType.TABLET -> "tablet"
        DeviceType.LAPTOP -> "laptop"
        DeviceType.DESKTOP -> "desktop"
        DeviceType.UNKNOWN -> "devices"
    }
