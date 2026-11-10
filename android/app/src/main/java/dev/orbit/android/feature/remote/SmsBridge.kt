package dev.orbit.android.feature.remote

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.util.Base64
import android.util.Log
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream

/** SMS conversations / messages / sending and the contacts list (sideload builds; Play restricts SMS). */
internal object SmsBridge {
    private fun has(ctx: Context, p: String) = RemotePermissions.granted(ctx, p)

    private val nameCache = HashMap<String, String?>()

    fun contactName(ctx: Context, number: String?): String? {
        if (number.isNullOrBlank() || !has(ctx, Manifest.permission.READ_CONTACTS)) return null
        synchronized(nameCache) { if (nameCache.containsKey(number)) return nameCache[number] }
        val name = runCatching {
            val uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number))
            ctx.contentResolver.query(uri, arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        synchronized(nameCache) { if (nameCache.size > 500) nameCache.clear(); nameCache[number] = name }
        return name
    }

    fun conversations(ctx: Context, deviceId: String) {
        val list = JSONArray()
        val body = JSONObject().put("conversations", list)
        if (!has(ctx, Manifest.permission.READ_SMS)) {
            body.put("error", "SMS permission not granted on the phone")
            OrbitRepository.send(deviceId, "sms.conversations", body.toString(), quiet = true)
            return
        }
        data class Conv(val threadId: Long, val address: String, val snippet: String, val time: Long, var unread: Int, val read: Boolean)
        val convs = LinkedHashMap<Long, Conv>()
        runCatching {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms.THREAD_ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.READ, Telephony.Sms.TYPE),
                null, null, "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                var rows = 0
                while (c.moveToNext() && rows < 4000 && convs.size < 200) {
                    rows++
                    val tid = c.getLong(0)
                    val read = c.getInt(4) != 0
                    val inbox = c.getInt(5) == Telephony.Sms.MESSAGE_TYPE_INBOX
                    val existing = convs[tid]
                    if (existing == null) {
                        convs[tid] = Conv(tid, c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getLong(3), if (!read && inbox) 1 else 0, read || !inbox)
                    } else if (!read && inbox) existing.unread++
                }
            }
        }.onFailure { Log.w(TAG, "sms conversations failed", it); body.put("error", it.message ?: "query failed") }
        convs.values.forEach { cv ->
            list.put(JSONObject().apply {
                put("threadId", cv.threadId.toString())
                put("address", cv.address)
                contactName(ctx, cv.address)?.let { put("contact", it) }
                put("snippet", cv.snippet.take(200))
                put("time", cv.time)
                put("unread", cv.unread)
                put("read", cv.read)
            })
        }
        OrbitRepository.send(deviceId, "sms.conversations", body.toString(), quiet = true)
    }

    fun messages(ctx: Context, deviceId: String, threadId: String, limit: Int) {
        val msgs = JSONArray()
        val body = JSONObject().put("threadId", threadId).put("messages", msgs)
        if (!has(ctx, Manifest.permission.READ_SMS)) {
            body.put("error", "SMS permission not granted on the phone")
            OrbitRepository.send(deviceId, "sms.messages", body.toString(), quiet = true)
            return
        }
        val rows = ArrayList<JSONObject>()
        runCatching {
            ctx.contentResolver.query(
                Telephony.Sms.CONTENT_URI,
                arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE, Telephony.Sms.TYPE),
                "${Telephony.Sms.THREAD_ID} = ?", arrayOf(threadId), "${Telephony.Sms.DATE} DESC",
            )?.use { c ->
                val max = limit.coerceIn(1, 500)
                while (c.moveToNext() && rows.size < max) {
                    rows += JSONObject().apply {
                        put("id", c.getLong(0).toString())
                        put("address", c.getString(1).orEmpty())
                        put("body", c.getString(2).orEmpty())
                        put("time", c.getLong(3))
                        put("outgoing", c.getInt(4) != Telephony.Sms.MESSAGE_TYPE_INBOX)
                    }
                }
            }
        }.onFailure { Log.w(TAG, "sms messages failed", it); body.put("error", it.message ?: "query failed") }
        rows.asReversed().forEach { msgs.put(it) }
        OrbitRepository.send(deviceId, "sms.messages", body.toString(), quiet = true)
    }

    fun send(ctx: Context, deviceId: String, address: String, text: String) {
        val reply = JSONObject().put("address", address)
        if (!has(ctx, Manifest.permission.SEND_SMS)) {
            reply.put("ok", false).put("error", "SEND_SMS permission not granted on the phone")
        } else if (address.isBlank() || text.isEmpty()) {
            reply.put("ok", false).put("error", "address and text are required")
        } else {
            runCatching {
                val sm: SmsManager = if (Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java)
                else @Suppress("DEPRECATION") SmsManager.getDefault()
                val parts = sm.divideMessage(text)
                if (parts.size > 1) sm.sendMultipartTextMessage(address, null, parts, null, null)
                else sm.sendTextMessage(address, null, text, null as PendingIntent?, null)
            }.onSuccess { reply.put("ok", true); Log.i(TAG, "sms sent") }
                .onFailure { reply.put("ok", false).put("error", it.message ?: "send failed"); Log.w(TAG, "sms send failed", it) }
        }
        OrbitRepository.send(deviceId, "sms.sent", reply.toString(), quiet = true)
    }

    fun contacts(ctx: Context, deviceId: String) {
        val arr = JSONArray()
        val body = JSONObject().put("contacts", arr)
        if (!has(ctx, Manifest.permission.READ_CONTACTS)) {
            body.put("error", "Contacts permission not granted on the phone")
            OrbitRepository.send(deviceId, "contacts", body.toString(), quiet = true)
            return
        }
        data class C(val name: String, val numbers: LinkedHashSet<String>, val photo: String?)
        val byId = LinkedHashMap<Long, C>()
        runCatching {
            ctx.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                    ContactsContract.CommonDataKinds.Phone.PHOTO_THUMBNAIL_URI,
                ),
                null, null, "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC",
            )?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val num = c.getString(2) ?: continue
                    val existing = byId[id]
                    if (existing != null) { existing.numbers += num; continue }
                    if (byId.size >= 500) continue
                    byId[id] = C(c.getString(1) ?: num, linkedSetOf(num), c.getString(3))
                }
            }
        }.onFailure { Log.w(TAG, "contacts query failed", it); body.put("error", it.message ?: "query failed") }
        var photoBudget = 600_000 // keep the packet well under the ~1 MiB limit
        byId.values.forEach { ct ->
            val o = JSONObject().put("name", ct.name).put("numbers", JSONArray(ct.numbers.toList()))
            if (ct.photo != null && photoBudget > 0) {
                photo(ctx, ct.photo)?.let { if (it.length < photoBudget) { o.put("photo", it); photoBudget -= it.length } }
            }
            arr.put(o)
        }
        OrbitRepository.send(deviceId, "contacts", body.toString(), quiet = true)
    }

    private fun photo(ctx: Context, uri: String): String? = runCatching {
        val bmp = ctx.contentResolver.openInputStream(Uri.parse(uri))?.use { BitmapFactory.decodeStream(it) } ?: return null
        val s = minOf(1f, 96f / maxOf(bmp.width, bmp.height))
        val scaled = if (s < 1f) Bitmap.createScaledBitmap(bmp, (bmp.width * s).toInt().coerceAtLeast(1), (bmp.height * s).toInt().coerceAtLeast(1), true) else bmp
        val out = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 75, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }.getOrNull()
}

/** SMS_RECEIVED → `sms.received` to every connected paired device. */
class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        OrbitRepository.init(context)
        if (!OrbitRepository.cfg.smsSync) return
        val parts = runCatching { Telephony.Sms.Intents.getMessagesFromIntent(intent) }.getOrNull() ?: return
        parts.filterNotNull().groupBy { it.displayOriginatingAddress ?: it.originatingAddress ?: "" }.forEach { (address, msgs) ->
            val text = msgs.joinToString("") { it.displayMessageBody ?: it.messageBody ?: "" }
            val time = msgs.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
            val threadId = runCatching { Telephony.Threads.getOrCreateThreadId(context, address) }.getOrNull()
            val msg = JSONObject().apply {
                put("id", "rx-$time")
                put("address", address)
                SmsBridge.contactName(context, address)?.let { put("contact", it) }
                put("body", text)
                put("time", time)
                put("outgoing", false)
            }
            val body = JSONObject().put("threadId", threadId?.toString() ?: "").put("message", msg)
            val n = OrbitRepository.broadcast("sms.received", body.toString())
            Log.i(TAG, "sms.received forwarded to $n device(s)")
        }
    }
}
