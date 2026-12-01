package dev.orbit.desktop.model

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject

/** Packet body helpers (bodies are always JSON objects). */
object J {
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = false }

    fun parse(s: String): JsonObject = runCatching { json.parseToJsonElement(s.ifBlank { "{}" }).jsonObject }.getOrElse { JsonObject(emptyMap()) }

    fun el(v: Any?): JsonElement = when (v) {
        null -> JsonNull
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Map<*, *> -> JsonObject(v.entries.associate { it.key.toString() to el(it.value) })
        is Iterable<*> -> JsonArray(v.map { el(it) })
        is Array<*> -> JsonArray(v.map { el(it) })
        else -> JsonPrimitive(v.toString())
    }

    fun obj(vararg pairs: Pair<String, Any?>): JsonObject = JsonObject(pairs.filter { it.second != null }.associate { it.first to el(it.second) })
    fun obj(map: Map<String, Any?>): JsonObject = JsonObject(map.filterValues { it != null }.mapValues { el(it.value) })
}

fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it.isString || it.contentOrNull != null }?.contentOrNull
fun JsonObject.num(k: String): Double? = (this[k] as? JsonPrimitive)?.doubleOrNull
fun JsonObject.bool(k: String): Boolean? = (this[k] as? JsonPrimitive)?.booleanOrNull
fun JsonObject.arr(k: String): List<JsonElement> = (this[k] as? JsonArray) ?: emptyList()
fun JsonObject.objs(k: String): List<JsonObject> = arr(k).mapNotNull { it as? JsonObject }
fun JsonObject.strs(k: String): List<String> = arr(k).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
fun JsonObject.obj(k: String): JsonObject? = this[k] as? JsonObject
