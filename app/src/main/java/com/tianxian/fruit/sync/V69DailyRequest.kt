package com.tianxian.fruit.sync

import java.security.MessageDigest
import java.util.UUID

/** Canonical JSON for the fixed DailyCommit envelope only. No Double IDs. */
data class V69DailyRequest(val scope: Scope, val operationId: String, val date: String,
                          val cursor: Long, val digest: String, val sourceHash: String) {
    data class Scope(val server: String, val account: String, val book: String, val device: String) {
        val key: String get() = "v69-daily-" + hash(listOf(server,account,book,device).joinToString("") { quote(it) })
        fun valid(): Boolean = server.isNotBlank() && account.length in 1..64 && V69ReadOnlyPolicy.validBook(book) &&
            book == book.lowercase() && device.length in 8..64
    }
    fun valid(): Boolean = scope.valid() && V69ReadOnlyPolicy.validBook(operationId) &&
        operationId == operationId.lowercase() && V69ReadOnlyPolicy.validDay(date) &&
        cursor >= 0 && V69ReadOnlyPolicy.hash(digest) && V69ReadOnlyPolicy.hash(sourceHash)
    val body: String get() {
        check(valid())
        // Sorted field names, compact UTF-8, same as the Python endpoint.
        return listOf(
            "account" to quote(scope.account), "book_id" to quote(scope.book),
            "date" to quote(date), "device_id" to quote(scope.device),
            "expected_cursor" to cursor.toString(), "expected_schedule_digest" to quote(digest),
            "expected_source_hash" to quote(sourceHash), "operation_id" to quote(operationId),
            "protocol_version" to "1"
        ).joinToString(",", "{", "}") { quote(it.first) + ":" + it.second }
    }
    val requestHash: String get() = hash("{\"body\":" + body + ",\"feature\":\"daily_v69\"}")
    companion object {
        fun create(scope: Scope, date: String, cursor: Long, digest: String, sourceHash: String) =
            V69DailyRequest(scope, UUID.randomUUID().toString(), date, cursor, digest, sourceHash).also { check(it.valid()) }
        fun hash(value: String): String = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        fun quote(value: String): String = buildString {
            append('"')
            for (c in value) {
                when (c) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000c' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (c.code < 32) append("\\u%04x".format(c.code)) else append(c)
                }
            }
            append('"')
        }
    }
}
