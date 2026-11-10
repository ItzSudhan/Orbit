package dev.orbit.android.feature

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.telephony.TelephonyManager
import android.util.Log
import androidx.core.content.ContextCompat
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONObject

/**
 * PHONE_STATE → `telephony` packets: ringing / talking / ended / missed.
 * The number needs READ_CALL_LOG (API 29+); contact names need READ_CONTACTS.
 */
class CallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        OrbitRepository.init(context)
        if (!OrbitRepository.cfg.telephony) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelephonyManager.EXTRA_INCOMING_NUMBER)
        if (number != null) lastNumber = number
        val event = when (state) {
            TelephonyManager.EXTRA_STATE_RINGING -> { wasRinging = true; answered = false; "ringing" }
            TelephonyManager.EXTRA_STATE_OFFHOOK -> { if (wasRinging) answered = true; "talking" }
            TelephonyManager.EXTRA_STATE_IDLE -> {
                val e = if (wasRinging && !answered) "missed" else "ended"
                wasRinging = false; answered = false; e
            }
            else -> return
        }
        // The broadcast arrives twice on API 29+ (without and with the number): send once per state,
        // and again only if the number became known.
        val key = event + "|" + (number ?: "")
        if (event == lastEvent && (number == null || key == lastKey)) return
        lastEvent = event
        lastKey = key
        val num = lastNumber ?: ""
        val body = JSONObject().put("event", event).put("number", num)
        lookup(context, num)?.let { body.put("contact", it) }
        Log.i(TAG, "telephony $event ${if (num.isEmpty()) "(no number)" else "(number)"}")
        OrbitRepository.broadcast("telephony", body.toString())
        if (event == "missed" || event == "ended") lastNumber = null
    }

    private fun lookup(ctx: Context, number: String): String? {
        if (number.isEmpty()) return null
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        return runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
    }

    companion object {
        @Volatile private var wasRinging = false
        @Volatile private var answered = false
        @Volatile private var lastNumber: String? = null
        @Volatile private var lastEvent: String? = null
        @Volatile private var lastKey: String? = null
    }
}
