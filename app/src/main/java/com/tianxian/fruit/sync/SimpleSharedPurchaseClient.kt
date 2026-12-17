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
        val expiresAt: String,
        val durationDays: Int = 1,
        val startsOn: String = "",
        val effective: Boolean? = null,
        val effectiveFrom: String? = null
    ) {
        fun effectiveOn(date: String): Boolean = status == "ACCEPTED" && effective != false &&
            (effectiveFrom == null || effectiveFrom <= date)
    }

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
        val collaborationVersion: Long,
        val estimatedAmount: String = ""
    )

    data class Board(
        val sessionId: String,
        val purchaseDate: String,
        val planVersion: Long,
        val items: List<Item>
    )

    data class DailyRow(
        val sourceBookId: String, val sourceBookName: String,
        val invitationId: String, val sessionId: String,
        val item: Item, val planVersion: Long,
        val orderSyncId: String = "", val canComplete: Boolean = false,
        val expiresAtMillis: Long = 0L,
        val grantRevision: Long? = null,
        val completedGrantRevision: Long? = null
    )

    fun acceptDay(invitation: ScopedPurchaseInvitationClient.Invitation, ownBookId: String?, inviterBuyerId: Long? = null) {
        val body = JSONObject().put("expected_revision", invitation.revision)
        if (ownBookId != null) body.put("recipient_book_id", id(ownBookId))
        if (ownBookId != null && inviterBuyerId != null && inviterBuyerId > 0L) body.put("inviter_buyer_id", inviterBuyerId)
        wire.request("POST", "/api/v1/purchase-collab/simple/accept-day/${id(invitation.invitationId)}", body)
        val observed = try {
            wire.listInvitations()
        } catch (e: Exception) {
            // The POST may already be committed. Do not send it again here.
            throw IllegalStateException("邀请已提交，但未能读取绑定结果，请刷新核对", e)
        }
        check(SharedPurchaseBindingPolicy.verifiedAcceptance(invitation, ownBookId?.let(::id), observed)) {
            "邀请已提交，但尚未核对到选定账本的绑定结果，请刷新共享管理"
        }
    }

    fun dayRaw(date: String, bookId: String?, period: Boolean = false): String {
        require(java.time.LocalDate.parse(date).toString() == date)
        val query = if (bookId == null) "" else "&current_book_id=${id(bookId)}"
        return wire.request("GET", "/api/v1/purchase-collab/simple/day?purchase_date=$date$query" +
            if (period) "&period=true" else "")
    }

    // Authenticated sources exist even before either side creates a purchase.
    data class DailySource(val sourceBookId: String, val sourceBookName: String, val invitationId: String)
    internal fun parseDailySources(raw: String, date: String): List<DailySource> {
        val data = JSONObject(raw)
        require(data.getString("purchase_date") == date)
        val sources = data.getJSONArray("sources")
        val result = mutableListOf<DailySource>()
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            val duration = source.optInt("duration_days", 1)
            if (duration > 1 && (duration !in SharedPurchasePeriodPolicy.choices || source.optLong("grant_revision") <= 0L)) continue
            val expiry = runCatching { java.time.OffsetDateTime.parse(source.getString("expires_at")).toInstant().toEpochMilli() }.getOrDefault(0L)
            if (expiry <= System.currentTimeMillis()) continue
            result.add(DailySource(id(source.getString("book_id")), source.optString("book_name").take(120),
                id(source.getString("invitation_id"))))
        }
        return result.distinctBy { it.sourceBookId }.sortedBy { it.sourceBookId }
    }

    internal fun parseDay(raw: String, date: String): List<DailyRow> {
        val data = JSONObject(raw)
        require(data.getString("purchase_date") == date)
        val sources = data.getJSONArray("sources")
        val result = mutableListOf<DailyRow>()
        for (i in 0 until sources.length()) {
            val source = sources.getJSONObject(i)
            val bid = id(source.getString("book_id"))
            val name = source.optString("book_name").take(120)
            val iid = id(source.getString("invitation_id"))
            val sid = id(source.getString("session_id"))
            val allowed = source.optBoolean("can_complete")
            val duration = source.optInt("duration_days", 1)
            val grantRevision = source.optLong("grant_revision").takeIf { duration > 1 && it > 0 }
            if (duration > 1 && (duration !in SharedPurchasePeriodPolicy.choices || grantRevision == null)) continue
            val expiry = runCatching { java.time.OffsetDateTime.parse(source.getString("expires_at")).toInstant().toEpochMilli() }.getOrDefault(0L)
            if (expiry <= System.currentTimeMillis()) continue
            for (status in listOf("PENDING", "COMPLETED")) {
                val rows = source.getJSONArray(if (status == "PENDING") "pending" else "completed")
                for (n in 0 until rows.length()) {
                    val row = rows.getJSONObject(n)
                    val syncId = row.getString("item_sync_id")
                    require(syncId.isNotBlank() && syncId.length <= 80)
                    val order = row.optString("order_sync_id")
                    if (status == "COMPLETED") require(order.isNotBlank())
                    val item = Item(syncId, row.optString("fruit_name").take(160),
                        row.optString("quantity"), row.optString("unit"), row.optString("remark").take(1000),
                        row.optString("buyer_name").take(100), status,
                        if (status == "COMPLETED") row.optString("quantity") else "",
                        row.optString("amount"), row.optString("completed_by").take(100), row.optBoolean("mine"),
                        row.optLong("expected_item_version"), row.optLong("expected_collaboration_version"),
                        row.optString("estimated_amount"))
                    val version = row.optLong("expected_plan_version")
                    result.add(DailyRow(bid, name, iid, sid, item, version, order,
                        allowed && status == "PENDING" && version > 0 && item.itemVersion > 0 && item.collaborationVersion > 0, expiry, grantRevision,
                        source.optLong("grant_revision").takeIf { it > 0L }))
                }
            }
        }
        return result.distinctBy { listOf(it.sourceBookId, it.item.status, it.item.syncId) }
            .sortedWith(compareBy<DailyRow> { it.item.status != "PENDING" }
                .thenBy { !it.item.mine }.thenBy { it.sourceBookName }.thenBy { it.item.name })
    }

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
        val weight: String,
        val invitationId: String? = null,
        val sourceBookId: String? = null,
        // Journal-only routing metadata; never sent as part of the server operation body.
        val purchaseDate: String? = null,
        val viewerBookId: String? = null,
        val grantRevision: Long? = null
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

        fun journalJson(): JSONObject = toJson().apply {
            if (invitationId != null) put("invitation_id_v82", invitationId)
            if (sourceBookId != null) put("source_book_id", sourceBookId)
            if (purchaseDate != null) put("purchase_date_local", purchaseDate)
            if (viewerBookId != null) put("viewer_book_id_local", viewerBookId)
            if (grantRevision != null) put("grant_revision_local", grantRevision)
        }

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
                json.optString("unit_weight_jin", "0"),
                json.optString("invitation_id_v82").takeIf { it.isNotBlank() },
                json.optString("source_book_id").takeIf { it.isNotBlank() },
                json.optString("purchase_date_local").takeIf { it.isNotBlank() },
                json.optString("viewer_book_id_local").takeIf { it.isNotBlank() },
                json.optLong("grant_revision_local").takeIf { it > 0L }
            )
        }
    }

    data class Capabilities(val enabled: Boolean, val daily: Boolean,
        val period: Boolean = false, val importSettings: Boolean = false, val automaticImport: Boolean = false, val payerMappings: Boolean = false,
        val productMappings: Boolean = false, val importPreview: Boolean = false,
        val sourceSeal: Boolean = false, val autoProductResolution: Boolean = false,
        val pendingDelete: Boolean = false, val deltaDiscovery: Boolean = false,
        val orderCandidatePage: Boolean = false, val pendingEdit: Boolean = false,
        val completedCancel: Boolean = false, val completedEdit: Boolean = false)
    fun capabilities(): Capabilities {
        val caps = JSONObject(wire.request("GET", "/api/v1/purchase-collab/simple/capabilities"))
        val enabled = caps.optInt("version") >= 1 && caps.optBoolean("enabled", false) &&
            caps.optBoolean("uses_existing_purchase_plan", false) && !caps.optBoolean("claim_required", true)
        return Capabilities(enabled, enabled && caps.optInt("version") >= 2 && caps.optBoolean("daily_shared_purchase"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("persistent_shared_purchase"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("purchase_import_settings"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("automatic_purchase_import"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("purchase_payer_mapping"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("purchase_product_mapping") && !caps.optBoolean("automatic_product_resolution"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("purchase_import_preview_v84"),
            enabled && caps.optInt("version") >= 3 && caps.optBoolean("purchase_source_seal_v84"),
            enabled && caps.optBoolean("automatic_product_resolution"),
            enabled && caps.optBoolean("shared_pending_delete_v87"),
            enabled && caps.optBoolean("shared_import_delta_v89"),
            enabled && caps.optBoolean("shared_import_order_page_v90"),
            enabled && caps.optBoolean("shared_pending_edit_v91"),
            enabled && caps.optBoolean("shared_completed_cancel_v93"),
            enabled && caps.optBoolean("shared_completed_edit_v95"))
    }

    fun dailyEnabled(): Boolean = capabilities().daily
    fun enabled(): Boolean = capabilities().enabled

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

    fun invite(bookId: String, date: String, username: String, buyerId: Long, durationDays: Int = 1) {
        require(durationDays == 1 || durationDays in SharedPurchasePeriodPolicy.choices)
        require(buyerId > 0L && username.trim().isNotBlank())
        wire.request("POST", "/api/v1/purchase-collab/simple/invite",
            JSONObject().put("host_book_id", id(bookId))
                .put("purchase_date", date)
                .put("username", username.trim())
                .put("buyer_id", buyerId).apply { if (durationDays != 1) put("duration_days", durationDays) }
        )
    }

    fun sent(bookId: String, date: String, period: Boolean = false): List<Sent> {
        val json = JSONObject(wire.request("GET",
            "/api/v1/purchase-collab/simple/sent?host_book_id=${id(bookId)}&purchase_date=$date" +
                if (period) "&period=true" else ""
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
                    row.optString("expires_at"),
                    row.optInt("duration_days", 1),
                    row.optString("starts_on", date),
                    row.opt("effective") as? Boolean,
                    row.optString("effective_from").takeIf { runCatching { java.time.LocalDate.parse(it).toString() == it }.getOrDefault(false) }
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

    // First-send preparation only. An already-dispatched UUID must always
    // use its exact immutable body (including expected plan revision).
    fun prepareFirstSend(body: Completion): Completion {
        val date = body.purchaseDate ?: return body
        require(body.invitationId != null && body.sourceBookId != null)
        val rows = parseDay(dayRaw(date, body.viewerBookId, period = body.grantRevision != null), date)
        val item = rows.singleOrNull { SharedPurchaseDispatchPolicy.matches(body, it) }
            ?: throw CloudApiException(409, "共享采购的原商品、采购人或状态已变化，请核对")
        return body.copy(planVersion = item.planVersion)
    }

    fun receipt(body: Completion): JSONObject? {
        return try {
            val json = JSONObject(wire.request("GET",
                if (body.invitationId == null) "/api/v1/purchase-collab/simple/complete-operations/${id(body.sessionId)}/${id(body.operationId)}"
                else "/api/v1/purchase-collab/simple/complete-day-operations/${id(body.invitationId)}/${id(body.operationId)}"
            ))
            if (json.optBoolean("official_purchase_created", false)) json else null
        } catch (error: CloudApiException) {
            if (error.statusCode == 404) null else throw error
        }
    }

    fun complete(body: Completion): JSONObject = JSONObject(wire.request(
        "POST", if (body.invitationId == null) "/api/v1/purchase-collab/simple/complete/${id(body.sessionId)}"
        else if (body.grantRevision != null) "/api/v1/purchase-collab/simple/complete-period/${id(body.invitationId)}"
        else "/api/v1/purchase-collab/simple/complete-day/${id(body.invitationId)}",
        body.toJson().apply {
            if (body.invitationId != null) put("source_book_id", requireNotNull(body.sourceBookId))
            if (body.grantRevision != null) {
                put("purchase_date", requireNotNull(body.purchaseDate))
                put("expected_grant_revision", body.grantRevision)
            }
        }
    ))

    /** Retry the exact same immutable request after an unknown response. The
     * deterministic UUID is scoped to the signed-in actor and exact row versions. */
    fun deletePending(row: DailyRow, date: String, viewerBookId: String?, device: String): JSONObject {
        require(java.time.LocalDate.parse(date).toString() == date)
        require(row.item.status == "PENDING" && row.canComplete && row.grantRevision != null)
        require(row.item.itemVersion > 0 && row.item.collaborationVersion > 0 && row.planVersion > 0)
        val invitation = id(row.invitationId)
        val source = id(row.sourceBookId)
        val body = JSONObject().put("source_book_id", source)
            .put("viewer_book_id", viewerBookId?.let { id(it) } ?: JSONObject.NULL)
            .put("purchase_date", date).put("expected_grant_revision", row.grantRevision)
            .put("item_sync_id", row.item.syncId).put("expected_item_version", row.item.itemVersion)
            .put("expected_plan_version", row.planVersion)
            .put("expected_collaboration_version", row.item.collaborationVersion).put("device_id", device)
        val operation = java.util.UUID.nameUUIDFromBytes(
            ("shared-delete-v87|$invitation|" + body.toString()).toByteArray(Charsets.UTF_8)).toString()
        body.put("operation_id", operation)
        val result = JSONObject(wire.request("POST", "/api/v1/purchase-collab/simple/delete-pending/$invitation", body))
        require(result.optBoolean("pending_deleted") && result.optString("status") in setOf("deleted", "already_applied") &&
            result.optString("operation_id") == operation && result.optString("source_book_id") == source &&
            result.optString("invitation_id") == invitation && result.optString("purchase_date") == date &&
            result.optString("item_sync_id") == row.item.syncId) { "删除回执待核对" }
        return result
    }

    fun editPending(row: DailyRow, date: String, viewerBookId: String?, device: String,
        quantity: String, estimatedAmount: String, remark: String): JSONObject {
        require(java.time.LocalDate.parse(date).toString() == date)
        require(row.item.status == "PENDING" && row.canComplete && row.grantRevision != null)
        require(row.item.itemVersion in 1 until Long.MAX_VALUE && row.item.collaborationVersion in 1 until Long.MAX_VALUE &&
            row.planVersion in 1 until Long.MAX_VALUE)
        val q = SharedPendingEditPolicy.quantity(quantity) ?: error("数量格式不正确")
        val total = SharedPendingEditPolicy.amount(estimatedAmount) ?: error("计划总价格式不正确")
        require(remark.codePointCount(0,remark.length) <= 1000)
        val invitation = id(row.invitationId)
        val source = id(row.sourceBookId)
        val body = JSONObject().put("source_book_id", source)
            .put("viewer_book_id", viewerBookId?.let { id(it) } ?: JSONObject.NULL)
            .put("purchase_date", date).put("expected_grant_revision", row.grantRevision)
            .put("item_sync_id", row.item.syncId).put("expected_item_version", row.item.itemVersion)
            .put("expected_plan_version", row.planVersion)
            .put("expected_collaboration_version", row.item.collaborationVersion).put("device_id", device)
            .put("quantity",q).put("estimated_amount",total).put("remark",remark)
        val operation = java.util.UUID.nameUUIDFromBytes(
            ("shared-edit-v91|${session.username}|$invitation|" + body.toString()).toByteArray(Charsets.UTF_8)).toString()
        body.put("operation_id", operation)
        val result = JSONObject(wire.request("POST", "/api/v1/purchase-collab/simple/edit-pending/$invitation", body))
        require(result.optBoolean("pending_edited") && result.optString("status") in setOf("edited", "already_applied") &&
            result.optString("operation_id") == operation && result.optString("source_book_id") == source &&
            result.optString("invitation_id") == invitation && result.optString("purchase_date") == date &&
            result.optString("item_sync_id") == row.item.syncId &&
            result.optLong("item_version") == row.item.itemVersion + 1L &&
            result.optLong("collaboration_version") == row.item.collaborationVersion + 1L &&
            result.optLong("plan_version") == row.planVersion + 1L) { "修改回执待核对" }
        return result
    }

    data class CompletedLine(val syncId: String,val name: String,val quantity: String,val unit: String,val amount: String)
    data class CompletedPreview(val digest: String,val targetCursor: Long,val lines: List<CompletedLine>,
        val total: String,val canRestore: Boolean,val mirrorCount: Int)

    private fun completedSelection(row: DailyRow,date: String,viewerBookId: String,device: String): JSONObject {
        require(java.time.LocalDate.parse(date).toString() == date)
        require(row.item.status == "COMPLETED" && row.orderSyncId.isNotBlank() && row.completedGrantRevision != null)
        return JSONObject().put("source_book_id",id(row.sourceBookId)).put("viewer_book_id",id(viewerBookId))
            .put("purchase_date",date).put("expected_grant_revision",row.completedGrantRevision)
            .put("order_sync_id",row.orderSyncId).put("item_sync_id",row.item.syncId).put("device_id",device)
    }

    private fun completedIdentity(result: JSONObject,row: DailyRow,date: String,viewer: String): Boolean =
        result.getString("source_book_id") == id(row.sourceBookId) &&
            result.getString("viewer_book_id") == id(viewer) &&
            result.getString("invitation_id") == id(row.invitationId) &&
            result.getString("purchase_date") == date &&
            result.getString("order_sync_id") == row.orderSyncId &&
            result.getString("item_sync_id") == row.item.syncId

    fun previewCompleted(row: DailyRow,date: String,viewer: String,device: String): CompletedPreview {
        val result=JSONObject(wire.request("POST","/api/v1/purchase-collab/simple/completed-preview-v93/${id(row.invitationId)}",
            completedSelection(row,date,viewer,device)))
        check(completedIdentity(result,row,date,viewer)) { "已完成采购身份不一致" }
        val lines=result.getJSONArray("items")
        val count=result.getInt("item_count")
        val mirror=result.getInt("mirror_count")
        val cursor=AtomicPurchaseV92Policy.integer(result.get("target_cursor")) ?: error("账本游标无效")
        val digest=result.getString("digest")
        check(count in 1..30 && lines.length()==count && mirror in 0..1 && cursor>=0 && digest.matches(Regex("^[0-9a-f]{64}$")))
        val members=(0 until count).map { i ->
            val line=lines.getJSONObject(i)
            CompletedLine(line.getString("sync_id"),line.getString("name"),line.getString("quantity"),
                line.getString("unit"),line.getString("amount"))
        }
        check(members.map { it.syncId }.toSet().size==count && members.any { it.syncId==row.item.syncId })
        val total=result.getString("total_cost")
        check(SharedCompletedCancelPolicy.amountsMatch(total,members.map { it.amount })) { "采购整单金额待核对" }
        return CompletedPreview(digest,cursor,members,total,result.getBoolean("can_restore"),mirror)
    }

    fun cancelCompleted(row: DailyRow,date: String,viewer: String,device: String,preview: CompletedPreview,action: String) {
        require(action=="DELETE" || action=="RESTORE" && preview.canRestore)
        val body=completedSelection(row,date,viewer,device).put("action",action)
            .put("expected_digest",preview.digest).put("expected_target_cursor",preview.targetCursor)
        val operation=UUID.nameUUIDFromBytes(("shared-cancel-v93|${session.username}|${id(row.invitationId)}|"+body.toString())
            .toByteArray(Charsets.UTF_8)).toString()
        body.put("operation_id",operation)
        val result=JSONObject(wire.request("POST","/api/v1/purchase-collab/simple/cancel-completed-v93/${id(row.invitationId)}",body))
        check(completedIdentity(result,row,date,viewer) && result.getBoolean("completed_cancelled") &&
            result.getString("status") in setOf("cancelled","already_applied") &&
            result.getString("operation_id")==operation && result.getString("action")==action &&
            result.getString("digest")==preview.digest && result.getInt("item_count")==preview.lines.size &&
            result.getInt("mirror_count")==preview.mirrorCount) { "撤销或删除整单回执待核对" }
    }

    fun editCompleted(row: DailyRow,date: String,viewer: String,device: String,preview: CompletedPreview,quantity: String,amount: String) {
        fun number(v: String,scale: Int): java.math.BigDecimal {
            require(v.matches(Regex("^[0-9]{1,20}(\\.[0-9]{1,3})?$"))) { "请输入有效十进制数" }
            val n=java.math.BigDecimal(v)
            require(n.signum()>=0 && n<=java.math.BigDecimal("1000000") && n.stripTrailingZeros().scale()<=scale)
            return n
        }
        val q=number(quantity,3); val a=number(amount,2)
        require(q.signum()>0 && a.divide(q,12,java.math.RoundingMode.HALF_UP)<=java.math.BigDecimal("1000000"))
        val selected=preview.lines.single { it.syncId==row.item.syncId }
        val total=java.math.BigDecimal(preview.total).subtract(java.math.BigDecimal(selected.amount)).add(a)
        val body=completedSelection(row,date,viewer,device).put("actual_quantity",q.stripTrailingZeros().toPlainString())
            .put("actual_amount",a.stripTrailingZeros().toPlainString())
            .put("expected_digest",preview.digest).put("expected_target_cursor",preview.targetCursor)
        val operation=UUID.nameUUIDFromBytes(("shared-edit-v95|${session.username}|${id(row.invitationId)}|"+body.toString())
            .toByteArray(Charsets.UTF_8)).toString()
        body.put("operation_id",operation)
        val result=JSONObject(wire.request("POST","/api/v1/purchase-collab/simple/edit-completed-v95/${id(row.invitationId)}",body))
        check(completedIdentity(result,row,date,viewer) && result.getBoolean("completed_edited") &&
            result.getString("status") in setOf("edited","already_applied") &&
            result.getString("operation_id")==operation && result.getString("digest")==preview.digest &&
            result.getInt("item_count")==preview.lines.size && result.getInt("mirror_count")==preview.mirrorCount &&
            java.math.BigDecimal(result.getString("actual_quantity")).compareTo(q)==0 &&
            java.math.BigDecimal(result.getString("actual_amount")).compareTo(a)==0 &&
            java.math.BigDecimal(result.getString("total_cost")).compareTo(total)==0) { "共享采购修改回执待核对" }
    }

    data class ImportPreference(val enabled: Boolean, val revision: Long, val automaticAvailable: Boolean,
        val purchaseEnabled: Boolean? = null, val effectiveEnabled: Boolean? = null)
    private fun parseImportPreference(raw: String, bookId: String): ImportPreference =
        SharedPurchaseManagementContract.preference(JSONObject(raw),bookId)
    fun importPreference(bookId: String): ImportPreference =
        parseImportPreference(wire.request("GET", "/api/v1/purchase-collab/simple/import-setting/${id(bookId)}"), bookId)
    fun setImportPreference(bookId: String, enabled: Boolean, revision: Long): ImportPreference =
        parseImportPreference(wire.request("POST", "/api/v1/purchase-collab/simple/import-setting/${id(bookId)}",
            JSONObject().put("enabled", enabled).put("expected_revision", revision)), bookId)

    data class PayerMapping(val sourceId: String, val sourceName: String, val targetId: String?,
        val targetName: String?, val valid: Boolean, val revision: Long)
    data class PayerTarget(val syncId: String, val name: String)
    data class PayerMappings(val sourceBookId: String, val sourceBookName: String,
        val payers: List<PayerMapping>, val targets: List<PayerTarget>, val unresolved: Int,
        val management: SharedPurchaseManagementContract.Controls? = null)

    private fun parsePayerMappings(raw: String, book: String, source: String, date: String): PayerMappings {
        val json = JSONObject(raw)
        require(id(json.getString("book_id")) == id(book) &&
            id(json.getString("source_book_id")) == id(source) && json.getString("purchase_date") == date)
        val p = json.getJSONArray("payers")
        val t = json.getJSONArray("targets")
        return PayerMappings(source, json.getString("source_book_name"),
            (0 until p.length()).map { i ->
                val row = p.getJSONObject(i)
                PayerMapping(row.getString("source_partner_sync_id"), row.getString("source_partner_name"),
                    row.optString("target_partner_sync_id").takeIf { it.isNotBlank() && it != "null" },
                    row.optString("target_partner_name").takeIf { it.isNotBlank() && it != "null" },
                    row.getBoolean("mapping_valid"), row.getLong("revision"))
            }, (0 until t.length()).map { i ->
                val row = t.getJSONObject(i)
                PayerTarget(row.getString("sync_id"), row.getString("name"))
            }, json.getInt("unresolved_order_count"),
            if (json.has("management")) SharedPurchaseManagementContract.controls(json.getJSONObject("management"),book) else null)
    }

    fun payerMappings(invitation: String, book: String, source: String, date: String): PayerMappings {
        require(java.time.LocalDate.parse(date).toString() == date)
        return parsePayerMappings(wire.request("GET",
            "/api/v1/purchase-collab/simple/payer-mappings/${id(invitation)}?book_id=${id(book)}&purchase_date=$date"),
            book, source, date)
    }

    fun setPayerMapping(invitation: String, book: String, source: String, date: String,
        mapping: PayerMapping, target: String?): PayerMappings =
        parsePayerMappings(wire.request("POST", "/api/v1/purchase-collab/simple/payer-mappings/${id(invitation)}",
            JSONObject().put("book_id", id(book)).put("purchase_date", date)
                .put("source_partner_sync_id", mapping.sourceId)
                .put("target_partner_sync_id", target ?: JSONObject.NULL)
                .put("expected_revision", mapping.revision)), book, source, date)

    fun setOwnBuyer(invitation: String, book: String, source: String, date: String,
        prior: SharedPurchaseManagementContract.Controls, buyer: Long): PayerMappings {
        require(buyer > 0 && java.time.LocalDate.parse(date).toString() == date)
        val result = parsePayerMappings(wire.request("POST",
            "/api/v1/purchase-collab/simple/buyer-assignment/${id(invitation)}",
            JSONObject().put("book_id",id(book)).put("purchase_date",date)
                .put("expected_grant_revision",prior.grantRevision).put("buyer_id",buyer)),book,source,date)
        val saved = result.management ?: error("采购人设置结果待核对")
        require(saved.own?.id == buyer && saved.source == prior.source)
        require(saved.grantRevision == prior.grantRevision + if(prior.own?.id == buyer) 0L else 1L)
        return result
    }

    data class ProductMapping(val sourceId: String, val sourceName: String, val unit: String,
        val targetId: String?, val targetName: String?, val valid: Boolean, val revision: Long)
    data class ProductMappings(val products: List<ProductMapping>, val targets: List<PayerTarget>,
        val unresolved: Int)
    private fun checkedImportScope(raw: String, book: String, source: String, date: String): JSONObject {
        val json = JSONObject(raw)
        require(id(json.getString("book_id")) == id(book) &&
            id(json.getString("source_book_id")) == id(source) && json.getString("purchase_date") == date)
        return json
    }
    private fun parseProducts(raw: String, book: String, source: String, date: String): ProductMappings {
        val json = checkedImportScope(raw, book, source, date)
        val p = json.getJSONArray("products")
        val t = json.getJSONArray("targets")
        return ProductMappings((0 until p.length()).map { i ->
            val row = p.getJSONObject(i)
            ProductMapping(row.getString("source_fruit_sync_id"), row.getString("source_fruit_name"),
                row.getString("source_unit"),
                row.optString("target_fruit_sync_id").takeIf { it.isNotBlank() && it != "null" },
                row.optString("target_fruit_name").takeIf { it.isNotBlank() && it != "null" },
                row.getBoolean("mapping_valid"), row.getLong("revision"))
        }, (0 until t.length()).map { i ->
            val row = t.getJSONObject(i)
            PayerTarget(row.getString("sync_id"), row.getString("name"))
        }, json.getInt("unresolved_item_count"))
    }

    fun productMappings(invitation: String, book: String, source: String, date: String): ProductMappings {
        require(java.time.LocalDate.parse(date).toString() == date)
        return parseProducts(wire.request("GET",
            "/api/v1/purchase-collab/simple/product-mappings/${id(invitation)}?book_id=${id(book)}&purchase_date=$date"),
            book, source, date)
    }
    fun setProductMapping(invitation: String, book: String, source: String, date: String,
        mapping: ProductMapping, target: String?): ProductMappings =
        parseProducts(wire.request("POST", "/api/v1/purchase-collab/simple/product-mappings/${id(invitation)}",
            JSONObject().put("book_id", id(book)).put("purchase_date", date)
                .put("source_fruit_sync_id", mapping.sourceId).put("source_unit", mapping.unit)
                .put("target_fruit_sync_id", target ?: JSONObject.NULL)
                .put("expected_revision", mapping.revision)), book, source, date)
    data class ImportCandidate(val orderId: String, val total: String, val status: String,
        val admissionDigest: String? = null)
    fun importCandidates(invitation: String, book: String, source: String, date: String): List<ImportCandidate> {
        require(java.time.LocalDate.parse(date).toString() == date)
        val json = checkedImportScope(wire.request("GET",
            "/api/v1/purchase-collab/simple/import-candidates/${id(invitation)}?book_id=${id(book)}&purchase_date=$date"),
            book, source, date)
        return parseCandidates(json)
    }

    private fun parseCandidates(json: JSONObject): List<ImportCandidate> {
        val orders = json.getJSONArray("orders")
        return (0 until orders.length()).map {
            val row = orders.getJSONObject(it)
            ImportCandidate(row.getString("order_sync_id"), row.optString("total_cost"), row.getString("status"),
                row.optString("admission_digest").takeIf { it.matches(Regex("[0-9a-f]{64}")) })
        }
    }

    data class CandidatePage(val orders: List<ImportCandidate>, val next: String?)

    fun importCandidatePage(invitation: String, book: String, source: String, date: String,
        after: String?): CandidatePage {
        require(java.time.LocalDate.parse(date).toString() == date)
        require(after == null || SharedImportOrderPagePolicy.validId(after))
        val suffix = after?.let { "&after_order_id=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val json = checkedImportScope(wire.request("GET",
            "/api/v1/purchase-collab/simple/import-candidates-page/${id(invitation)}?book_id=${id(book)}&purchase_date=$date$suffix"),
            book, source, date)
        require(json.has("next_order_id"))
        val next = if (json.isNull("next_order_id")) null else json.getString("next_order_id")
        require(json.getJSONArray("orders").length() <= SharedImportOrderPagePolicy.pageSize)
        val orders = parseCandidates(json)
        require(SharedImportOrderPagePolicy.validPage(orders.map { it.orderId }, after, next))
        return CandidatePage(orders, next)
    }

    data class ImportScope(val invitationId: String, val sourceBookId: String, val date: String)
    data class ImportCursor(val date: String, val invitationId: String)
    data class ImportWork(val scopes: List<ImportScope>, val next: ImportCursor?)

    fun sealSource(book: String, device: String, seal: JSONObject): Boolean {
        val body = JSONObject(seal.toString()).put("book_id", id(book)).put("device_id", device)
        val result = JSONObject(wire.request("POST", "/api/v1/purchase-collab/simple/seal-source-order", body))
        return result.optString("book_id") == id(book) &&
            result.optString("order_sync_id") == seal.getJSONObject("order").getString("sync_id") &&
            result.optString("status") == "SEALED"
    }

    /** Read-only source revisions; absence or invalid response must fall back. */
    fun importWorkState(book: String): Map<String, String>? {
        val json = JSONObject(wire.request("GET", "/api/v1/purchase-collab/simple/import-work-state/${id(book)}"))
        require(json.getString("book_id") == id(book))
        if (!json.getBoolean("available")) return null
        val rows = json.getJSONArray("sources")
        require(rows.length() <= 32)
        val result = linkedMapOf<String, String>()
        for (i in 0 until rows.length()) {
            val row = rows.getJSONObject(i)
            val source = id(row.getString("source_book_id"))
            val revision = row.getString("revision")
            require(revision.matches(Regex("^[0-9a-f]{64}$")) && source !in result)
            result[source] = revision
        }
        return result
    }

    fun importWork(book: String, cursor: ImportCursor?, sourceBooks: Set<String>? = null): ImportWork {
        val params = mutableListOf<String>()
        if (cursor != null) {
            require(java.time.LocalDate.parse(cursor.date).toString() == cursor.date)
            params += "after_date=${cursor.date}"
            params += "after_invitation=${id(cursor.invitationId)}"
        }
        if (sourceBooks != null) {
            require(sourceBooks.isNotEmpty() && sourceBooks.size <= 32)
            params += "source_books=" + sourceBooks.map { id(it) }.sorted().joinToString(",")
        }
        val query = if (params.isEmpty()) "" else "?" + params.joinToString("&")
        val json = JSONObject(wire.request("GET", "/api/v1/purchase-collab/simple/import-work/${id(book)}$query"))
        require(json.getString("book_id") == id(book))
        val scopes = json.getJSONArray("scopes")
        require(scopes.length() <= 20)
        return ImportWork((0 until scopes.length()).map {
            val row = scopes.getJSONObject(it)
            val source = id(row.getString("source_book_id"))
            require(sourceBooks == null || source in sourceBooks)
            ImportScope(id(row.getString("invitation_id")), source,
                java.time.LocalDate.parse(row.getString("purchase_date")).toString())
        }, json.optJSONObject("next_cursor")?.let {
            ImportCursor(java.time.LocalDate.parse(it.getString("purchase_date")).toString(),
                id(it.getString("invitation_id")))
        })
    }

    fun importOrder(book: String, device: String, scope: ImportScope, candidate: ImportCandidate, targetCursor: Long): Boolean {
        require(targetCursor >= 0L)
        require(candidate.status in setOf("READY_FOR_IMPORT", "READY_FOR_CORRECTION", "READY_FOR_RETRACTION") && candidate.admissionDigest != null)
        val result = JSONObject(wire.request("POST", "/api/v1/purchase-collab/simple/import-order/${id(scope.invitationId)}",
            JSONObject().put("book_id", id(book)).put("purchase_date", scope.date)
                .put("source_order_sync_id", candidate.orderId).put("expected_admission_digest", candidate.admissionDigest)
                .put("expected_target_cursor", targetCursor).put("device_id", device)))
        return result.optString("source_order_sync_id") == candidate.orderId &&
            result.optString("target_order_sync_id").startsWith("shared-import-v84-") &&
            result.optString("status") in setOf("IMPORTED", "ALREADY_IMPORTED", "CORRECTED", "RETRACTED", "ALREADY_RETRACTED")
    }
}

