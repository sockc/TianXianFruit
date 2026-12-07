package com.tianxian.fruit.sync

import android.content.Context
import org.json.JSONObject
import java.security.MessageDigest

/** One durable operation per source item. V79 journal entries remain readable. */
internal class SimplePurchaseJournal(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(
        "simple_shared_purchase_pending_v79", Context.MODE_PRIVATE
    )
    private fun key(session: CloudSession, identity: String): String {
        val raw = "${session.baseUrl.trimEnd('/')}|${session.username.lowercase()}|$identity"
        return MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }
    private data class Entry(
        val key: String,
        val body: SimpleSharedPurchaseClient.Completion,
        val root: JSONObject
    ) {
        // Old journal entries may already have reached the server.
        val prepared: Boolean get() = root.optBoolean("first_send_prepared", true)
    }

    private fun entries(session: CloudSession): List<Entry> =
        prefs.all.mapNotNull { (storageKey, value) ->
            if (storageKey.startsWith("error:") || value !is String) return@mapNotNull null
            runCatching {
                val root = JSONObject(value)
                if (root.getString("username") != session.username ||
                    root.getString("base_url") != session.baseUrl.trimEnd('/')) return@runCatching null
                val sid = root.getString("session_id")
                val body = SimpleSharedPurchaseClient.Completion.fromJson(sid, root.getJSONObject("body"))
                Entry(storageKey, body, root)
            }.getOrNull()
        }.sortedWith(compareBy<Entry> { it.root.optLong("queued_at", 0L) }
            .thenBy { it.body.operationId })

    private fun sameItem(a: SimpleSharedPurchaseClient.Completion, b: SimpleSharedPurchaseClient.Completion): Boolean =
        a.itemSyncId == b.itemSyncId &&
            if (a.sourceBookId != null && b.sourceBookId != null) a.sourceBookId == b.sourceBookId
            else a.sessionId == b.sessionId

    // Legacy standalone UI continues to expose its existing session-level warning.
    fun pending(session: CloudSession, sessionId: String): SimpleSharedPurchaseClient.Completion? =
        entries(session).firstOrNull { it.body.sessionId == sessionId }?.body

    fun pendingForRow(session: CloudSession, row: SimpleSharedPurchaseClient.DailyRow): Boolean =
        entries(session).any {
            it.body.itemSyncId == row.item.syncId &&
                (it.body.sourceBookId?.let { id -> id == row.sourceBookId }
                    ?: (it.body.sessionId == row.sessionId))
        }

    fun operationPending(session: CloudSession, operationId: String): Boolean =
        entries(session).any { it.body.operationId == operationId }

    fun save(session: CloudSession, body: SimpleSharedPurchaseClient.Completion): Boolean = synchronized(lock) {
        val existing = entries(session)
        val duplicate = existing.firstOrNull { sameItem(it.body, body) }
        if (duplicate != null) return@synchronized duplicate.body == body
        if (body.purchaseDate == null && existing.any { it.body.sessionId == body.sessionId }) return@synchronized false
        val storageKey = key(session, "v410:${body.sourceBookId ?: body.sessionId}:${body.itemSyncId}")
        if (prefs.contains(storageKey)) return@synchronized false
        val data = JSONObject()
            .put("username", session.username)
            .put("base_url", session.baseUrl.trimEnd('/'))
            .put("session_id", body.sessionId)
            .put("queued_at", System.currentTimeMillis())
            .put("first_send_prepared", body.purchaseDate == null)
            .put("body", body.journalJson()).toString()
        // Durable save before any UI success or network dispatch.
        prefs.edit().putString(storageKey, data).commit()
    }

    fun forCurrentAccount(session: CloudSession): List<SimpleSharedPurchaseClient.Completion> =
        entries(session).map { it.body }

    fun requiresPreparation(session: CloudSession, body: SimpleSharedPurchaseClient.Completion): Boolean =
        entries(session).any { it.body == body && !it.prepared }

    // Mark prepared BEFORE dispatch; after this write no retry may change the body.
    fun prepareDispatch(session: CloudSession, original: SimpleSharedPurchaseClient.Completion,
                        prepared: SimpleSharedPurchaseClient.Completion): Boolean = synchronized(lock) {
        val entry = entries(session).firstOrNull { it.body == original } ?: return@synchronized false
        if (entry.prepared) return@synchronized original == prepared
        if (original.copy(planVersion = prepared.planVersion) != prepared) return@synchronized false
        entry.root.put("body", prepared.journalJson()).put("first_send_prepared", true)
        prefs.edit().putString(entry.key, entry.root.toString()).commit()
    }

    private fun errorKey(entry: Entry): String = "error:${entry.key}:${entry.body.operationId}"

    fun failure(session: CloudSession, body: SimpleSharedPurchaseClient.Completion): String =
        entries(session).firstOrNull { it.body == body }?.let { prefs.getString(errorKey(it), "").orEmpty() }.orEmpty()

    fun rememberFailure(session: CloudSession, body: SimpleSharedPurchaseClient.Completion, message: String) {
        synchronized(lock) {
            val entry = entries(session).firstOrNull { it.body == body } ?: return
            prefs.edit().putString(errorKey(entry), message.take(160)).commit()
        }
    }

    fun clearWithReceipt(session: CloudSession, body: SimpleSharedPurchaseClient.Completion,
                         receipt: JSONObject): Boolean = synchronized(lock) {
        if (!receipt.optBoolean("official_purchase_created", false) ||
            receipt.optString("session_id") != body.sessionId ||
            receipt.optString("item_sync_id") != body.itemSyncId ||
            receipt.optString("order_sync_id") != "collab-v73-order-${body.operationId}"
        ) return@synchronized false
        if (body.invitationId != null &&
            (receipt.optString("invitation_id_v82") != body.invitationId ||
                receipt.optString("source_book_id") != body.sourceBookId)) return@synchronized false
        val entry = entries(session).firstOrNull { it.body == body } ?: return@synchronized false
        prefs.edit().remove(entry.key).remove(errorKey(entry)).commit()
    }

    companion object {
        private val lock = Any()
    }
}
