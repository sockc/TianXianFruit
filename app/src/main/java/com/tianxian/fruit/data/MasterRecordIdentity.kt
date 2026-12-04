package com.tianxian.fruit.data

import java.util.UUID
import java.math.BigDecimal

/**
 * The Android new-record namespace [2^48, 2^49) is disjoint from the server
 * new-record namespace [2^50, 2^51). Both fit lossless JSON/JS integer encoding.
 * Random IDs reduce independent-device collisions; they are not a proof
 * of global uniqueness. The server must reject a conflicting identity.
 */
internal object MasterRecordIdentity {
    val tables = setOf("fruit", "store", "partner", "profit_rule")
    // Historical SQLite IDs are signed 64-bit integers. Keep the floating
    // representation bound separate from the legal identity range.
    const val MAX_EXACT_WIRE_ID: Long = Long.MAX_VALUE
    private const val MAX_EXACT_DOUBLE_ID: Long = (1L shl 53) - 1L
    private const val MAX_EXACT_FLOAT_ID: Long = (1L shl 24) - 1L

    // These numeric IDs participate in cross-table foreign keys. Do not
    // silently retain a local ID when a remote sync identity disagrees.
    fun remoteIdentityValid(remoteId: Long, existingId: Long?, occupiedByOther: Boolean): Boolean =
        remoteId in 1L..MAX_EXACT_WIRE_ID &&
            (existingId == null || existingId == remoteId) && !occupiedByOther
    const val ANDROID_MIN: Long = 1L shl 48
    const val ANDROID_MAX_EXCLUSIVE: Long = 1L shl 49
    const val SERVER_MIN: Long = 1L shl 50
    const val SERVER_MAX_EXCLUSIVE: Long = 1L shl 51

    // Parse the wire value before ContentValues conversions can truncate it.
    fun exactWireId(raw: Any?): Long? {
        if (raw !is Number && raw !is String) return null
        // A floating value outside its consecutive integer range cannot
        // certify which original integer was transmitted. Never round it.
        if (raw is Double && (!raw.isFinite() || raw <= 0 || raw > MAX_EXACT_DOUBLE_ID.toDouble() || raw % 1.0 != 0.0)) return null
        if (raw is Float && (!raw.isFinite() || raw <= 0 || raw > MAX_EXACT_FLOAT_ID.toFloat() || raw % 1f != 0f)) return null
        val text = raw.toString()
        if (text.length > 32 || (raw is String && !text.matches(Regex("[0-9]+(?:\\.0+)?")))) return null
        val value = runCatching { BigDecimal(text).longValueExact() }.getOrNull()
        return value?.takeIf { it in 1L..MAX_EXACT_WIRE_ID }
    }

    fun androidId(uuid: UUID): Long =
        ANDROID_MIN or (uuid.leastSignificantBits and (ANDROID_MIN - 1L))
}
