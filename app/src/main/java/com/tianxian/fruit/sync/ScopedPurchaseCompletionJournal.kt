package com.tianxian.fruit.sync

import android.content.Context
import org.json.JSONObject

/**
 * Durable, account-scoped journal for one unconfirmed formal external purchase
 * per session. No auth tokens, passwords or host-ledger SyncRecords are saved.
 *
 * SharedPreferences.commit() is intentional: the UI may show "本机已保存"
 * only AFTER a successful synchronous persistent write.
 *
 * Never drop a pending operation because of HTTP timeout, 403, 409, logout,
 * account switch or process restart. Clear only on a matching server receipt.
 */
internal class ScopedPurchaseCompletionJournal(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "scoped_purchase_complete_journal_v78", Context.MODE_PRIVATE
    )

    private fun key(session: CloudSession, sessionId: String): String {
        val source = session.baseUrl.trimEnd('/') + "|" +
            session.username.trim().lowercase() + "|" + sessionId
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(source.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun pending(session: CloudSession, sessionId: String):
        ScopedPurchaseWorkClient.CompleteRequest? {
        val raw = prefs.getString(key(session, sessionId), null) ?: return null
        return runCatching {
            val root = JSONObject(raw)
            if (root.getString("session_id") != sessionId ||
                root.getString("account") != session.username ||
                root.getString("base_url") != session.baseUrl.trimEnd('/')
            ) return null
            val body = ScopedPurchaseWorkClient.CompleteRequest.fromJson(
                sessionId, root.getJSONObject("request")
            )
            require(body.operationId.isNotBlank())
            body
        }.getOrNull()
    }

    /**
     * Enumerate this *currently authenticated* account only. Never sweep
     * another signed-in account's retained journal or load server credentials
     * from an old record.
     */
    fun pendingForAccount(session: CloudSession): List<ScopedPurchaseWorkClient.CompleteRequest> {
        val base = session.baseUrl.trimEnd('/')
        return prefs.all.values.asSequence().filterIsInstance<String>()
            .mapNotNull { raw ->
                runCatching {
                    val root = JSONObject(raw)
                    if (root.optString("account") != session.username ||
                        root.optString("base_url") != base) null
                    else {
                        val sid = root.getString("session_id")
                        val expectedKey = key(session, sid)
                        if (prefs.getString(expectedKey, null) != raw) null
                        else ScopedPurchaseWorkClient.CompleteRequest.fromJson(
                            sid, root.getJSONObject("request")
                        )
                    }
                }.getOrNull()
            }
            .take(20)
            .toList()
    }

    @Synchronized
    fun save(session: CloudSession, body: ScopedPurchaseWorkClient.CompleteRequest): Boolean {
        val id = key(session, body.sessionId)
        if (prefs.contains(id)) {
            // Existing record may be unreadable; never overwrite it.
            val existing = pending(session, body.sessionId) ?: return false
            return existing == body
        }
        val raw = JSONObject()
            .put("session_id", body.sessionId)
            .put("account", session.username)
            .put("base_url", session.baseUrl.trimEnd('/'))
            .put("request", body.toJson())
            .toString()
        return prefs.edit().putString(id, raw).commit()
    }

    @Synchronized
    fun clearConfirmed(session: CloudSession,
                       body: ScopedPurchaseWorkClient.CompleteRequest,
                       receipt: JSONObject): Boolean {
        if (!ScopedPurchaseReceiptPolicy.confirmed(
                created = receipt.optBoolean("official_purchase_created", false),
                receiptSessionId = receipt.optString("session_id"),
                receiptItemSyncId = receipt.optString("item_sync_id"),
                receiptOrderSyncId = receipt.optString("order_sync_id"),
                expectedSessionId = body.sessionId,
                expectedItemSyncId = body.itemSyncId,
                expectedOperationId = body.operationId
            )
        ) return false
        val current = pending(session, body.sessionId) ?: return false
        if (current != body) return false
        return prefs.edit().remove(key(session, body.sessionId)).commit()
    }
}
