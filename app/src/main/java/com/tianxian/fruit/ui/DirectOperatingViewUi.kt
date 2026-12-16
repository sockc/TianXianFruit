package com.tianxian.fruit.ui

import androidx.compose.runtime.Composable
import com.tianxian.fruit.sync.*

/** Original native ledger only; shared rows remain source view/edit data. */
@Composable
internal fun rememberDirectOperatingView(
    cloud: CloudSyncManager, book: LedgerBook, selected: String,
    dataVersion: Int, canViewBusiness: Boolean
): DirectOperatingViewV115.State = DirectOperatingViewV115.State(DirectOperatingViewV115.Source.NATIVE)

@Composable
internal fun NativeOperatingReportScope(book: LedgerBook, content: @Composable () -> Unit) {
    content()
}
