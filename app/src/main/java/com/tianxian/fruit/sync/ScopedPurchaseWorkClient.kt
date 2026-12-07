package com.tianxian.fruit.sync

import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

/**
 * External-purchaser task endpoint. All business writes remain on the
 * origin book's V72/V73 atomic server flows, NOT on its local AppDatabase.
 *
 * This client never grants host-book membership and never alters settlement.
 * V78 work-items are a server-authorized, finite projection of safe fields.
 */
internal class ScopedPurchaseWorkClient(session: CloudSession) {
    private val api = ScopedPurchaseInvitationClient(session)

    internal data class WorkItem(
        val syncId: String,
        val fruitName: String,
        val quantity: String,
        val unit: String,
        val status: String,
        val itemVersion: Long,
        val planVersion: Long,
        val collaborationVersion: Long,
        val claimRevision: Long,
        val claimed: Boolean,
        val isMine: Boolean,
        val canClaim: Boolean,
        val canRelease: Boolean,
        val canComplete: Boolean
    )

    internal data class WorkState(
        val sessionId: String,
        val ownerGrantedClaim: Boolean,
        val ownerGrantedCompletion: Boolean,
        val items: List<WorkItem>
    )

    internal data class GrantState(
        val revision: Long,
        val status: String,
        val claimGranted: Boolean,
        val completionGranted: Boolean
    )

    internal data class CompleteRequest(
        val sessionId: String,
        val itemSyncId: String,
        val itemVersion: Long,
        val planVersion: Long,
        val collaborationVersion: Long,
        val claimRevision: Long,
        val operationId: String,
        val deviceId: String,
        val actualQuantity: String,
        val unitPrice: String,
        val actualAmount: String,
        val unitWeightJin: String
    ) {
        fun toJson() = JSONObject().apply {
            put("item_sync_id", itemSyncId)
            put("expected_item_version", itemVersion)
            put("expected_plan_version", planVersion)
            put("expected_collaboration_version", collaborationVersion)
            put("expected_claim_revision", claimRevision)
            put("operation_id", operationId)
            put("device_id", deviceId)
            put("actual_quantity", actualQuantity)
            put("unit_price", unitPrice)
            put("actual_amount", actualAmount)
            put("unit_weight_jin", unitWeightJin)
        }

        companion object {
            fun fromJson(sessionId: String, j: JSONObject) = CompleteRequest(
                sessionId = sessionId,
                itemSyncId = j.getString("item_sync_id"),
                itemVersion = j.getLong("expected_item_version"),
                planVersion = j.getLong("expected_plan_version"),
                collaborationVersion = j.getLong("expected_collaboration_version"),
                claimRevision = j.getLong("expected_claim_revision"),
                operationId = j.getString("operation_id"),
                deviceId = j.getString("device_id"),
                actualQuantity = j.getString("actual_quantity"),
                unitPrice = j.getString("unit_price"),
                actualAmount = j.getString("actual_amount"),
                unitWeightJin = j.getString("unit_weight_jin")
            )
        }
    }

    private fun uuid(value: String): String = UUID.fromString(value).toString()

    /** V72 and V78 gates must both be on. V73 remains optional. */
    fun capabilities(): Boolean {
        val flags = JSONObject(api.request("GET",
            "/api/v1/purchase-collab/task-actions-capabilities"))
        return flags.optInt("version", 0) >= 6 &&
            flags.optBoolean("task_actions_enabled", false) &&
            flags.optBoolean("claim_enabled", false)
    }

    fun load(sessionId: String): WorkState {
        val sid = uuid(sessionId)
        val j = JSONObject(api.request("GET",
            "/api/v1/purchase-collab/sessions/${sid}/work-items"))
        val list = j.optJSONArray("items") ?: JSONArray()
        val items = (0 until minOf(list.length(), 200)).mapNotNull { n ->
            val row = list.optJSONObject(n) ?: return@mapNotNull null
            val itemId = row.optString("item_sync_id")
            // Source IDs are opaque, never interpolated into endpoint paths.
            if (itemId.isEmpty() || itemId.length > 80) return@mapNotNull null
            WorkItem(
                syncId = itemId,
                fruitName = row.optString("fruit_name").take(160),
                quantity = row.opt("quantity")?.toString().orEmpty().take(30),
                unit = row.optString("unit").take(20),
                status = row.optString("status"),
                itemVersion = row.optLong("expected_item_version"),
                planVersion = row.optLong("expected_plan_version"),
                collaborationVersion = row.optLong("expected_collaboration_version"),
                claimRevision = row.optLong("claim_revision"),
                claimed = row.optBoolean("claimed"),
                isMine = row.optBoolean("is_mine"),
                canClaim = row.optBoolean("can_claim"),
                canRelease = row.optBoolean("can_release"),
                canComplete = row.optBoolean("can_complete")
            )
        }
        return WorkState(
            sessionId = sid,
            ownerGrantedClaim = j.optBoolean("can_claim"),
            ownerGrantedCompletion = j.optBoolean("can_complete"),
            items = items
        )
    }

    /** Same UUID on a retry, no duplicate claims on network ambiguity. */
    fun claim(sessionId: String, item: WorkItem, operationId: String): JSONObject =
        JSONObject(api.request("POST",
            "/api/v1/purchase-collab/sessions/${uuid(sessionId)}/claim",
            JSONObject().put("item_sync_id", item.syncId)
                .put("expected_item_version", item.itemVersion)
                .put("expected_claim_revision", item.claimRevision)
                .put("operation_id", uuid(operationId))
        ))

    fun release(sessionId: String, item: WorkItem, operationId: String): JSONObject =
        JSONObject(api.request("POST",
            "/api/v1/purchase-collab/sessions/${uuid(sessionId)}/release",
            JSONObject().put("item_sync_id", item.syncId)
                .put("expected_claim_revision", item.claimRevision)
                .put("operation_id", uuid(operationId))
        ))

    fun completionEnabled(): Boolean {
        val flags = JSONObject(api.request(
            "GET", "/api/v1/purchase-collab/complete-capabilities"))
        return flags.optInt("version", 0) >= 3 &&
            flags.optBoolean("complete_enabled", false) &&
            flags.optBoolean("atomic", false) &&
            flags.optBoolean("idempotency", false) &&
            flags.optBoolean("supports_operation_read", false)
    }

    /**
     * Never change the operation ID or body between ambiguous retries.
     * The server performs the final item/revision/claim/settlement checks.
     */
    fun complete(body: CompleteRequest): JSONObject = JSONObject(api.request(
        "POST", "/api/v1/purchase-collab/sessions/${uuid(body.sessionId)}/complete",
        body.toJson()
    ))

    /** Confirmed receipt is stronger than a client-side success message. */
    fun confirmedCompletion(body: CompleteRequest): JSONObject? = try {
        val result = JSONObject(api.request(
            "GET", "/api/v1/purchase-collab/sessions/${uuid(body.sessionId)}/complete-operations/${uuid(body.operationId)}"
        ))
        if (result.optBoolean("official_purchase_created", false)) result else null
    } catch (error: CloudApiException) {
        if (error.statusCode == 404) null else throw error
    }

    fun grantState(invitationId: String): GrantState {
        val result = JSONObject(api.request("GET",
            "/api/v1/purchase-collab/invitations/${uuid(invitationId)}/grant-state"))
        return GrantState(
            revision = result.optLong("revision"),
            status = result.optString("status"),
            claimGranted = result.optBoolean("claim_granted"),
            completionGranted = result.optBoolean("completion_granted")
        )
    }

    fun authorizeClaim(invitationId: String, revision: Long) {
        api.request("POST",
            "/api/v1/purchase-collab/invitations/${uuid(invitationId)}/enable-claim",
            JSONObject().put("expected_revision", revision))
    }

    fun authorizeCompletion(invitationId: String, revision: Long) {
        api.request("POST",
            "/api/v1/purchase-collab/invitations/${uuid(invitationId)}/enable-completion",
            JSONObject().put("expected_revision", revision))
    }
}
