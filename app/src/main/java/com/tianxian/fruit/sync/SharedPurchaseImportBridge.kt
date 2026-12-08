package com.tianxian.fruit.sync

import android.content.Context
import com.tianxian.fruit.data.AppDatabase
import android.os.SystemClock
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/** Auxiliary, bounded work after a successful ordinary ledger sync.
 * All financial writes remain server-authoritative and capability-gated.
 * Never writes a second local copy of a server-created order. */
internal object SharedPurchaseImportBridge {
    private data class Cached(val at: Long, val capabilities: SimpleSharedPurchaseClient.Capabilities)
    private val cache = ConcurrentHashMap<String,Cached>()
    private fun scope(session: CloudSession, book: String) =
        MessageDigest.getInstance("SHA-256").digest(
            "${session.baseUrl.trimEnd('/')}|${session.username}|$book".toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }

    // Each distinct exact member/version set gets its own cache key. The
    // old per-order permanent cache cannot suppress a later source edit.
    internal fun sealKey(seal: org.json.JSONObject): String =
        MessageDigest.getInstance("SHA-256").digest(seal.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    fun run(context: Context, db: AppDatabase, session: CloudSession, book: String,
        device: String, active: () -> Boolean,
        write: (() -> Boolean?) -> Boolean?): Int {
        if (!active()) return 0
        val api = SimpleSharedPurchaseClient(session)
        val key = scope(session, book)
        // Token stays in process memory only; never saved in preference keys.
        val capKey = "$key|${session.token}"
        val now = SystemClock.elapsedRealtime()
        val caps = cache[capKey]?.takeIf { now - it.at < 120_000L }?.capabilities ?: run {
            if (cache.size > 20) cache.clear()
            api.capabilities().also { cache[capKey] = Cached(now, it) }
        }
        if (!caps.enabled || !active()) return 0
        val prefs = context.getSharedPreferences("shared_purchase_import_v84_$key", Context.MODE_PRIVATE)
        if (caps.sourceSeal) {
            val wall = System.currentTimeMillis()
            val skip = prefs.all.mapNotNull { (name, value) ->
                if (!name.startsWith("seal-v2:")) null
                else if (value is Long && (value == Long.MAX_VALUE || (wall >= value && wall - value < 60_000L))) name.removePrefix("seal-v2:")
                else null
            }.toSet()
            for (seal in db.sharedPurchaseSourceSeals(skip, SharedImportScanPolicy.maxAttempts)) {
                if (!active()) return 0
                val sid = sealKey(seal)
                try {
                    val sealed = write { if (active()) api.sealSource(book, device, seal) else null } ?: return 0
                    if (sealed) prefs.edit().putLong("seal-v2:$sid", Long.MAX_VALUE).apply()
                    else prefs.edit().putLong("seal-v2:$sid", wall).apply()
                } catch (e: CloudApiException) {
                    if (e.statusCode == 401) return 0
                    prefs.edit().putLong("seal-v2:$sid", wall).apply()
                } catch (e: Exception) {
                    prefs.edit().putLong("seal-v2:$sid", wall).apply()
                    // Network-wide errors should not turn into 20 blocking calls.
                    break
                }
            }
        }
        if (!caps.automaticImport || !active() || db.getPendingSyncChangeCount() != 0 ||
            db.getManualSyncConflictCount() != 0) return 0
        val pref = api.importPreference(book)
        if (!pref.enabled || !pref.automaticAvailable) return 0
        val cursor = prefs.getString("work:date", null)?.let { date ->
            prefs.getString("work:invitation", null)?.let { SimpleSharedPurchaseClient.ImportCursor(date, it) }
        }
        if (!active()) return 0
        val work = api.importWork(book, cursor)
        if (!active()) return 0
        var attempted = 0
        var scopesRead = 0
        fun savePage(after: SimpleSharedPurchaseClient.ImportCursor?) {
            if (!active()) return
            prefs.edit().apply {
                if (after == null) remove("work:date").remove("work:invitation")
                else putString("work:date",after.date).putString("work:invitation",after.invitationId)
                remove("scan:scope").remove("scan:order")
            }.apply()
        }
        fun clean(): Boolean = active() && db.getPendingSyncChangeCount() == 0 &&
            db.getManualSyncConflictCount() == 0
        for (s in work.scopes) {
            if (!clean() || scopesRead >= SharedImportScanPolicy.maxScopes ||
                attempted >= SharedImportScanPolicy.maxAttempts) return 0
            scopesRead++
            val scopeKey = "${s.date}|${s.invitationId}|${s.sourceBookId}"
            val candidates = try { api.importCandidates(s.invitationId,book,s.sourceBookId,s.date) }
                catch (e: CloudApiException) {
                    if (!SharedImportScanPolicy.maySkipScope(e.statusCode)) return 0
                    // Explicit revoked/forbidden scope: skip for this sweep, not forever.
                    savePage(SimpleSharedPurchaseClient.ImportCursor(s.date,s.invitationId))
                    continue
                } catch (_: Exception) { return 0 }
            val ready = candidates.filter { it.status in setOf("READY_FOR_IMPORT","READY_FOR_CORRECTION","READY_FOR_RETRACTION") &&
                it.admissionDigest != null }
            if (ready.map { it.orderId }.distinct().size != ready.size) return 0
            val after = prefs.getString("scan:order",null).takeIf { prefs.getString("scan:scope",null)==scopeKey }
            val remaining = SharedImportScanPolicy.remaining(ready.map { it.orderId },after)
            for (id in remaining) {
                if (!clean() || attempted >= SharedImportScanPolicy.maxAttempts) return 0
                val candidate = ready.single { it.orderId == id }
                attempted++
                fun markAttempt() {
                    if (!active()) return
                    prefs.edit().putString("scan:scope",scopeKey).putString("scan:order",id).apply()
                }
                try {
                    if (!db.sharedImportTargetReady(s.date)) {
                        if (!clean()) return 0
                        markAttempt()
                        continue
                    }
                    val targetCursor = db.getServerCursor()
                    val imported = write {
                        if (!clean() || db.getServerCursor() != targetCursor || !db.sharedImportTargetReady(s.date)) null
                        else api.importOrder(book,device,s,candidate,targetCursor)
                    } ?: return 0
                    if (imported) {
                        // Only the normal pull may establish successful readback.
                        // Leave the current marker unchanged so this scope is revisited.
                        SharedPurchaseRefreshBus.publish(session,book)
                        return 1
                    }
                    // Unverified response: preserve position, never assume no write.
                    SharedPurchaseRefreshBus.publish(session,book)
                    return 0
                } catch (e: CloudApiException) {
                    if (SharedImportScanPolicy.mustReadBack(e.statusCode,e.message.orEmpty())) {
                        SharedPurchaseRefreshBus.publish(session,book)
                        return 0
                    }
                    if (e.statusCode !in setOf(409,422)) return 0
                    // A definite validation rejection may be rotated past for this
                    // sweep; a later sweep reevaluates authoritative candidate state.
                    markAttempt()
                } catch (_: Exception) {
                    // Unknown POST result, do not advance across this candidate.
                    return 0
                }
            }
            // Advance only after every candidate in this scope was evaluated,
            // not after an interrupted page or exhausted request budget.
            savePage(SimpleSharedPurchaseClient.ImportCursor(s.date,s.invitationId))
        }
        savePage(work.next)
        return 0
    }
}
