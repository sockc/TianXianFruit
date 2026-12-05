package com.tianxian.fruit.shared

/** Keep presence distinct before a table-specific legacy default is considered. */
enum class FieldPresence { MISSING, NULL, VALID, INVALID }
data class NumericRead(val presence: FieldPresence, val value: Double? = null)

/** Caller must preserve the JSON primitive type; never send a bool as a number. */
object ReadCompatibility {
    fun numeric(present: Boolean, explicitNull: Boolean, numericValue: Double?): NumericRead =
        when {
            !present -> NumericRead(FieldPresence.MISSING)
            explicitNull -> NumericRead(FieldPresence.NULL)
            numericValue == null || !numericValue.isFinite() -> NumericRead(FieldPresence.INVALID)
            else -> NumericRead(FieldPresence.VALID, numericValue)
        }

    // Only the audited historical DEFAULT 0 fields use this rule.
    // Explicit null or invalid value is not a missing field.
    fun legacyMissingZero(field: NumericRead): Double? = when (field.presence) {
        FieldPresence.MISSING -> 0.0
        FieldPresence.VALID -> field.value?.takeIf { it.isFinite() }
        else -> null
    }
}

enum class ReplayDecision { APPLY, IGNORE_OLDER, IDENTICAL, CONFLICT, INVALID }

/** A conservative shadow policy, not a replacement for current platform replay. */
object ReadReplayPolicy {
    fun decide(previousVersion: Long?, incomingVersion: Long, sameContent: Boolean): ReplayDecision =
        when {
            incomingVersion <= 0 || (previousVersion != null && previousVersion <= 0) -> ReplayDecision.INVALID
            previousVersion == null || incomingVersion > previousVersion -> ReplayDecision.APPLY
            incomingVersion < previousVersion -> ReplayDecision.IGNORE_OLDER
            sameContent -> ReplayDecision.IDENTICAL
            else -> ReplayDecision.CONFLICT
        }
}
