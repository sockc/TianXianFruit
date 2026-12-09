package com.tianxian.fruit.sync

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.data.PaymentImportBatchRecord
import com.tianxian.fruit.data.OvernightReceiptSnapshot
import com.tianxian.fruit.data.OvernightReceiptDeletionPolicy
import com.tianxian.fruit.data.NaturalDayReceiptDraft
import com.tianxian.fruit.ui.OvernightReceiptDraftStore
import com.tianxian.fruit.ui.OfficialWechatCustomerStatsLocal
import com.tianxian.fruit.ui.OfficialWechatDailyCount
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.time.LocalDate

/**
 * Syncs analysis data through the separate Server V1.0.19 customer API.
 * Never writes or deletes official sales, purchase, stock or settlement rows.
 *
 * The stable remote keys are (ledger, provider, dedupe_key/file_hash); local
 * SQLite row IDs and store_id are NEVER sent as remote identities.
 */
internal object CustomerCloudBridge {
    private const val MAX_BATCH = 180
    private fun digest(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun JSONObject.str(key: String): String = optString(key, "")
    private fun android.database.Cursor.string(name: String): String =
        getString(getColumnIndexOrThrow(name)) ?: ""
    private fun android.database.Cursor.long(name: String): Long =
        getLong(getColumnIndexOrThrow(name))
    private fun android.database.Cursor.num(name: String): Double =
        getDouble(getColumnIndexOrThrow(name))
    private fun android.database.Cursor.integer(name: String): Int =
        getInt(getColumnIndexOrThrow(name))

    data class SyncItem(
        val kind: String,
        val key: String,
        val payload: JSONObject,
        val hash: String,
        val revision: Long
    ) {
        fun json(): JSONObject = JSONObject()
            .put("kind", kind).put("key", key).put("payload", payload)
            .apply {
                if (kind in setOf("OFFICIAL", "ASSIGNMENT", "COLLECTOR", "ANALYSIS", "SETTINGS", "SOURCE_LINK", "OVERNIGHT", "NATURAL") && revision > 0)
                    put("expected_revision", revision)
            }
    }

    private data class Ack(val hash: String, val revision: Long)
    private fun ackMap(db: SQLiteDatabase): Map<Pair<String, String>, Ack> =
        // Immutable RECEIPT and SOURCE_LINK ACKs can become very large.
        // Never rebuild that entire historical map on every 180-row upload page
        // or every 200-event download page.
        db.rawQuery(
            "SELECT kind,entity_key,payload_hash,remote_revision FROM customer_cloud_ack " +
                "WHERE kind NOT IN ('RECEIPT','SOURCE_LINK')", null
        ).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    put(c.string("kind") to c.string("entity_key"),
                        Ack(c.string("payload_hash"), c.long("remote_revision")))
                }
            }
        }

    private fun payloadFingerprint(kind: String, payload: JSONObject): String =
        if (kind == "OVERNIGHT") {
            digest(CustomerManualSyncPolicy.overnightBusinessFingerprint(
                date = payload.optString("date"),
                partnerSyncId = payload.optString("partner_sync_id"),
                wechat = payload.optDouble("wechat", Double.NaN),
                alipay = payload.optDouble("alipay", Double.NaN),
                cash = payload.optDouble("cash", Double.NaN),
                wechatRecorded = payload.optBoolean("wechat_recorded"),
                alipayRecorded = payload.optBoolean("alipay_recorded"),
                cashRecorded = payload.optBoolean("cash_recorded")
            ))
        } else digest(payload.toString())

    private fun jsonItem(kind: String, key: String, payload: JSONObject, ack: Ack?): SyncItem =
        SyncItem(kind, key, payload, payloadFingerprint(kind, payload),
            ack?.revision ?: 0L)

    private fun officialPayload(date: String, stats: OfficialWechatDailyCount?): JSONObject =
        JSONObject().put("date", date).put("new_customers", stats?.newCustomers ?: 0)
            .put("returning_customers", stats?.returningCustomers ?: 0)
            .put("deleted", stats == null)

    private fun assignmentPayload(date: String, storeSyncId: String): JSONObject =
        JSONObject().put("date", date).put("store_sync_id", storeSyncId)
            .put("deleted", storeSyncId.isBlank())

    private fun collectorPayload(platform: String, hash: String, partner: String): JSONObject =
        JSONObject().put("platform", platform).put("file_hash", hash)
            .put("partner_sync_id", partner).put("deleted", partner.isBlank())

    private fun analysisPayload(platform: String, receiptKey: String, state: String): JSONObject =
        JSONObject().put("platform", platform).put("dedupe_key", receiptKey)
            .put("state", state)

    private fun settingsPayload(excludeLarge: Boolean, threshold: Double): JSONObject =
        JSONObject().put("exclude_large_payments", excludeLarge)
            .put("large_payment_threshold", threshold)

    private fun sourceLinkPayload(platform: String, receiptKey: String, fileHash: String): JSONObject =
        JSONObject().put("platform", platform).put("dedupe_key", receiptKey)
            .put("file_hash", fileHash)

    // All client-local numeric row IDs are translated into stable sync UUIDs.
    private fun stableRowId(database: SQLiteDatabase, table: String, localId: Long): String {
        if (table !in setOf("store", "partner") || localId<=0L) return ""
        return database.rawQuery(
            "SELECT sync_id FROM $table WHERE id=? LIMIT 1",
            arrayOf(localId.toString())
        ).use { if(it.moveToFirst()) it.getString(0).orEmpty() else "" }
    }

    private fun localRowId(database: SQLiteDatabase, table: String, stableId: String): Long {
        if (table !in setOf("store","partner") || stableId.isBlank()) return 0L
        return database.rawQuery(
            "SELECT id FROM $table WHERE sync_id=? LIMIT 1", arrayOf(stableId)
        ).use { if(it.moveToFirst()) it.getLong(0) else 0L }
    }

    private fun overnightPayload(
        s: OvernightReceiptSnapshot, storeSyncId:String, partnerSyncId:String
    ): JSONObject = JSONObject().put("date",s.calendarDate)
        .put("store_sync_id",storeSyncId).put("partner_sync_id",partnerSyncId)
        .put("wechat",s.wechat).put("alipay",s.alipay).put("cash",s.cash)
        .put("wechat_recorded",s.wechatRecorded)
        .put("alipay_recorded",s.alipayRecorded)
        .put("cash_recorded",s.cashRecorded)

    private fun naturalPayload(
        s: NaturalDayReceiptDraft, storeSyncId:String, partnerSyncId:String,
        includeCashDeduction: Boolean = false
    ): JSONObject = JSONObject().put("date",s.businessDate)
        .put("store_sync_id",storeSyncId).put("partner_sync_id",partnerSyncId)
        .put("wechat",s.wechat).put("alipay",s.alipay).put("cash",s.cash)
        .put("deduct_wechat",s.deductWechat).put("deduct_alipay",s.deductAlipay)
        .put("saved_wechat",s.savedWechat ?: JSONObject.NULL)
        .put("saved_alipay",s.savedAlipay ?: JSONObject.NULL)
        .put("saved_cash",s.savedCash ?: JSONObject.NULL)
        .apply { if (includeCashDeduction) put("deduct_cash",s.deductCash) }

    private fun analysisState(excluded: Boolean, included: Boolean): String = when {
        included -> "INCLUDED"
        excluded -> "EXCLUDED"
        else -> "DEFAULT"
    }

    /** RC17G: explicit financial operation only. Do not overwrite unsynced
     * customer evidence or business edits; use the existing customer serial lock.
     * Never call the ordinary cloud sync monitor from this block. */
    internal fun <T> withCleanOvernightEdit(context:Context,db:AppDatabase,bookId:String,operation:()->T):T =
        CustomerSyncSerialPolicy.forBook(bookId) {
            check(db.ledgerId==bookId && db.getPendingSyncChangeCount()==0 && db.getSyncConflictCount()==0) {
                "请先同步本机营业及账务修改"
            }
            check(pending(context,db,bookId,1,includeCollector=true,includeAnalysis=true,
                includeSettings=true,includeSourceLinks=true,includeOvernight=true,includeCashDeduction=true).isEmpty()) {
                "请先同步本机客流及凌晨收款修改"
            }
            operation()
        }

    private fun pending(
        context: Context, db: AppDatabase, bookId: String, limit: Int,
        includeCollector: Boolean = true,
        includeAnalysis: Boolean = false,
        includeSettings: Boolean = false,
        includeSourceLinks: Boolean = false,
        includeOvernight: Boolean = false,
        includeCashDeduction: Boolean = false,
        importBatchSnapshot: List<PaymentImportBatchRecord>? = null
    ): List<SyncItem> {
        val ack = ackMap(db.readableDatabase)
        val results = mutableListOf<SyncItem>()
        fun include(kind: String, key: String, payload: JSONObject): Boolean {
            val prev = ack[kind to key]
            val item = jsonItem(kind, key, payload, prev)
            // A server-origin row is immutable. Never echo it back or overwrite
            // a verified cloud row with platform/source metadata reconstructed locally.
            if (prev?.hash != item.hash && prev?.hash != "REMOTE") results.add(item)
            return results.size >= limit
        }

        // Keep source batches ahead of their receipts for lineage reconstruction.
        // On a long initial import, rebuilding file coverage for every 180
        // receipts turns batch processing into repeated whole-history queries.
        // Reuse one immutable snapshot during upload pages; the final pending
        // check still refreshes it to catch edits/imports made concurrently.
        val batches = importBatchSnapshot ?: db.getPaymentImportBatches(1_000_000)
        for (b in batches) {
            if (b.platform !in listOf("WECHAT", "ALIPAY") || b.fileHash.length != 64) continue
            val key = "${b.platform}|${b.fileHash}"
            val body = JSONObject()
                .put("platform", b.platform).put("file_hash", b.fileHash)
                .put("file_name", b.fileName)
                .put("imported_at", b.importedAt)
                .put("total_rows", b.totalRows).put("accepted_rows", b.acceptedRows)
                .put("duplicate_rows", b.duplicateRows).put("ignored_rows", b.ignoredRows)
                .put("refund_rows", b.refundRows).put("error_rows", b.errorRows)
                .put("first_receipt_date", b.firstReceiptDate)
                .put("last_receipt_date", b.lastReceiptDate)
                .put("receipt_days", b.receiptDays).put("receipt_count", b.receiptCount)
                .put("coverage_source", b.coverageSource)
            if (include("BATCH", key, body)) return results
        }

        db.readableDatabase.rawQuery(
            """
            SELECT p.*,COALESCE(s.sync_id,'') AS store_sync_id,
                   COALESCE(b.file_hash,'') AS source_file_hash
            FROM customer_payment_transaction p
            LEFT JOIN store s ON s.id=p.store_id
            LEFT JOIN payment_import_batch b ON b.id=p.source_batch_id
            WHERE NOT EXISTS (
                SELECT 1 FROM customer_cloud_ack a
                WHERE a.kind='RECEIPT'
                  AND a.entity_key=p.platform||'|'||p.dedupe_key
            )
            ORDER BY p.id
            """.trimIndent(), null
        ).use { c ->
            while (c.moveToNext() && results.size < limit) {
                val platform = c.string("platform")
                val key = "$platform|${c.string("dedupe_key")}"
                if (platform !in listOf("WECHAT", "ALIPAY")) continue
                val body = JSONObject()
                    .put("platform", platform).put("dedupe_key", c.string("dedupe_key"))
                    .put("trade_time", c.string("trade_time"))
                    .put("business_date", c.string("business_date"))
                    .put("amount", c.num("amount"))
                    .put("refund_amount", c.num("refund_amount"))
                    .put("net_amount", c.num("net_amount"))
                    .put("transaction_ref", c.string("transaction_ref"))
                    .put("customer_key", c.string("customer_key"))
                    .put("customer_name", c.string("customer_name"))
                    .put("identity_confidence", c.string("identity_confidence"))
                    .put("transaction_type", c.string("transaction_type"))
                    .put("trade_status", c.string("trade_status"))
                    .put("store_sync_id", c.string("store_sync_id"))
                    .put("store_name", c.string("store_name"))
                    .put("source_file_hash", c.string("source_file_hash"))
                    .put("source_file", c.string("source_file"))
                include("RECEIPT", key, body)
            }
        }

        if (results.size < limit) {
            for ((date, stats) in OfficialWechatCustomerStatsLocal.allForBook(context, bookId)) {
                if (include("OFFICIAL", date, officialPayload(date, stats))) break
            }
        }
        if (results.size < limit) {
            for ((date, stableStoreId) in db.getCustomerStoreDayAssignments().toSortedMap()) {
                if (include("ASSIGNMENT", date, assignmentPayload(date, stableStoreId))) break
            }
        }
        if (results.size < limit && includeCollector) {
            for ((key, partner) in db.getCustomerBillCollectorAssignments().toSortedMap()) {
                val divider = key.indexOf('|')
                if (divider <= 0) continue
                val platform = key.substring(0, divider)
                val hash = key.substring(divider + 1)
                if (include("COLLECTOR", key, collectorPayload(platform, hash, partner))) break
            }
        }
        // These kinds are opt-in server protocol extensions: never send an
        // unrecognized kind to an older server that would silently drop it.
        if (results.size < limit && includeAnalysis) {
            db.readableDatabase.rawQuery("""
                SELECT p.platform,p.dedupe_key,p.analysis_excluded,p.analysis_included_override
                FROM customer_payment_transaction p
                WHERE p.analysis_excluded=1 OR p.analysis_included_override=1 OR EXISTS(
                    SELECT 1 FROM customer_cloud_ack a
                    WHERE a.kind='ANALYSIS'
                      AND a.entity_key=p.platform||'|'||p.dedupe_key
                )
                ORDER BY p.id
            """.trimIndent(), null).use { c ->
                while (c.moveToNext() && results.size < limit) {
                    val platform = c.string("platform")
                    val receiptKey = c.string("dedupe_key")
                    val state = analysisState(
                        c.integer("analysis_excluded") == 1,
                        c.integer("analysis_included_override") == 1
                    )
                    include("ANALYSIS", "$platform|$receiptKey",
                        analysisPayload(platform, receiptKey, state))
                }
            }
        }
        if (results.size < limit && includeSettings) {
            val setting = db.getCustomerAnalysisSettings()
            val customized = !setting.excludeLargePayments ||
                kotlin.math.abs(setting.largePaymentThreshold - 2000.0) > 0.001
            if (customized || ack.containsKey("SETTINGS" to "global")) {
                include("SETTINGS", "global",
                    settingsPayload(setting.excludeLargePayments, setting.largePaymentThreshold))
            }
        }
        if (results.size < limit && includeSourceLinks) {
            db.readableDatabase.rawQuery("""
                SELECT platform,dedupe_key,file_hash
                FROM customer_payment_source_link l
                WHERE NOT EXISTS (
                    SELECT 1 FROM customer_cloud_ack a
                    WHERE a.kind='SOURCE_LINK'
                      AND a.entity_key=l.platform||'|'||l.dedupe_key||'|'||l.file_hash
                )
                ORDER BY l.platform,l.dedupe_key,l.file_hash
            """.trimIndent(), null).use { c ->
                while (c.moveToNext() && results.size < limit) {
                    val platform = c.string("platform")
                    val receiptKey = c.string("dedupe_key")
                    val fileHash = c.string("file_hash")
                    include("SOURCE_LINK", "$platform|$receiptKey|$fileHash",
                        sourceLinkPayload(platform, receiptKey, fileHash))
                }
            }
        }
        if (results.size < limit && includeOvernight) {
            val local=OvernightReceiptDraftStore(context,bookId)
            val sql=db.readableDatabase
            // Older customer-analytics servers still require a store_sync_id
            // field. For a collector-only morning registered without a
            // selected position, use a stable transport fallback; it does NOT
            // become the owner of the morning money. If no store exists yet,
            // keep the local entry until one becomes available for sync.
            val transportStore = sql.rawQuery(
                "SELECT sync_id FROM store WHERE sync_id IS NOT NULL AND sync_id!='' " +
                    "ORDER BY deleted ASC,sort_order ASC,id ASC LIMIT 1", null
            ).use { c -> if (c.moveToFirst()) c.getString(0).orEmpty() else "" }
            for (snap in local.snapshots()) {
                val storeSyncId=stableRowId(sql,"store",snap.storeId)
                    .ifBlank { transportStore }
                val partnerSyncId=stableRowId(sql,"partner",snap.partnerId)
                if(storeSyncId.isBlank() || partnerSyncId.isBlank()) continue
                if(include("OVERNIGHT","${snap.calendarDate}|$partnerSyncId",
                        overnightPayload(snap,storeSyncId,partnerSyncId))) break
            }
            if (results.size<limit) {
                for (draft in local.naturalDrafts()) {
                    val storeSyncId=stableRowId(sql,"store",draft.storeId)
                    val partnerSyncId=stableRowId(sql,"partner",draft.partnerId)
                    if(storeSyncId.isBlank() || partnerSyncId.isBlank()) continue
                    if(include("NATURAL","${draft.businessDate}|$partnerSyncId",
                            naturalPayload(draft,storeSyncId,partnerSyncId,
                                includeCashDeduction))) break
                }
            }
        }
        return results
    }

    private fun wasBusinessDeleted(database: SQLiteDatabase, date: String, storeId: Long): Boolean {
        if (storeId <= 0L) return false
        // An active business row takes priority over any older deletion alias.
        return database.rawQuery(
            "SELECT deleted FROM store_daily_record WHERE date=? AND store_id=? " +
                "ORDER BY deleted ASC,updated_at DESC LIMIT 1",
            arrayOf(date, storeId.toString())
        ).use { c -> c.moveToFirst() && c.getInt(0) == 1 }
    }

    /**
     * Reconcile older or remotely-deleted business rows even when there is no
     * new overnight cloud event to trigger applyRemote(). Never mutate bill
     * transactions: only the auxiliary overnight/natural-day snapshots.
     */
    private fun reconcileDeletedBusinessOvernight(
        context: Context, db: AppDatabase, bookId: String
    ) {
        val store = OvernightReceiptDraftStore(context, bookId)
        // A collector's morning amount is never owned by a position.
        // Deletion reconciliation only invalidates per-sale natural-day
        // provenance; it must not clear the collector/date receipt.
        val keys = store.naturalDrafts()
            .map { it.businessDate to it.storeId }.toSet()
        for ((date, storeId) in keys) {
            if (wasBusinessDeleted(db.readableDatabase, date, storeId) &&
                !store.clearForDeletedBusiness(date, storeId)) {
                throw IllegalStateException("营业记录已删除，但凌晨收款未能清理：$date")
            }
        }
    }

    private fun ack(db: SQLiteDatabase, kind: String, key: String,
                    payloadHash: String, revision: Long) {
        db.insertWithOnConflict("customer_cloud_ack", null, ContentValues().apply {
            put("kind", kind); put("entity_key", key)
            put("payload_hash", payloadHash); put("remote_revision", revision)
        }, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private fun serverCursor(db: SQLiteDatabase): Long =
        db.rawQuery("SELECT next_cursor FROM customer_cloud_cursor WHERE id=1", null).use {
            if (it.moveToFirst()) it.getLong(0) else 0L
        }

    /**
     * Compare only server-versioned manual business fields. Overnight
     * store_sync_id is a legacy transport fallback; natural-day store_sync_id
     * is the real provenance and must remain part of the comparison.
     */
    private fun sameManualBusinessPayload(
        kind: String, local: JSONObject, remote: JSONObject
    ): Boolean {
        if (kind !in setOf("OVERNIGHT", "NATURAL")) return false
        if (local.optString("date") != remote.optString("date") ||
            local.optString("partner_sync_id") != remote.optString("partner_sync_id")) return false
        if (kind == "NATURAL" &&
            local.optString("store_sync_id") != remote.optString("store_sync_id")) return false

        fun equalMoney(key: String): Boolean {
            val a = local.optDouble(key, Double.NaN)
            val b = remote.optDouble(key, Double.NaN)
            return a.isFinite() && b.isFinite() && a == b
        }
        fun equalNullableMoney(key: String): Boolean =
            if (local.isNull(key) && remote.isNull(key)) true
            else if (local.isNull(key) || remote.isNull(key)) false
            else equalMoney(key)

        if (!listOf("wechat", "alipay", "cash").all(::equalMoney)) return false
        return if (kind == "OVERNIGHT") {
            listOf("wechat_recorded", "alipay_recorded", "cash_recorded")
                .all { local.optBoolean(it) == remote.optBoolean(it) }
        } else {
            listOf("deduct_wechat", "deduct_alipay")
                .all { local.optBoolean(it) == remote.optBoolean(it) } &&
                // A legacy server that lacks deduct_cash cannot prove equality.
                local.has("deduct_cash") == remote.has("deduct_cash") &&
                (!local.has("deduct_cash") ||
                    local.optBoolean("deduct_cash") == remote.optBoolean("deduct_cash")) &&
                listOf("saved_wechat", "saved_alipay", "saved_cash")
                    .all(::equalNullableMoney)
        }
    }

    /**
     * Only the cash-deduction choice differs; all monetary amounts, original
     * snapshots, collector/date identity, provenance store and other switches
     * match. Only in this case may we offer the user a sidecar-only choice.
     */
    private fun naturalCashOnlyDifference(local: JSONObject, cloud: JSONObject): Boolean {
        if (!local.has("deduct_cash") || !cloud.has("deduct_cash") ||
            local.optBoolean("deduct_cash") == cloud.optBoolean("deduct_cash")) return false
        val asCloud = JSONObject(local.toString())
            .put("deduct_cash", cloud.optBoolean("deduct_cash"))
        return sameManualBusinessPayload("NATURAL", asCloud, cloud)
    }

    /**
     * Explicitly adopt the already shown cloud cash setting *locally*.
     * The next ordinary sync must independently verify latest cloud version.
     * No official business row, settlement or cloud revision is touched here.
     */
    fun adoptCloudCashChoice(
        context: Context, db: AppDatabase, bookId: String,
        choice: CustomerCashConflict
    ): Boolean {
        val pending = CustomerCashConflictStore.read(context, bookId) ?: return false
        if (pending != choice || pending.localCash == pending.cloudCash) return false
        val database = db.readableDatabase
        val partnerId = localRowId(database, "partner", pending.partnerSyncId)
        val storeId = localRowId(database, "store", pending.storeSyncId)
        if (partnerId <= 0L || storeId <= 0L) return false
        val storage = OvernightReceiptDraftStore(context, bookId)
        val local = storage.findNatural(pending.date, storeId, partnerId) ?: return false
        if (local.deductCash != pending.localCash) return false
        val actual = naturalPayload(local, pending.storeSyncId, pending.partnerSyncId, true)
        if (payloadFingerprint("NATURAL", actual) != pending.localHash) return false
        if (!storage.saveNatural(local.copy(deductCash = pending.cloudCash))) return false
        CustomerCashConflictStore.clear(context, bookId)
        return true
    }

    /**
     * One-shot, read-only recovery for an existing manual CAS conflict.
     * Start near the already downloaded cloud head and scan each candidate
     * window fully to the end. If the key is found in a complete tail, its
     * newest event there is authoritative; otherwise widen or fail closed.
     * Never move the normal cursor or overwrite a true financial edit.
     */

    private data class ManualReplayResult(val recovered: Int, val reason: String)

    private fun manualDifference(
        kind: String, local: JSONObject, cloud: JSONObject,
        cashPresence: NaturalCashFlagPresence = NaturalCashFlagPresence.UNKNOWN
    ): String {
        if (local.optString("date") != cloud.optString("date") ||
            local.optString("partner_sync_id") != cloud.optString("partner_sync_id"))
            return "日期或收款人不同"
        if (kind == "NATURAL" &&
            local.optString("store_sync_id") != cloud.optString("store_sync_id"))
            return "自然日来源位置不同"
        for (field in listOf("wechat", "alipay", "cash")) {
            if (!local.has(field) || !cloud.has(field) ||
                local.optDouble(field, Double.NaN) != cloud.optDouble(field, Double.NaN)) {
                return "${field}原值不同"
            }
        }
        val flags = if (kind == "OVERNIGHT")
            listOf("wechat_recorded", "alipay_recorded", "cash_recorded")
        else listOf("deduct_wechat", "deduct_alipay", "deduct_cash")
        for (field in flags) {
            if (local.has(field) != cloud.has(field) ||
                (local.has(field) && local.optBoolean(field) != cloud.optBoolean(field))) {
                if (field == "deduct_cash" && kind == "NATURAL") {
                    return CustomerCashDeductionConflictPolicy.describe(
                        local.optBoolean(field).takeIf { local.has(field) },
                        cloud.optBoolean(field).takeIf { cloud.has(field) },
                        cashPresence
                    )
                }
                return "${field}确认或扣减状态不同"
            }
        }
        if (kind == "NATURAL") {
            for (field in listOf("saved_wechat", "saved_alipay", "saved_cash")) {
                val sameNull = local.isNull(field) && cloud.isNull(field)
                val sameNumber = !local.isNull(field) && !cloud.isNull(field) &&
                    local.optDouble(field, Double.NaN) == cloud.optDouble(field, Double.NaN)
                if (!sameNull && !sameNumber) return "${field}来源快照不同"
            }
        }
        return "业务字段不一致，需核对服务端协议"
    }

    /**
     * Read-only recovery of a precisely identified CAS conflict. Never advance
     * the normal download cursor. Remote event history must be complete: a
     * partial page sequence cannot prove which revision is latest.
     */
    private fun reconcileIdenticalManualConflict(
        context: Context,
        bookId: String,
        database: SQLiteDatabase,
        endpoint: String,
        batch: List<SyncItem>,
        request: (String, String, JSONObject?) -> JSONObject,
        targetKeys: Set<String> = emptySet()
    ): ManualReplayResult {
        val candidates = batch.filter {
            it.kind in setOf("OVERNIGHT", "NATURAL") &&
                (targetKeys.isEmpty() || it.key in targetKeys)
        }.associateBy { it.kind to it.key }
        if (candidates.isEmpty())
            return ManualReplayResult(0, "冲突批次没有可核对的凌晨或自然日记录")
        // A complete scan of a recent tail proves the latest revision for any
        // candidate found in that tail. Do NOT replay every historical receipt:
        // large books may have >57,000 events while only one manual key conflicts.
        // Widen the tail if the key was not found. Never ACK a missing key.
        val headCursor = serverCursor(database)
        val latest = mutableMapOf<Pair<String, String>, JSONObject>()
        var complete = false
        for (startCursor in CustomerManualReplayWindowPolicy.startCursors(headCursor)) {
            val tail = mutableMapOf<Pair<String, String>, JSONObject>()
            var cursor = startCursor
            complete = false
            for (page in 0 until 100) {
                val response = runCatching {
                    request("GET",
                        "$endpoint/changes?cursor=$cursor&limit=200&include_assignments=true&" +
                            "include_overnight=true", null)
                }.getOrElse {
                    return ManualReplayResult(0, "云端近期历史读取失败，记录保持未上传")
                }
                val changes = response.optJSONArray("changes")
                    ?: return ManualReplayResult(0, "服务器没有返回客流历史事件")
                val next = response.optLong("next_cursor", -1L)
                val more = response.optBoolean("has_more")
                if (!CustomerSyncCursorPolicy.progresses(cursor, next, changes.length(), more))
                    return ManualReplayResult(0, "云端历史游标异常，拒绝确认")
                for (index in 0 until changes.length()) {
                    val event = changes.optJSONObject(index) ?: continue
                    val pair = event.optString("kind") to event.optString("key")
                    if (pair in candidates && event.optLong("revision") > 0 &&
                        event.optJSONObject("payload") != null) tail[pair] = event
                }
                cursor = next
                if (!more) {
                    complete = true
                    break
                }
            }
            if (!complete) return ManualReplayResult(
                0, "云端近期历史超过核对上限，不能判定最新版本")
            if (tail.isNotEmpty()) {
                latest.putAll(tail)
                break
            }
        }
        if (!complete) return ManualReplayResult(0, "云端历史未完成，拒绝确认")
        if (latest.isEmpty()) return ManualReplayResult(
            0, "最近16000个游标范围内未找到冲突记录，需服务端按键查询当前版本；本机数据保留")
        val mismatches = mutableListOf<String>()
        val matching = candidates.mapNotNull { (pair, item) ->
            val event = latest[pair]
            if (event == null) {
                mismatches += "${item.kind}未在服务端历史中找到"
                return@mapNotNull null
            }
            val payload = event.optJSONObject("payload")
            val revision = event.optLong("revision", 0L)
            if (payload == null || revision <= 0L) {
                mismatches += "${item.kind}云端版本信息无效"
                return@mapNotNull null
            }
            if (!sameManualBusinessPayload(item.kind, item.payload, payload)) {
                val cashPresence = if (item.kind == "NATURAL") {
                    val partnerId = localRowId(database, "partner",
                        item.payload.optString("partner_sync_id"))
                    if (partnerId > 0L) OvernightReceiptDraftStore(context, bookId)
                        .cashFlagPresence(item.payload.optString("date"), partnerId)
                    else NaturalCashFlagPresence.UNKNOWN
                } else NaturalCashFlagPresence.UNKNOWN
                if (item.kind == "NATURAL" &&
                    naturalCashOnlyDifference(item.payload, payload)) {
                    // This local UI marker is not a server ACK or a money edit.
                    CustomerCashConflictStore.save(context, bookId, CustomerCashConflict(
                        date = item.payload.optString("date"),
                        partnerSyncId = item.payload.optString("partner_sync_id"),
                        storeSyncId = item.payload.optString("store_sync_id"),
                        localHash = item.hash,
                        cloudRevision = revision,
                        localCash = item.payload.optBoolean("deduct_cash"),
                        cloudCash = payload.optBoolean("deduct_cash"),
                        localOrigin = cashPresence
                    ))
                }
                mismatches += "${item.kind} ${item.payload.optString("date")}：" +
                    manualDifference(item.kind, item.payload, payload, cashPresence)
                return@mapNotNull null
            }
            item to revision
        }
        if (matching.isEmpty())
            return ManualReplayResult(0, mismatches.firstOrNull() ?: "记录内容尚未核实一致")
        database.beginTransaction()
        try {
            // This ACK covers only the exact snapshot submitted above. A
            // concurrent UI modification remains dirty on the next pending().
            matching.forEach { (item, revision) ->
                ack(database, item.kind, item.key, item.hash, revision)
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
        }
        return ManualReplayResult(matching.size, "确认本机与云端业务字段相同")
    }

    private fun applyRemote(context: Context, db: AppDatabase, bookId: String, changes: JSONArray, next: Long) {
        val database = db.writableDatabase
        // Mutable within one downloaded event page: a single key may have
        // several sequential revisions on the server. Each later event must
        // see the ACK from the immediately preceding event.
        val knownAck = ackMap(database).toMutableMap()
        val currentIdentity = database.rawQuery(
            "SELECT server_identity FROM customer_cloud_cursor WHERE id=1", null
        ).use { if (it.moveToFirst()) it.getString(0) ?: "" else "" }
        database.beginTransaction()
        try {
            for (i in 0 until changes.length()) {
                val event = changes.getJSONObject(i)
                val kind = event.getString("kind")
                val key = event.getString("key")
                val body = event.getJSONObject("payload")
                val version = event.optLong("revision", 1L)
                when (kind) {
                    "BATCH" -> {
                        val platform = body.str("platform")
                        val hash = body.str("file_hash")
                        if (!CustomerCloudEventKeyPolicy.batch(key, platform, hash)) {
                            throw IllegalStateException("云端账单批次键与文件身份不一致：$key")
                        }
                        val inserted = database.insertWithOnConflict("payment_import_batch", null, ContentValues().apply {
                            put("platform", platform); put("file_hash", hash)
                            put("file_name", body.str("file_name"))
                            put("total_rows", body.optInt("total_rows"))
                            put("accepted_rows", body.optInt("accepted_rows"))
                            put("duplicate_rows", body.optInt("duplicate_rows"))
                            put("ignored_rows", body.optInt("ignored_rows"))
                            put("refund_rows", body.optInt("refund_rows"))
                            put("error_rows", body.optInt("error_rows"))
                            put("imported_at", body.optLong("imported_at"))
                            put("observed_first_date", body.str("first_receipt_date"))
                            put("observed_last_date", body.str("last_receipt_date"))
                            put("observed_receipt_days", body.optInt("receipt_days"))
                            put("observed_receipt_rows", body.optInt("receipt_count"))
                        }, SQLiteDatabase.CONFLICT_IGNORE)
                        if (inserted <= 0L) {
                            // A second device may already have imported the
                            // exact same file. Its parser counts can differ,
                            // so compare only the immutable file SHA-256 and
                            // provider. Keep the local metadata untouched.
                            val existing = database.rawQuery(
                                "SELECT platform,file_hash FROM payment_import_batch " +
                                    "WHERE file_hash=? LIMIT 1",
                                arrayOf(hash)
                            ).use { cursor ->
                                if (!cursor.moveToFirst()) null
                                else cursor.string("platform") to cursor.string("file_hash")
                            }
                            if (!CustomerBatchConflictPolicy.sameImportedFile(
                                    platform, hash, existing?.first, existing?.second)) {
                                throw IllegalStateException(
                                    "云端账单批次与本机文件身份不一致，拒绝覆盖：$key"
                                )
                            }
                        }
                        // Whether freshly inserted or already present with
                        // matching immutable identity, acknowledge the cloud
                        // event so this device cannot re-push the same BATCH.
                        ack(database, kind, key, "REMOTE", version)
                    }
                    "RECEIPT" -> {
                        val platform = body.str("platform")
                        val receiptKey = body.str("dedupe_key")
                        if (!CustomerCloudEventKeyPolicy.receipt(key, platform, receiptKey)) {
                            throw IllegalStateException("云端收款交易键与内容不一致：$key")
                        }
                        val stableStore = body.str("store_sync_id")
                        val storeId = if (stableStore.isNotBlank()) database.rawQuery(
                            "SELECT id FROM store WHERE sync_id=? LIMIT 1", arrayOf(stableStore)
                        ).use { if (it.moveToFirst()) it.getLong(0) else 0L } else 0L
                        val fileHash = body.str("source_file_hash")
                        val batchId = if (fileHash.isNotBlank()) database.rawQuery(
                            "SELECT id FROM payment_import_batch WHERE file_hash=? LIMIT 1", arrayOf(fileHash)
                        ).use { if (it.moveToFirst()) it.getLong(0) else 0L } else 0L
                        // An acknowledged orphan receipt permanently loses its
                        // imported-file or stall attribution on another device.
                        // Abort the whole downloaded SQLite page transaction,
                        // keeping its cursor at the last fully verified event.
                        CustomerReceiptReferencePolicy.unresolved(
                            stableStore, storeId, fileHash, batchId
                        )?.let { reason ->
                            // On a second device an IDENTICAL receipt may
                            // already exist from another overlapping export.
                            // Such a duplicate is checked below before ACK,
                            // without requiring its remote source batch locally.
                            // A genuinely new receipt cannot be acknowledged
                            // while its original store/file links are absent.
                            val alreadyLocal = database.rawQuery(
                                "SELECT 1 FROM customer_payment_transaction " +
                                    "WHERE platform=? AND dedupe_key=? LIMIT 1",
                                arrayOf(platform, receiptKey)
                            ).use { it.moveToFirst() }
                            if (!alreadyLocal) {
                                throw IllegalStateException(
                                    "云端账单关联的${reason}（交易 ${platform}|${receiptKey}）；" +
                                        "已保留本地数据与同步游标"
                                )
                            }
                        }
                        val inserted = database.insertWithOnConflict(
                            "customer_payment_transaction", null, ContentValues().apply {
                                put("platform", platform); put("dedupe_key", receiptKey)
                                put("transaction_ref", body.str("transaction_ref"))
                                put("trade_time", body.str("trade_time"))
                                put("business_date", body.str("business_date"))
                                put("amount", body.optDouble("amount"))
                                put("refund_amount", body.optDouble("refund_amount"))
                                put("net_amount", body.optDouble("net_amount"))
                                put("customer_key", body.str("customer_key"))
                                put("customer_name", body.str("customer_name"))
                                put("identity_confidence", body.str("identity_confidence").ifBlank { "LOW" })
                                put("transaction_type", body.str("transaction_type"))
                                put("trade_status", body.str("trade_status"))
                                put("store_id", storeId)
                                put("store_name", body.str("store_name"))
                                put("source_batch_id", batchId)
                                put("source_file", body.str("source_file"))
                                put("created_at", System.currentTimeMillis())
                            }, SQLiteDatabase.CONFLICT_IGNORE
                        )
                        if (inserted > 0L) {
                            ack(database, kind, key, "REMOTE", version)
                        } else {
                            // A second device can already have this receipt
                            // from the SAME exported order. CONFLICT_IGNORE
                            // is not a sync acknowledgment: verify all
                            // immutable money/time/location evidence first.
                            val local = database.rawQuery("""
                                SELECT platform,dedupe_key,transaction_ref,trade_time,
                                       business_date,amount,refund_amount,net_amount,
                                       store_id
                                FROM customer_payment_transaction
                                WHERE platform=? AND dedupe_key=? LIMIT 1
                            """.trimIndent(), arrayOf(platform, receiptKey)).use { cursor ->
                                if (!cursor.moveToFirst()) null
                                else CustomerReceiptFinancialIdentity(
                                    cursor.string("platform"), cursor.string("dedupe_key"),
                                    cursor.string("transaction_ref"), cursor.string("trade_time"),
                                    cursor.string("business_date"), cursor.num("amount"),
                                    cursor.num("refund_amount"), cursor.num("net_amount"),
                                    stableRowId(database, "store", cursor.long("store_id"))
                                )
                            }
                            val remote = CustomerReceiptFinancialIdentity(
                                platform, receiptKey, body.str("transaction_ref"),
                                body.str("trade_time"), body.str("business_date"),
                                body.optDouble("amount"), body.optDouble("refund_amount"),
                                body.optDouble("net_amount"), stableStore
                            )
                            if (local == null ||
                                !CustomerReceiptIdentityPolicy.matches(local, remote)) {
                                throw IllegalStateException(
                                    "相同交易键的本机与云端收款内容不同，已拒绝覆盖：" +
                                        "$platform|$receiptKey")
                            }
                            // Only the sync ACK is added. Never overwrite the
                            // original local bill, its payer, or its file links.
                            ack(database, kind, key, "REMOTE", version)
                        }
                    }
                    "SOURCE_LINK" -> {
                        val platform = body.str("platform")
                        val receiptKey = body.str("dedupe_key")
                        val fileHash = body.str("file_hash")
                        if (!CustomerCloudEventKeyPolicy.sourceLink(
                                key, platform, receiptKey, fileHash
                            )) {
                            throw IllegalStateException("云端账单来源键与内容不一致：$key")
                        }
                        database.insertWithOnConflict(
                            "customer_payment_source_link", null, ContentValues().apply {
                                put("platform", platform)
                                put("dedupe_key", receiptKey)
                                put("file_hash", fileHash)
                            }, SQLiteDatabase.CONFLICT_IGNORE
                        )
                        ack(database, kind, key, digest(body.toString()), version)
                        knownAck[kind to key] = Ack(digest(body.toString()), version)
                    }
                    "ANALYSIS" -> {
                        val platform = body.str("platform")
                        val receiptKey = body.str("dedupe_key")
                        val state = body.str("state")
                        if ("$platform|$receiptKey" != key ||
                            platform !in setOf("WECHAT", "ALIPAY") ||
                            state !in setOf("DEFAULT", "EXCLUDED", "INCLUDED")) continue
                        val local = database.rawQuery("""
                            SELECT analysis_excluded,analysis_included_override
                            FROM customer_payment_transaction
                            WHERE platform=? AND dedupe_key=? LIMIT 1
                        """.trimIndent(), arrayOf(platform, receiptKey)).use { c ->
                            if (!c.moveToFirst()) null else analysisState(
                                c.integer("analysis_excluded") == 1,
                                c.integer("analysis_included_override") == 1
                            )
                        } ?: throw IllegalStateException("云端账单处理状态的原交易尚未恢复：$key")
                        val previous = knownAck[kind to key]
                        val currentHash = digest(analysisPayload(platform, receiptKey, local).toString())
                        if ((previous != null && previous.hash != currentHash) ||
                            (previous == null && local != "DEFAULT")) continue
                        database.update(
                            "customer_payment_transaction", ContentValues().apply {
                                put("analysis_excluded", if (state == "EXCLUDED") 1 else 0)
                                put("analysis_included_override", if (state == "INCLUDED") 1 else 0)
                                put("exclusion_reason", when (state) {
                                    "EXCLUDED" -> "手动排除"
                                    "INCLUDED" -> "手动计入"
                                    else -> ""
                                })
                            }, "platform=? AND dedupe_key=?", arrayOf(platform, receiptKey)
                        )
                        val hash = digest(analysisPayload(platform, receiptKey, state).toString())
                        ack(database, kind, key, hash, version)
                        knownAck[kind to key] = Ack(hash, version)
                    }
                    "OVERNIGHT", "NATURAL" -> {
                        val stableStore=body.str("store_sync_id")
                        val stablePartner=body.str("partner_sync_id")
                        val date=body.str("date")
                        if(key!="$date|$stablePartner") continue
                        val resolvedStore=localRowId(database,"store",stableStore)
                        val resolvedPartner=localRowId(database,"partner",stablePartner)
                        if(resolvedPartner<=0L ||
                            (kind == "NATURAL" && resolvedStore<=0L))
                            throw IllegalStateException(
                                "跨日数据收款人或自然日来源位置尚未同步，稍后重试：$date")
                        val storage=OvernightReceiptDraftStore(context,bookId)
                        // A remotely deleted sale must not recover its former
                        // overnight amount from an older customer-API event.
                        val saleDate = if (kind == "OVERNIGHT") runCatching {
                            LocalDate.parse(date).minusDays(1).toString()
                        }.getOrNull() else date
                        val deletedBusiness = kind == "NATURAL" &&
                            saleDate != null &&
                            wasBusinessDeleted(database, saleDate, resolvedStore)
                        val previous=knownAck[kind to key]
                        if(kind=="OVERNIGHT") {
                            val incoming=OvernightReceiptSnapshot(
                                date,resolvedStore,resolvedPartner,
                                body.optDouble("wechat"),body.optDouble("alipay"),
                                body.optDouble("cash"),body.optBoolean("wechat_recorded"),
                                body.optBoolean("alipay_recorded"),
                                body.optBoolean("cash_recorded"))
                            // Morning receipts are collector-level. A
                            // deleted selling position has no authority to
                            // erase this date/collector record.
                            val local=storage.findSnapshot(date,resolvedPartner)
                            val localHash=local?.let {
                                val localStore=stableRowId(database,"store",it.storeId)
                                payloadFingerprint("OVERNIGHT", overnightPayload(it,
                                    localStore.ifBlank { stableStore },stablePartner))
                            }
                            // A legacy transport location is NOT the collector's
                            // morning owner. The amounts and flags can be equal even
                            // if storeId differs (including locally unset storeId=0).
                            // Acknowledge the server revision without rewriting local
                            // transport metadata or pushing an imaginary edit.
                            if (local != null && CustomerManualSyncPolicy.sameOvernightBusinessValues(local, incoming)) {
                                val verifiedHash = localHash
                                    ?: throw IllegalStateException("凌晨记录本机摘要缺失：$date")
                                ack(database, kind, key, verifiedHash, version)
                                knownAck[kind to key] = Ack(verifiedHash, version)
                                continue
                            }
                            // True changes still require CAS; never silently
                            // overwrite the value on either device.
                            if(local!=null && local!=incoming &&
                                (previous==null || previous.hash!=localHash) &&
                                !(local.storeId != resolvedStore &&
                                    OvernightReceiptDeletionPolicy.isClearedSnapshot(local))) continue
                            if(!storage.saveSnapshot(incoming))
                                throw IllegalStateException("恢复跨日收款失败：$date")
                            val hash=payloadFingerprint("OVERNIGHT", overnightPayload(
                                incoming,stableStore,stablePartner))
                            ack(database,kind,key,hash,version)
                            knownAck[kind to key]=Ack(hash,version)
                        } else {
                            val incoming=NaturalDayReceiptDraft(
                                date,resolvedStore,resolvedPartner,
                                body.optDouble("wechat"),body.optDouble("alipay"),
                                body.optDouble("cash"),body.optBoolean("deduct_wechat",true),
                                body.optBoolean("deduct_alipay",true),
                                body.optDouble("saved_wechat",Double.NaN).takeIf { it.isFinite() },
                                body.optDouble("saved_alipay",Double.NaN).takeIf { it.isFinite() },
                                body.optDouble("saved_cash",Double.NaN).takeIf { it.isFinite() },
                                body.optBoolean("deduct_cash",false))
                            if (deletedBusiness) {
                                val blank = OvernightReceiptDeletionPolicy.clearedNatural(
                                    incoming, saleDate!!, resolvedStore
                                )
                                val existing = storage.naturalDrafts().firstOrNull {
                                    it.businessDate == date && it.partnerId == resolvedPartner
                                }
                                if (existing == null || existing.storeId == resolvedStore) {
                                    if (!storage.saveNatural(blank))
                                        throw IllegalStateException("清除已删除营业的自然日原值失败：$date")
                                }
                                val remoteHash=digest(naturalPayload(
                                    incoming,stableStore,stablePartner,
                                    body.has("deduct_cash")).toString())
                                ack(database,kind,key,remoteHash,version)
                                knownAck[kind to key]=Ack(remoteHash,version)
                                continue
                            }
                            // Natural-day provenance has one collector/day key,
                            // even if their working location later changes.
                            val local=storage.naturalDrafts().firstOrNull {
                                it.businessDate==date && it.partnerId==resolvedPartner
                            }
                            val localHash=local?.let {
                                val localStore=stableRowId(database,"store",it.storeId)
                                digest(naturalPayload(it,
                                    localStore.ifBlank { stableStore },stablePartner,
                                    body.has("deduct_cash")).toString())
                            }
                            if(local!=null && local!=incoming &&
                                (previous==null || previous.hash!=localHash)) continue
                            // Legacy 1.0.23 server has no cash deduction flag.
                            // Do not let a pull silently undo a local cash choice.
                            if (!body.has("deduct_cash") && local?.deductCash==true &&
                                previous != null) {
                                ack(database,kind,key,digest(naturalPayload(incoming,
                                    stableStore,stablePartner).toString()),version)
                                continue
                            }
                            if(!storage.saveNatural(incoming))
                                throw IllegalStateException("恢复自然日收款原值失败：$date")
                            val hash=digest(naturalPayload(incoming,stableStore,stablePartner,
                                body.has("deduct_cash")).toString())
                            ack(database,kind,key,hash,version)
                            knownAck[kind to key]=Ack(hash,version)
                        }
                    }
                    "SETTINGS" -> {
                        if (key != "global") continue
                        val exclude = body.optBoolean("exclude_large_payments", true)
                        val threshold = body.optDouble("large_payment_threshold", 2000.0)
                        if (!threshold.isFinite() || threshold < 1.0) continue
                        val current = db.getCustomerAnalysisSettings()
                        val previous = knownAck[kind to key]
                        val localHash = digest(settingsPayload(
                            current.excludeLargePayments, current.largePaymentThreshold).toString())
                        val customized = !current.excludeLargePayments ||
                            kotlin.math.abs(current.largePaymentThreshold - 2000.0) > 0.001
                        if ((previous != null && previous.hash != localHash) ||
                            (previous == null && customized)) continue
                        if (!db.saveCustomerAnalysisSettings(
                                com.tianxian.fruit.data.CustomerAnalysisSettings(exclude, threshold))) {
                            throw IllegalStateException("云端大额过滤设置恢复失败")
                        }
                        val hash = digest(settingsPayload(exclude, threshold).toString())
                        ack(database, kind, key, hash, version)
                        knownAck[kind to key] = Ack(hash, version)
                    }
                    "OFFICIAL" -> {
                        val local = OfficialWechatCustomerStatsLocal.get(context, bookId, key)
                        val current = officialPayload(key, local)
                        val previous = knownAck[kind to key]
                        val locallyDirty =
                            OfficialWechatCustomerStatsLocal.hasLocalEntry(context, bookId, key) &&
                                previous?.hash != digest(current.toString())
                        // An unsynced manually entered value is NOT overwritten.
                        if (locallyDirty) continue
                        val deleted = body.optBoolean("deleted", false)
                        val remote = if (deleted) null else OfficialWechatDailyCount(
                            body.optInt("new_customers"), body.optInt("returning_customers")
                        )
                        if (!OfficialWechatCustomerStatsLocal.applyFromCloud(context, bookId, key, remote)) {
                            throw IllegalStateException("写入云端官方顾客记录失败")
                        }
                        val digestValue = digest(officialPayload(key, remote).toString())
                        ack(database, kind, key, digestValue, version)
                        knownAck[kind to key] = Ack(digestValue, version)
                    }
                    "ASSIGNMENT" -> {
                        if (key != body.str("date")) continue
                        val chosen = if (body.optBoolean("deleted", false)) ""
                            else body.str("store_sync_id")
                        val local = db.getCustomerStoreDayAssignments()[key]
                        val lastAck = knownAck[kind to key]
                        // Never overwrite an unsynced local choice or undo.
                        val localDirty = local != null &&
                            lastAck?.hash != digest(assignmentPayload(key, local).toString())
                        if (localDirty) continue
                        if (!db.applyCustomerStoreDayAssignmentFromCloud(key, chosen)) {
                            throw IllegalStateException("恢复云端统一归属失败：$key")
                        }
                        val digestValue = digest(assignmentPayload(key, chosen).toString())
                        ack(database, kind, key, digestValue, version)
                        knownAck[kind to key] = Ack(digestValue, version)
                    }
                    "COLLECTOR" -> {
                        val platform = body.str("platform")
                        val hash = body.str("file_hash")
                        if ("$platform|$hash" != key) continue
                        val partner = if (body.optBoolean("deleted", false)) ""
                            else body.str("partner_sync_id")
                        val current = db.getCustomerBillCollectorAssignments()[key]
                        val previous = knownAck[kind to key]
                        val locallyDirty = current != null &&
                            previous?.hash != digest(collectorPayload(platform, hash, current).toString())
                        if (locallyDirty) continue
                        if (!db.applyCustomerBillCollectorFromCloud(platform, hash, partner)) {
                            throw IllegalStateException("恢复云端账单收款人关联失败")
                        }
                        val currentHash = digest(collectorPayload(platform, hash, partner).toString())
                        ack(database, kind, key, currentHash, version)
                        knownAck[kind to key] = Ack(currentHash, version)
                    }
                    else -> throw IllegalStateException("未知客流同步数据类型：$kind")
                }
            }
            database.insertWithOnConflict("customer_cloud_cursor", null, ContentValues().apply {
                put("id", 1); put("server_identity", currentIdentity); put("next_cursor", next)
            }, SQLiteDatabase.CONFLICT_REPLACE)
            database.setTransactionSuccessful()
        } finally { database.endTransaction() }
    }

    data class Result(
        val uploaded: Int,
        val downloaded: Int,
        val elapsedMs: Long,
        val pushBatches: Int,
        val pullPages: Int,
        val existingBatchMetadata: Int = 0
    )
    /**
     * Preserve the last successful sync timestamp on failure, but expose a
     * durable, bounded failure reason until the next successful sync.
     * Never acknowledge pending records or advance the cursor here.
     */
    fun sync(
        context: Context, db: AppDatabase, bookId: String, identity: String,
        canWrite: Boolean,
        request: (String, String, JSONObject?) -> JSONObject
    ): Result = CustomerSyncSerialPolicy.forBook(bookId) {
        // Keep failure-status updates inside the same ledger lock; otherwise a
        // second successful sync could clear its error before the first
        // failing caller writes an obsolete failure message.
        try {
            syncInternal(context, db, bookId, identity, canWrite, request)
        } catch (failure: Exception) {
            val detail = failure.message.orEmpty().ifBlank { "未知错误" }.take(240)
            context.getSharedPreferences("customer_cloud_sync_status_v1", Context.MODE_PRIVATE)
                .edit().putString("error_$bookId", "同步失败：$detail").apply()
            throw failure
        }
    }

    private fun syncInternal(
        context: Context, db: AppDatabase, bookId: String, identity: String,
        canWrite: Boolean,
        request: (String, String, JSONObject?) -> JSONObject
    ): Result {
        val startedAt = android.os.SystemClock.elapsedRealtime()
        var pullPages = 0
        var pushBatches = 0
        val endpoint = "/api/v1/books/$bookId/customer-analytics"
        // Return no false success on an older server: capabilities is mandatory.
        val caps = runCatching { request("GET", "$endpoint/capabilities", null) }
            .getOrElse { throw IllegalStateException("客流同步读取服务端能力失败（本机数据保留）：${it.message}", it) }
        if (!caps.optBoolean("supported") || caps.optInt("version") != 1) {
            throw IllegalStateException("服务器尚未支持客流同步 V1")
        }
        val features = caps.optJSONArray("features")
        val supported = (0 until (features?.length() ?: 0))
            .map { features?.optString(it).orEmpty() }.toSet()
        val supportsCollector = "bill_collector" in supported
        val supportsAnalysis = "receipt_analysis_state" in supported
        val supportsSettings = "analysis_settings" in supported
        val supportsSourceLinks = "bill_source_links" in supported
        val supportsOvernight = "overnight_rollover" in supported
        val supportsCashDeduction = "overnight_cash_deduction" in supported
        val database = db.writableDatabase
        database.beginTransaction()
        try {
            val previous = database.rawQuery(
                "SELECT server_identity FROM customer_cloud_cursor WHERE id=1", null
            ).use { if (it.moveToFirst()) it.getString(0) ?: "" else "" }
            if (previous != identity) {
                database.delete("customer_cloud_ack", null, null)
                database.insertWithOnConflict("customer_cloud_cursor", null, ContentValues().apply {
                    put("id", 1); put("server_identity", identity); put("next_cursor", 0)
                }, SQLiteDatabase.CONFLICT_REPLACE)
            }
            database.setTransactionSuccessful()
        } finally { database.endTransaction() }

        var totalDownload = 0
        fun pull() {
            for (page in 0 until 400) {
                val before = serverCursor(database)
                val response = runCatching {
                    request("GET", "$endpoint/changes?cursor=$before&limit=200&include_assignments=true" +
                        (if (supportsCollector) "&include_collectors=true" else "") +
                        (if (supportsAnalysis) "&include_analysis=true" else "") +
                        (if (supportsSettings) "&include_settings=true" else "") +
                        (if (supportsSourceLinks) "&include_source_links=true" else "") +
                        (if (supportsOvernight) "&include_overnight=true" else ""), null)
                }.getOrElse {
                    throw IllegalStateException("客流同步下载失败（页${page + 1}，游标$before；本机数据保留）：${it.message}", it)
                }
                pullPages++
                val changes = response.getJSONArray("changes")
                val next = response.getLong("next_cursor")
                if (!CustomerSyncCursorPolicy.progresses(
                        before, next, changes.length(), response.optBoolean("has_more"))) {
                    throw IllegalStateException(
                        "客流同步游标异常：下载页${page + 1}，当前=$before，下一页=$next，" +
                            "记录=${changes.length()}（本机数据保留）")
                }
                runCatching { applyRemote(context, db, bookId, changes, next) }
                    .getOrElse {
                        throw IllegalStateException(
                            "客流同步应用下载数据失败（页${page + 1}，本机事务回滚）：${it.message}", it)
                    }
                totalDownload += changes.length()
                if (!response.optBoolean("has_more")) return
            }
            throw IllegalStateException("客流云端变化超过单次安全页数，保留游标稍后重试")
        }

        // Only the position's natural-day helper may be invalidated by an
        // official deleted sale. Collector-level mornings must be retained.
        reconcileDeletedBusinessOvernight(context, db, bookId)
        // Download before upload so an offline device sees server additions.
        pull()
        var uploaded = 0
        var existingBatchMetadata = 0
        var manualReplayAttempted = false
        if (canWrite) {
            val importBatchSnapshot = db.getPaymentImportBatches(1_000_000)
            for (page in 0 until 400) {
                val batch = pending(context, db, bookId, MAX_BATCH, supportsCollector,
                    supportsAnalysis, supportsSettings, supportsSourceLinks,
                    supportsOvernight, supportsCashDeduction, importBatchSnapshot)
                if (batch.isEmpty()) break
                val body = JSONObject().put("items", JSONArray().apply {
                    batch.forEach { put(it.json()) }
                })
                val uploadAttempt = runCatching { request("POST", "$endpoint/push", body) }
                if (uploadAttempt.isFailure) {
                    val failure = uploadAttempt.exceptionOrNull()
                        ?: IllegalStateException("未知客流上传错误")
                    val description = failure.message.orEmpty()
                    val isVersionConflict = description.contains("409") ||
                        description.contains("其他设备修改") ||
                        description.contains("conflict", ignoreCase = true)
                    var replayReason = ""
                    if (!manualReplayAttempted && isVersionConflict) {
                        manualReplayAttempted = true
                        val targetKeys = batch.filter {
                            it.kind in setOf("OVERNIGHT", "NATURAL") &&
                                description.contains(it.key)
                        }.map { it.key }.toSet()
                        val report = reconcileIdenticalManualConflict(
                            context, bookId, database, endpoint, batch, request, targetKeys)
                        if (report.recovered > 0) continue
                        replayReason = "自动核对：${report.reason}；"
                    }
                    throw IllegalStateException(
                        "${replayReason}客流同步上传失败（批次${page + 1}，本机待上传记录保留）：" +
                            "${failure.message}", failure)
                }
                val response = uploadAttempt.getOrThrow()
                pushBatches++
                val confirmed = response.getJSONArray("items")
                if (confirmed.length() != batch.size) throw IllegalStateException("服务器账单确认笔数异常")
                // Some servers report CAS conflicts per item rather than HTTP 409.
                // Resolve only business-identical manual rows, then retry the
                // whole batch idempotently; other conflict types still fail.
                val hasManualConflict = batch.indices.any { index ->
                    confirmed.getJSONObject(index).optString("status") == "conflict" &&
                        batch[index].kind in setOf("OVERNIGHT", "NATURAL")
                }
                if (hasManualConflict && !manualReplayAttempted) {
                    manualReplayAttempted = true
                    val targetKeys = batch.indices.filter { index ->
                        confirmed.getJSONObject(index).optString("status") == "conflict"
                    }.map { batch[it].key }.toSet()
                    val report = reconcileIdenticalManualConflict(
                        context, bookId, database, endpoint, batch, request, targetKeys)
                    if (report.recovered > 0) continue
                    throw IllegalStateException(
                        "客流自动核对未解决：${report.reason}（本机数据保留）")
                }
                database.beginTransaction()
                try {
                    for (index in batch.indices) {
                        val res = confirmed.getJSONObject(index)
                        val item = batch[index]
                        if (res.getString("kind") != item.kind || res.getString("key") != item.key) {
                            throw IllegalStateException("账单云端响应交易键不一致")
                        }
                        val state = res.optString("status")
                        val revision = res.optLong("revision", 0L)
                        when {
                            state in setOf("accepted", "unchanged", "updated") -> {
                                if (revision <= 0L) {
                                    throw IllegalStateException("客流同步服务端版本号无效：${item.kind}")
                                }
                                ack(database, item.kind, item.key, item.hash, revision)
                                uploaded++
                            }
                            // The SHA-256 of the SAME source file remains stable, but
                            // re-importing after parser fixes changes per-file counters
                            // (accepted_rows / ignored_rows / coverage). Server V1.0.22
                            // keeps BATCH metadata immutable and responds "conflict".
                            // Acknowledge only the identity-confirmed BATCH as REMOTE:
                            // we never claim differing counters match or overwrite
                            // the original cloud version. Actual RECEIPT conflicts stay
                            // hard errors, so money/time mismatches cannot be ignored.
                            CustomerBatchConflictPolicy.existingFileMetadata(
                                kind = item.kind,
                                key = item.key,
                                platform = item.payload.optString("platform"),
                                fileHash = item.payload.optString("file_hash"),
                                status = state,
                                revision = revision
                            ) -> {
                                ack(database, item.kind, item.key, "REMOTE", revision)
                                existingBatchMetadata++
                            }
                            else -> throw IllegalStateException(
                                "客流同步未获确认：${item.kind}|${item.key}；" +
                                    "服务器状态=${state.ifBlank { "未知" }}（本机数据保留）"
                            )
                        }
                    }
                    database.setTransactionSuccessful()
                } finally { database.endTransaction() }
                if (batch.size < MAX_BATCH) break
            }
            if (pending(context, db, bookId, 1, supportsCollector,
                supportsAnalysis, supportsSettings, supportsSourceLinks,
                supportsOvernight,supportsCashDeduction).isNotEmpty()) {
                throw IllegalStateException("待同步客流记录较多，已分批上传，仍有未确认记录")
            }
        }
        // The first pull already fetched the current server cursor. Only
        // locally submitted batches can require a second read-after-write.
        // Avoid one redundant HTTP round-trip for the common no-op/read-only
        // sync case; the next invocation still catches concurrent changes.
        if (CustomerSyncPullPolicy.needsPostUploadPull(pushBatches)) pull()
        val status = context.getSharedPreferences("customer_cloud_sync_status_v1", Context.MODE_PRIVATE)
        val unsyncedCollector = !supportsCollector &&
            db.getCustomerBillCollectorAssignments().isNotEmpty()
        val issues = mutableListOf<String>()
        if (unsyncedCollector) issues += "服务器不支持账单收款人关联同步"
        val unsyncedAnalysis = !supportsAnalysis && database.rawQuery(
            "SELECT 1 FROM customer_payment_transaction " +
                "WHERE analysis_excluded=1 OR analysis_included_override=1 LIMIT 1", null
        ).use { it.moveToFirst() }
        if (unsyncedAnalysis) issues += "人工排除/计入未同步"
        val currentSettings = db.getCustomerAnalysisSettings()
        if (!supportsSettings && (!currentSettings.excludeLargePayments ||
                kotlin.math.abs(currentSettings.largePaymentThreshold - 2000.0) > 0.001)) {
            issues += "大额收款过滤设置未同步"
        }
        val overlap = !supportsSourceLinks && database.rawQuery("""
            SELECT 1 FROM customer_payment_source_link
            GROUP BY platform,dedupe_key HAVING COUNT(*)>1 LIMIT 1
        """.trimIndent(), null).use { it.moveToFirst() }
        if (overlap) issues += "重叠账单来源关联尚未同步"
        if (!supportsOvernight) {
            val local=OvernightReceiptDraftStore(context,bookId)
            if(local.snapshots().isNotEmpty() || local.naturalDrafts().isNotEmpty())
                issues += "服务器尚未升级跨日收款同步 V1.0.23，凌晨记录仍仅保存在本机"
        }
        if (canWrite) CustomerCashConflictStore.clear(context, bookId)
        status.edit().putLong("last_$bookId", System.currentTimeMillis())
            .putInt("uploaded_$bookId", uploaded)
            .putString("error_$bookId", issues.joinToString("；"))
            .apply()
        return Result(
            uploaded, totalDownload,
            android.os.SystemClock.elapsedRealtime() - startedAt,
            pushBatches, pullPages, existingBatchMetadata
        )
    }

    fun syncStatus(context: Context, bookId: String): String {
        val ts = context.getSharedPreferences("customer_cloud_sync_status_v1", Context.MODE_PRIVATE)
            .getLong("last_$bookId", 0L)
        val error = context.getSharedPreferences("customer_cloud_sync_status_v1", Context.MODE_PRIVATE)
            .getString("error_$bookId", "").orEmpty()
        return when {
            error.isNotBlank() -> "客流同步待处理：$error"
            ts > 0L -> "已连接客流云同步"
            else -> "本机未同步"
        }
    }
}
