package dev.orbit.android.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationManagerCompat
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.feature.FileStore
import dev.orbit.android.feature.Ringer

/** Notification action buttons. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        OrbitRepository.init(context)
        val repo = OrbitRepository
        val arg = intent.getStringExtra(EXTRA_ARG)
        when (intent.action) {
            ACCEPT_PAIR -> arg?.let { id -> repo.call("Accept pairing") { it.acceptPairing(id) }; Notifier.cancelPair(context, id) }
            REJECT_PAIR -> arg?.let { id -> repo.call("Reject pairing") { it.rejectPairing(id) }; Notifier.cancelPair(context, id); repo.pairRequest.value = null }
            ACCEPT_FILE -> arg?.let { id -> repo.call("Accept file") { it.acceptTransfer(id) } }
            REJECT_FILE -> arg?.let { id -> repo.call("Reject file") { it.rejectTransfer(id) } }
            CANCEL_FILE -> arg?.let { id -> repo.call("Cancel") { it.cancelTransfer(id) } }
            OPEN_FILE -> arg?.let { id -> FileStore.open(context, id) }
            STOP_RING -> Ringer.stop(context)
            RING_MAC -> arg?.let { id -> if (repo.call("Ring") { it.findMyPhone(id) } != null) repo.touch(id) }
        }
        if (intent.action in setOf(ACCEPT_FILE, REJECT_FILE)) {
            arg?.let { NotificationManagerCompat.from(context).cancel(2000 + (it.hashCode() and 0x7ff)) }
        }
    }

    companion object {
        const val EXTRA_ARG = "arg"
        const val ACCEPT_PAIR = "dev.orbit.android.ACCEPT_PAIR"
        const val REJECT_PAIR = "dev.orbit.android.REJECT_PAIR"
        const val ACCEPT_FILE = "dev.orbit.android.ACCEPT_FILE"
        const val REJECT_FILE = "dev.orbit.android.REJECT_FILE"
        const val CANCEL_FILE = "dev.orbit.android.CANCEL_FILE"
        const val OPEN_FILE = "dev.orbit.android.OPEN_FILE"
        const val STOP_RING = "dev.orbit.android.STOP_RING"
        const val RING_MAC = "dev.orbit.android.RING_MAC"
    }
}
