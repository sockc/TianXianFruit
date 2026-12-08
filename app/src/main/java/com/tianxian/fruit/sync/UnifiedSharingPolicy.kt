package com.tianxian.fruit.sync

/**
 * Client-side V1.5 sharing contract. Never grants server access.
 * Only a current authoritative, direct owner grant may enable shared actions.
 * Existing purchase collaboration remains independent until migration is verified.
 */
internal enum class SharingModule { INVENTORY, PURCHASE, BUSINESS }
internal enum class SharingAccess { NONE, VIEW, EDIT }
internal enum class SharingMapping { PRODUCT, UNIT, WAREHOUSE, PAYER, LOCATION, COLLECTOR }

internal data class SharingGrantKey(
    val sourceBook: String,
    val recipientBook: String,
    val module: SharingModule
) {
    fun valid() = sourceBook.isNotBlank() && recipientBook.isNotBlank() &&
        sourceBook != recipientBook
}

internal data class SharingGrant(
    val key: SharingGrantKey,
    val access: SharingAccess,
    val revision: Long,
    val accepted: Boolean,
    val costVisible: Boolean = false
)

internal data class SharingReceiptKey(
    val recipientBook: String,
    val sourceBook: String,
    val module: SharingModule,
    val originalRecordId: String
) {
    fun valid() = SharingGrantKey(sourceBook, recipientBook, module).valid() &&
        originalRecordId.isNotBlank()
}

internal object UnifiedSharingPolicy {
    // Missing, duplicate, stale, or unverified grants fail closed.
    // Do not derive grants from invitation paths or from another recipient.
    fun access(key: SharingGrantKey, grants: List<SharingGrant>,
               authoritative: Boolean): SharingAccess {
        if (!authoritative || !key.valid()) return SharingAccess.NONE
        val grant = grants.singleOrNull { it.key == key } ?: return SharingAccess.NONE
        return if (grant.accepted && grant.revision > 0) grant.access else SharingAccess.NONE
    }

    fun canRequestGrant(ownerBook: String, key: SharingGrantKey,
                        verifiedOwnedBooks: Set<String>): Boolean =
        key.valid() && ownerBook == key.sourceBook && ownerBook in verifiedOwnedBooks

    fun canViewCost(key: SharingGrantKey, grants: List<SharingGrant>,
                    authoritative: Boolean): Boolean =
        key.module == SharingModule.INVENTORY &&
            access(key, grants, authoritative) != SharingAccess.NONE &&
            grants.singleOrNull { it.key == key }?.costVisible == true

    fun canEdit(key: SharingGrantKey, grants: List<SharingGrant>,
                authoritative: Boolean, locked: Boolean,
                expectedRevision: Long): Boolean =
        !locked && expectedRevision > 0 &&
            access(key, grants, authoritative) == SharingAccess.EDIT &&
            grants.singleOrNull { it.key == key }?.revision == expectedRevision

    fun requiredMappings(module: SharingModule, warehouseTracked: Boolean): Set<SharingMapping> =
        when (module) {
            SharingModule.INVENTORY -> setOf(SharingMapping.PRODUCT, SharingMapping.UNIT) +
                if (warehouseTracked) setOf(SharingMapping.WAREHOUSE) else emptySet()
            SharingModule.PURCHASE -> setOf(SharingMapping.PRODUCT, SharingMapping.UNIT, SharingMapping.PAYER)
            SharingModule.BUSINESS -> setOf(SharingMapping.LOCATION, SharingMapping.COLLECTOR)
        }

    // First import only. Updates must target an existing exact receipt and
    // recheck revision, authority and all linked settlement locks on the server.
    fun canFirstImport(key: SharingReceiptKey, grants: List<SharingGrant>,
                       authoritative: Boolean, enabled: Boolean,
                       mappings: Set<SharingMapping>, warehouseTracked: Boolean,
                       validAccountingBasis: Boolean, locked: Boolean,
                       existing: Set<SharingReceiptKey>): Boolean =
        key.valid() && enabled && !locked && validAccountingBasis &&
            access(SharingGrantKey(key.sourceBook, key.recipientBook, key.module),
                grants, authoritative) != SharingAccess.NONE &&
            mappings.containsAll(requiredMappings(key.module, warehouseTracked)) &&
            key !in existing

    // A shared aggregate uses original identity, never invitation or local ID.
    fun distinctOriginals(rows: Iterable<SharingReceiptKey>): Set<Triple<String, SharingModule, String>> =
        rows.filter { it.valid() }.map { Triple(it.sourceBook, it.module, it.originalRecordId) }.toSet()
}
