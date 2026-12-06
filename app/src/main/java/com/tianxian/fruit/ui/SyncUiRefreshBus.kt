package com.tianxian.fruit.ui

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import com.tianxian.fruit.sync.SyncRefreshPolicy

/** UI-thread-only publication. Each ledger/module keeps its own monotonic
 * generation so conflated callbacks cannot lose an earlier invalidation. */
object SyncUiRefreshBus {
    val version = mutableIntStateOf(0)
    private val moduleVersions = mutableStateMapOf<Pair<String, String>, Int>()

    fun dataVersion(bookId: String, module: String): Int =
        moduleVersions[bookId to module] ?: 0

    fun publish(bookId: String, changedTables: Set<String>? = null) {
        SyncRefreshPolicy.affected(changedTables).forEach { module ->
            val key = bookId to module
            moduleVersions[key] = (moduleVersions[key] ?: 0) + 1
        }
        version.intValue++
    }
}
