package dev.orbit.desktop.features

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import dev.orbit.desktop.model.AppModel
import dev.orbit.desktop.model.Log
import dev.orbit.desktop.model.Section
import dev.orbit.desktop.model.Tint
import dev.orbit.desktop.model.bool
import dev.orbit.desktop.model.num
import dev.orbit.desktop.model.obj
import dev.orbit.desktop.model.objs
import dev.orbit.desktop.model.str
import dev.orbit.desktop.model.strs
import kotlinx.serialization.json.JsonObject
import java.util.Base64
import java.util.UUID

data class Conversation(val threadId: String, val address: String, val contact: String?, val snippet: String, val time: Long, val unread: Int)
data class Sms(val id: String, val address: String, val body: String, val time: Long, val outgoing: Boolean, val pending: Boolean = false, val failed: Boolean = false)
data class Contact(val name: String, val numbers: List<String>, val photo: ImageBitmap?)

/** SMS via the phone: conversations, threads, sending, live `sms.received`, contacts. */
class MessagesFeature(private val model: AppModel) {
    val conversations = mutableStateListOf<Conversation>()
    val threads = mutableStateMapOf<String, List<Sms>>()
    var selected by mutableStateOf<String?>(null)
    var loadingList by mutableStateOf(false)
    val contacts = mutableStateListOf<Contact>()
    private var byNumber = mapOf<String, Int>()
    private var requestedFor: String? = null

    companion object {
        fun normalize(n: String) = n.filter { it.isDigit() }.takeLast(9)
    }

    fun contactFor(address: String): Contact? {
        val k = normalize(address)
        if (k.isEmpty()) return null
        return byNumber[k]?.let { contacts.getOrNull(it) }
    }

    fun displayName(c: Conversation) = c.contact ?: contactFor(c.address)?.name ?: c.address
    val unreadTotal get() = conversations.sumOf { it.unread }

    fun load(deviceId: String, force: Boolean = false) {
        if (model.demo || (!force && requestedFor == deviceId)) return
        requestedFor = deviceId
        loadingList = true
        model.send(deviceId, "sms.conversations.request")
        model.send(deviceId, "contacts.request")
    }

    fun reset() { requestedFor = null }

    fun open(deviceId: String, threadId: String) {
        selected = threadId
        model.send(deviceId, "sms.messages.request", "threadId" to threadId, "limit" to 200)
        val i = conversations.indexOfFirst { it.threadId == threadId }
        if (i >= 0) conversations[i] = conversations[i].copy(unread = 0)
    }

    fun send(deviceId: String, address: String, text: String, threadId: String?) {
        val t = text.trim()
        if (t.isEmpty() || address.isEmpty()) return
        model.send(deviceId, "sms.send", "address" to address, "text" to t)
        val tid = threadId ?: conversations.firstOrNull { normalize(it.address) == normalize(address) }?.threadId ?: "new:$address"
        threads[tid] = (threads[tid] ?: emptyList()) + Sms(UUID.randomUUID().toString(), address, t, System.currentTimeMillis(), outgoing = true, pending = !model.demo)
        upsertConversation(tid, address, null, t, System.currentTimeMillis(), 0)
        selected = tid
        Log.info("sms.send → $address (${t.length} chars)")
    }

    fun handle(deviceId: String, type: String, b: JsonObject) {
        when (type) {
            "sms.conversations" -> {
                loadingList = false
                conversations.clear()
                conversations.addAll(
                    b.objs("conversations").map {
                        Conversation(
                            it.str("threadId") ?: UUID.randomUUID().toString(), it.str("address") ?: "", it.str("contact"),
                            it.str("snippet") ?: "", (it.num("time") ?: 0.0).toLong(),
                            it.num("unread")?.toInt() ?: if (it.bool("read") == false) 1 else 0,
                        )
                    }.sortedByDescending { it.time },
                )
                if (selected == null) conversations.firstOrNull()?.let { open(deviceId, it.threadId) }
            }
            "sms.messages" -> {
                val tid = b.str("threadId") ?: return
                val msgs = b.objs("messages").map(::parse).sortedBy { it.time }
                val pending = (threads[tid] ?: emptyList()).filter { p -> p.pending && msgs.none { it.outgoing && it.body == p.body } }
                threads[tid] = msgs + pending
            }
            "sms.received" -> {
                val m = b.obj("message") ?: return
                val tid = b.str("threadId") ?: m.str("address") ?: "?"
                val msg = parse(m)
                threads[tid]?.let { threads[tid] = it + msg }
                val name = m.str("contact") ?: contactFor(msg.address)?.name ?: msg.address
                val viewing = selected == tid && model.section == Section.Messages && model.windowVisible
                upsertConversation(tid, msg.address, m.str("contact"), msg.body, msg.time, if (viewing) 0 else 1)
                model.notifier.post(name, msg.body, Section.Messages)
                model.toast("messages", name, msg.body)
            }
            "sms.sent" -> {
                val ok = b.bool("ok") ?: false
                val addr = b.str("address") ?: ""
                for ((tid, list) in threads.toMap()) {
                    val i = list.indexOfLast { it.pending && normalize(it.address) == normalize(addr) }
                    if (i >= 0) threads[tid] = list.toMutableList().also { l -> l[i] = l[i].copy(pending = false, failed = !ok) }
                }
                if (!ok) model.toast("warning", "Message not sent", b.str("error") ?: addr, Tint.Danger)
            }
            "contacts" -> {
                contacts.clear()
                contacts.addAll(
                    b.objs("contacts").map { c ->
                        Contact(
                            c.str("name") ?: "?", c.strs("numbers"),
                            c.str("photo")?.let { p -> runCatching { org.jetbrains.skia.Image.makeFromEncoded(Base64.getDecoder().decode(p)).toComposeImageBitmap() }.getOrNull() },
                        )
                    },
                )
                val map = mutableMapOf<String, Int>()
                contacts.forEachIndexed { i, c -> c.numbers.forEach { map[normalize(it)] = i } }
                byNumber = map
            }
        }
    }

    private fun parse(m: JsonObject) = Sms(
        m.str("id") ?: UUID.randomUUID().toString(), m.str("address") ?: "", m.str("body") ?: "",
        (m.num("time") ?: 0.0).toLong(), m.bool("outgoing") ?: false,
    )

    fun upsertConversation(threadId: String, address: String, contact: String?, snippet: String, time: Long, unreadDelta: Int) {
        val i = conversations.indexOfFirst { it.threadId == threadId }
        if (i >= 0) {
            val c = conversations[i]
            conversations[i] = c.copy(snippet = snippet, time = time, unread = c.unread + unreadDelta, contact = contact ?: c.contact)
        } else {
            conversations.add(Conversation(threadId, address, contact, snippet, time, unreadDelta))
        }
        val sorted = conversations.sortedByDescending { it.time }
        conversations.clear()
        conversations.addAll(sorted)
    }
}
