package com.tianxian.fruit.shared

/** Read-only cross-platform identity boundary. No ID generation or remapping. */
object ExactLedgerIdentity {
    const val MAX_EXACT_DOUBLE_ID = 9_007_199_254_740_991L
    const val MAX_EXACT_FLOAT_ID = 16_777_215L

    fun positiveInteger(value: Long): Long? = value.takeIf { it > 0 }

    // Match Android's legacy string grammar, including integral decimal suffix.
    // Do not parse via Double; adjacent Int64 values must remain distinct.
    fun positiveText(raw: String): Long? {
        if (raw.length !in 1..32 || !raw.matches(Regex("[0-9]+(?:\\.0+)?"))) return null
        return raw.substringBefore('.').toLongOrNull()?.let(::positiveInteger)
    }

    fun positiveDouble(raw: Double): Long? =
        if (raw.isFinite() && raw > 0 && raw <= MAX_EXACT_DOUBLE_ID.toDouble() && raw % 1.0 == 0.0)
            raw.toLong() else null

    fun positiveFloat(raw: Float): Long? =
        if (raw.isFinite() && raw > 0 && raw <= MAX_EXACT_FLOAT_ID.toFloat() && raw % 1f == 0f)
            raw.toLong() else null

    // Exact predicate from Android MasterRecordIdentity.remoteIdentityValid.
    fun remoteIdentityValid(remoteId: Long, existingId: Long?, occupiedByOther: Boolean): Boolean =
        remoteId > 0 && (existingId == null || existingId == remoteId) && !occupiedByOther
}
