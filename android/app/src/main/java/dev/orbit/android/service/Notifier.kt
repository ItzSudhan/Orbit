package dev.orbit.android.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.orbit.android.R
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.ClipboardSendActivity
import dev.orbit.android.feature.FindPhoneActivity
import dev.orbit.android.ui.MainActivity
import dev.orbit.android.ui.formatBytes
import uniffi.orbit_core.PairRequest
import uniffi.orbit_core.TransferDirection
import uniffi.orbit_core.TransferInfo
import uniffi.orbit_core.TransferState
import java.util.concurrent.atomic.AtomicInteger

object Notifier {
    const val SERVICE_ID = 1
    const val FIND_ID = 3
    private const val CH_SERVICE = "service"
    private const val CH_PAIR = "pairing"
    private const val CH_TRANSFER = "transfers"
    private const val CH_EVENTS = "events"
    private const val CH_FIND = "find"
    private const val CH_SHARE = "shared"
    private const val CH_UPDATES = "updates"
    const val UPDATE_ID = 4
    private val eventIds = AtomicInteger(5000)
    private const val ACCENT = 0xFF7C5CFF.toInt()

    fun createChannels(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannels(listOf(
            NotificationChannel(CH_SERVICE, "Connection", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Persistent Orbit connection status"; setShowBadge(false)
            },
            NotificationChannel(CH_PAIR, "Pairing requests", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_TRANSFER, "File transfers", NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(CH_EVENTS, "Pings & clipboard", NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(CH_SHARE, "Shared links", NotificationManager.IMPORTANCE_HIGH),
            NotificationChannel(CH_UPDATES, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "When a new version of Orbit is available"
            },
            NotificationChannel(CH_FIND, "Find my phone", NotificationManager.IMPORTANCE_HIGH).apply {
                setSound(null, null) // the Ringer plays the alarm itself on the alarm stream
                enableVibration(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                setBypassDnd(true)
            },
        ))
    }

    private fun canPost(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private fun post(ctx: Context, id: Int, n: Notification) {
        if (!canPost(ctx)) return
        runCatching { NotificationManagerCompat.from(ctx).notify(id, n) }
    }

    private fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)

    private fun openApp(ctx: Context, route: String? = null): PendingIntent =
        PendingIntent.getActivity(
            ctx, route?.hashCode() ?: 0,
            Intent(ctx, MainActivity::class.java).setFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) } },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun action(ctx: Context, action: String, arg: String?, req: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, req,
            Intent(ctx, ActionReceiver::class.java).setAction(action).putExtra(ActionReceiver.EXTRA_ARG, arg),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    // ---- app update ----

    fun updateAvailable(ctx: Context, version: String) = post(
        ctx, UPDATE_ID,
        NotificationCompat.Builder(ctx, CH_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(ACCENT)
            .setContentTitle("Orbit $version is available")
            .setContentText("Tap to see what's new and update.")
            .setContentIntent(openApp(ctx, "update"))
            .setAutoCancel(true)
            .setOnlyAlertOnce(true)
            .build(),
    )

    // ---- persistent service notification ----

    fun serviceNotification(ctx: Context): Notification {
        val repo = OrbitRepository
        val d = runCatching { repo.primary() }.getOrNull()
        val title: String
        val text: String
        if (d != null && d.connected) {
            title = "Connected to ${d.name}"
            val kind = repo.linkKind(d)?.let { k -> k.name.lowercase().replaceFirstChar { it.uppercase() }.replace("Wifi", "Wi-Fi") } ?: "—"
            text = buildString {
                append("via $kind")
                d.battery?.let { append(" · battery ${it.level}%"); if (it.charging) append(" ⚡") }
            }
        } else if (d != null) {
            title = "Orbit · ${d.name} offline"
            text = "Waiting for ${d.name} to come back"
        } else {
            title = "Orbit is running"
            text = "Open Orbit to pair with your computer"
        }
        val clip = PendingIntent.getActivity(
            ctx, 11, Intent(ctx, ClipboardSendActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CH_SERVICE)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openApp(ctx))
            .apply {
                if (d?.connected == true) {
                    addAction(0, "Send clipboard", clip)
                    addAction(0, "Ring", action(ctx, ActionReceiver.RING_MAC, d.id, 12))
                    addAction(0, "Touchpad", openApp(ctx, "touchpad"))
                }
            }
            .build()
    }

    fun updateService(ctx: Context) = post(ctx, SERVICE_ID, serviceNotification(ctx))

    // ---- pairing ----

    private fun pairId(deviceId: String) = 1000 + (deviceId.hashCode() and 0x3ff)

    fun pairRequest(ctx: Context, r: PairRequest) {
        val id = r.device.id
        val n = NotificationCompat.Builder(ctx, CH_PAIR)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(ACCENT)
            .setContentTitle("Pair with ${r.device.name}?")
            .setContentText("Check that ${r.device.name} shows ${r.sas.chunked(3).joinToString(" ")}")
            .setStyle(NotificationCompat.BigTextStyle().bigText("Code ${r.sas.chunked(3).joinToString(" ")}\nOnly accept if ${r.device.name} shows the same 6 digits."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(true)
            .setTimeoutAfter(90_000)
            .setContentIntent(openApp(ctx))
            .addAction(0, "Accept", action(ctx, ActionReceiver.ACCEPT_PAIR, id, pairId(id) + 1))
            .addAction(0, "Reject", action(ctx, ActionReceiver.REJECT_PAIR, id, pairId(id) + 2))
            .build()
        post(ctx, pairId(id), n)
    }

    fun cancelPair(ctx: Context, deviceId: String) = cancel(ctx, pairId(deviceId))

    // ---- events ----

    fun event(ctx: Context, title: String, text: String) {
        val n = NotificationCompat.Builder(ctx, CH_EVENTS)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(ACCENT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(ctx))
            .build()
        post(ctx, eventIds.incrementAndGet(), n)
    }

    fun sharedUrl(ctx: Context, from: String, url: String) {
        val open = PendingIntent.getActivity(
            ctx, url.hashCode(), Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val n = NotificationCompat.Builder(ctx, CH_SHARE)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(ACCENT)
            .setContentTitle("Link from $from")
            .setContentText(url)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .addAction(0, "Open", open)
            .build()
        post(ctx, 4000 + (url.hashCode() and 0x3ff), n)
    }

    // ---- transfers ----

    private fun transferId(t: String) = 2000 + (t.hashCode() and 0x7ff)

    fun transfer(ctx: Context, t: TransferInfo, speed: Double) {
        val id = transferId(t.id)
        val incoming = t.direction == TransferDirection.INCOMING
        val b = NotificationCompat.Builder(ctx, CH_TRANSFER)
            .setSmallIcon(if (incoming) android.R.drawable.stat_sys_download else android.R.drawable.stat_sys_upload)
            .setColor(ACCENT)
            .setOnlyAlertOnce(true)
            .setContentIntent(openApp(ctx, "files"))
        when (t.state) {
            TransferState.PENDING -> {
                if (!incoming) return
                b.setContentTitle("Accept ${t.name}?")
                    .setContentText("${formatBytes(t.size.toLong())} from ${OrbitRepository.devices.value[t.deviceId]?.name ?: "your computer"}")
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setChannelId(CH_PAIR)
                    .addAction(0, "Accept", action(ctx, ActionReceiver.ACCEPT_FILE, t.id, id + 1))
                    .addAction(0, "Reject", action(ctx, ActionReceiver.REJECT_FILE, t.id, id + 2))
            }
            TransferState.IN_PROGRESS -> {
                val pct = if (t.size > 0u) (t.bytesTransferred.toDouble() / t.size.toDouble() * 100).toInt() else 0
                b.setContentTitle((if (incoming) "Receiving " else "Sending ") + t.name)
                    .setContentText("$pct% · ${formatBytes(speed.toLong())}/s")
                    .setProgress(100, pct, false)
                    .setOngoing(true)
                    .addAction(0, "Cancel", action(ctx, ActionReceiver.CANCEL_FILE, t.id, id + 3))
            }
            TransferState.COMPLETED -> {
                if (!incoming) { cancel(ctx, id); return }
                b.setContentTitle("Received ${t.name}")
                    .setContentText("Saved to Downloads/Orbit · tap to open")
                    .setAutoCancel(true)
                    .setContentIntent(action(ctx, ActionReceiver.OPEN_FILE, t.id, id + 4))
            }
            TransferState.FAILED, TransferState.CANCELLED, TransferState.REJECTED -> {
                b.setContentTitle("${t.name}: ${t.state.name.lowercase()}")
                    .setContentText(t.error ?: "")
                    .setAutoCancel(true)
            }
        }
        post(ctx, id, b.build())
    }

    // ---- find my phone ----

    fun findPhone(ctx: Context, from: String): Notification {
        val full = PendingIntent.getActivity(
            ctx, 31, Intent(ctx, FindPhoneActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(ctx, CH_FIND)
            .setSmallIcon(R.drawable.ic_stat_orbit)
            .setColor(Color.RED)
            .setContentTitle("$from is looking for this phone")
            .setContentText("Tap Stop to silence")
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setFullScreenIntent(full, true)
            .setContentIntent(full)
            .addAction(0, "Stop", action(ctx, ActionReceiver.STOP_RING, null, 32))
            .build()
    }

    fun postFind(ctx: Context, from: String) = post(ctx, FIND_ID, findPhone(ctx, from))
    fun cancelFind(ctx: Context) = cancel(ctx, FIND_ID)
}
