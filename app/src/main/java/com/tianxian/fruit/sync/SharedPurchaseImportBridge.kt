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

    fun run(context: Context, db: AppDatabase, session: CloudSession, book: String,
        device: String, active: () -> Boolean): Int {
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
                if (!name.startsWith("seal:")) null
                else if (value is Long && (value == Long.MAX_VALUE || (wall >= value && wall - value < 60_000L))) name.removePrefix("seal:")
                else null
            }.toSet()
            for (seal in db.sharedPurchaseSourceSeals(skip, 20)) {
                if (!active()) return 0
                val sid = seal.getJSONObject("order").getString("sync_id")
                try {
                    if (api.sealSource(book, device, seal)) prefs.edit().putLong("seal:$sid", Long.MAX_VALUE).apply()
                    else prefs.edit().putLong("seal:$sid", wall).apply()
                } catch (e: CloudApiException) {
                    if (e.statusCode == 401) return 0
                    prefs.edit().putLong("seal:$sid", wall).apply()
                } catch (e: Exception) {
                    prefs.edit().putLong("seal:$sid", wall).apply()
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
        val work = api.importWork(book, cursor)
        var imported = 0
        var attempted = 0
        for (s in work.scopes) {
            if (!active() || db.getPendingSyncChangeCount() != 0 || db.getManualSyncConflictCount() != 0) break
            val candidates = try { api.importCandidates(s.invitationId, book, s.sourceBookId, s.date) }
                catch (e: CloudApiException) {
                    if (e.statusCode == 401) return imported
                    continue
                } catch (_: Exception) { break }
            for (candidate in candidates.filter { it.status == "READY_FOR_IMPORT" && it.admissionDigest != null }) {
                if (attempted >= 20 || !active() || db.getPendingSyncChangeCount() != 0 ||
                    db.getManualSyncConflictCount() != 0) break
                attempted++
                try {
                    if (api.importOrder(book, device, s, candidate)) imported++
                } catch (e: CloudApiException) {
                    if (e.statusCode == 401) return imported
                    // A stale admission digest or a protected date never blocks
                    // a different eligible order. The next scan reads afresh.
                } catch (_: Exception) {
                    // Unknown POST result: never synthesize a local order or retry
                    // the stale body; read the authoritative receipt next time.
                    return imported
                }
            }
            if (attempted >= 20) break
        }
        // Rotate across dates on later syncs, then wrap. A missing page does not
        // discard orders: server discovery is recalculated from originals/receipts.
        val next = work.next
        prefs.edit().apply {
            if (next == null) remove("work:date").remove("work:invitation")
            else putString("work:date", next.date).putString("work:invitation", next.invitationId)
        }.apply()
        if (imported > 0) SharedPurchaseRefreshBus.publish(session, book)
        return imported
    }
}
