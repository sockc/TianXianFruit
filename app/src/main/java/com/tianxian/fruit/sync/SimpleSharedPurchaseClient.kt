package com.tianxian.fruit.sync

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * A single shared view over the host ledger's EXISTING purchase plan.
 * No extra task, claim, release or per-item permission lifecycle.
 * Every request uses the signed-in account's bearer token.
 */
internal class SimpleSharedPurchaseClient(private val session: CloudSession) {
    private val wire = ScopedPurchaseInvitationClient(session)
    private fun id(value: String) = UUID.fromString(value).toString()

    data class Sent(
        val id: String,
        val username: String,
        val status: String,
        val revision: Long,
        val buyerId: Long,
        val expiresAt: String
    )

    data class Item(
        val syncId: String,
        val name: String,
        val quantity: String,
        val unit: String,
        val remark: String,
        val buyerName: String,
        val status: String,
        val actualQuantity: String,
        val actualAmount: String,
        val completedBy: String,
        val mine: Boolean,
        val itemVersion: Long,
        val collaborationVersion: Long
    )

    data class Board(
        val sessionId: String,
        val purchaseDate: String,
        val planVersion: Long,
        val items: List<Item>
    )

    data class Completion(
        val sessionId: String,
        val itemSyncId: String,
        val itemVersion: Long,
        val planVersion: Long,
        val collaborationVersion: Long,
        val operationId: String,
        val deviceId: String,
        val quantity: String,
        val amount: String,
        val weight: String
    ) {
        fun toJson(): JSONObject = JSONObject()
            .put("item_sync_id", itemSyncId)
            .put("expected_item_version", itemVersion)
            .put("expected_plan_version", planVersion)
            .put("expected_collaboration_version", collaborationVersion)
            .put("operation_id", operationId)
            .put("device_id", deviceId)
            .put("actual_quantity", quantity)
            .put("actual_amount", amount)
            .put("unit_weight_jin", weight)

        companion object {
            fun fromJson(sessionId: String, json: JSONObject): Completion = Completion(
                sessionId,
                json.getString("item_sync_id"),
                json.getLong("expected_item_version"),
                json.getLong("expected_plan_version"),
                json.getLong("expected_collaboration_version"),
                json.getString("operation_id"),
                json.getString("device_id"),
                json.getString("actual_quantity"),
                json.getString("actual_amount"),
                json.optString("unit_weight_jin", "0")
            )
        }
    }

    /** False for an older production server; no UI or write fallback. */
    fun enabled(): Boolean {
        val caps = JSONObject(wire.request(
            "GET", "/api/v1/purchase-collab/simple/capabilities"
        ))
        return caps.optInt("version") >= 1 && caps.optBoolean("enabled", false) &&
            caps.optBoolean("uses_existing_purchase_plan", false) &&
            !caps.optBoolean("claim_required", true)
    }

    data class InviteAccount(val username: String, val displayName: String)

    /** V82 directory, authorized by ownership of the currently selected ledger. */
    fun inviteAccounts(bookId: String): List<InviteAccount> {
        val accounts = JSONObject(wire.request("GET",
            "/api/v1/purchase-collab/simple/accounts?host_book_id=${id(bookId)}"
        )).getJSONArray("accounts")
        return (0 until accounts.length()).mapNotNull { i ->
            val row = accounts.optJSONObject(i) ?: return@mapNotNull null
            val username = row.optString("username")
            if (username.isBlank() || username.length > 64 || username == session.username) null
            else InviteAccount(username, row.optString("display_name").take(100))
        }.distinctBy { it.username }
    }

    fun invite(bookId: String, date: String, username: String, buyerId: Long) {
        require(buyerId > 0L && username.trim().isNotBlank())
        wire.request("POST", "/api/v1/purchase-collab/simple/invite",
            JSONObject().put("host_book_id", id(bookId))
                .put("purchase_date", date)
                .put("username", username.trim())
                .put("buyer_id", buyerId)
        )
    }

    fun sent(bookId: String, date: String): List<Sent> {
        val json = JSONObject(wire.request("GET",
            "/api/v1/purchase-collab/simple/sent?host_book_id=${id(bookId)}&purchase_date=$date"
        ))
        val rows = json.optJSONArray("invitations") ?: return emptyList()
        return (0 until minOf(rows.length(), 50)).mapNotNull { i ->
            val row = rows.optJSONObject(i) ?: return@mapNotNull null
            runCatching {
                Sent(
                    id(row.getString("invitation_id")),
                    row.optString("recipient_username").take(64),
                    row.getString("status"),
                    row.getLong("revision"),
                    row.optLong("buyer_id"),
                    row.optString("expires_at")
                )
            }.getOrNull()
        }
    }

    fun revoke(invitation: Sent) {
        wire.request("POST",
            "/api/v1/purchase-collab/invitations/${id(invitation.id)}/revoke",
            JSONObject().put("expected_revision", invitation.revision))
    }

    fun board(sessionId: String): Board {
        val sid = id(sessionId)
        val json = JSONObject(wire.request(
            "GET", "/api/v1/purchase-collab/simple/board/$sid"
        ))
        val rows = json.optJSONArray("items") ?: JSONArray()
        val items = (0 until minOf(rows.length(), 200)).mapNotNull { n ->
            val row = rows.optJSONObject(n) ?: return@mapNotNull null
            val syncId = row.optString("item_sync_id")
            if (syncId.isBlank() || syncId.length > 80) return@mapNotNull null
            Item(
                syncId = syncId,
                name = row.optString("fruit_name").take(160),
                quantity = row.optString("quantity"),
                unit = row.optString("unit"),
                remark = row.optString("remark").take(1000),
                buyerName = row.optString("buyer_name").take(100),
                status = row.optString("status"),
                actualQuantity = row.optString("actual_quantity"),
                actualAmount = row.optString("actual_amount"),
                completedBy = row.optString("completed_by"),
                mine = row.optBoolean("mine"),
                itemVersion = row.optLong("expected_item_version"),
                collaborationVersion = row.optLong("expected_collaboration_version")
            )
        }
        return Board(sid, json.optString("purchase_date"),
            json.optLong("plan_version"), items.sortedWith(
                compareBy<Item> { it.status != "PENDING" }
                    .thenBy { !it.mine }.thenBy { it.name }
            )
        )
    }

    fun receipt(body: Completion): JSONObject? {
        return try {
            val json = JSONObject(wire.request("GET",
                "/api/v1/purchase-collab/simple/complete-operations/${id(body.sessionId)}/${id(body.operationId)}"
            ))
            if (json.optBoolean("official_purchase_created", false)) json else null
        } catch (error: CloudApiException) {
            if (error.statusCode == 404) null else throw error
        }
    }

    fun complete(body: Completion): JSONObject = JSONObject(wire.request(
        "POST", "/api/v1/purchase-collab/simple/complete/${id(body.sessionId)}",
        body.toJson()
    ))
}
