package dev.orbit.desktop.ui

import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.linkLabel
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.Platform
import uniffi.orbit_core.Transport

/** Peers that advertise nothing (older builds) are assumed to support everything. */
fun DeviceInfo.can(cap: String) = capabilities.isEmpty() || cap in capabilities

val DeviceInfo.isHandheld get() = deviceType == DeviceType.PHONE || deviceType == DeviceType.TABLET

val DeviceInfo.platformLabel: String
    get() = when (platform) {
        Platform.ANDROID -> "Android"
        Platform.MACOS -> "macOS"
        Platform.WINDOWS -> "Windows"
        Platform.OTHER -> "Other"
    }

val DeviceInfo.linkIcon: String
    get() = when {
        linkLabel() == "Tailscale" -> "tailscale"
        activeTransport == Transport.RELAY -> "cloud"
        activeTransport == Transport.BLUETOOTH -> "bluetooth"
        else -> "wifi"
    }

fun DeviceInfo.statusLine(): String = when {
    !paired -> "Nearby · not paired"
    connected -> listOfNotNull("Connected via ${linkLabel() ?: "network"}", platformLabel).joinToString(" · ")
    else -> "Offline · $platformLabel"
}

fun DeviceInfo.batteryLine(): String? = battery?.let { "${it.level}%" + if (it.charging) " · charging" else "" }

/** A single action that can be searched for from Home and run (DESIGN: SearchField filters the actions). */
data class OrbitAction(val icon: String, val title: String, val keywords: String, val run: () -> Unit) {
    fun matches(q: String): Boolean {
        val s = q.trim().lowercase()
        return s.isEmpty() || title.lowercase().contains(s) || keywords.contains(s)
    }
}

fun actionCatalog(m: AppModel): List<OrbitAction> {
    val d = m.primaryDevice
    val id = d?.id
    val list = mutableListOf<OrbitAction>()
    fun go(s: dev.orbit.desktop.model.Section) = { m.navigate(s) }
    if (id != null) {
        list += OrbitAction("ping", "Ping ${d.name}", "ping hello", { m.ping(id) })
        list += OrbitAction("ring", "Find ${d.name}", "find ring locate lost phone", { m.findPhone(id) })
        list += OrbitAction("send", "Send files", "send share file upload", { m.pickAndSendFiles(id) })
        list += OrbitAction("clipboard", "Send clipboard", "clipboard copy paste", { m.sendClipboard(id) })
        list += OrbitAction("lock", "Lock ${d.name}", "lock phone", { m.lockPhone(id) })
        list += OrbitAction("screenshot", "Phone screenshot", "screenshot capture", { m.phone.requestScreenshot(id) })
        list += OrbitAction("camera", "Take a photo", "camera photo picture", { m.phone.takePhoto(id, false) })
        list += OrbitAction("selfie", "Take a selfie", "camera front selfie", { m.phone.takePhoto(id, true) })
    }
    list += OrbitAction("folder", "Browse phone files", "files browse storage", go(dev.orbit.desktop.model.Section.Files))
    list += OrbitAction("phone", "Phone screen", "screen mirror remote control view", go(dev.orbit.desktop.model.Section.Phone))
    list += OrbitAction("messages", "Messages", "sms text messages contacts", go(dev.orbit.desktop.model.Section.Messages))
    list += OrbitAction("bell", "Notifications", "notifications alerts reply", go(dev.orbit.desktop.model.Section.Notifications))
    list += OrbitAction("media", "Media", "music media play pause volume", go(dev.orbit.desktop.model.Section.Media))
    list += OrbitAction("transfers", "Transfers", "transfers downloads received", go(dev.orbit.desktop.model.Section.Transfers))
    list += OrbitAction("command", "Commands", "commands run scripts shortcuts", go(dev.orbit.desktop.model.Section.Commands))
    list += OrbitAction("devices", "Devices", "devices pair unpair discover", go(dev.orbit.desktop.model.Section.Devices))
    list += OrbitAction("qr", "Pair a device", "pair qr code new device", { m.openQR() })
    list += OrbitAction("settings", "Settings", "settings preferences relay name autostart", go(dev.orbit.desktop.model.Section.Settings))
    return list
}
