package com.tianxian.fruit.sync

import java.security.MessageDigest
import java.util.UUID

/** Match only the exact deterministic V84 source-derived mirror identities.
 * Restrict inputs to canonical UUIDs and safe ASCII sync IDs so the JSON bytes
 * are identical to Python stable_digest (no escaping or Unicode ambiguity).
 * Used solely for progress presentation, never for accounting or admission.
 */
internal object SharedPurchaseProgressDedup {
    private fun uuid(v: String) = runCatching { UUID.fromString(v).toString()==v }.getOrDefault(false)
    private fun identity(v: String) = v.matches(Regex("^[A-Za-z0-9._:-]{1,80}$"))
    private fun mirror(dest: String, source: String, order: String, kind: String, line: String): String {
        val json=listOf(dest,source,order,kind,line).joinToString(",",prefix="[",postfix="]") { "\"$it\"" }
        val hex=MessageDigest.getInstance("SHA-256").digest(json.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        return "shared-import-v84-"+hex.take(60)
    }
    // Exact source-derived identity, never match by name, amount or buyer.
    fun matchesMirror(dest: String,source: String,order: String,line: String,
                      mirrorOrder: String,mirrorItem: String): Boolean {
        if (!uuid(dest) || !uuid(source) || dest==source || !identity(order) || !identity(line)) return false
        return mirrorOrder==mirror(dest,source,order,"order","") &&
            mirrorItem==mirror(dest,source,order,"item",line)
    }
    fun isAccounted(dest: String,source: String,order: String,line: String,
                    active: Map<String,Set<String>>): Boolean {
        if (!uuid(dest) || !uuid(source) || dest==source || !identity(order) || !identity(line)) return false
        val header=mirror(dest,source,order,"order","")
        val member=mirror(dest,source,order,"item",line)
        return active[header]?.contains(member)==true
    }
}
