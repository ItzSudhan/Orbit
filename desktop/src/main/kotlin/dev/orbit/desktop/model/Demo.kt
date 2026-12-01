package dev.orbit.desktop.model

import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.orbit.desktop.features.Conversation
import dev.orbit.desktop.features.MediaState
import dev.orbit.desktop.features.PhoneStatus
import dev.orbit.desktop.features.RemoteEntry
import dev.orbit.desktop.features.Sms
import uniffi.orbit_core.BatteryState
import uniffi.orbit_core.DeviceInfo
import uniffi.orbit_core.DeviceType
import uniffi.orbit_core.Platform
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState
import uniffi.orbit_core.Transport
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage

/** ORBIT_DEMO=1: fake devices and data for screenshots and UI work (no network). */
object Demo {
    const val PIXEL = "a1b2c3d4e5f60718293a4b5c6d7e8f90"
    const val TAB = "f0e1d2c3b4a5968778695a4b3c2d1e0f"
    const val NEAR = "0123456789abcdef0123456789abcdef"
    private val PHONE_CAPS = listOf("clipboard", "notifications", "battery", "ping", "findmyphone", "share", "files", "media", "input", "commands", "telephony", "power", "sysinfo", "fs", "screen", "remote", "sms", "contacts", "camera", "volume", "connectivity")

    fun populate(m: AppModel) {
        val now = System.currentTimeMillis()
        m.selfId = "9f8e7d6c5b4a39281706f5e4d3c2b1a0"
        m.listenPort = 47820
        m.localAddresses = listOf("192.168.1.24:47820", "100.101.12.7:47820")
        m.nodeRunning = true
        m.coreVersion = "0.1.0"
        m.settings.update { it.copy(deviceName = "Sudhan's PC", relayUrl = "wss://orbit-relay.sudhan.workers.dev") }

        m.devices[PIXEL] = DeviceInfo(
            id = PIXEL, name = "Pixel 9", deviceType = DeviceType.PHONE, platform = Platform.ANDROID, paired = true, connected = true,
            activeTransport = Transport.LAN, transports = listOf(Transport.LAN, Transport.RELAY), addresses = listOf("192.168.1.31:47820"),
            battery = BatteryState(82u, true), lastSeenMs = now.toULong(), appVersion = "1.0.0", capabilities = PHONE_CAPS, identityMismatch = false,
        )
        m.devices[TAB] = DeviceInfo(
            id = TAB, name = "Galaxy Tab S9", deviceType = DeviceType.TABLET, platform = Platform.ANDROID, paired = true, connected = true,
            activeTransport = Transport.RELAY, transports = listOf(Transport.RELAY), addresses = listOf("100.88.3.10:47820"),
            battery = BatteryState(46u, false), lastSeenMs = (now - 60_000).toULong(), appVersion = "1.0.0", capabilities = PHONE_CAPS, identityMismatch = false,
        )
        m.devices[NEAR] = DeviceInfo(
            id = NEAR, name = "Work Phone", deviceType = DeviceType.PHONE, platform = Platform.ANDROID, paired = false, connected = false,
            activeTransport = null, transports = emptyList(), addresses = listOf("192.168.1.40:47820"),
            battery = null, lastSeenMs = now.toULong(), appVersion = "1.0.0", capabilities = emptyList(), identityMismatch = false,
        )
        m.selectedDeviceId = PIXEL
        m.batteryHistory[PIXEL] = listOf(96, 94, 91, 88, 84, 80, 77, 72, 70, 66, 61, 58, 55, 52, 60, 66, 71, 74, 78, 80, 82)
        m.batteryHistory[TAB] = listOf(70, 66, 62, 58, 55, 51, 48, 46)

        fun n(id: String, app: String, title: String, text: String, ago: Long, reply: Boolean, actions: List<String> = emptyList()) =
            PhoneNotification(PIXEL, id, "com.$app", app, title, text, now - ago, null, true, reply, actions)
        m.notifications.addAll(
            listOf(
                n("1", "WhatsApp", "Maya", "Are we still on for dinner tonight? 🍜", 2 * 60_000, true, listOf("Mark as read")),
                n("2", "Gmail", "Your flight to Lisbon is confirmed", "Booking ref K7Q2LM · Departs Fri 09:40", 18 * 60_000, false, listOf("Archive")),
                n("3", "Calendar", "Design review", "In 30 minutes · Studio 2", 41 * 60_000, false),
                n("4", "Slack", "#orbit-dev", "Arjun: Windows build is green ✅", 3 * 3600_000, true),
            ),
        )
        m.unreadNotifications = 3

        m.media.phone[PIXEL] = MediaState(
            source = "Spotify", title = "Midnight City", artist = "M83", album = "Hurry Up, We're Dreaming", playing = true,
            positionMs = 96_000.0, durationMs = 243_000.0, volume = 64.0, artworkJpeg = artwork(),
        )
        m.media.pc = MediaState(source = "Edge", title = "Lo-fi beats to code to", artist = "Chillhop", playing = false, positionMs = 1_250_000.0, durationMs = 3_600_000.0)

        fun t(id: String, name: String, dir: TransferDirection, size: Long, done: Long, state: TransferState, ago: Long? = null) = TransferItem(
            info = TransferInfo(id, PIXEL, dir, name, size.toULong(), "application/octet-stream", done.toULong(), state, null, null, null, null),
            speed = if (state == TransferState.IN_PROGRESS) 11_400_000.0 else 0.0,
            finishedAt = ago?.let { now - it },
        )
        listOf(
            t("t1", "IMG_20261201_0941.jpg", TransferDirection.INCOMING, 4_200_000, 4_200_000, TransferState.COMPLETED, 5 * 60_000),
            t("t2", "Quarterly report.pdf", TransferDirection.OUTGOING, 2_800_000, 2_800_000, TransferState.COMPLETED, 25 * 60_000),
            t("t3", "Holiday video.mp4", TransferDirection.INCOMING, 182_000_000, 121_000_000, TransferState.IN_PROGRESS),
            t("t4", "Slides.pptx", TransferDirection.OUTGOING, 9_600_000, 2_100_000, TransferState.IN_PROGRESS),
            t("t5", "notes.txt", TransferDirection.INCOMING, 1_200, 0, TransferState.FAILED, 3 * 3600_000),
        ).forEach { m.transfers[it.id] = it }

        m.clipboardHistory.add(ClipEntry("https://github.com/orbit-app/orbit/pull/42", PIXEL, now - 90_000))
        m.clipboardHistory.add(ClipEntry("Meet at the north entrance at 7", null, now - 30 * 60_000))

        m.phone.status[PIXEL] = PhoneStatus(
            volume = 60, network = "wifi", signal = 4, carrier = "Vodafone", ringer = "normal", dnd = false,
            info = listOf("OS" to "Android 16", "Model" to "Google Pixel 9", "CPU load" to "12%", "Memory" to "5.1 GB / 12 GB", "Storage" to "84 GB free of 256 GB", "Uptime" to "3d 4h"),
            infoAt = now,
        )
        val screen = phoneScreen()
        m.phone.frame = screen.toComposeImageBitmap()
        m.phone.frameW = screen.width; m.phone.frameH = screen.height
        m.phone.frameDevice = PIXEL
        m.phone.streaming = true
        m.phone.fps = 19.5
        m.phone.streamStartedAt = now - 42_000

        val msgs = m.messages
        msgs.conversations.addAll(
            listOf(
                Conversation("1", "+44 7700 900123", "Maya Patel", "Are we still on for dinner tonight? 🍜", now - 2 * 60_000, 1),
                Conversation("2", "+44 7700 900456", "Arjun", "Pushed the fix, can you test on Windows?", now - 50 * 60_000, 0),
                Conversation("3", "+44 7700 900789", "Mum", "Call me when you're free x", now - 5 * 3600_000, 2),
                Conversation("4", "VODAFONE", null, "Your bill for November is ready", now - 26 * 3600_000, 0),
            ),
        )
        msgs.selected = "1"
        msgs.threads["1"] = listOf(
            Sms("a", "+44 7700 900123", "Hey! Long day?", now - 40 * 60_000, false),
            Sms("b", "+44 7700 900123", "Very. Shipping the Windows app 😅", now - 38 * 60_000, true),
            Sms("c", "+44 7700 900123", "Nice!! Does it do the clipboard thing?", now - 36 * 60_000, false),
            Sms("d", "+44 7700 900123", "Copy on the phone, paste on the PC. Like magic.", now - 35 * 60_000, true),
            Sms("e", "+44 7700 900123", "Are we still on for dinner tonight? 🍜", now - 2 * 60_000, false),
        )

        m.files.path = "/storage/emulated/0/DCIM/Camera"
        m.files.entries.addAll(
            listOf(
                RemoteEntry("Screenshots", "/storage/emulated/0/DCIM/Camera/Screenshots", true, 0, now - 86400_000, null),
                RemoteEntry("Trip 2026", "/storage/emulated/0/DCIM/Camera/Trip 2026", true, 0, now - 3 * 86400_000, null),
                RemoteEntry("IMG_20261201_0941.jpg", "/x/1.jpg", false, 4_200_000, now - 3600_000, "image/jpeg"),
                RemoteEntry("IMG_20261130_1822.jpg", "/x/2.jpg", false, 3_900_000, now - 86400_000, "image/jpeg"),
                RemoteEntry("PXL_20261128_video.mp4", "/x/3.mp4", false, 82_000_000, now - 3 * 86400_000, "video/mp4"),
                RemoteEntry("Voice note.m4a", "/x/4.m4a", false, 1_100_000, now - 4 * 86400_000, "audio/mp4"),
                RemoteEntry("Boarding pass.pdf", "/x/5.pdf", false, 240_000, now - 5 * 86400_000, "application/pdf"),
            ),
        )
        m.commands.lastRun = dev.orbit.desktop.features.LastRun("Open Notepad", now - 12 * 60_000, true)
        m.qrUri = "orbit://pair?d=eyJpZCI6IjlmOGU3ZDZjNWI0YTM5MjgxNzA2ZjVlNGQzYzJiMWEwIiwibmFtZSI6IlN1ZGhhbidzIFBDIiwiayI6IkFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQUFBQT0iLCJhIjpbIjE5Mi4xNjguMS4yNDo0NzgyMCJdfQ"
    }

    private fun artwork(): ByteArray {
        val s = 256
        val img = BufferedImage(s, s, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(0x2B1B5A), s.toFloat(), s.toFloat(), Color(0xE0567A))
        g.fillRect(0, 0, s, s)
        g.color = Color(255, 220, 160, 220)
        g.fillOval(150, 40, 70, 70)
        g.color = Color(20, 16, 40)
        for (i in 0 until 9) { val w = 18 + (i * 37 % 23); val h = 50 + (i * 53 % 90); g.fillRect(8 + i * 27, s - h, w, h) }
        g.dispose()
        return dev.orbit.desktop.features.ScreenShare.encodeJpeg(img, 0.85f)
    }

    private fun phoneScreen(): BufferedImage {
        val w = 540; val h = 1170
        val img = BufferedImage(w, h, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.paint = GradientPaint(0f, 0f, Color(0x9DB2EC), w.toFloat(), h.toFloat(), Color(0x3E4F86))
        g.fillRect(0, 0, w, h)
        g.color = Color.WHITE
        g.font = Font("SansSerif", Font.PLAIN, 22); g.drawString("11:45", 32, 44)
        g.font = Font("SansSerif", Font.PLAIN, 120); g.drawString("11:45", 110, 300)
        g.font = Font("SansSerif", Font.PLAIN, 28); g.drawString("Monday, 1 December", 140, 350)
        g.color = Color(255, 255, 255, 60)
        g.fill(RoundRectangle2D.Double(40.0, 420.0, (w - 80).toDouble(), 150.0, 48.0, 48.0))
        g.color = Color.WHITE
        g.font = Font("SansSerif", Font.BOLD, 26); g.drawString("Midnight City", 70, 480)
        g.font = Font("SansSerif", Font.PLAIN, 22); g.drawString("M83 · Spotify", 70, 520)
        val colors = listOf(0xF4F3A6, 0xFFFFFF, 0xE8473F, 0x3CC48A, 0x5B7FDB, 0xFFFFFF, 0xF4F3A6, 0xC9CDDA)
        for (i in 0 until 8) {
            val cx = 60 + (i % 4) * 120; val cy = 860 + (i / 4) * 140
            g.color = Color(colors[i]); g.fillOval(cx, cy, 84, 84)
        }
        g.color = Color(255, 255, 255, 180); g.fillRoundRect(w / 2 - 70, h - 30, 140, 8, 8, 8)
        g.dispose()
        return img
    }
}
