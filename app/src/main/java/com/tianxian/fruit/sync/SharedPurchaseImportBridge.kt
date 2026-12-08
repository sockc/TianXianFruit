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
    private val quietSweeps = SharedImportQuietSweepPolicy()
    private val delta = SharedImportDeltaPolicy()
    private fun scope(session: CloudSession, book: String) =
        MessageDigest.getInstance("SHA-256").digest(
            "${session.baseUrl.trimEnd('/')}|${session.username}|$book".toByteArray(Charsets.UTF_8)
        ).joinToString("") { "%02x".format(it) }

    // Request a new authenticated sweep, never a financial write.
    private val refreshHints = ConcurrentHashMap.newKeySet<String>()
    internal fun requestRefresh(session: CloudSession, book: String) {
        refreshHints.add("${scope(session, book)}|${session.token}")
    }

    // Each distinct exact member/version set gets its own cache key. The
    // old per-order permanent cache cannot suppress a later source edit.
    internal fun sealKey(seal: org.json.JSONObject): String =
        MessageDigest.getInstance("SHA-256").digest(seal.toString().toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    enum class Outcome { NONE, IMPORTED, NEEDS_READBACK, MORE_WORK, RETRY }
    private class Metrics {
        var requests = 0
        var scopes = 0
        var seals = 0
        var attempts = 0
        var ordersInspected = 0
    }

    fun run(context: Context, db: AppDatabase, session: CloudSession, book: String,
        device: String, active: () -> Boolean,
        write: (() -> Boolean?) -> Boolean?): Outcome {
        val started = SystemClock.elapsedRealtime()
        val metrics = Metrics()
        var outcome: Outcome? = null
        try {
            return scan(context, db, session, book, device, active, write, metrics).also { outcome = it }
        } finally {
            android.util.Log.i("TianXianSync", "sharedImportMs=${SystemClock.elapsedRealtime() - started} " +
                "sharedRequests=${metrics.requests} scopes=${metrics.scopes} seals=${metrics.seals} " +
                "ordersInspected=${metrics.ordersInspected} importAttempts=${metrics.attempts} outcome=${outcome?.name ?: "FAILED"}")
        }
    }

    private fun scan(context: Context, db: AppDatabase, session: CloudSession, book: String,
        device: String, active: () -> Boolean,
        write: (() -> Boolean?) -> Boolean?, metrics: Metrics): Outcome {
        if (!active()) return Outcome.RETRY
        val api = SimpleSharedPurchaseClient(session)
        val key = scope(session, book)
        // Token stays in process memory only; never saved in preference keys.
        val capKey = "$key|${session.token}"
        val now = SystemClock.elapsedRealtime()
        val caps = cache[capKey]?.takeIf { now - it.at < 120_000L }?.capabilities ?: run {
            if (cache.size > 20) cache.clear()
            metrics.requests++
            api.capabilities().also { cache[capKey] = Cached(now, it) }
        }
        if (!active()) return Outcome.RETRY
        if (!caps.enabled) return Outcome.NONE
        val prefs = context.getSharedPreferences("shared_purchase_import_v84_$key", Context.MODE_PRIVATE)
        if (caps.sourceSeal) {
            val wall = System.currentTimeMillis()
            val skip = prefs.all.mapNotNull { (name, value) ->
                if (!name.startsWith("seal-v2:")) null
                else if (value is Long && (value == Long.MAX_VALUE || (wall >= value && wall - value < 60_000L))) name.removePrefix("seal-v2:")
                else null
            }.toSet()
            for (seal in db.sharedPurchaseSourceSeals(skip, SharedImportScanPolicy.maxAttempts)) {
                if (!active()) return Outcome.RETRY
                val sid = sealKey(seal)
                try {
                    val sealed = write {
                        if (!active()) null else {
                            metrics.requests++
                            metrics.seals++
                            api.sealSource(book, device, seal)
                        }
                    } ?: return Outcome.RETRY
                    if (sealed) prefs.edit().putLong("seal-v2:$sid", Long.MAX_VALUE).apply()
                    else prefs.edit().putLong("seal-v2:$sid", wall).apply()
                } catch (e: CloudApiException) {
                    if (e.statusCode == 401) return Outcome.NONE
                    prefs.edit().putLong("seal-v2:$sid", wall).apply()
                    if (SharedImportScanPolicy.transientStatus(e.statusCode)) return Outcome.RETRY
                } catch (e: Exception) {
                    prefs.edit().putLong("seal-v2:$sid", wall).apply()
                    // A failing transport should not trigger more import queries.
                    return Outcome.RETRY
                }
            }
        }
        if (!caps.automaticImport) return Outcome.NONE
        if (!active() || db.getPendingSyncChangeCount() != 0 ||
            db.getManualSyncConflictCount() != 0) return Outcome.RETRY
        val ledgerCursor = db.getServerCursor()
        val forced = refreshHints.remove(capKey)
        if (forced) {
            // Scan positions only, never the ledger/pull cursor or business outbox.
            prefs.edit().remove("work:date").remove("work:invitation")
                .remove("scan:scope").remove("scan:order").remove("scan:mode").apply()
            delta.forget(capKey)
        }
        if (!forced && quietSweeps.shouldDefer(capKey, ledgerCursor, SystemClock.elapsedRealtime())) return Outcome.NONE
        metrics.requests++
        val pref = api.importPreference(book)
        if (!pref.enabled || !pref.automaticAvailable) return Outcome.NONE
        val cursor = prefs.getString("work:date", null)?.let { date ->
            prefs.getString("work:invitation", null)?.let { SimpleSharedPurchaseClient.ImportCursor(date, it) }
        }
        if (!active()) return Outcome.RETRY
        // Resume markers belong exclusively to the ordinary unfiltered sweep.
        // A delta sweep never persists its pagination or candidate position.
        val fresh = cursor == null && prefs.getString("scan:scope", null) == null
        var discoveryState: Map<String, String>? = null
        var changed: Set<String>? = null
        if (caps.deltaDiscovery && fresh && !forced) {
            discoveryState = try {
                metrics.requests++
                api.importWorkState(book)
            } catch (_: Exception) { null }
            if (!active()) return Outcome.RETRY
            if (discoveryState != null)
                changed = delta.changedSources(capKey, discoveryState, SystemClock.elapsedRealtime())
            else delta.forget(capKey)
        } else delta.forget(capKey)
        if (changed != null && changed.isEmpty()) {
            quietSweeps.markQuiet(capKey, ledgerCursor, SystemClock.elapsedRealtime())
            return Outcome.NONE
        }
        metrics.requests++
        var filtered = changed != null
        var work = if (filtered) {
            try { api.importWork(book, null, changed) }
            catch (_: Exception) {
                delta.forget(capKey)
                filtered = false
                metrics.requests++
                api.importWork(book, cursor)
            }
        } else api.importWork(book, cursor)
        if (!active()) return Outcome.RETRY
        if (filtered && (work.next != null || work.scopes.size > SharedImportScanPolicy.maxScopes)) {
            // Large filtered results fall back to the normal persisted sweep.
            delta.forget(capKey)
            filtered = false
            discoveryState = null
            metrics.requests++
            work = api.importWork(book, cursor)
        }
        if (!active()) return Outcome.RETRY
        var attempted = 0
        var scopesRead = 0
        var hadReady = false
        var skippedScope = false
        fun savePage(after: SimpleSharedPurchaseClient.ImportCursor?) {
            if (!active() || filtered) return
            prefs.edit().apply {
                if (after == null) remove("work:date").remove("work:invitation")
                else putString("work:date",after.date).putString("work:invitation",after.invitationId)
                remove("scan:scope").remove("scan:order").remove("scan:mode")
            }.apply()
        }
        fun clean(): Boolean = active() && db.getPendingSyncChangeCount() == 0 &&
            db.getManualSyncConflictCount() == 0
        for (s in work.scopes) {
            if (!clean()) return Outcome.RETRY
            if (scopesRead >= SharedImportScanPolicy.maxScopes ||
                attempted >= SharedImportScanPolicy.maxAttempts) return Outcome.MORE_WORK
            scopesRead++
            metrics.scopes++
            metrics.requests++
            val scopeKey = "${s.date}|${s.invitationId}|${s.sourceBookId}"
            val storedAfter = prefs.getString("scan:order",null).takeIf { prefs.getString("scan:scope",null)==scopeKey }
            val storedMode = prefs.getString("scan:mode",null)
            var paged = caps.orderCandidatePage
            var nextOrder: String? = null
            // Cursors from the legacy UTF-16 sort and the new server keyset
            // must not be interchanged. When mode changes, restart this scope.
            var after = storedAfter.takeIf {
                !filtered && (if (paged) storedMode == SharedImportOrderPagePolicy.mode else storedMode == null)
            }
            val candidates = try {
                if (paged) {
                    val page = try {
                        api.importCandidatePage(s.invitationId,book,s.sourceBookId,s.date,after)
                    } catch (e: CloudApiException) {
                        if (e.statusCode !in setOf(404,405,409,422)) throw e
                        // Server rollback or unusable page: full scope read,
                        // never reuse a cursor from another ordering mode.
                        paged = false
                        after = null
                        delta.forget(capKey)
                        discoveryState = null
                        metrics.requests++
                        null
                    }
                    if (page != null) {
                        nextOrder = page.next
                        page.orders
                    } else api.importCandidates(s.invitationId,book,s.sourceBookId,s.date)
                } else api.importCandidates(s.invitationId,book,s.sourceBookId,s.date)
            } catch (e: CloudApiException) {
                if (!SharedImportScanPolicy.maySkipScope(e.statusCode))
                    return if (e.statusCode in setOf(401,403,410,422)) Outcome.NONE else Outcome.RETRY
                skippedScope = true
                delta.forget(capKey)
                // Explicit revoked/forbidden scope: skip for this sweep, not forever.
                savePage(SimpleSharedPurchaseClient.ImportCursor(s.date,s.invitationId))
                continue
            } catch (_: Exception) { return Outcome.RETRY }
            if (!clean()) return Outcome.RETRY
            if (filtered && nextOrder != null) {
                // A large filtered scope must enter the ordinary resumable
                // sweep. Filtered discovery never advances persisted cursors.
                delta.forget(capKey)
                return Outcome.MORE_WORK
            }
            // Read-only status from the very same bounded scan; never authorize
            // a write or advance a ledger cursor from this UI observation.
            SharedPurchaseImportStatusBus.publish(session,book,s.sourceBookId,s.date,candidates)
            metrics.ordersInspected += candidates.size
            val ready = candidates.filter { it.status in setOf("READY_FOR_IMPORT","READY_FOR_CORRECTION","READY_FOR_RETRACTION") &&
                it.admissionDigest != null }
            if (ready.isNotEmpty()) {
                hadReady = true
                delta.forget(capKey)
            }
            if (ready.map { it.orderId }.distinct().size != ready.size) return Outcome.RETRY
            val remaining = if (paged) ready.map { it.orderId }
                else SharedImportScanPolicy.remaining(ready.map { it.orderId },after)
            for (id in remaining) {
                if (!clean()) return Outcome.RETRY
                if (attempted >= SharedImportScanPolicy.maxAttempts) return Outcome.MORE_WORK
                val candidate = ready.single { it.orderId == id }
                attempted++
                fun markAttempt() {
                    if (!active() || filtered) return
                    prefs.edit().putString("scan:scope",scopeKey).putString("scan:order",id).apply {
                        if (paged) putString("scan:mode",SharedImportOrderPagePolicy.mode)
                        else remove("scan:mode")
                    }.apply()
                }
                var dispatched = false
                try {
                    if (!db.sharedImportTargetReady(s.date)) {
                        if (!clean()) return Outcome.RETRY
                        markAttempt()
                        continue
                    }
                    val targetCursor = db.getServerCursor()
                    val imported = write {
                        if (!clean() || db.getServerCursor() != targetCursor || !db.sharedImportTargetReady(s.date)) null
                        else {
                            dispatched = true
                            metrics.requests++
                            metrics.attempts++
                            api.importOrder(book,device,s,candidate,targetCursor)
                        }
                    } ?: return Outcome.RETRY
                    if (imported) {
                        // Only the normal pull may establish successful readback.
                        // Leave the current marker unchanged so this scope is revisited.
                        return Outcome.IMPORTED
                    }
                    // Unverified response: preserve position and request authoritative readback.
                    return Outcome.NEEDS_READBACK
                } catch (e: CloudApiException) {
                    if (dispatched && (SharedImportScanPolicy.mustReadBack(e.statusCode,e.message.orEmpty()) ||
                            SharedImportScanPolicy.transientStatus(e.statusCode))) {
                        return Outcome.NEEDS_READBACK
                    }
                    if (e.statusCode !in setOf(409,422))
                        return if (dispatched) Outcome.NEEDS_READBACK else Outcome.RETRY
                    // A definite validation rejection may be rotated past for this
                    // sweep; a later sweep reevaluates authoritative candidate state.
                    markAttempt()
                } catch (_: Exception) {
                    // Unknown POST result, do not advance across this candidate.
                    return if (dispatched) Outcome.NEEDS_READBACK else Outcome.RETRY
                }
            }
            if (!clean()) return Outcome.RETRY
            if (paged && nextOrder != null) {
                // Every order on this page was examined, including those not
                // ready. Only now may we move the exact order cursor forward.
                prefs.edit().putString("scan:scope",scopeKey)
                    .putString("scan:order",nextOrder)
                    .putString("scan:mode",SharedImportOrderPagePolicy.mode).apply()
                return Outcome.MORE_WORK
            }
            // Only the final page may advance the outer date/invitation cursor.
            savePage(SimpleSharedPurchaseClient.ImportCursor(s.date,s.invitationId))
        }
        if (!clean()) return Outcome.RETRY
        savePage(work.next)
        if (work.next != null) return Outcome.MORE_WORK
        // Only the last page of a quiet sweep earns a short cooldown. A newer
        // ordinary cursor or new login immediately bypasses it. Never cache
        // authority or candidate admission; never persist this timing hint.
        if (clean() && work.next == null && !hadReady && !skippedScope) {
            val finishedAt = SystemClock.elapsedRealtime()
            quietSweeps.markQuiet(capKey, ledgerCursor, finishedAt)
            // Snapshot is taken BEFORE discovery. Any concurrent event will
            // differ on the next state read. Never adopt a partial page.
            if (fresh && discoveryState != null && work.scopes.size <= SharedImportScanPolicy.maxScopes)
                delta.completeQuiet(capKey, discoveryState, finishedAt, full = !filtered)
        }
        return Outcome.NONE
    }
}
