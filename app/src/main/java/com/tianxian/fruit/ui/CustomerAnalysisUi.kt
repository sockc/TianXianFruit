package com.tianxian.fruit.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.tianxian.fruit.data.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class CustomerRange(val label: String) {
    TODAY("单日"),
    LAST_7("近7天"),
    THIS_MONTH("本月"),
    LAST_30("近30天"),
    ALL("全部"),
    CUSTOM("自定义")
}

private enum class CustomerAnalysisTab(val label: String) {
    OVERVIEW("概览"),
    LOCATION("位置"),
    CUSTOMERS("客户"),
    RECORDS("账单")
}

private enum class CustomerDetailSection(val label: String) {
    REPEAT("复购"),
    RANKING("排行"),
    LIFECYCLE("生命周期")
}

private enum class CustomerRecordFilter(val label: String) {
    ALL("全部"),
    NORMAL("正常"),
    LARGE("大额"),
    EXCLUDED("已排除")
}

internal enum class CustomerPaymentPlatform(val label: String) {
    ALL("合并"), WECHAT("微信"), ALIPAY("支付宝")
}

internal enum class CustomerTrafficMetric(val label: String) {
    CUSTOMERS("可识别客户"),
    AMOUNT("金额"),
    PAYMENTS("笔数")
}

internal enum class CustomerDailyMetric(val label: String) {
    PAYMENTS("付款笔数"),
    AMOUNT("收款金额"),
    AVERAGE("笔均收款")
}

private enum class CustomerRankingMode(val label: String) {
    AMOUNT("消费金额"),
    VISITS("消费次数"),
    RECENT("最近消费"),
    STABILITY("稳定度")
}

/**
 * A single async snapshot prevents all-history SQLite queries and collector joins
 * from blocking Compose's main thread on each customer-analysis navigation.
 */
private data class CustomerAnalysisSnapshot(
    val sessions: List<CustomerTrafficSession>,
    val stores: List<StoreOption>,
    val storeAssignments: Map<String, String>,
    val receipts: List<CustomerPaymentRecord>,
    val dailyHistory: List<StoreDailyRecord>,
    val collectorByReceipt: Map<Long, String>,
    val collectorPartnerIds: Map<String, Long>,
    val attribution: CollectorStoreAttributionResult
)

@Composable
internal fun CustomerAnalysisContent(
    db: AppDatabase,
    dataVersion: Int,
    canImport: Boolean,
    ledgerId: String,
    initialDate: String? = null,
    initialStoreId: Long? = null,
    onChanged: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember(context, ledgerId) {
        context.getSharedPreferences("customer_analytics_filters_${ledgerId.hashCode()}", android.content.Context.MODE_PRIVATE)
    }
    val today = LocalDate.now()
    val routeDate = remember(initialDate) {
        initialDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
    val currentMonth =
        today.withDayOfMonth(1)

    var importing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var range by remember(ledgerId, initialDate) {
        mutableStateOf(
            if (routeDate != null) CustomerRange.TODAY else
                CustomerRange.entries.firstOrNull {
                    it.name == prefs.getString("range", "")
                } ?: CustomerRange.THIS_MONTH
        )
    }
    var monthAnchor by remember(ledgerId, initialDate) {
        mutableStateOf(
            runCatching { LocalDate.parse(prefs.getString("month", "") ?: "") }
                .getOrNull() ?: currentMonth
        )
    }
    var dayAnchor by remember(ledgerId, initialDate) {
        mutableStateOf(routeDate ?: runCatching {
            LocalDate.parse(prefs.getString("day", "") ?: "")
        }.getOrNull() ?: today)
    }
    // One visibility state shared by all four tabs; only user-driven vertical
    // scroll changes it. The tab row remains pinned so navigation never vanishes.
    val chromeExpanded = remember(ledgerId) { mutableStateOf(true) }
    val chromeDensity = LocalDensity.current
    val chromePolicy = remember(ledgerId, chromeDensity) {
        CustomerChromeScrollPolicy(
            hideThresholdPx = with(chromeDensity) { 72.dp.toPx() },
            showThresholdPx = with(chromeDensity) { 44.dp.toPx() }
        )
    }
    val chromeConnection = remember(chromeExpanded, chromePolicy) {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset, available: Offset, source: NestedScrollSource
            ): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                // Post-scroll observes actual child LazyColumn movement. At an
                // edge, use the remaining drag to let down-swipe expand too.
                val dy = if (abs(consumed.y) >= 0.5f) consumed.y else available.y
                chromePolicy.record(dy, chromeExpanded.value)?.let {
                    chromeExpanded.value = it
                }
                return Offset.Zero
            }
        }
    }
    val billListState = rememberLazyListState()
    var tab by remember { mutableStateOf(CustomerAnalysisTab.OVERVIEW) }
    var customerSection by remember { mutableStateOf(CustomerDetailSection.REPEAT) }
    var locationMetric by remember { mutableStateOf(CustomerDailyMetric.PAYMENTS) }
    var showRhythmDetails by remember { mutableStateOf(false) }
    var customStart by remember(ledgerId, initialDate) {
        mutableStateOf(runCatching { LocalDate.parse(prefs.getString("custom_start", "") ?: "") }
            .getOrNull() ?: today.withDayOfMonth(1))
    }
    var customEnd by remember(ledgerId, initialDate) {
        mutableStateOf(runCatching { LocalDate.parse(prefs.getString("custom_end", "") ?: "") }
            .getOrNull() ?: today)
    }
    var selectedPlatform by remember(ledgerId, initialDate) {
        mutableStateOf(if (routeDate != null) CustomerPaymentPlatform.ALL else
            CustomerPaymentPlatform.entries.firstOrNull {
                it.name == prefs.getString("platform", "")
            } ?: CustomerPaymentPlatform.ALL)
    }
    var selectedStoreId by remember(ledgerId, initialDate, initialStoreId) {
        // A business-title shortcut explicitly means ALL stores; a row shortcut
        // means its saved store. Only ordinary navigation restores last filters.
        mutableLongStateOf(
            if (routeDate != null) initialStoreId ?: 0L
            else prefs.getLong("store", 0L)
        )
    }
    LaunchedEffect(ledgerId, range, monthAnchor, dayAnchor, customStart, customEnd,
        selectedPlatform, selectedStoreId) {
        prefs.edit()
            .putString("range", range.name)
            .putString("month", monthAnchor.toString())
            .putString("day", dayAnchor.toString())
            .putString("custom_start", customStart.toString())
            .putString("custom_end", customEnd.toString())
            .putString("platform", selectedPlatform.name)
            .putLong("store", selectedStoreId)
            .apply()
    }
    var showStoreMenu by remember { mutableStateOf(false) }
    var showCalendarDialog by remember { mutableStateOf(false) }
    var onlyBusinessDays by remember(ledgerId) {
        mutableStateOf(prefs.getBoolean("location_business_days_only", true))
    }
    LaunchedEffect(ledgerId, onlyBusinessDays) {
        prefs.edit().putBoolean("location_business_days_only", onlyBusinessDays).apply()
    }
    var showBillStatus by remember { mutableStateOf(false) }
    var showImportCollectorPicker by remember { mutableStateOf(false) }
    var importingCollectorSyncId by remember { mutableStateOf("") }
    var editBatchCollector by remember { mutableStateOf<PaymentImportBatchRecord?>(null) }
    var selectedCollectorSyncId by remember { mutableStateOf("*") }
    var showCollectorMenu by remember { mutableStateOf(false) }
    var showMessageDetails by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    var locationEditTick by remember { mutableIntStateOf(0) }
    var showUnifiedStoreDialog by remember { mutableStateOf(false) }
    val snapshot by produceState<CustomerAnalysisSnapshot?>(
        initialValue = null, db, ledgerId, dataVersion, locationEditTick
    ) {
        value = withContext(Dispatchers.IO) {
            val sessions = db.getCustomerTrafficSessions()
            val stores = db.getStores()
            val storeAssignments = db.getCustomerStoreDayAssignments()
            val dailyHistory = db.getDailyRecordsBetween(null, null)
            val collectorByReceipt = db.getCustomerCollectorByReceiptId()
            val partnerIds = db.getCustomerCollectorPartnerIds()
            val rawPayments = db.getCustomerPayments()
            // Configured collectors take priority over store inference from
            // timestamps. An unresolved or conflicting collector must remain
            // unassigned rather than inheriting a time-only guess.
            val protectedCollectorIds = collectorByReceipt
                .filterValues { it.isNotBlank() }.keys
            val receipts = CustomerTrafficDeepDive.attributeBusinessDays(
                rawPayments, sessions, protectedCollectorIds
            )
            val attribution = CustomerCollectorStoreAttribution.resolve(
                receipts, dailyHistory, collectorByReceipt, partnerIds, sessions
            )
            CustomerAnalysisSnapshot(
                sessions, stores, storeAssignments,
                CustomerUnifiedStoreAttribution.apply(
                    attribution.rows, storeAssignments, stores, attribution.collectorMatchedIds
                ),
                dailyHistory, collectorByReceipt, partnerIds, attribution
            )
        }
    }
    if (snapshot == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }
    val loaded = snapshot!!
    val trafficSessions = loaded.sessions
    val enabledStores = loaded.stores
    val locationAssignments = loaded.storeAssignments
    val dailyHistory = loaded.dailyHistory
    val collectorByReceipt = loaded.collectorByReceipt
    val collectorPartnerIds = loaded.collectorPartnerIds
    val collectorAttribution = loaded.attribution
    val rawRecords = loaded.receipts
    val conflictingCollectorCount = remember(collectorByReceipt) {
        collectorByReceipt.values.count { it == ReceiptCollectorPolicy.CONFLICT }
    }
    val unmatchedBeforeUnified = remember(collectorAttribution, dayAnchor) {
        CustomerUnifiedStoreAttribution.unmatchedOnDate(collectorAttribution.rows,
            dayAnchor.toString(), collectorAttribution.collectorMatchedIds)
    }
    val assignedStoreName = enabledStores.firstOrNull {
        it.syncId.isNotBlank() && it.syncId == locationAssignments[dayAnchor.toString()]
    }?.name
    val storeOptions = remember(rawRecords, trafficSessions, dataVersion) {
        val options = linkedMapOf<Long, String>()
        enabledStores.forEach { options[it.id] = it.name }
        trafficSessions.forEach {
            if (it.storeId > 0L && it.storeName.isNotBlank())
                options.putIfAbsent(it.storeId, it.storeName)
        }
        rawRecords.forEach {
            if (it.storeId > 0L && it.storeName.isNotBlank())
                options.putIfAbsent(it.storeId, it.storeName)
        }
        options.entries.map { it.key to it.value }.sortedBy { it.second }
    }
    val businessDatesForSelectedStore = remember(trafficSessions, selectedStoreId) {
        if (selectedStoreId <= 0L) emptyList() else trafficSessions.asSequence()
            .filter { it.storeId == selectedStoreId }
            .mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }
            .distinct().sorted().toList()
    }
    // Overview and customers use ALL saved operating positions, not the
    // last store selected on the location tab.
    val calendarBusinessDates = remember(trafficSessions, selectedStoreId) {
        trafficSessions.asSequence().filter {
            selectedStoreId <= 0L || it.storeId == selectedStoreId
        }.mapNotNull { runCatching { LocalDate.parse(it.date) }.getOrNull() }.toSet()
    }
    val calendarStoreCounts = remember(trafficSessions, selectedStoreId) {
        trafficSessions.filter {
            selectedStoreId <= 0L || it.storeId == selectedStoreId
        }.groupBy { it.date }.mapNotNull { (date, values) ->
            runCatching { LocalDate.parse(date) }.getOrNull()?.let {
                it to values.map { row -> row.storeId }.filter { id -> id > 0L }.distinct().size
            }
        }.toMap()
    }
    LaunchedEffect(tab, selectedStoreId, onlyBusinessDays, trafficSessions) {
        if (tab == CustomerAnalysisTab.LOCATION) {
            if (selectedStoreId <= 0L) {
                storeOptions.firstOrNull { it.first > 0L }?.let { selectedStoreId = it.first }
            } else if (onlyBusinessDays && businessDatesForSelectedStore.isNotEmpty() &&
                dayAnchor !in businessDatesForSelectedStore) {
                dayAnchor = businessDatesForSelectedStore.lastOrNull { it <= dayAnchor }
                    ?: businessDatesForSelectedStore.last()
                range = CustomerRange.TODAY
            }
        }
    }
    val prevBusinessDay = businessDatesForSelectedStore.lastOrNull { it < dayAnchor }
    val nextBusinessDay = businessDatesForSelectedStore.firstOrNull { it > dayAnchor }
    val hasUnmatchedStore = remember(rawRecords, collectorAttribution) {
        rawRecords.any { it.storeId <= 0L && it.id !in collectorAttribution.collectorMatchedIds }
    }
    val collectorOptions = remember(dataVersion) { db.getCollectorSyncOptions() }
    val collectorAssignments = remember(dataVersion) { db.getCustomerBillCollectorAssignments() }
    val scopedRawRecords = remember(
        rawRecords, selectedPlatform, selectedStoreId, selectedCollectorSyncId,
        collectorByReceipt
    ) {
        PaymentTrafficAnalytics.select(rawRecords, selectedPlatform.name, selectedStoreId).filter { record ->
            // Shared collector groups are known multi-store receipts, not
            // unknown receipts; do not place them in the "未匹配" filter.
            (selectedStoreId != -1L ||
                record.storeName != CustomerCollectorStoreAttribution.SHARED_STORE_NAME) &&
            when (selectedCollectorSyncId) {
                "*" -> true
                "?" -> collectorByReceipt[record.id].isNullOrBlank()
                else -> collectorByReceipt[record.id] == selectedCollectorSyncId
            }
        }
    }
    val settings =
        remember(dataVersion) {
            db.getCustomerAnalysisSettings()
        }
    val filterResult =
        remember(
            scopedRawRecords,
            settings
        ) {
            CustomerAnalyticsEngine.filterRecords(
                allRecords = scopedRawRecords,
                settings = settings
            )
        }
    val allRecords =
        filterResult.included
    // Never inherit the overview's store/collector filter when switching
    // locations. Filter exclusions globally, then scope by the chosen store
    // inside the location analyzer.
    val locationRecords = remember(rawRecords, settings) {
        CustomerAnalyticsEngine.filterRecords(rawRecords, settings).included
    }
    // The top collector selector also scopes the location tab, without
    // changing the stored transactions or assigning shared receipts to a stall.
    val filteredLocationRecords = remember(
        locationRecords, selectedCollectorSyncId, collectorByReceipt
    ) {
        if (selectedCollectorSyncId == "*") locationRecords
        else locationRecords.filter { record ->
            if (selectedCollectorSyncId == "?")
                collectorByReceipt[record.id].isNullOrBlank()
            else collectorByReceipt[record.id] == selectedCollectorSyncId
        }
    }
    val filteredLocationShared = remember(
        collectorAttribution.shared, selectedCollectorSyncId, collectorPartnerIds
    ) {
        if (selectedCollectorSyncId == "*") collectorAttribution.shared
        else if (selectedCollectorSyncId == "?") emptyList()
        else collectorAttribution.shared.filter {
            it.partnerId == collectorPartnerIds[selectedCollectorSyncId]
        }
    }
    val incompleteCalendarDates = remember(locationRecords, dailyHistory,
        calendarBusinessDates, selectedStoreId, selectedPlatform) {
        val available = locationRecords.asSequence().filter { it.netAmount > 0.005 }
            .groupBy { it.businessDate to it.storeId }
            .mapValues { (_, payments) -> payments.map { it.platform }.toSet() }
        dailyHistory.asSequence().filter { record ->
            record.storeId > 0L &&
                (selectedStoreId <= 0L || record.storeId == selectedStoreId)
        }.filter { record ->
            // Missing a channel that was never used is NOT a missing bill.
            val channels = buildSet {
                if (record.wechatIncome > 0.005) add("WECHAT")
                if (record.alipayIncome > 0.005) add("ALIPAY")
            }.filter { selectedPlatform == CustomerPaymentPlatform.ALL ||
                it == selectedPlatform.name }
            channels.any { channel ->
                channel !in available[record.date to record.storeId].orEmpty()
            }
        }.mapNotNull {
            runCatching { LocalDate.parse(it.date) }.getOrNull()
        }.filter { it in calendarBusinessDates }.toSet()
    }
    // Batch coverage builds aggregate counts over imported transactions.
    // Never run this database query on the Compose/UI thread when opening
    // the records or settings tab. An empty batch list is shown while
    // the background refresh runs, without blocking scrolling.
    val importBatches by produceState<List<PaymentImportBatchRecord>>(
        initialValue = emptyList(), db, dataVersion, showSettings, tab
    ) {
        value = if (showSettings || tab == CustomerAnalysisTab.RECORDS) {
            withContext(Dispatchers.IO) { db.getPaymentImportBatches(200) }
        } else emptyList()
    }

    val dateRange =
        remember(
            range,
            today,
            monthAnchor,
            dayAnchor,
            customStart,
            customEnd
        ) {
            when (range) {
                CustomerRange.TODAY ->
                    dayAnchor.toString() to
                        dayAnchor.toString()

                CustomerRange.LAST_7 ->
                    today.minusDays(6)
                        .toString() to
                        today.toString()

                CustomerRange.THIS_MONTH -> {
                    monthAnchor.toString() to
                        monthAnchor.withDayOfMonth(monthAnchor.lengthOfMonth()).toString()
                }

                CustomerRange.LAST_30 ->
                    today.minusDays(29)
                        .toString() to
                        today.toString()

                CustomerRange.ALL ->
                    null to null

                CustomerRange.CUSTOM ->
                    customStart.toString() to customEnd.toString()
            }
        }

    val businessCustomerSummary = remember(dailyHistory, dateRange, selectedStoreId) {
        BusinessCustomerRecordSummaryEngine.summarize(
            dailyHistory, dateRange.first, dateRange.second, selectedStoreId
        )
    }

    // The shared collector's payment remains in the overall totals ONCE, but
    // appears as a labelled group in each participating store's analysis.
    val sharedForFilters = remember(collectorAttribution, rawRecords, settings, dateRange,
        selectedPlatform, selectedStoreId, selectedCollectorSyncId, collectorPartnerIds) {
        val admitted = CustomerAnalyticsEngine.filterRecords(rawRecords, settings).included
            .filter { it.netAmount > 0.005 }.associateBy { it.id }
        collectorAttribution.shared.mapNotNull { group ->
            if ((dateRange.first != null && group.date < dateRange.first!!) ||
                (dateRange.second != null && group.date > dateRange.second!!) ||
                (selectedPlatform != CustomerPaymentPlatform.ALL &&
                    group.platform != selectedPlatform.name) ||
                (selectedStoreId > 0L && selectedStoreId !in group.storeIds) ||
                (selectedStoreId == -1L) ||
                (selectedCollectorSyncId != "*" &&
                    (selectedCollectorSyncId == "?" ||
                        collectorPartnerIds[selectedCollectorSyncId] != group.partnerId))) {
                return@mapNotNull null
            }
            val rows = group.receiptIds.mapNotNull(admitted::get)
            if (rows.isEmpty()) null else group.copy(
                receiptIds = rows.map { it.id }.toSet(),
                payments = rows.size,
                amount = rows.sumOf { it.netAmount }
            )
        }
    }

    val periodPlatformCoverage = remember(rawRecords, selectedStoreId, dateRange) {
        PaymentTrafficAnalytics.coverage(
            PaymentTrafficAnalytics.select(rawRecords, storeId = selectedStoreId).filter {
                (dateRange.first == null || it.businessDate >= dateRange.first!!) &&
                    (dateRange.second == null || it.businessDate <= dateRange.second!!)
            }
        )
    }

    // The same official, non-deleted daily records were already loaded in
    // CustomerAnalysisSnapshot on Dispatchers.IO. Reuse that snapshot rather
    // than issue another SQLite query from a Compose recomposition.
    val singleDayReconciliations = remember(
        rawRecords, dailyHistory, collectorAttribution.shared,
        range, dayAnchor, selectedStoreId
    ) {
        if (range != CustomerRange.TODAY || selectedStoreId == -1L) emptyList()
        else CustomerPaymentReconciliationEngine.inspect(
            dailyHistory.filter { it.date == dayAnchor.toString() },
            rawRecords, dayAnchor.toString(), selectedStoreId,
            sharedCollectors = collectorAttribution.shared
        )
    }

    val receiptAudit = remember(rawRecords, trafficSessions, dateRange, selectedStoreId, selectedPlatform) {
        PaymentReceiptAuditor.inspect(
            rows = rawRecords,
            sessions = trafficSessions,
            startDate = dateRange.first,
            endDate = dateRange.second,
            storeId = selectedStoreId,
            platform = selectedPlatform.name
        )
    }

    val analysisState = remember(allRecords, dateRange, today, tab) {
        mutableStateOf<CustomerAnalysisResult?>(null)
    }
    LaunchedEffect(analysisState) {
        if (tab == CustomerAnalysisTab.OVERVIEW || tab == CustomerAnalysisTab.CUSTOMERS) {
            analysisState.value = withContext(Dispatchers.Default) {
                CustomerAnalyticsEngine.analyze(
                    allRecords = allRecords,
                    startDate = dateRange.first,
                    endDate = dateRange.second,
                    today = today
                )
            }
        }
    }
    val analysis = analysisState.value

    val periodPayments = remember(allRecords, dateRange) {
        allRecords.filter {
            it.netAmount > 0.005 &&
                (dateRange.first == null || it.businessDate >= dateRange.first!!) &&
                (dateRange.second == null || it.businessDate <= dateRange.second!!)
        }
    }

    val periodRawRecords =
        remember(
            scopedRawRecords,
            dateRange
        ) {
            scopedRawRecords.filter { record ->
                (
                    dateRange.first == null ||
                        record.businessDate >=
                        dateRange.first!!
                    ) &&
                    (
                        dateRange.second == null ||
                            record.businessDate <=
                            dateRange.second!!
                        )
            }
        }

    val rangeLabel =
        when (range) {
            CustomerRange.THIS_MONTH ->
                monthAnchor.format(
                    DateTimeFormatter.ofPattern(
                        "yyyy年M月"
                    )
                )

            CustomerRange.TODAY ->
                dayAnchor.format(
                    DateTimeFormatter.ofPattern(
                        "yyyy年M月d日"
                    )
                )

            CustomerRange.CUSTOM ->
                if (customStart.dayOfMonth == 1 &&
                    customEnd.dayOfMonth == customEnd.lengthOfMonth() &&
                    customStart != customEnd.withDayOfMonth(1)) {
                    if (customStart.year == customEnd.year)
                        "${customStart.year}年${customStart.monthValue}–${customEnd.monthValue}月"
                    else
                        "${customStart.year}/${customStart.monthValue}–${customEnd.year}/${customEnd.monthValue}月"
                } else
                    customStart.format(DateTimeFormatter.ofPattern("M/d")) + "–" +
                        customEnd.format(DateTimeFormatter.ofPattern("M/d"))

            else ->
                range.label
        }

    // Location history is anchored to one selling date even if the previous
    // tab was displaying a month or range.
    val headerShowsDay = tab == CustomerAnalysisTab.LOCATION ||
        range == CustomerRange.TODAY
    val headerDateLabel = CustomerAnalysisDisplayPolicy.dateLabel(
        if (headerShowsDay) "TODAY" else range.name,
        if (range in setOf(CustomerRange.LAST_7, CustomerRange.LAST_30)) today else dayAnchor,
        monthAnchor, customStart, customEnd
    )
    val selectedStoreName = when (selectedStoreId) {
        0L -> "全部位置"
        -1L -> "未匹配位置"
        else -> storeOptions.firstOrNull { it.first == selectedStoreId }?.second ?: "已失效位置"
    }
    val selectedCollectorName = when (selectedCollectorSyncId) {
        "*" -> "全部收款人"
        "?" -> "未指定收款人"
        else -> collectorOptions.firstOrNull { it.first == selectedCollectorSyncId }?.second
            ?: "已失效人员"
    }
    val relatedCollectorIds = remember(rawRecords, selectedStoreId, collectorByReceipt) {
        if (selectedStoreId <= 0L) emptySet() else rawRecords.asSequence()
            .filter { it.storeId == selectedStoreId }.mapNotNull { collectorByReceipt[it.id] }
            .toSet()
    }
    val storeFilterOptions = buildList {
        if (tab != CustomerAnalysisTab.LOCATION) add("0" to "全部位置")
        storeOptions.forEach { (id, name) -> add(id.toString() to name) }
        if (hasUnmatchedStore && tab != CustomerAnalysisTab.LOCATION)
            add("-1" to "未匹配位置")
    }
    val collectorFilterOptions = buildList {
        add("*" to "全部收款人")
        collectorOptions.forEach { (id, name) ->
            add(id to (name + if (selectedStoreId > 0L && id in relatedCollectorIds)
                " · 本位置" else ""))
        }
        add("?" to "未指定收款人")
    }
    fun navigateCustomerDay(step: Int) {
        if (!headerShowsDay) return
        val next = CustomerBusinessDayNavigation.shift(
            dayAnchor, step, businessDatesForSelectedStore.toSet(),
            selectedStoreId > 0L && onlyBusinessDays
        )
        if (!next.isAfter(today)) {
            dayAnchor = next
            range = CustomerRange.TODAY
        }
    }

    fun pickDate(
        initial: LocalDate,
        minDate: LocalDate? = null,
        onSelected: (LocalDate) -> Unit
    ) {
        val dialog = android.app.DatePickerDialog(
            context,
            { _, year, month, day -> onSelected(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth
        )
        val zone = java.time.ZoneId.systemDefault()
        minDate?.let { dialog.datePicker.minDate = it.atStartOfDay(zone).toInstant().toEpochMilli() }
        dialog.datePicker.maxDate = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1
        dialog.show()
    }

    val hourlyTraffic =
        remember(allRecords, range, dayAnchor, tab) {
            if (tab == CustomerAnalysisTab.OVERVIEW &&
                range == CustomerRange.TODAY) {
                CustomerAnalyticsEngine.hourlyTraffic(
                    allRecords =
                        allRecords,
                    date =
                        dayAnchor.toString()
                )
            } else {
                emptyList()
            }
        }

    val platformHourlyTraffic = remember(allRecords, range, dayAnchor, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW && range == CustomerRange.TODAY)
            PaymentTrafficAnalytics.hourly(allRecords, dayAnchor.toString())
        else emptyList()
    }
    val singleDayRecords = remember(allRecords, range, dayAnchor, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW && range == CustomerRange.TODAY)
            allRecords.filter { it.businessDate == dayAnchor.toString() }
        else emptyList()
    }
    val sameWeekdayComparisons =
        remember(allRecords, range, dayAnchor, tab) {
            if (tab == CustomerAnalysisTab.OVERVIEW &&
                range == CustomerRange.TODAY) {
                CustomerAnalyticsEngine.sameWeekdayComparisons(
                    allRecords =
                        allRecords,
                    date =
                        dayAnchor.toString()
                )
            } else {
                emptyList()
            }
        }

    val trafficComparisons = remember(allRecords, trafficSessions, range, dayAnchor,
        selectedStoreId, selectedPlatform, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW && range == CustomerRange.TODAY) {
            CustomerTrafficDeepDive.compare(
                rows = allRecords,
                sessions = trafficSessions,
                targetDate = dayAnchor.toString(),
                platform = selectedPlatform.name,
                selectedStoreId = selectedStoreId
            )
        } else emptyList()
    }
    val observedWeather = remember(dataVersion, trafficComparisons, tab) {
        // Location weather archives load on demand inside WeatherImpactSection.
        // Do not parse archives when navigating between non-overview tabs.
        if (tab != CustomerAnalysisTab.OVERVIEW) emptyList() else
        trafficComparisons.flatMap { compare ->
            (listOf(compare.date) + compare.historicDates).distinct().mapNotNull { day ->
                db.getBusinessWeatherHistory(day, compare.storeId)?.let { history ->
                    CustomerObservedWeatherParser.fromHistory(
                        history.copy(date = day, storeId = compare.storeId)
                    )
                }
            }.flatten()
        }
    }
    val weatherResults = remember(trafficComparisons, allRecords, observedWeather, selectedPlatform) {
        CustomerTrafficWeatherAnalyzer.analyze(
            comparisons = trafficComparisons,
            payments = allRecords,
            weather = observedWeather,
            platform = selectedPlatform.name
        )
    }
    val storePerformances = remember(rawRecords, settings, trafficSessions,
        selectedPlatform, dateRange, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW) {
            val included = CustomerAnalyticsEngine.filterRecords(rawRecords, settings).included
            val scoped = PaymentTrafficAnalytics.select(included,
                selectedPlatform.name, 0L)
            CustomerOverviewPolicies.performance(
                scoped, trafficSessions, dateRange.first, dateRange.second
            )
        } else emptyList()
    }
    val paymentAmountBands = remember(periodPayments, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW)
            CustomerTrafficDeepDive.amountBands(periodPayments) else emptyList()
    }
    val storeTrafficPatterns = remember(allRecords, trafficSessions, dateRange, selectedPlatform, tab) {
        if (tab == CustomerAnalysisTab.OVERVIEW)
            CustomerTrafficDeepDive.storePatterns(
                allRecords, trafficSessions, selectedPlatform.name,
                dateRange.second ?: today.toString()
            ) else emptyList()
    }

    val dailyTraffic =
        remember(
            allRecords,
            range,
            dateRange
        ) {
            if (
                range != CustomerRange.TODAY &&
                dateRange.first != null &&
                dateRange.second != null
            ) {
                CustomerAnalyticsEngine.dailyTraffic(
                    allRecords =
                        allRecords,
                    startDate =
                        dateRange.first!!,
                    endDate =
                        dateRange.second!!
                )
            } else {
                emptyList()
            }
        }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isEmpty() || importing) return@rememberLauncherForActivityResult
        importing = true
        message = "正在导入 ${uris.size} 个账单…"
        scope.launch {
            val results = withContext(Dispatchers.IO) {
                uris.take(20).map { uri ->
                    runCatching {
                        importPaymentFile(db, uri, context.contentResolver).also { outcome ->
                            if (!db.setCustomerBillCollectorForBatch(
                                    outcome.batchId, importingCollectorSyncId
                                )) {
                                throw IllegalStateException("账单已解析，但设置收款人失败，请在导入历史里补选")
                            }
                        }
                    }
                }
            }
            val imported = results.mapNotNull { it.getOrNull() }
            val failures = results.mapNotNull { it.exceptionOrNull()?.message }
            val newestRanges = imported.filter { it.firstReceiptDate.isNotBlank() }
                .take(3).joinToString(" · ") { item ->
                    val provider = if (item.platform == "WECHAT") "微信" else "支付宝"
                    "$provider ${item.firstReceiptDate}～${item.lastReceiptDate}（${item.receiptDays}天）"
                }
            message = "账单 ${imported.size}/${uris.size} 个成功 · 新增 ${imported.sumOf { it.insertedRows }} 笔 · " +
                "重复 ${imported.sumOf { it.duplicateRows }} 笔 · 忽略 ${imported.sumOf { it.ignoredRows }} 笔 · " +
                "异常 ${imported.sumOf { it.errorRows }} 笔 · 未匹配位置 ${imported.sumOf { it.unmatchedStoreRows }} 笔" +
                (if (newestRanges.isNotBlank()) " · 发现收款日期：$newestRanges" else "") +
                (if (uris.size > 20) " · 单次最多20个文件" else "") +
                (if (failures.isNotEmpty()) " · ${failures.size} 个失败：${failures.first()}" else "")
            if (imported.isNotEmpty()) onChanged()
            importing = false
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .nestedScroll(chromeConnection)
            .background(MaterialTheme.colorScheme.background)
    ) {
        AnimatedVisibility(
            visible = chromeExpanded.value,
            enter = expandVertically(animationSpec = tween(200)) +
                fadeIn(animationSpec = tween(160)),
            exit = shrinkVertically(animationSpec = tween(200)) +
                fadeOut(animationSpec = tween(140))
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 3.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                // Date no longer competes with the back button, import, and settings.
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = onBack,
                        modifier = Modifier.width(30.dp).height(36.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("‹", style = MaterialTheme.typography.headlineSmall) }
                    Text(
                        "客户分析", modifier = Modifier.weight(1f),
                        fontWeight = FontWeight.Bold, color = Color(0xFF087D4E),
                        style = MaterialTheme.typography.titleMedium
                    )
                    TextButton(
                        onClick = { showImportCollectorPicker = true },
                        enabled = canImport && !importing,
                        contentPadding = PaddingValues(horizontal = 6.dp)
                    ) { Text(if (importing) "导入中" else "导入") }
                    TextButton(
                        onClick = { showSettings = true },
                        modifier = Modifier.width(40.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("⚙", style = MaterialTheme.typography.titleLarge) }
                }

                Row(Modifier.fillMaxWidth().heightIn(min = 38.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (headerShowsDay) {
                        TextButton(
                            onClick = { navigateCustomerDay(-1) },
                            modifier = Modifier.width(32.dp),
                            contentPadding = PaddingValues(0.dp)
                        ) { Text("‹", style = MaterialTheme.typography.titleLarge) }
                    }
                    Text(
                        headerDateLabel + " ▾",
                        modifier = Modifier.weight(1f)
                            .pointerInput(range, selectedStoreId, onlyBusinessDays,
                                businessDatesForSelectedStore) {
                                var movedX = 0f
                                detectHorizontalDragGestures(
                                    onDragStart = { movedX = 0f },
                                    onDragEnd = {
                                        if (headerShowsDay && abs(movedX) > 45f)
                                            navigateCustomerDay(if (movedX > 0f) -1 else 1)
                                    },
                                    onHorizontalDrag = { change, drag ->
                                        change.consume()
                                        movedX += drag
                                    }
                                )
                            }
                            .clickable { showCalendarDialog = true }
                            .padding(horizontal = 5.dp, vertical = 7.dp),
                        color = Color(0xFF087D4E),
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        softWrap = true
                    )
                    if (headerShowsDay) {
                        TextButton(
                            onClick = { navigateCustomerDay(1) },
                            enabled = dayAnchor.isBefore(today),
                            modifier = Modifier.width(32.dp),
                            contentPadding = PaddingValues(0.dp)
                        ) { Text("›", style = MaterialTheme.typography.titleLarge) }
                    }
                    TextButton(
                        onClick = { showCalendarDialog = true },
                        modifier = Modifier.width(40.dp),
                        contentPadding = PaddingValues(0.dp)
                    ) { Text("▦", color = Color(0xFF087D4E)) }
                }

                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    if (maxWidth < 350.dp) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            CustomerAnalysisFilterDropdown(
                                label = "营业位置", value = selectedStoreName,
                                options = storeFilterOptions, modifier = Modifier.fillMaxWidth(),
                                onSelect = { selectedStoreId = it.toLongOrNull() ?: 0L }
                            )
                            CustomerAnalysisFilterDropdown(
                                label = "收款人", value = selectedCollectorName,
                                options = collectorFilterOptions, modifier = Modifier.fillMaxWidth(),
                                onSelect = { selectedCollectorSyncId = it }
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            CustomerAnalysisFilterDropdown(
                                label = "位置", value = selectedStoreName,
                                options = storeFilterOptions, modifier = Modifier.weight(1f),
                                onSelect = { selectedStoreId = it.toLongOrNull() ?: 0L }
                            )
                            CustomerAnalysisFilterDropdown(
                                label = "收款人", value = selectedCollectorName,
                                options = collectorFilterOptions, modifier = Modifier.weight(1f),
                                onSelect = { selectedCollectorSyncId = it }
                            )
                        }
                    }
                }

                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    CustomerPaymentPlatform.entries.forEach { option ->
                        val selected = selectedPlatform == option
                        Surface(
                            color = if (selected) MaterialTheme.colorScheme.surface else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(7.dp),
                            modifier = Modifier.weight(1f).clickable { selectedPlatform = option }
                        ) {
                            Text(option.label,
                                modifier = Modifier.padding(vertical = 6.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = if (selected) Color(0xFF087D4E) else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                if (conflictingCollectorCount > 0) {
                    Text(
                        "收款人关联冲突 ${conflictingCollectorCount} 笔 · 请在账单归属中核对",
                        color = Color(0xFFB26A00),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 3.dp)
                    )
                }
                if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (message.isNotBlank()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { showMessageDetails = true },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            if (message.contains("失败") || message.contains("异常"))
                                "账单处理需要核对" else "账单处理完成",
                            modifier = Modifier.weight(1f),
                            color = if (message.contains("失败")) MaterialTheme.colorScheme.error
                                else Color(0xFF087D4E),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1
                        )
                        Text("详情 ›", color = Color(0xFF087D4E),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !chromeExpanded.value,
            enter = expandVertically(animationSpec = tween(200)) +
                fadeIn(animationSpec = tween(160)),
            exit = shrinkVertically(animationSpec = tween(200)) +
                fadeOut(animationSpec = tween(140))
        ) {
            Row(
                modifier = Modifier.fillMaxWidth()
                    .clickable {
                        chromePolicy.reset()
                        chromeExpanded.value = true
                    }.padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                TextButton(onClick = onBack, contentPadding = PaddingValues(0.dp),
                    modifier = Modifier.width(30.dp)) {
                    Text("‹", style = MaterialTheme.typography.titleLarge)
                }
                Column(Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(headerDateLabel, color = Color(0xFF087D4E),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold, softWrap = true)
                    Text("$selectedStoreName · $selectedCollectorName · ${selectedPlatform.label}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = true, maxLines = 2)
                }
                Text("筛选 ⌄", color = Color(0xFF087D4E),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold)
            }
        }
        TabRow(
            selectedTabIndex = tab.ordinal
        ) {
            CustomerAnalysisTab.entries.forEach {
                item ->
                Tab(
                    selected =
                        tab == item,
                    onClick = {
                        tab = item
                        showRhythmDetails = false
                        chromePolicy.reset()
                        chromeExpanded.value = true
                    },
                    text = {
                        Text(
                            item.label
                        )
                    }
                )
            }
        }

        // The pinned tab row is the only permanent chrome while scrolling.
        Box(Modifier.fillMaxWidth().weight(1f)) {
            when {
                showRhythmDetails && tab == CustomerAnalysisTab.OVERVIEW ->
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { showRhythmDetails = false }) { Text("‹ 返回概览") }
                            Text("经营节奏 · 正式营业数据",
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                        Box(Modifier.weight(1f)) {
                            CustomerBusinessRhythmContent(
                                db = db,
                                dataVersion = dataVersion,
                                startDate = dateRange.first,
                                endDate = dateRange.second,
                                storeFilterId = selectedStoreId
                            )
                        }
                    }

                rawRecords.isEmpty() && tab != CustomerAnalysisTab.RECORDS &&
                    tab != CustomerAnalysisTab.CUSTOMERS && tab != CustomerAnalysisTab.LOCATION ->
                    EmptyCustomerAnalysis()

                scopedRawRecords.isEmpty() && sharedForFilters.isEmpty() &&
                    tab != CustomerAnalysisTab.RECORDS &&
                    tab != CustomerAnalysisTab.CUSTOMERS && tab != CustomerAnalysisTab.LOCATION ->
                    SimpleEmpty("当前支付平台、营业位置或收款人没有已导入的收款记录。")

                tab ==
                    CustomerAnalysisTab.RECORDS ->
                    CustomerPaymentRecordsContent(
                        records = periodRawRecords,
                        importBatches = importBatches,
                        settings = settings,
                        excludedIds = filterResult.excludedIds,
                        autoLargeIds = filterResult.autoLargeIds,
                        onStateChange = { id, state ->
                            db.setCustomerPaymentAnalysisState(id, state)
                            onChanged()
                        },
                        collectorAssignments = collectorAssignments,
                        collectorOptions = collectorOptions,
                        onAssignBatch = { editBatchCollector = it },
                        onAssignBatches = { batches, collector ->
                            val ok = batches.all { batch ->
                                db.setCustomerBillCollector(batch.platform, batch.fileHash, collector)
                            }
                            if (ok) onChanged()
                            ok
                        },
                        listState = billListState,
                        coverageContent = {
                            Column(Modifier.fillMaxWidth()) {
                                Text(
                                    if (showBillStatus) "账单日期与同步状态 ⌃"
                                    else "账单日期与同步状态 ›",
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { showBillStatus = !showBillStatus }
                                        .padding(horizontal = 4.dp, vertical = 6.dp),
                                    color = Color(0xFF087D4E),
                                    style = MaterialTheme.typography.labelSmall
                                )
                                AnimatedVisibility(showBillStatus) {
                                    CustomerImportCoverageStrip(
                                        records = rawRecords,
                                        sessions = trafficSessions,
                                        initialMonth = java.time.YearMonth.from(
                                            if (range == CustomerRange.THIS_MONTH) monthAnchor
                                            else if (range == CustomerRange.TODAY) dayAnchor
                                            else today
                                        ),
                                        ledgerId = ledgerId,
                                        dataVersion = dataVersion.toLong()
                                    )
                                }
                            }
                        }
                    )

                allRecords.isEmpty() && sharedForFilters.isEmpty() &&
                    tab != CustomerAnalysisTab.CUSTOMERS && tab != CustomerAnalysisTab.LOCATION ->
                    SimpleEmpty(
                        "当前经营收款都被分析规则排除了，可到“设置”或“收款记录”中调整。"
                    )

                else ->
                    when (tab) {
                        CustomerAnalysisTab.OVERVIEW ->
                            if (analysis == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            } else CustomerOverview(
                                result =
                                    requireNotNull(analysis),
                                hourlyTraffic =
                                    hourlyTraffic,
                                 platformHourlyTraffic = platformHourlyTraffic,
                                 singleDayRecords = singleDayRecords,
                                 platformCoverage = periodPlatformCoverage,
                                 receiptAudit = receiptAudit,
                                 reconciliations = singleDayReconciliations,
                                 sharedCollectorGroups = sharedForFilters,
                                dailyTraffic =
                                    dailyTraffic,
                                sameWeekdayComparisons =
                                    sameWeekdayComparisons,
                                trafficComparisons = trafficComparisons,
                                weatherResults = weatherResults,
                                amountBands = paymentAmountBands,
                                storePatterns = storeTrafficPatterns,
                                savedSessionsForDay = trafficSessions.count {
                                    it.date == dayAnchor.toString() &&
                                        (selectedStoreId == 0L || it.storeId == selectedStoreId)
                                },
                                selectedStoreId = selectedStoreId,
                                storePerformances = storePerformances,
                                comparisonRecords = allRecords,
                                selectedPlatform = selectedPlatform,
                                onPlatformChange = { selectedPlatform = it },
                                displayDate = dayAnchor,
                                displayStoreName = selectedStoreName,
                                displayCollectorName = selectedCollectorName,
                                dailySessions = trafficSessions,
                                dailyBusiness = dailyHistory,
                                singleDay =
                                    range == CustomerRange.TODAY,
                                unmatchedBeforeUnified = unmatchedBeforeUnified,
                                assignedStoreName = assignedStoreName,
                                onUnifiedStore = { showUnifiedStoreDialog = true },
                                payments = periodPayments,
                                onRhythm = { showRhythmDetails = true },
                                onSelectDay = {
                                    selected ->
                                    runCatching {
                                        LocalDate.parse(
                                            selected
                                        )
                                    }.getOrNull()
                                        ?.let {
                                            day ->
                                            dayAnchor =
                                                day
                                            range =
                                                CustomerRange.TODAY
                                        }
                                }
                            )

                        CustomerAnalysisTab.LOCATION ->
                            CustomerLocationHistoryContent(
                                db = db,
                                dataVersion = dataVersion,
                                // Preserve the independent location source:
                                // never reuse the overview's selected-store subset.
                                records = locationRecords.takeIf {
                                    selectedCollectorSyncId == "*"
                                } ?: filteredLocationRecords,
                                sessions = trafficSessions,
                                sharedGroups = filteredLocationShared,
                                stores = storeOptions,
                                selectedStoreId = selectedStoreId,
                                onStoreChange = { selectedStoreId = it },
                                selectedPlatform = selectedPlatform,
                                onPlatformChange = { selectedPlatform = it },
                                anchorDate = dayAnchor.toString(),
                                onDateChange = { dayAnchor = LocalDate.parse(it); range = CustomerRange.TODAY },
                                businessDayOnly = onlyBusinessDays,
                                onBusinessDayOnlyChange = { onlyBusinessDays = it },
                                metric = locationMetric,
                                onMetricChange = { locationMetric = it }
                            )

                        CustomerAnalysisTab.CUSTOMERS ->
                            if (analysis == null) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator()
                                }
                            } else CustomerDetailsContent(
                                result = requireNotNull(analysis),
                                section = customerSection,
                                onSectionChange = { customerSection = it },
                                businessCustomerSummary = businessCustomerSummary,
                                selectedPeriod = rangeLabel
                            )

                        CustomerAnalysisTab.RECORDS -> Unit
                    }
            }
        }
    }

    if (showImportCollectorPicker) {
        CustomerBillCollectorPicker(
            options = collectorOptions,
            current = importingCollectorSyncId,
            title = "导入账单 · 选择收款人",
            onDismiss = { showImportCollectorPicker = false },
            onConfirm = { chosen ->
                importingCollectorSyncId = chosen
                showImportCollectorPicker = false
                launcher.launch(arrayOf(
                    "text/*", "text/csv", "application/csv", "application/zip",
                    "application/vnd.ms-excel",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                    "application/octet-stream"
                ))
            }
        )
    }
    editBatchCollector?.let { batch ->
        CustomerBillCollectorPicker(
            options = collectorOptions,
            current = collectorAssignments["${batch.platform}|${batch.fileHash}"].orEmpty(),
            title = "历史账单 · 收款人",
            onDismiss = { editBatchCollector = null },
            onConfirm = { chosen ->
                if (db.setCustomerBillCollector(batch.platform, batch.fileHash, chosen)) {
                    editBatchCollector = null
                    onChanged()
                } else message = "保存历史账单收款人失败，请稍后重试"
            }
        )
    }

    if (showCalendarDialog) {
        CustomerCalendarDialog(
            initialDate = if (tab == CustomerAnalysisTab.LOCATION ||
                range == CustomerRange.TODAY) dayAnchor else
                if (range == CustomerRange.THIS_MONTH) monthAnchor else customStart,
            initialChoice = if (tab == CustomerAnalysisTab.LOCATION)
                CustomerCalendarSelection.day(dayAnchor) else when (range) {
                CustomerRange.TODAY -> CustomerCalendarSelection.day(dayAnchor)
                CustomerRange.THIS_MONTH -> CustomerCalendarSelection.month(
                    java.time.YearMonth.from(monthAnchor)
                )
                CustomerRange.CUSTOM ->
                    if (customStart.dayOfMonth == 1 &&
                        customEnd.dayOfMonth == customEnd.lengthOfMonth()) {
                        CustomerCalendarSelection.month(
                            java.time.YearMonth.from(customStart),
                            java.time.YearMonth.from(customEnd)
                        )
                    } else CustomerCalendarSelection.days(customStart, customEnd)
                else -> null
            },
            onDismiss = { showCalendarDialog = false },
            onConfirm = { choice ->
                if (tab == CustomerAnalysisTab.LOCATION) {
                    dayAnchor = choice.start
                    range = CustomerRange.TODAY
                } else when (choice.kind) {
                    CustomerCalendarChoice.Kind.DAY -> {
                        dayAnchor = choice.start
                        range = CustomerRange.TODAY
                    }
                    CustomerCalendarChoice.Kind.MONTH -> {
                        monthAnchor = choice.start
                        range = CustomerRange.THIS_MONTH
                    }
                    CustomerCalendarChoice.Kind.MONTHS, CustomerCalendarChoice.Kind.DAYS -> {
                        if (choice.start == choice.end) {
                            dayAnchor = choice.start
                            range = CustomerRange.TODAY
                        } else {
                            customStart = choice.start
                            customEnd = choice.end
                            range = CustomerRange.CUSTOM
                        }
                    }
                }
                showCalendarDialog = false
            },
            businessDates = calendarBusinessDates,
            incompleteBillDates = incompleteCalendarDates,
            businessStoreCounts = calendarStoreCounts,
            singleDayOnly = tab == CustomerAnalysisTab.LOCATION,
            onlyBusinessDays = onlyBusinessDays,
            onOnlyBusinessDaysChange = { onlyBusinessDays = it },
            onQuickRange = { kind ->
                when (kind) {
                    "TODAY", "YESTERDAY" -> {
                        dayAnchor = if (kind == "TODAY") today else today.minusDays(1)
                        range = CustomerRange.TODAY
                    }
                    "THIS_MONTH", "LAST_MONTH" -> {
                        monthAnchor = if (kind == "THIS_MONTH") currentMonth
                            else currentMonth.minusMonths(1)
                        range = CustomerRange.THIS_MONTH
                    }
                    "LAST_7" -> range = CustomerRange.LAST_7
                    "LAST_30" -> range = CustomerRange.LAST_30
                    "ALL" -> range = CustomerRange.ALL
                }
                showCalendarDialog = false
            }
        )
    }
    if (showMessageDetails) {
        AlertDialog(
            onDismissRequest = { showMessageDetails = false },
            title = { Text("账单处理详情") },
            text = { Text(message) },
            confirmButton = {
                TextButton(onClick = { showMessageDetails = false }) { Text("关闭") }
            }
        )
    }

    if (showUnifiedStoreDialog) {
        CustomerUnifiedStoreDialog(
            db = db,
            date = dayAnchor.toString(),
            unmatchedPayments = unmatchedBeforeUnified,
            defaultStoreId = selectedStoreId,
            onDismiss = { showUnifiedStoreDialog = false },
            onSaved = {
                showUnifiedStoreDialog = false
                locationEditTick++
                onChanged()
            }
        )
    }

    if (showSettings) {
        CustomerAnalysisSettingsDialog(
            settings = settings,
            importBatches =
                importBatches,
            onDismiss = {
                showSettings = false
            },
            onSave = {
                updated ->
                db.saveCustomerAnalysisSettings(
                    updated
                )
                showSettings = false
                onChanged()
            }
        )
    }
}

@Composable
private fun CustomerAnalysisSettingsDialog(
    settings: CustomerAnalysisSettings,
    importBatches: List<PaymentImportBatchRecord>,
    onDismiss: () -> Unit,
    onSave: (CustomerAnalysisSettings) -> Unit
) {
    var enabled by remember(
        settings
    ) {
        mutableStateOf(
            settings.excludeLargePayments
        )
    }
    var thresholdText by remember(
        settings
    ) {
        mutableStateOf(
            cleanSettingNumber(
                settings.largePaymentThreshold
            )
        )
    }
    val threshold =
        thresholdText
            .toDoubleOrNull()
    val valid =
        threshold != null &&
            threshold >= 1.0

    AlertDialog(
        onDismissRequest =
            onDismiss,
        title = {
            Text("客户分析设置")
        },
        text = {
            Column(
                verticalArrangement =
                    Arrangement.spacedBy(
                        10.dp
                    )
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment =
                        androidx.compose.ui.Alignment.CenterVertically
                ) {
                    Column(
                        Modifier.weight(
                            1f
                        )
                    ) {
                        Text(
                            "排除大额收款",
                            fontWeight =
                                FontWeight.SemiBold
                        )
                        Text(
                            "达到阈值的单笔收款不进入客户分析。",
                            style =
                                MaterialTheme
                                    .typography
                                    .labelSmall,
                            color =
                                Color.Gray
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            enabled = it
                        }
                    )
                }

                OutlinedTextField(
                    value =
                        thresholdText,
                    onValueChange = {
                        value ->
                        thresholdText =
                            value.filter {
                                ch ->
                                ch.isDigit() ||
                                    ch == '.'
                            }
                    },
                    label = {
                        Text(
                            "大额阈值（元）"
                        )
                    },
                    enabled = enabled,
                    singleLine = true,
                    keyboardOptions =
                        KeyboardOptions(
                            keyboardType =
                                KeyboardType.Decimal
                        ),
                    modifier =
                        Modifier.fillMaxWidth()
                )

                Text(
                    "默认 2000。只影响客户分析、排行、客单价、复购和生命周期；原始账单与正式营业额不会删除或修改。",
                    style =
                        MaterialTheme
                            .typography
                            .bodySmall,
                    color =
                        Color.DarkGray
                )

                if (
                    importBatches.isNotEmpty()
                ) {
                    HorizontalDivider()
                    Text(
                        "最近导入",
                        fontWeight =
                            FontWeight.SemiBold
                    )
                    importBatches
                        .take(
                            3
                        )
                        .forEach {
                            batch ->
                            Text(
                                (
                                    if (
                                        batch.platform ==
                                        "WECHAT"
                                    ) {
                                        "微信"
                                    } else {
                                        "支付宝"
                                    }
                                    ) +
                                    " · " +
                                    batch.fileName +
                                    " · " +
                                    formatTime(
                                        batch.importedAt
                                    ),
                                style =
                                    MaterialTheme
                                        .typography
                                        .labelSmall,
                                color =
                                    Color.Gray,
                                maxLines = 1
                            )
                        }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    onSave(
                        CustomerAnalysisSettings(
                            excludeLargePayments =
                                enabled,
                            largePaymentThreshold =
                                threshold
                                    ?: settings.largePaymentThreshold
                        )
                    )
                },
                enabled =
                    !enabled ||
                        valid
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(
                onClick =
                    onDismiss
            ) {
                Text("取消")
            }
        }
    )
}

@Composable
private fun CustomerAnalysisFilterDropdown(
    label: String,
    value: String,
    options: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    onSelect: (String) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        Surface(color = Color(0xFFE8EFEB), shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth().clickable { expanded = true }) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("$label  ", color = Color.Gray,
                    style = MaterialTheme.typography.labelSmall)
                Text(value, modifier = Modifier.weight(1f),
                    color = Color(0xFF087D4E), fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodySmall,
                    softWrap = true)
                Text("⌄", color = Color(0xFF087D4E),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (key, text) ->
                DropdownMenuItem(
                    text = { Text(text, softWrap = true) },
                    onClick = { expanded = false; onSelect(key) }
                )
            }
        }
    }
}

@Composable
private fun CustomerPaymentRecordsContent(
    records: List<CustomerPaymentRecord>,
    importBatches: List<PaymentImportBatchRecord>,
    settings: CustomerAnalysisSettings,
    excludedIds: Set<Long>,
    autoLargeIds: Set<Long>,
    onStateChange: (Long, String) -> Unit,
    collectorAssignments: Map<String, String>,
    collectorOptions: List<Pair<String, String>>,
    onAssignBatch: (PaymentImportBatchRecord) -> Unit,
    onAssignBatches: (List<PaymentImportBatchRecord>, String) -> Boolean,
    listState: LazyListState,
    coverageContent: @Composable () -> Unit
) {
    var filter by remember {
        mutableStateOf(
            CustomerRecordFilter.ALL
        )
    }

    var showImportHistory by remember { mutableStateOf(false) }
    var showBatchCollectorPicker by remember { mutableStateOf(false) }
    var selectedBatchKeys by remember { mutableStateOf(emptySet<String>()) }
    var batchSaveError by remember { mutableStateOf(false) }

    var pageSize by remember(filter) { mutableIntStateOf(200) }
    val paymentsState = remember(records) { mutableStateOf<List<CustomerPaymentRecord>?>(null) }
    LaunchedEffect(paymentsState) {
        paymentsState.value = withContext(Dispatchers.Default) {
            records
                .filter {
                    it.amount >
                        0.005
                }
                .sortedWith(
                    compareByDescending<CustomerPaymentRecord> {
                        it.tradeTime
                    }
                        .thenByDescending {
                            it.id
                        }
                )
        }
    }

    val payments = paymentsState.value
    if (payments == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    val visibleState = remember(payments, filter, excludedIds, settings) {
        mutableStateOf<List<CustomerPaymentRecord>?>(null)
    }
    LaunchedEffect(visibleState) {
        visibleState.value = withContext(Dispatchers.Default) {
            payments.filter {
                record ->
                val excluded =
                    record.id in
                        excludedIds
                val large =
                    record.amount >=
                        settings.largePaymentThreshold

                when (filter) {
                    CustomerRecordFilter.ALL ->
                        true

                    CustomerRecordFilter.NORMAL ->
                        !excluded

                    CustomerRecordFilter.LARGE ->
                        large

                    CustomerRecordFilter.EXCLUDED ->
                        excluded
                }
            }
        }
    }

    val visible = visibleState.value
    if (visible == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }
    // One vertical scroll container for coverage, toolbar, filters and cards:
    // none of the records controls steals height from the actual list.
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        item(key = "coverage") { coverageContent() }
        item(key = "records_toolbar") {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("收款记录 · ${visible.size}笔",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                TextButton(onClick = { showImportHistory = true }) {
                    Text("账单归属 ›")
                }
            }
        }
        item(key = "records_filters") {
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                CustomerRecordFilter.entries.forEach { option ->
                    FilterChip(
                        selected = filter == option,
                        onClick = { filter = option },
                        label = { Text(option.label) }
                    )
                }
            }
        }
        if (settings.excludeLargePayments) {
            item(key = "large_payment_hint") {
                Text(
                    "单笔 ≥ ${money(settings.largePaymentThreshold)} 默认不进入客户分析；可在单笔记录中选择“仍计入”。",
                    modifier = Modifier.padding(horizontal = 2.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }
        }
        if (visible.isEmpty()) {
            item(key = "empty_receipts") {
                Text("当前筛选没有收款记录。",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray)
            }
        }
                items(
                    count = minOf(pageSize, visible.size),
                    key = { index -> visible[index].id }
                ) { index ->
                    val record = visible[index]
                    val excluded =
                        record.id in
                            excludedIds
                    val autoLarge =
                        record.id in
                            autoLargeIds
                    val large =
                        record.amount >=
                            settings.largePaymentThreshold
                    val platform =
                        if (
                            record.platform ==
                            "WECHAT"
                        ) {
                            "微信"
                        } else {
                            "支付宝"
                        }

                    Card(
                        colors =
                            CardDefaults.cardColors(
                                containerColor =
                                    if (excluded) {
                                        Color(
                                            0xFFFFF6E8
                                        )
                                    } else {
                                        Color.White
                                    }
                            )
                    ) {
                        Column(
                            Modifier.padding(
                                horizontal = 10.dp,
                                vertical = 8.dp
                            ),
                            verticalArrangement =
                                Arrangement.spacedBy(
                                    3.dp
                                )
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment =
                                    androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Column(
                                    Modifier.weight(
                                        1f
                                    )
                                ) {
                                    Text(
                                        record.customerName
                                            .ifBlank {
                                                "匿名客户"
                                            },
                                        fontWeight =
                                            FontWeight.SemiBold,
                                        maxLines = 1
                                    )
                                    Text(
                                        "${formatTradeDateTime(record.tradeTime)} · $platform" +
                                            if (
                                                record.storeName
                                                    .isNotBlank()
                                            ) {
                                                " · ${record.storeName}"
                                            } else {
                                                ""
                                            },
                                        style =
                                            MaterialTheme
                                                .typography
                                                .labelSmall,
                                        color =
                                            Color.Gray,
                                        maxLines = 1
                                    )
                                }
                                Text(
                                    money(
                                        record.amount
                                    ),
                                    fontWeight =
                                        FontWeight.Bold,
                                    color =
                                        if (excluded) {
                                            Color(
                                                0xFF9A6700
                                            )
                                        } else {
                                            Color(
                                                0xFF087D4E
                                            )
                                        }
                                )
                            }

                            val statusText =
                                when {
                                    record.analysisIncludedOverride ->
                                        "已确认计入" +
                                            if (large) {
                                                " · 大额"
                                            } else {
                                                ""
                                            }

                                    record.analysisExcluded ->
                                        "已手动排除"

                                    excluded &&
                                        autoLarge ->
                                        "已按大额规则排除"

                                    large ->
                                        "大额收款"

                                    else ->
                                        "正常经营收款"
                                }

                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment =
                                    androidx.compose.ui.Alignment.CenterVertically
                            ) {
                                Text(
                                    statusText,
                                    modifier =
                                        Modifier.weight(
                                            1f
                                        ),
                                    style =
                                        MaterialTheme
                                            .typography
                                            .bodySmall,
                                    color =
                                        when {
                                            record.analysisIncludedOverride ->
                                                Color(
                                                    0xFF087D4E
                                                )

                                            excluded ->
                                                Color(
                                                    0xFF9A6700
                                                )

                                            else ->
                                                Color.Gray
                                        }
                                )

                                when {
                                    record.analysisIncludedOverride ->
                                        TextButton(
                                            onClick = {
                                                onStateChange(
                                                    record.id,
                                                    "DEFAULT"
                                                )
                                            },
                                            contentPadding =
                                                PaddingValues(
                                                    horizontal = 6.dp
                                                )
                                        ) {
                                            Text(
                                                "恢复默认"
                                            )
                                        }

                                    excluded &&
                                        (
                                            large ||
                                                autoLarge
                                            ) ->
                                        TextButton(
                                            onClick = {
                                                onStateChange(
                                                    record.id,
                                                    "INCLUDED"
                                                )
                                            },
                                            contentPadding =
                                                PaddingValues(
                                                    horizontal = 6.dp
                                                )
                                        ) {
                                            Text(
                                                "仍计入"
                                            )
                                        }

                                    excluded ->
                                        TextButton(
                                            onClick = {
                                                onStateChange(
                                                    record.id,
                                                    "DEFAULT"
                                                )
                                            },
                                            contentPadding =
                                                PaddingValues(
                                                    horizontal = 6.dp
                                                )
                                        ) {
                                            Text(
                                                "恢复计入"
                                            )
                                        }

                                    else ->
                                        TextButton(
                                            onClick = {
                                                onStateChange(
                                                    record.id,
                                                    "EXCLUDED"
                                                )
                                            },
                                            contentPadding =
                                                PaddingValues(
                                                    horizontal = 6.dp
                                                )
                                        ) {
                                            Text(
                                                "排除此笔"
                                            )
                                        }
                                }
                            }
                        }
                    }
                }
                if (visible.size > pageSize) {
                    item {
                        TextButton(
                            onClick = { pageSize += 200 },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("加载更多（已显示 ${pageSize.coerceAtMost(visible.size)} / ${visible.size} 笔）")
                        }
                    }
                }
    }
    if (showImportHistory) {
        var billQuery by remember { mutableStateOf("") }
        val matchingBatches = remember(importBatches, billQuery, collectorAssignments, collectorOptions) {
            val keyword = billQuery.trim()
            if (keyword.isBlank()) importBatches else importBatches.filter { batch ->
                val collectorId = collectorAssignments["${batch.platform}|${batch.fileHash}"].orEmpty()
                val name = collectorOptions.firstOrNull { it.first == collectorId }?.second
                    ?: "未指定"
                listOf(batch.fileName, batch.platform, batch.firstReceiptDate,
                    batch.lastReceiptDate, name).any { it.contains(keyword, ignoreCase = true) }
            }
        }
        AlertDialog(
            onDismissRequest = { showImportHistory = false },
            title = { Text("历史账单 · 指定收款人", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("点击每份账单右侧的收款人即可修改归属；不会修改原始账单或营业额。",
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    OutlinedTextField(
                        value = billQuery, onValueChange = { billQuery = it },
                        modifier = Modifier.fillMaxWidth(), singleLine = true,
                        placeholder = { Text("搜索文件、日期或收款人") },
                        textStyle = MaterialTheme.typography.bodySmall
                    )
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("已选 ${selectedBatchKeys.size}份",
                            style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = {
                            showImportHistory = false
                            showBatchCollectorPicker = true
                        }, enabled = selectedBatchKeys.isNotEmpty()) {
                            Text("批量指定收款人 ›")
                        }
                    }
                    Box(Modifier.fillMaxWidth().heightIn(max = 360.dp)) {
                        ImportBatchList(
                            matchingBatches, collectorAssignments, collectorOptions,
                            onAssignBatch = {
                                showImportHistory = false
                                onAssignBatch(it)
                            },
                            selectedBatchKeys = selectedBatchKeys,
                            onToggle = { key ->
                                selectedBatchKeys = if (key in selectedBatchKeys)
                                    selectedBatchKeys - key else selectedBatchKeys + key
                            }
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportHistory = false }) { Text("关闭") }
            }
        )
    }
    if (showBatchCollectorPicker) {
        CustomerBillCollectorPicker(
            options = collectorOptions,
            current = "",
            title = "批量账单 · 指定收款人",
            onDismiss = { showBatchCollectorPicker = false; showImportHistory = true },
            onConfirm = { selectedCollector ->
                val chosen = importBatches.filter {
                    "${it.platform}|${it.fileHash}" in selectedBatchKeys
                }
                batchSaveError = !onAssignBatches(chosen, selectedCollector)
                if (!batchSaveError) {
                    selectedBatchKeys = emptySet()
                    showBatchCollectorPicker = false
                }
            }
        )
    }
    if (batchSaveError) {
        AlertDialog(
            onDismissRequest = { batchSaveError = false },
            title = { Text("批量保存未完成") },
            text = { Text("部分账单可能已更改归属，请重新同步并核对后继续。") },
            confirmButton = {
                TextButton(onClick = { batchSaveError = false }) { Text("知道了") }
            }
        )
    }
}

private fun importPaymentFile(
    db: AppDatabase,
    uri: Uri,
    resolver: ContentResolver
): PaymentImportOutcome {
    var fileName = "账单"
    var declaredSize = -1L
    resolver.query(
        uri,
        arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
        null,
        null,
        null
    )?.use { cursor ->
        if (cursor.moveToFirst()) {
            cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                .takeIf { it >= 0 }
                ?.let { fileName = cursor.getString(it) ?: fileName }
            cursor.getColumnIndex(OpenableColumns.SIZE)
                .takeIf { it >= 0 && !cursor.isNull(it) }
                ?.let { declaredSize = cursor.getLong(it) }
        }
    }

    val limit = 30L * 1024L * 1024L
    if (declaredSize > limit) {
        throw IllegalArgumentException("账单文件超过 30MB，请缩小导出时间范围")
    }

    val bytes = resolver.openInputStream(uri)?.use { it.readBytes() }
        ?: throw IllegalArgumentException("无法打开所选文件")
    if (bytes.size.toLong() > limit) {
        throw IllegalArgumentException("账单文件超过 30MB，请缩小导出时间范围")
    }

    val parsed = PaymentBillParser.parse(fileName, bytes)
    return db.importCustomerPaymentBill(
        fileName = fileName,
        fileHash = PaymentBillParser.fileHash(bytes),
        parsed = parsed
    )

}

@Composable
private fun ImportOutcomeCard(outcome: PaymentImportOutcome) {
    Surface(shape = RoundedCornerShape(10.dp), color = Color.White) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                if (outcome.platform == "WECHAT") "微信账单" else "支付宝账单",
                fontWeight = FontWeight.Bold
            )
            Text(
                "总行数 ${outcome.totalRows} · 识别 ${outcome.acceptedRows} · 新增 ${outcome.insertedRows} · 重复 ${outcome.duplicateRows}",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "非经营交易 ${outcome.ignoredRows} · 退款 ${outcome.refundRows} · 未匹配位置 ${outcome.unmatchedStoreRows}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun ImportBatchList(
    batches: List<PaymentImportBatchRecord>,
    assignments: Map<String, String>,
    collectorOptions: List<Pair<String, String>>,
    onAssignBatch: (PaymentImportBatchRecord) -> Unit,
    selectedBatchKeys: Set<String> = emptySet(),
    onToggle: ((String) -> Unit)? = null
) {
    if (batches.isEmpty()) {
        Text("还没有导入记录", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        return
    }
    LazyColumn(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        items(batches) { batch ->
            Surface(shape = RoundedCornerShape(8.dp), color = Color(0xFFF8FAF9)) {
                Column(Modifier.padding(8.dp)) {
                    if (onToggle != null) {
                        val key = "${batch.platform}|${batch.fileHash}"
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = key in selectedBatchKeys,
                                onCheckedChange = { onToggle(key) })
                            Text("加入批量指定", style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.clickable { onToggle(key) })
                        }
                    }
                    Text(
                        (if (batch.platform == "WECHAT") "微信" else "支付宝") + " · " + batch.fileName,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        if (batch.firstReceiptDate.isBlank())
                            "无已识别经营收款日期 · 可能为非经营交易或退款文件"
                        else "${if (batch.coverageSource == "FILE") "文件收款日期" else "历史已保存收款日期"}：" +
                            "${batch.firstReceiptDate} ～ ${batch.lastReceiptDate} · " +
                            "${batch.receiptDays}个有收款日 · ${batch.receiptCount}笔" +
                            if (batch.coverageSource == "INSERTED_ONLY")
                                "（旧版去重后留存记录，范围可能不全）" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF087D4E)
                    )
                    Row(Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "识别 ${batch.acceptedRows} · 重复 ${batch.duplicateRows} · ${formatTime(batch.importedAt)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.Gray, modifier = Modifier.weight(1f)
                        )
                        val syncId = assignments["${batch.platform}|${batch.fileHash}"].orEmpty()
                        val collectorName = collectorOptions.firstOrNull { it.first == syncId }?.second
                            ?: "未指定"
                        Text("$collectorName ›",
                            modifier = Modifier.clickable { onAssignBatch(batch) }
                                .padding(horizontal = 4.dp, vertical = 5.dp),
                            color = Color(0xFF087D4E),
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun EmptyCustomerAnalysis() {
    SimpleEmpty(
        "还没有经营收款数据\n\n导入微信或支付宝官方账单后，只提取二维码收款 / 经营收款。普通转账、红包、提现和其他交易不会进入客户分析。"
    )
}

@Composable
private fun CustomerDetailsContent(
    result: CustomerAnalysisResult,
    section: CustomerDetailSection,
    onSectionChange: (CustomerDetailSection) -> Unit,
    businessCustomerSummary: BusinessCustomerRecordSummary,
    selectedPeriod: String
) {
    var sampleExpanded by remember { mutableStateOf(false) }
    val sampleSufficient = result.summary.customerCount >= 3
    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            BusinessRecordCustomerCard(businessCustomerSummary, selectedPeriod)
            Text(
                "历史营业记录的新客/老客为经营表填写的数据；旧记录曾可能被匿名账单错误回填，请以营业表核对为准。本页不会改写营业记录。",
                style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700)
            )
            Text(
                if (result.summary.customerCount == 0)
                    "账单暂无可靠的付款人标识，新老客和复购情况无法判定"
                else "账单可识别样本：首次出现 ${result.summary.newCustomerCount} · 历史出现 ${result.summary.oldCustomerCount} · 样本复购率 ${percent(result.summary.repeatRate)}",
                style = MaterialTheme.typography.bodySmall,
                color = if (result.summary.customerCount == 0) Color(0xFF9A6700) else Color(0xFF087D4E),
                fontWeight = FontWeight.Medium
            )
            Text("可靠识别付款方 ${result.summary.customerCount} · 可识别样本分析 " +
                (if (sampleExpanded) "收起 ⌃" else "详情 ›"),
                modifier = Modifier.fillMaxWidth().clickable { sampleExpanded = !sampleExpanded }
                    .padding(vertical = 4.dp),
                style = MaterialTheme.typography.bodySmall, color = Color(0xFF087D4E))
            if (sampleSufficient || sampleExpanded) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                CustomerDetailSection.entries.forEach { item ->
                    val selected = section == item
                    Surface(
                        modifier = Modifier.weight(1f).clickable { onSectionChange(item) },
                        color = if (selected) Color(0xFFE3F2E9) else Color.White,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(item.label, modifier = Modifier.padding(vertical = 10.dp),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            color = if (selected) Color(0xFF087D4E) else Color.DarkGray,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            }
        }
        if (sampleSufficient || sampleExpanded) {
        Box(Modifier.weight(1f)) {
            when (section) {
                CustomerDetailSection.REPEAT -> CustomerRepeatAnalysis(result.profiles)
                CustomerDetailSection.RANKING -> CustomerRankingAnalysis(result.profiles)
                CustomerDetailSection.LIFECYCLE ->
                    CustomerLifecycleAnalysis(result.lifecycles, result.profiles)
            }
        }
        } else {
            Text("可识别样本少于3位，复购、排行和生命周期默认收起；营业表新老客仍照常显示。",
                modifier = Modifier.padding(12.dp),
                style = MaterialTheme.typography.bodySmall, color = Color.Gray)
        }
    }
}

/** Same source as the business form; not a second editable WeChat-only cache. */
@Composable
private fun BusinessRecordCustomerCard(
    stats: BusinessCustomerRecordSummary,
    selectedPeriod: String
) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("营业记录新老客", fontWeight = FontWeight.SemiBold)
            if (!stats.available) {
                Text("$selectedPeriod · 暂无营业记录",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            } else {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("新客 ${stats.newCustomers}", style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF087D4E))
                    Text("老客 ${stats.returningCustomers}", style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF087D4E))
                    Text("合计 ${stats.total}", style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold)
                }
                Text("$selectedPeriod · ${stats.operatingDays}个营业日 · ${stats.storeCount}个位置",
                    style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                if (stats.total > 0L) {
                    Text(
                        "老客占比 ${String.format(Locale.CHINA, "%.1f",
                            stats.returningCustomers * 100.0 / stats.total)}%",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Text(
                "直接汇总经营表已保存的新客、老客；按所选日期和营业位置统计。与收款人、支付渠道筛选无关，也不等同于微信官方独立统计。历史的0可能是未填或实际为0。",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray
            )
        }
    }
}

@Composable
private fun CustomerReceiptReconciliationDetails(
    reconciliations: List<CustomerPaymentReconciliation>
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        reconciliations.forEach { item ->
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.storeName, style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.SemiBold)
                Text("微信 营业表 ${money(item.wechatBusiness)} · 已导入 ${money(item.wechatObserved)}（${item.wechatPayments}笔）",
                    style = MaterialTheme.typography.labelSmall)
                Text("支付宝 营业表 ${money(item.alipayBusiness)} · 已导入 ${money(item.alipayObserved)}（${item.alipayPayments}笔）",
                    style = MaterialTheme.typography.labelSmall)
                if (item.hasSharedAccount) {
                    Text("共享收款：微信${item.sharedWechatPayments}笔、支付宝${item.sharedAlipayPayments}笔；不能按单摊差额判断。",
                        style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
                }
                if (item.unmatchedPaymentsForDay > 0) {
                    Text("当日还有${item.unmatchedPaymentsForDay}笔未匹配位置。",
                        style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
                }
            }
        }
        Text("已导入金额不等于完整账单覆盖。未核实收款人、平台及导出时间范围前不判断漏收；现金不对账。",
            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
    }
}

@Composable
private fun CustomerOverview(
    result: CustomerAnalysisResult,
    hourlyTraffic: List<CustomerHourlyPoint>,
    platformHourlyTraffic: List<PaymentPlatformHour>,
    singleDayRecords: List<CustomerPaymentRecord>,
    platformCoverage: List<PaymentPlatformCoverage>,
    receiptAudit: PaymentReceiptAudit,
    reconciliations: List<CustomerPaymentReconciliation>,
    sharedCollectorGroups: List<SharedCollectorTraffic>,
    dailyTraffic: List<CustomerDailyTrafficPoint>,
    sameWeekdayComparisons: List<CustomerSameWeekdayComparison>,
    trafficComparisons: List<CustomerTrafficComparison>,
    weatherResults: List<CustomerWeatherTrafficResult>,
    amountBands: List<CustomerPaymentAmountBand>,
    storePatterns: List<CustomerStoreTrafficPattern>,
    savedSessionsForDay: Int,
    selectedStoreId: Long,
    storePerformances: List<CustomerStoreDailyPerformance>,
    comparisonRecords: List<CustomerPaymentRecord>,
    selectedPlatform: CustomerPaymentPlatform,
    onPlatformChange: (CustomerPaymentPlatform) -> Unit,
    displayDate: LocalDate,
    displayStoreName: String,
    displayCollectorName: String,
    dailySessions: List<CustomerTrafficSession>,
    dailyBusiness: List<StoreDailyRecord>,
    singleDay: Boolean,
    unmatchedBeforeUnified: Int,
    assignedStoreName: String?,
    onUnifiedStore: () -> Unit,
    payments: List<CustomerPaymentRecord>,
    onRhythm: () -> Unit,
    onSelectDay: (String) -> Unit
) {
    val s = result.summary
    var showQualityDetails by remember { mutableStateOf(false) }
    var showStores by remember { mutableStateOf(false) }
    var showShared by remember { mutableStateOf(false) }
    var showSameWeekday by remember(displayDate, selectedStoreId) { mutableStateOf(false) }
    val reliablePayments = remember(payments) {
        payments.count { PaymentTrafficAnalytics.isIdentified(it) }
    }
    val identityCoverage = if (payments.isNotEmpty()) {
        (reliablePayments * 100.0 / payments.size).toInt()
    } else null
    val missingPlatform = platformCoverage.filter { it.paymentCount == 0 }
    val anonymousPayments = payments.size - reliablePayments
    val unresolved = payments.count { it.storeId <= 0L &&
        it.storeName != CustomerCollectorStoreAttribution.SHARED_STORE_NAME }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (sharedCollectorGroups.isNotEmpty()) {
            item {
                val storeNames = sharedCollectorGroups.flatMap { it.stores }
                    .distinctBy { it.first }
                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF6E6))) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(Modifier.fillMaxWidth().clickable { showShared = !showShared }
                                .padding(vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text("涉及${storeNames.size}个位置的共享收款",
                                modifier = Modifier.weight(1f),
                                fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF9A6700))
                            Text(if (showShared) "收起 ⌃" else "详情 ›",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF087D4E))
                        }
                        AnimatedVisibility(showShared) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(if (selectedStoreId > 0L)
                                    "本位置独立收款与涉及本位置的共享收款分开显示，共享金额不计入该摊位独立营业额。"
                                    else "共享账号只在合计中计一次，不能拆给各个位置。",
                                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
                                sharedCollectorGroups.take(8).forEach { group ->
                                    Text("${group.date} · ${group.partnerName} · " +
                                        (if (group.platform == "WECHAT") "微信" else "支付宝") +
                                        " · ${group.payments}笔 / ${money(group.amount)}",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("涉及：${group.storeNames}",
                                        style = MaterialTheme.typography.labelSmall, color = Color.DarkGray)
                                }
                                if (sharedCollectorGroups.size > 8)
                                    Text("另有${sharedCollectorGroups.size - 8}组",
                                        style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }
            }
        }
        if (singleDay && (unmatchedBeforeUnified > 0 || assignedStoreName != null)) {
            item {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onUnifiedStore)
                        .padding(horizontal = 5.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (assignedStoreName != null)
                            "统一归属：$assignedStoreName · 人为归类"
                        else "未匹配位置 $unmatchedBeforeUnified 笔",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF9A6700)
                    )
                    Text("指定位置 ›", style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF087D4E))
                }
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Metric(if (selectedStoreId > 0L) "独立电子收款" else "电子收款",
                        money(s.netRevenue), Modifier.weight(1f))
                    Metric("付款笔数", s.paymentCount.toString(), Modifier.weight(1f))
                    Metric("笔均收款", money(s.averageTicket), Modifier.weight(1f))
                }
                // The hour chart already explains why an all-store comparison is unavailable.
                // Avoid repeating the same multi-line warning above the audit section.
                if (singleDay && selectedStoreId > 0L) {
                    Text(CustomerOverviewPolicies.headline(
                        trafficComparisons, selectedStoreId, comparisonRecords, selectedPlatform.name),
                        color = Color(0xFF087D4E),
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 2.dp))
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().clickable { showQualityDetails = !showQualityDetails }
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            "账单核对 · 微信${if (platformCoverage.any { it.platform == "WECHAT" && it.paymentCount > 0 }) "有" else "—"}" +
                                " · 支付宝${if (platformCoverage.any { it.platform == "ALIPAY" && it.paymentCount > 0 }) "有" else "—"}" +
                                " · 待核验",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.labelMedium, maxLines = 2
                        )
                        Text(if (showQualityDetails) "收起⌃" else "详情⌄",
                            color = Color(0xFF087D4E), style = MaterialTheme.typography.labelSmall)
                    }
                    AnimatedVisibility(showQualityDetails) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "当前范围：有效付款 ${payments.size}笔 · 可靠身份 ${reliablePayments}笔 · 匿名或不可靠 ${anonymousPayments}笔" +
                                    (if (unresolved > 0) " · 未匹配位置 ${unresolved}笔" else ""),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text("身份覆盖率按可识别付款笔数÷全部有效付款笔数计算；不是到店客流覆盖率。",
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            if (missingPlatform.isNotEmpty()) {
                                Text("有支付平台未导入经营收款，合并数据可能不完整。",
                                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
                            }
                            PaymentSourceCoverageCard(platformCoverage)
                            Text(
                                "账单核对 · 未匹配位置 ${receiptAudit.unmatchedPayments}笔 · 退款 ${receiptAudit.refundRows}条" +
                                    " · 流水号重复疑点 ${receiptAudit.repeatedTransactionRefs}组",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.DarkGray
                            )
                            if (receiptAudit.assignedOutsideSavedWindow > 0) {
                                Text(
                                    "有 ${receiptAudit.assignedOutsideSavedWindow}笔历史收款的位置与已保存营业时段不符；可能是旧版错误匹配，请人工核对，未自动修改原始账单。",
                                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700)
                                )
                            }
                            if (receiptAudit.sessionsWithoutMatchedReceipts.isNotEmpty()) {
                                Text(
                                    "以下营业场次暂无已匹配的当前渠道收款，不代表0笔或未营业：",
                                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700)
                                )
                                receiptAudit.sessionsWithoutMatchedReceipts.take(4).forEach { day ->
                                    Text("· $day", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                                if (receiptAudit.sessionsWithoutMatchedReceipts.size > 4) {
                                    Text("另有 ${receiptAudit.sessionsWithoutMatchedReceipts.size - 4}个场次待核对",
                                        style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                            }
                            Text("数据缺失可能是未导入、该渠道无交易或位置未匹配；上述核对仅作提示，不回写历史交易。",
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            if (singleDay && reconciliations.isNotEmpty()) {
                                HorizontalDivider()
                                Text("营业表电子收款对照（仅详情显示）",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold)
                                CustomerReceiptReconciliationDetails(reconciliations)
                            }
                        }
                    }
                }
            }
        }
        if (singleDay && sameWeekdayComparisons.isNotEmpty()) {
            item(key = "weekday_comparison") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { showSameWeekday = !showSameWeekday }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "可识别客户 · 同位置同星期",
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            if (showSameWeekday) "收起 ⌃" else "查看 ›",
                            color = Color(0xFF087D4E),
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                    AnimatedVisibility(showSameWeekday) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                "仅统计有可靠付款人标识的独立收款；不能代表全部付款笔数。" +
                                    "同星期历史少于3天时，不应据此判断客流涨跌。",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF9A6700)
                            )
                            SameWeekdayCustomerCard(sameWeekdayComparisons)
                        }
                    }
                }
            }
        }
        if (singleDay) {
            item {
                HourlyCustomerTrafficCard(
                    points = hourlyTraffic,
                    platformHours = platformHourlyTraffic,
                    dayRecords = singleDayRecords,
                    comparison = trafficComparisons.singleOrNull()
                        ?.takeIf { selectedStoreId > 0L && it.storeId == selectedStoreId },
                    historicRecords = comparisonRecords,
                    selectedPlatform = selectedPlatform,
                    onPlatformChange = onPlatformChange,
                    displayDate = displayDate,
                    displayStoreName = displayStoreName,
                    displayCollectorName = displayCollectorName
                )
            }
            if (trafficComparisons.isNotEmpty()) {
                items(weatherResults, key = { "weather_${it.storeId}" }) {
                    CustomerWeatherTrafficCard(it)
                }
            } else {
                item {
                    Text("没有可匹配的正式营业位置或完整小时区间；无法验证同位置历史客流。",
                        color = Color.Gray, style = MaterialTheme.typography.bodySmall)
                }
            }
        } else if (dailyTraffic.isNotEmpty()) {
            item {
                DailyCustomerTrafficCard(
                    points = dailyTraffic,
                    onSelectDay = onSelectDay,
                    sessions = dailySessions,
                    dailyBusiness = dailyBusiness,
                    sourceRows = comparisonRecords,
                    selectedStoreId = selectedStoreId,
                    platform = selectedPlatform.name
                )
            }
        }
        item { CustomerPaymentAmountBandCard(amountBands) }
        if (storePatterns.isNotEmpty()) {
            item { CustomerStoreTrafficPatternCard(storePatterns) }
        }
        if (result.stores.size > 1) {
            item {
                Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().clickable { showStores = !showStores }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("营业位置对比 · ${result.stores.size} 个位置",
                                fontWeight = FontWeight.SemiBold)
                            Text(if (showStores) "收起⌃" else "展开⌄",
                                style = MaterialTheme.typography.labelSmall, color = Color(0xFF087D4E))
                        }
                        AnimatedVisibility(showStores) {
                            Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                storePerformances.forEach { store ->
                                    HorizontalDivider()
                                    Text(store.storeName, fontWeight = FontWeight.SemiBold,
                                        style = MaterialTheme.typography.bodySmall)
                                    Text("有账单营业日 ${store.observedBusinessDays}/${store.operatingDays} · " +
                                        "日均${String.format(Locale.CHINA,"%.1f",store.dailyPayments)}笔 · " +
                                        "日均${money(store.dailyRevenue)}",
                                        color = Color(0xFF087D4E), style = MaterialTheme.typography.bodySmall)
                                    Text("笔均${money(store.averagePayment)}" +
                                        (store.hourlyPayments?.let { " · 每小时${String.format(Locale.CHINA,"%.1f",it)}笔" }
                                            ?: " · 营业时长未齐，暂不算每小时"),
                                        style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                }
                                Text("只计已导入的独立收款；共享金额不分摊。日均按有账单营业日计算，缺失日不作0。",
                                    style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            }
                        }
                    }
                }
            }
        }
        if (result.change.available) {
            item { RevenueChangeCard(result.change) }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onRhythm).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("经营节奏与天气影响", fontWeight = FontWeight.SemiBold)
                        Text("查看同星期、正式营业记录和降雨诊断",
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                    }
                    Text("查看 ›", color = Color(0xFF087D4E))
                }
            }
        }
    }
}

@Composable
private fun PaymentSourceCoverageCard(coverage: List<PaymentPlatformCoverage>) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("电子收款账单覆盖", fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                coverage.forEach { item ->
                    Column(Modifier.weight(1f)) {
                        Text(if (item.platform == "WECHAT") "微信" else "支付宝",
                            color = if (item.platform == "WECHAT") Color(0xFF087D4E) else Color(0xFF2777C5),
                            fontWeight = FontWeight.SemiBold)
                        Text(if (item.paymentCount == 0) "未导入" else "${item.paymentCount}笔",
                            style = MaterialTheme.typography.bodyMedium)
                        Text(
                            if (item.firstDate == null) "没有经营收款账单"
                            else if (item.firstDate == item.lastDate) item.firstDate
                            else "${item.firstDate} ~ ${item.lastDate}",
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray
                        )
                    }
                }
            }
            if (coverage.any { it.paymentCount == 0 }) {
                Text("有支付平台尚无数据，合并统计可能不完整。",
                    color = Color(0xFF9C5B05), style = MaterialTheme.typography.labelSmall)
            }
            Text("统计仅含已导入的经营收款；现金不在内。跨平台无法可靠识别同一个人，客户数不能视为实际到店人数。",
                color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun CustomerComparisonChange(
    label: String,
    change: String,
    modifier: Modifier = Modifier
) {
    val color = when {
        change.startsWith("-") -> Color(0xFFC44A42)
        change.startsWith("+") -> Color(0xFF087D4E)
        else -> Color.Gray
    }
    Column(modifier.background(Color(0xFFF4F7F5), RoundedCornerShape(7.dp))
        .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = Color.Gray,
            softWrap = true)
        Text(change, fontWeight = FontWeight.SemiBold,
            style = MaterialTheme.typography.bodyMedium, color = color)
    }
}

@Composable
private fun HourlyCustomerTrafficCard(
    points: List<CustomerHourlyPoint>,
    platformHours: List<PaymentPlatformHour>,
    dayRecords: List<CustomerPaymentRecord>,
    comparison: CustomerTrafficComparison?,
    historicRecords: List<CustomerPaymentRecord>,
    selectedPlatform: CustomerPaymentPlatform,
    onPlatformChange: (CustomerPaymentPlatform) -> Unit,
    displayDate: LocalDate,
    displayStoreName: String,
    displayCollectorName: String
) {
    var metric by remember { mutableStateOf(CustomerTrafficMetric.PAYMENTS) }
    val byHour = remember(points) { points.associateBy { it.hour } }
    val hours = if (comparison != null) comparison.hourRows.map { it.hour } else
        (16..23).toList() + (0..5).toList()
    val comparisonHours = comparison?.hourRows?.associateBy { it.hour }.orEmpty()
    val active = points.filter { it.paymentCount > 0 }
    var selectedHour by remember(comparison?.date, comparison?.storeId, selectedPlatform) {
        mutableIntStateOf(comparison?.peakHour ?: active.maxByOrNull { it.paymentCount }?.hour ?: 18)
    }
    var detailsExpanded by remember { mutableStateOf(false) }
    fun current(hour: Int): Double = when (metric) {
        CustomerTrafficMetric.AMOUNT -> byHour[hour]?.amount?.coerceAtLeast(0.0) ?: 0.0
        else -> byHour[hour]?.paymentCount?.toDouble() ?: 0.0
    }
    fun baseline(hour: Int): Double? {
        if (comparison?.sampleSufficient != true) return null
        return when (metric) {
            CustomerTrafficMetric.AMOUNT ->
                CustomerOverviewPolicies.historicHourAmount(comparison, historicRecords, hour)
            else -> comparisonHours[hour]?.historicAverage
        }
    }
    val maxValue = hours.maxOfOrNull { hour ->
        maxOf(current(hour), baseline(hour) ?: 0.0)
    }?.coerceAtLeast(1.0) ?: 1.0
    val selectedCount = byHour[selectedHour]
    val baselineValue = baseline(selectedHour)
    val selectedValue = current(selectedHour)
    val detailRows = remember(dayRecords, selectedHour, comparison?.storeId) {
        dayRecords.filter {
            it.tradeTime.drop(11).take(2).toIntOrNull() == selectedHour &&
                (comparison == null || it.storeId == comparison.storeId)
        }.sortedWith(compareByDescending<CustomerPaymentRecord> { it.tradeTime }
            .thenByDescending { it.id })
    }
    val validComparison = comparison?.takeIf {
        it.sampleSufficient && (selectedPlatform != CustomerPaymentPlatform.ALL ||
            it.sourceCoverage.contains("＋"))
    }
    val comparisonHoursSet = remember(validComparison) {
        validComparison?.hourRows?.map { it.hour }?.toSet().orEmpty()
    }
    val currentComparableAmount = remember(dayRecords, comparisonHoursSet, validComparison) {
        if (validComparison == null) 0.0 else dayRecords.asSequence().filter {
            it.netAmount > 0.005 && it.storeId == validComparison.storeId &&
                it.tradeTime.drop(11).take(2).toIntOrNull() in comparisonHoursSet
        }.sumOf { it.netAmount }
    }
    val historicComparableAmount = remember(validComparison, historicRecords) {
        validComparison?.let { CustomerOverviewPolicies.historicTotalAmount(it, historicRecords) }
    }
    val historicTicket = validComparison?.baselinePayments?.takeIf { it > 0.005 }
        ?.let { count -> historicComparableAmount?.let { it / count } }
    val currentTicket = validComparison?.currentPayments?.takeIf { it > 0 }
        ?.let { currentComparableAmount / it }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("逐小时付款 · 本次与历史同期", fontWeight = FontWeight.Bold)
            Text(CustomerAnalysisDisplayPolicy.detailContext(
                    displayDate, displayStoreName, selectedPlatform.label,
                    displayCollectorName.takeUnless { it == "全部收款人" }.orEmpty()),
                style = MaterialTheme.typography.labelSmall, color = Color(0xFF087D4E),
                softWrap = true)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                listOf(CustomerTrafficMetric.PAYMENTS, CustomerTrafficMetric.AMOUNT).forEach { option ->
                    FilterChip(selected = metric == option, onClick = { metric = option },
                        label = { Text(option.label) })
                }
            }
            if (validComparison != null) {
                val currentCount = validComparison.currentPayments.toDouble()
                val countText = CustomerAnalysisDisplayPolicy.percentageChange(
                    currentCount, validComparison.baselinePayments, validComparison.historicDates.size
                ) ?: "—"
                val amountText = CustomerAnalysisDisplayPolicy.percentageChange(
                    currentComparableAmount, historicComparableAmount, validComparison.historicDates.size
                ) ?: "—"
                val ticketText = CustomerAnalysisDisplayPolicy.percentageChange(
                    currentTicket ?: 0.0, historicTicket, validComparison.historicDates.size
                ) ?: "—"
                Text("历史可比营业日 ${validComparison.historicDates.size} 天 · 相同完整营业小时",
                    style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    CustomerComparisonChange("付款笔数", countText, Modifier.weight(1f))
                    CustomerComparisonChange("收款金额", amountText, Modifier.weight(1f))
                    CustomerComparisonChange("笔均收款", ticketText, Modifier.weight(1f))
                }
            }
            Text("绿色本次 · 灰色历史同小时均值 · 仅对比已结束营业小时",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
            if (comparison == null) {
                Text("请选择有正式营业时段的单个位置，才可显示历史同期；当前只展示已观察到的付款。",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
            } else if (!comparison.sampleSufficient) {
                Text("仅有${comparison.historicDates.size}个可比营业日（至少3个），历史均值暂不展示；账单覆盖需核验。",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
            } else if (validComparison == null) {
                Text("合并对比缺少微信或支付宝记录，暂不显示涨跌百分比；请核验账单覆盖。",
                    style = MaterialTheme.typography.labelSmall, color = Color(0xFF9A6700))
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom) {
                hours.forEach { hour ->
                    val actual = current(hour)
                    val past = baseline(hour)
                    Column(Modifier.width(53.dp).clickable {
                        selectedHour = hour; detailsExpanded = true
                    }, horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(if (metric == CustomerTrafficMetric.AMOUNT)
                            String.format(Locale.CHINA, "%.0f", actual)
                            else actual.toInt().toString(),
                            maxLines = 1,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selectedHour == hour) Color(0xFF087D4E) else Color.Gray)
                        Row(Modifier.height(84.dp), verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(Modifier.width(17.dp)
                                .height(if (actual <= 0) 2.dp else
                                    (4f + (actual / maxValue * 72f).toFloat()).dp)
                                .background(Color(0xFF22AA70),
                                    RoundedCornerShape(topStart=3.dp,topEnd=3.dp)))
                            Box(Modifier.width(17.dp)
                                .height(if (past == null || past <= 0) 2.dp else
                                    (4f + (past / maxValue * 72f).toFloat()).dp)
                                .background(Color(0xFFB7C1CB),
                                    RoundedCornerShape(topStart=3.dp,topEnd=3.dp)))
                        }
                        Text("${hour}时", style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (selectedHour == hour) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
            HorizontalDivider()
            val suffix = if (metric == CustomerTrafficMetric.AMOUNT) "元" else "笔"
            val pastText = baselineValue?.let {
                String.format(Locale.CHINA,"%.1f",it)+suffix } ?: "样本不足"
            val diff = baselineValue?.let {
                String.format(Locale.CHINA,"%+.1f",selectedValue-it)+suffix
            } ?: "—"
            Text("${selectedHour}:00–${selectedHour}:59 · 本次" +
                String.format(Locale.CHINA,"%.1f",selectedValue) + suffix +
                " · 历史${pastText} · 差额${diff}",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold)
            if (selectedCount != null) {
                val currentAverage = selectedCount.paymentCount.takeIf { it > 0 }
                    ?.let { money(selectedCount.amount / it) } ?: "—"
                Text("该小时：${selectedCount.paymentCount}笔 · ${money(selectedCount.amount)} · 笔均${currentAverage}",
                    style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                if (validComparison != null) {
                    val historicCount = comparisonHours[selectedHour]?.historicAverage
                    val historicAmount = CustomerOverviewPolicies.historicHourAmount(
                        validComparison, historicRecords, selectedHour)
                    val pastAverage = if (historicCount != null && historicCount > 0.005 &&
                        historicAmount != null) money(historicAmount / historicCount) else "—"
                    Text("历史同小时：${historicCount?.let {
                        String.format(Locale.CHINA, "%.1f", it)
                    } ?: "—"}笔 · ${historicAmount?.let(::money) ?: "—"} · 笔均${pastAverage}",
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            }
            TextButton(onClick = { detailsExpanded = !detailsExpanded },
                contentPadding = PaddingValues(horizontal = 0.dp)) {
                Text(if (detailsExpanded) "收起交易明细 ⌃" else "此小时交易明细 ›")
            }
            AnimatedVisibility(detailsExpanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    detailRows.take(15).forEach { receipt ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("${receipt.tradeTime.takeLast(8)} · " +
                                (if (receipt.platform=="WECHAT") "微信" else "支付宝") +
                                " · " + (if (PaymentTrafficAnalytics.isIdentified(receipt))
                                    receipt.customerName.ifBlank { "已识别" } else "匿名"),
                                modifier = Modifier.weight(1f), maxLines = 1,
                                style = MaterialTheme.typography.labelSmall)
                            Text(money(receipt.netAmount), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    if (detailRows.size > 15)
                        Text("另有${detailRows.size-15}笔，请前往收款记录核对",
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            }
            Text("小时数据仅代表已导入交易，不代表账单覆盖完整；共享收款不计入单位置。",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
    }
}

@Composable
private fun DailyCustomerTrafficCard(
    points: List<CustomerDailyTrafficPoint>,
    onSelectDay: (String) -> Unit,
    sessions: List<CustomerTrafficSession>,
    dailyBusiness: List<StoreDailyRecord>,
    sourceRows: List<CustomerPaymentRecord>,
    selectedStoreId: Long,
    platform: String
) {
    var metric by remember { mutableStateOf(CustomerDailyMetric.PAYMENTS) }
    var reviewDate by remember { mutableStateOf<String?>(null) }
    fun dayRows(date: String): List<CustomerPaymentRecord> =
        sourceRows.filter { it.businessDate == date && it.netAmount > 0.005 }
    fun status(date: String): PaymentDayCoverage {
        val hasBusiness = sessions.any { it.date == date &&
            (selectedStoreId <= 0L || it.storeId == selectedStoreId) }
        return CustomerOverviewPolicies.coverage(hasBusiness, dayRows(date), platform)
    }
    fun value(day: CustomerDailyTrafficPoint): Double = when (metric) {
        CustomerDailyMetric.PAYMENTS -> day.paymentCount.toDouble()
        CustomerDailyMetric.AMOUNT -> day.amount
        CustomerDailyMetric.AVERAGE ->
            if (day.paymentCount > 0) day.amount / day.paymentCount else 0.0
    }
    val maxValue = (points.maxOfOrNull { value(it) } ?: 0.0).coerceAtLeast(1.0)
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("每日付款趋势 · 账单覆盖提示", fontWeight = FontWeight.Bold)
            Row(Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                CustomerDailyMetric.entries.forEach { option ->
                    FilterChip(selected = metric == option, onClick = { metric = option },
                        label = { Text(option.label) })
                }
            }
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.Bottom) {
                points.forEach { day ->
                    val coverage = status(day.date)
                    val result = value(day)
                    val hasData = coverage == PaymentDayCoverage.OBSERVED ||
                        coverage == PaymentDayCoverage.PARTIAL
                    val ratio = (result.coerceAtLeast(0.0) / maxValue).toFloat().coerceIn(0f,1f)
                    Column(Modifier.width(59.dp).clickable {
                        if (coverage == PaymentDayCoverage.NEED_IMPORT ||
                            coverage == PaymentDayCoverage.PARTIAL)
                            reviewDate = day.date else onSelectDay(day.date)
                    }, horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (!hasData) CustomerOverviewPolicies.coverageLabel(coverage)
                            else if (metric == CustomerDailyMetric.AVERAGE)
                                String.format(Locale.CHINA,"%.1f",result)
                            else String.format(Locale.CHINA,"%.0f",result),
                            style = MaterialTheme.typography.labelSmall, maxLines = 1,
                            color = if (hasData) Color(0xFF087D4E) else Color.Gray)
                        Box(Modifier.height(73.dp).width(26.dp),
                            contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.fillMaxWidth()
                                .height(if (hasData && result > 0)
                                    (4f + 60f * ratio).dp else 2.dp)
                                .background(if (hasData) Color(0xFF5CB98D)
                                    else Color(0xFFC6CBD1),
                                    RoundedCornerShape(topStart=4.dp,topEnd=4.dp)))
                        }
                        Text(
                            runCatching { LocalDate.parse(day.date).format(
                                DateTimeFormatter.ofPattern("M/d")) }.getOrDefault(day.date.takeLast(5)),
                            style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text(if (hasData) CustomerOverviewPolicies.coverageLabel(coverage)
                            else "核对 ›", style = MaterialTheme.typography.labelSmall,
                            color = if (coverage == PaymentDayCoverage.PARTIAL)
                                Color(0xFF9A6700) else Color.Gray)
                    }
                }
            }
            Text("灰色表示未营业或尚无法证实账单，绝不将缺失日期画成0。已看到流水也不等于完整覆盖；点待补/部分查看账号、日期和渠道。",
                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        }
    }
    reviewDate?.let { date ->
        val business = dailyBusiness.filter { it.date == date &&
            (selectedStoreId <= 0L || it.storeId == selectedStoreId) }
        val included = dayRows(date)
        AlertDialog(
            onDismissRequest = { reviewDate = null },
            title = { Text("$date · 账单待核对") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("以下金额和账号来自营业表；当前筛选已观察到${included.size}笔。已观察不等于完整导入。",
                        style = MaterialTheme.typography.bodySmall)
                    business.forEach { day ->
                        Text("${day.storeName} · 微信：${day.wechatCollectorName.ifBlank { "未指定" }}" +
                            " · ${money(day.wechatIncome)}",
                            style = MaterialTheme.typography.bodySmall)
                        Text("${day.storeName} · 支付宝：${day.alipayCollectorName.ifBlank { "未指定" }}" +
                            " · ${money(day.alipayIncome)}",
                            style = MaterialTheme.typography.bodySmall)
                    }
                    if (business.isEmpty())
                        Text("没有相应的正式营业记录，无法核对收款账号。",
                            style = MaterialTheme.typography.bodySmall, color = Color(0xFF9A6700))
                    Text("请核对微信、支付宝全部使用过的收款人及导出账单日期，再判断缺少的渠道。共享账号不可直接分摊给单个位置。",
                        style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                }
            },
            confirmButton = { TextButton(onClick = {
                reviewDate = null; onSelectDay(date)
            }) { Text("查看该日 ›") } },
            dismissButton = { TextButton(onClick = { reviewDate = null }) { Text("关闭") } }
        )
    }
}

@Composable
private fun SameWeekdayCustomerCard(
    rows: List<CustomerSameWeekdayComparison>
) {
    Card(
        colors =
            CardDefaults.cardColors(
                containerColor =
                    Color.White
            )
    ) {
        Column(
            Modifier.padding(
                12.dp
            ),
            verticalArrangement =
                Arrangement.spacedBy(
                    6.dp
                )
        ) {
            Text(
                "同位置 · 同星期比较",
                fontWeight =
                    FontWeight.Bold
            )

            rows.forEachIndexed {
                index,
                row ->
                if (
                    index >
                    0
                ) {
                    HorizontalDivider()
                }

                val changeText =
                    row.percentChange.takeIf { row.sampleDays >= 3 }
                        ?.let {
                            value ->
                            val sign =
                                if (
                                    value >=
                                    0
                                ) {
                                    "+"
                                } else {
                                    ""
                                }
                            "$sign${String.format(Locale.CHINA, "%.1f%%", value * 100.0)}"
                        }
                        ?: "—"

                Text(
                    row.storeName,
                    fontWeight =
                        FontWeight.SemiBold
                )
                Text(
                    if (row.sampleDays < 3)
                        "当天 ${row.currentCustomers} 人 · 仅有${row.sampleDays}个同星期历史样本，资料不足"
                    else
                        "当天 ${row.currentCustomers} 人 · 最近 ${row.sampleDays} 个同星期平均 ${String.format(Locale.CHINA, "%.1f", row.averageCustomers)} 人 · ${signedInt(row.difference)} 人（$changeText）",
                    style =
                        MaterialTheme
                            .typography
                            .bodySmall,
                    color =
                        if (
                            row.difference >=
                            0
                        ) {
                            Color(
                                0xFF087D4E
                            )
                        } else {
                            Color(
                                0xFF9A6700
                            )
                        }
                )
            }
        }
    }
}

internal fun trafficValueLabel(
    metric: CustomerTrafficMetric,
    value: Double
): String =
    when (metric) {
        CustomerTrafficMetric.CUSTOMERS,
        CustomerTrafficMetric.PAYMENTS -> value.toInt().toString()
        // Full yuan values, no ambiguous K abbreviation or lost magnitude.
        CustomerTrafficMetric.AMOUNT ->
            if (value.isFinite()) String.format(Locale.CHINA, "%,.0f", value)
            else "—"
    }

@Composable
private fun RevenueChangeCard(change: CustomerChangeBreakdown) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text("经营收款变化拆解", fontWeight = FontWeight.Bold)
            Text(change.mainReason, color = Color(0xFF087D4E), fontWeight = FontWeight.SemiBold)
            Text(
                "经营收款 ${signedMoney(change.revenueChange)}；客户 ${signedInt(change.customerChange)} 人。",
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "客户数影响约 ${signedMoney(change.customerCountEffect)} · 客均贡献影响约 ${signedMoney(change.customerValueEffect)}",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
            Text(
                "本期客均 ${money(change.currentAverageCustomerValue)}，上一等长周期 ${money(change.previousAverageCustomerValue)}。",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Gray
            )
        }
    }
}

@Composable
private fun CustomerRepeatAnalysis(profiles: List<CustomerProfileAnalysis>) {
    val rows = profiles
        .filter { it.lifetimeVisits >= 2 }
        .sortedWith(
            compareByDescending<CustomerProfileAnalysis> { it.stabilityScore }
                .thenByDescending { it.periodVisits }
        )

    if (rows.isEmpty()) {
        SimpleEmpty("当前周期还没有形成可分析的复购客户。")
        return
    }

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            CustomerRepeatIntervalSummary(rows)
        }
        item {
            Text(
                "优先看“多久来一次”和“稳定指数”，比只看累计消费更适合判断固定位置的老客。",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(rows, key = { it.customerKey }) { CustomerProfileCard(it, true) }
    }
}

@Composable
private fun CustomerRepeatIntervalSummary(profiles: List<CustomerProfileAnalysis>) {
    val reliable = profiles.filter {
        it.identityConfidence != "LOW" &&
            it.lifetimeVisits >= 2 &&
            (it.averageIntervalDays ?: 0.0) > 0.0
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Text("老客复购间隔", fontWeight = FontWeight.Bold)
            if (reliable.isEmpty()) {
                Text("稳定身份且至少购买两次的客户不足，暂不能判断最佳出摊间隔。",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray)
            } else {
                val bands = listOf(
                    "约1天" to reliable.count { it.averageIntervalDays!! < 1.5 },
                    "2—3天" to reliable.count { it.averageIntervalDays!! in 1.5..3.5 },
                    "4—7天" to reliable.count { it.averageIntervalDays!! > 3.5 && it.averageIntervalDays!! <= 7.5 },
                    "超过7天" to reliable.count { it.averageIntervalDays!! > 7.5 }
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    bands.forEach { (label, count) ->
                        Column(Modifier.weight(1f)) {
                            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                            Text("$count", fontWeight = FontWeight.Bold, color = Color(0xFF087D4E))
                            Text("${(count * 100.0 / reliable.size).toInt()}%",
                                style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        }
                    }
                }
                Text(
                    "共 ${reliable.size} 位可分析复购客户。按每人平均再次购买间隔分组，不等于推荐出摊天数；需结合利润、天气和工厂排班。",
                    style = MaterialTheme.typography.bodySmall, color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun CustomerRankingAnalysis(profiles: List<CustomerProfileAnalysis>) {
    var mode by remember { mutableStateOf(CustomerRankingMode.AMOUNT) }
    val sorted = remember(profiles, mode) {
        when (mode) {
            CustomerRankingMode.AMOUNT -> profiles.sortedByDescending { it.periodAmount }
            CustomerRankingMode.VISITS ->
                profiles.sortedWith(
                    compareByDescending<CustomerProfileAnalysis> { it.periodVisits }
                        .thenByDescending { it.periodAmount }
                )
            CustomerRankingMode.RECENT -> profiles.sortedByDescending { it.lastDate }
            CustomerRankingMode.STABILITY -> profiles.sortedByDescending { it.stabilityScore }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            CustomerRankingMode.entries.forEach { item ->
                FilterChip(
                    selected = mode == item,
                    onClick = { mode = item },
                    label = { Text(item.label) }
                )
            }
        }
        if (sorted.isEmpty()) {
            SimpleEmpty("当前周期没有客户数据。")
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(sorted.take(100), key = { it.customerKey }) { CustomerProfileCard(it, false) }
            }
        }
    }
}

@Composable
private fun CustomerLifecycleAnalysis(
    counts: List<CustomerLifecycleCount>,
    profiles: List<CustomerProfileAnalysis>
) {
    var selected by remember { mutableStateOf<String?>(null) }
    val visible = remember(profiles, selected) {
        selected?.let { label -> profiles.filter { it.lifecycle == label } } ?: profiles
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Text("生命周期", fontWeight = FontWeight.Bold)
            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                counts.filter { it.count > 0 }.forEach { item ->
                    FilterChip(
                        selected = selected == item.label,
                        onClick = { selected = if (selected == item.label) null else item.label },
                        label = { Text("${item.label} ${item.count}") }
                    )
                }
            }
            Text(
                "可能流失按客户自己的复购间隔判断；沉睡客要求历史至少 3 次消费且 45 天未出现。",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
        if (visible.isEmpty()) {
            SimpleEmpty("没有符合条件的客户。")
        } else {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(visible, key = { it.customerKey }) { CustomerProfileCard(it, true) }
            }
        }
    }
}

@Composable
private fun CustomerStoreAnalysisContent(stores: List<CustomerStoreAnalysis>) {
    if (stores.isEmpty()) {
        SimpleEmpty("当前周期没有可分析的位置数据。")
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text(
                "位置只用于客户分析，不修改营业记录。多位置同时营业且无法唯一判断时进入“未匹配位置”。",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
        items(stores, key = { it.storeName }) { store ->
            Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth()) {
                        Text(store.storeName, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(money(store.netRevenue), color = Color(0xFF087D4E), fontWeight = FontWeight.Bold)
                    }
                    Text(
                        "客户 ${store.customerCount} · 收款 ${store.paymentCount} 笔 · 平均客单 ${money(store.averageTicket)}",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "位置内复购客户 ${store.repeatCustomerCount} · 复购率 ${percent(store.repeatRate)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                }
            }
        }
    }
}

@Composable
private fun CustomerProfileCard(profile: CustomerProfileAnalysis, showRepeat: Boolean) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text(profile.customerName, fontWeight = FontWeight.Bold)
                    Text(
                        "${profile.platformLabel} · ${confidenceLabel(profile.identityConfidence)} · ${profile.lifecycle}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.Gray
                    )
                }
                Text(money(profile.periodAmount), color = Color(0xFF087D4E), fontWeight = FontWeight.Bold)
            }
            Text(
                "本期 ${profile.periodVisits} 次 / ${profile.periodPayments} 笔 · 历史 ${profile.lifetimeVisits} 次 · 最近 ${profile.lastDate}",
                style = MaterialTheme.typography.bodySmall
            )
            if (showRepeat) {
                val interval = profile.averageIntervalDays?.let {
                    String.format(Locale.CHINA, "%.1f 天", it)
                } ?: "资料不足"
                val storeText = if (profile.commonStore.isNotBlank()) " · 常去 ${profile.commonStore}" else ""
                Text(
                    "平均间隔 $interval · 稳定指数 ${profile.stabilityScore}分$storeText",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        }
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 9.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = Color.Gray, maxLines = 1)
            Text(value, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun SimpleEmpty(text: String) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text(text, color = Color.Gray)
    }
}

private fun cleanSettingNumber(
    value: Double
): String =
    if (
        kotlin.math.abs(
            value -
                value.toLong()
        ) <
        0.000001
    ) {
        value.toLong()
            .toString()
    } else {
        String.format(
            Locale.CHINA,
            "%.2f",
            value
        )
            .trimEnd('0')
            .trimEnd('.')
    }

private fun formatTradeDateTime(
    value: String
): String {
    if (
        value.length >=
        16
    ) {
        return value.substring(
            5,
            16
        )
    }
    return value
}

private fun confidenceLabel(value: String): String = when (value) {
    "HIGH" -> "稳定标识"
    "MEDIUM" -> "昵称识别"
    else -> "匿名"
}

private fun money(value: Double): String = String.format(Locale.CHINA, "%.2f", value)

private fun signedMoney(value: Double): String =
    if (value >= 0) "+" + money(value) else "-" + money(kotlin.math.abs(value))

private fun signedInt(value: Int): String = if (value >= 0) "+$value" else value.toString()

private fun percent(value: Double): String =
    String.format(Locale.CHINA, "%.1f%%", value * 100.0)

private fun formatTime(timestamp: Long): String =
    runCatching {
        Instant.ofEpochMilli(timestamp)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    }.getOrDefault("")
