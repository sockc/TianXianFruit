package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject

/** Android-only wire conversion. Preserve JSON integer values; never round doubles. */
internal object DirectBusinessV115Json {
    private fun encode(v: Any?): Any = when(v) {
        null -> JSONObject.NULL
        is Map<*,*> -> JSONObject().apply { v.forEach { (key,value) -> put(key as String,encode(value)) } }
        is List<*> -> JSONArray().apply { v.forEach { put(encode(it)) } }
        is String, is Boolean, is Int, is Long -> v
        else -> error("Unsupported direct request value")
    }
    fun body(v: Map<String,Any?>): JSONObject = encode(v) as JSONObject
    private fun decode(v: Any?): Any? = when(v) {
        null, JSONObject.NULL -> null
        is JSONObject -> v.keys().asSequence().associateWith { decode(v.get(it)) }
        is JSONArray -> (0 until v.length()).map { decode(v.get(it)) }
        else -> v
    }
    fun response(v: JSONObject): Map<String,Any?> = v.keys().asSequence().associateWith { decode(v.get(it)) }
}
