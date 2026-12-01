package dev.orbit.android.feature.remote

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import dev.orbit.android.R
import dev.orbit.android.data.TAG

/** Notification channel + "start an activity now, or via a full-screen notification" helper. */
internal object RemoteNotify {
    const val CHANNEL = "remote"
    const val ID_CONSENT = 7101
    const val ID_CAMERA = 7102
    const val ID_CAPTURE = 7103
    const val ID_INFO = 7104

    fun ensure(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Remote control", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Requests from your computer that need you (screen sharing consent, camera)"
            })
        }
    }

    fun appForeground(): Boolean = runCatching {
        ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
    }.getOrDefault(false)

    private fun canPost(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun post(ctx: Context, id: Int, b: NotificationCompat.Builder) {
        ensure(ctx)
        if (!canPost(ctx)) return
        runCatching { NotificationManagerCompat.from(ctx).notify(id, b.build()) }
    }

    fun cancel(ctx: Context, id: Int) = NotificationManagerCompat.from(ctx).cancel(id)

    fun builder(ctx: Context, title: String, text: String) = NotificationCompat.Builder(ctx, CHANNEL)
        .setSmallIcon(R.drawable.ic_stat_orbit)
        .setColor(0xFF6E7BF2.toInt())
        .setContentTitle(title)
        .setContentText(text)
        .setAutoCancel(true)

    /** Starts [intent] directly when the app is in front, else posts a full-screen / heads-up notification. */
    fun launchOrNotify(ctx: Context, intent: Intent, id: Int, title: String, text: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (appForeground()) {
            val ok = runCatching { ctx.startActivity(intent) }.onFailure { Log.w(TAG, "direct start failed: ${it.message}") }.isSuccess
            if (ok) return
        }
        val pi = PendingIntent.getActivity(ctx, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        post(ctx, id, builder(ctx, title, text)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setFullScreenIntent(pi, true)
            .setContentIntent(pi)
            .setTimeoutAfter(60_000))
    }

    fun info(ctx: Context, title: String, text: String) {
        post(ctx, ID_INFO, builder(ctx, title, text).setStyle(NotificationCompat.BigTextStyle().bigText(text)))
    }
}
