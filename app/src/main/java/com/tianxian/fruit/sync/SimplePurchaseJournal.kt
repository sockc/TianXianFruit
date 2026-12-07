package com.tianxian.fruit.sync

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest

/** Durable but small: one unconfirmed purchase per invited session. */
internal class SimplePurchaseJournal(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "simple_shared_purchase_pending_v79", Context.MODE_PRIVATE
    )
    private fun key(session: CloudSession, sessionId: String): String {
        val raw = "${session.baseUrl.trimEnd('/')}|${session.username.lowercase()}|$sessionId"
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    fun pending(session: CloudSession, sessionId: String):
        SimpleSharedPurchaseClient.Completion? {
        val raw = prefs.getString(key(session, sessionId), null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            if (root.getString("username") != session.username ||
                root.getString("base_url") != session.baseUrl.trimEnd('/') ||
                root.getString("session_id") != sessionId) return null
            SimpleSharedPurchaseClient.Completion.fromJson(
                sessionId, root.getJSONObject("body")
            )
        }.getOrNull()
    }

    @Synchronized
    fun save(session: CloudSession, body: SimpleSharedPurchaseClient.Completion): Boolean {
        val key = key(session, body.sessionId)
        if (prefs.contains(key)) return pending(session, body.sessionId) == body
        val data = JSONObject()
            .put("username", session.username)
            .put("base_url", session.baseUrl.trimEnd('/'))
            .put("session_id", body.sessionId)
            .put("body", body.journalJson()).toString()
        // commit() must finish before displaying "本机已保存".
        return prefs.edit().putString(key, data).commit()
    }

    fun forCurrentAccount(session: CloudSession): List<SimpleSharedPurchaseClient.Completion> {
        val list = mutableListOf<SimpleSharedPurchaseClient.Completion>()
        for (raw in prefs.all.values) {
            if (raw !is String) continue
            runCatching {
                val root = JSONObject(raw)
                if (root.optString("username") == session.username &&
                    root.optString("base_url") == session.baseUrl.trimEnd('/')
                ) {
                    val sid = root.getString("session_id")
                    pending(session, sid)?.let(list::add)
                }
            }
            if (list.size >= 20) break
        }
        return list
    }

    fun failure(session: CloudSession, body: SimpleSharedPurchaseClient.Completion): String =
        prefs.getString("error:${key(session, body.sessionId)}:${body.operationId}", "").orEmpty()

    @Synchronized
    fun rememberFailure(session: CloudSession, body: SimpleSharedPurchaseClient.Completion, message: String) {
        if (pending(session, body.sessionId) == body) {
            prefs.edit().putString("error:${key(session, body.sessionId)}:${body.operationId}",
                message.take(160)).commit()
        }
    }

    @Synchronized
    fun clearWithReceipt(
        session: CloudSession, body: SimpleSharedPurchaseClient.Completion,
        receipt: JSONObject
    ): Boolean {
        if (!receipt.optBoolean("official_purchase_created", false) ||
            receipt.optString("session_id") != body.sessionId ||
            receipt.optString("item_sync_id") != body.itemSyncId ||
            receipt.optString("order_sync_id") != "collab-v73-order-${body.operationId}"
        ) return false
        if (body.invitationId != null &&
            (receipt.optString("invitation_id_v82") != body.invitationId ||
                receipt.optString("source_book_id") != body.sourceBookId)) return false
        if (pending(session, body.sessionId) != body) return false
        return prefs.edit().remove(key(session, body.sessionId))
            .remove("error:${key(session, body.sessionId)}:${body.operationId}").commit()
    }
}
