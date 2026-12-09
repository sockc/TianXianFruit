package com.tianxian.fruit.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import com.tianxian.fruit.ui.OvernightReceiptDraftStore
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlin.math.round

data class FruitOption(val id: Long, val name: String, val defaultUnit: String)
data class StoreOption(
    val id: Long,
    val name: String,
    val address: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val syncId: String = "",
    val defaultStartTime: String = "16:00",
    val defaultEndTime: String = "24:00"
)

data class WeatherStoreResolution(
    val store: StoreOption?,
    val source: String,
    val confidence: Double = 0.0,
    val sampleCount: Int = 0
)

data class WeatherSnapshotRecord(
    val date: String,
    val storeId: Long,
    val storeName: String,
    val latitude: Double,
    val longitude: Double,
    val snapshotType: String,
    val payloadJson: String,
    val observedAt: Long,
    val updatedAt: Long
)

data class WeatherCacheRecord(
    val date: String,
    val storeId: Long,
    val payloadJson: String,
    val fetchedAt: Long,
    val expiresAt: Long
)
data class PartnerOption(val id: Long, val name: String)

data class PurchaseLineInput(
    val fruit: FruitOption,
    val unit: String,
    val quantity: Double,
    val totalCost: Double,
    val unitWeightJin: Double = 0.0,
    val historicalItemId: Long? = null
)

data class PurchaseOrderRecord(
    val id: Long,
    val date: String,
    val buyerId: Long,
    val buyerName: String,
    val storeId: Long,
    val storeName: String,
    val totalCost: Double,
    val remark: String,
    val createdAt: Long
)

data class PurchaseItemRecord(
    val id: Long,
    val orderId: Long,
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val quantity: Double,
    val totalCost: Double,
    val unitPrice: Double,
    val unitWeightJin: Double = 0.0
)

// Inventory snapshot data. V1.4.7.52 adds explicit loss quantity so operating
// analysis can separate sales usage from spoilage while settlement remains unchanged.
data class InventoryDayItemRecord(
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val openingQuantity: Double,
    val purchasedQuantity: Double,
    val lossQuantity: Double,
    val remainingQuantity: Double,
    val saved: Boolean,
    val effectiveUnitCost: Double? = null,
    val costSource: String = "NONE",
    val retailPricePerJin: Double? = null,
    val unitWeightJin: Double? = null,
    val retailPriceUnit: String = "斤"
)

data class EffectiveCostRecord(
    val unitCost: Double?,
    val source: String,
    val sourceDate: String? = null
)

data class DailyRetailPriceRecord(
    val date: String,
    val fruitId: Long,
    val fruitName: String,
    val pricePerJin: Double,
    val inherited: Boolean = false,
    val priceUnit: String = "斤"
)

data class BusinessWeatherHistoryRecord(
    val date: String,
    val storeId: Long,
    val storeSyncId: String,
    val storeName: String,
    val latitude: Double,
    val longitude: Double,
    val actualStartTime: String,
    val actualEndTime: String,
    val windowStartTime: String,
    val windowEndTime: String,
    val payloadJson: String,
    val source: String,
    val observedAt: Long,
    val updatedAt: Long
)


data class BusinessScoreRecord(
    val date: String,
    val storeId: Long,
    val storeSyncId: String,
    val storeName: String,
    val totalScore: Int,
    val weatherScore: Double,
    val historyScore: Double,
    val calendarScore: Double,
    val trendScore: Double,
    val confidence: String,
    val sampleCount: Int,
    val weatherSummary: String,
    val historySummary: String,
    val calendarSummary: String,
    val trendSummary: String,
    val baselineRevenue: Double,
    val baselineCustomers: Double,
    val baselineTicket: Double,
    val similarRevenue: Double,
    val similarCustomers: Double,
    val similarTicket: Double,
    val detailsJson: String = "{}",
    val specialTag: String = "",
    val specialNote: String = "",
    val snapshotsJson: String = "[]",
    val actualRevenue: Double = 0.0,
    val actualCustomers: Int = 0,
    val actualTicket: Double = 0.0,
    val actualProfit: Double = 0.0,
    val generatedAt: Long = 0L,
    val updatedAt: Long = 0L
)

data class FruitSeasonCatalogRecord(
    val id: Long,
    val syncId: String,
    val standardName: String,
    val category: String,
    val variety: String,
    val description: String,
    val seedVersion: Int,
    val enabled: Boolean
)

data class FruitSeasonRegionRecord(
    val id: Long,
    val syncId: String,
    val catalogSyncId: String,
    val catalogName: String,
    val country: String,
    val province: String,
    val region: String,
    val cultivation: String,
    val earlyStart: String,
    val peakStart: String,
    val highStart: String,
    val highEnd: String,
    val peakEnd: String,
    val lateEnd: String,
    val note: String,
    val sourceName: String,
    val sourceUrl: String,
    val confidence: String,
    val manualOverride: Boolean,
    val verifiedAt: String
)

data class FruitProfileRecord(
    val catalogSyncId: String,
    val catalogName: String,
    val storageLevel: String,
    val roomDays: Int,
    val coldDays: Int,
    val damageLevel: String,
    val transportLevel: String,
    val commonUnit: String,
    val packageSpec: String,
    val weightRange: String,
    val sweetnessNote: String,
    val note: String
)

data class FruitSeasonOverviewRecord(
    val catalog: FruitSeasonCatalogRecord,
    val aliases: List<String>,
    val regions: List<FruitSeasonRegionRecord>,
    val profile: FruitProfileRecord?,
    val linkedFruits: List<FruitOption>
)

data class InventorySaveInput(
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val lossQuantity: Double,
    val remainingQuantity: Double
)

data class InventoryImportItemRecord(
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val remainingQuantity: Double
)

data class InventoryImportSnapshot(
    val date: String,
    val items: List<InventoryImportItemRecord>
)

data class OperatingAnalysisItemRecord(
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val openingQuantity: Double,
    val openingUnitCost: Double?,
    val openingCost: Double?,
    val purchasedQuantity: Double,
    val purchaseCost: Double,
    val availableQuantity: Double,
    val averageUnitCost: Double?,
    val lossQuantity: Double,
    val lossCost: Double?,
    val remainingQuantity: Double,
    val closingCost: Double?,
    val consumedQuantity: Double,
    val consumedCost: Double?,
    val inventorySaved: Boolean,
    val previousSnapshotDate: String?,
    val quantityAnomaly: Boolean,
    val costAvailable: Boolean,
    val unitWeightJin: Double? = null,
    val retailPricePerJin: Double? = null,
    val estimatedSoldWeightJin: Double? = null,
    val estimatedSalesRevenue: Double? = null,
    val estimatedProductGrossProfit: Double? = null,
    val costSource: String = "NONE",
    val purchaseCostAvailable: Boolean = true,
    val retailPriceUnit: String = "斤"
)

data class OperatingAnalysisRecord(
    val date: String,
    val revenue: Double,
    val expense: Double,
    val purchaseCost: Double,
    val openingInventoryCost: Double?,
    val closingInventoryCost: Double?,
    val consumedCost: Double?,
    val lossCost: Double?,
    val grossProfit: Double?,
    val grossMargin: Double?,
    val operatingProfit: Double?,
    val operatingMargin: Double?,
    val inventoryComplete: Boolean,
    val costComplete: Boolean,
    val previousDayAligned: Boolean,
    val hasBusinessData: Boolean,
    val items: List<OperatingAnalysisItemRecord>
)

data class PurchaseOrderDetail(
    val order: PurchaseOrderRecord,
    val items: List<PurchaseItemRecord>,
    val activity: PurchaseActivityMeta? = null
)

object PurchaseTypes {
    const val PLANNED =
        "PLANNED"
    const val TEMPORARY =
        "TEMPORARY"

    fun normalize(
        value: String
    ): String =
        if (
            value ==
            TEMPORARY
        ) {
            TEMPORARY
        } else {
            PLANNED
        }

    fun label(
        value: String
    ): String =
        if (
            normalize(value) ==
            TEMPORARY
        ) {
            "临时采购"
        } else {
            "计划采购"
        }
}

data class PurchaseActivityMeta(
    val id: Long,
    val orderSyncId: String,
    val purchaseType: String,
    val recorderUsername: String,
    val recorderDisplayName: String,
    val createdAt: Long,
    val updatedAt: Long
)

data class PurchaseDuplicateRecord(
    val orderId: Long,
    val date: String,
    val buyerName: String,
    val fruitId: Long,
    val fruitName: String,
    val unit: String,
    val quantity: Double,
    val totalCost: Double,
    val unitPrice: Double,
    val purchaseType: String,
    val createdAt: Long
)

data class PriceHistoryRecord(
    val date: String,
    val fruitName: String,
    val unit: String,
    val quantity: Double,
    val totalCost: Double,
    val unitPrice: Double,
    val buyerName: String,
    val storeName: String
)

// V1.4.7.57 商品历史：所有统计均直接来自采购、零售价和库存正式表，
// 不复制第二份业务事实，避免历史修改后统计失真。
data class ProductHistoryQuantitySummary(
    val unit: String,
    val quantity: Double
)

data class ProductHistoryUnitSummary(
    val unit: String,
    val purchaseCount: Int,
    val quantity: Double,
    val totalCost: Double,
    val weightedAverageUnitPrice: Double?,
    val minUnitPrice: Double?,
    val maxUnitPrice: Double?,
    val latestUnitPrice: Double?,
    val latestUnitWeightJin: Double?,
    val estimatedWeightJin: Double
)

data class ProductHistorySummary(
    val fruitId: Long,
    val fruitName: String,
    val purchaseCount: Int,
    val purchaseDayCount: Int,
    val totalPurchaseAmount: Double,
    val totalKnownWeightJin: Double,
    val unitSummaries: List<ProductHistoryUnitSummary>,
    val latestPurchaseDate: String,
    val latestPurchaseUnit: String,
    val latestPurchaseUnitPrice: Double?,
    val retailDayCount: Int,
    val latestRetailDate: String,
    val latestRetailPricePerJin: Double?,
    val minRetailPricePerJin: Double?,
    val maxRetailPricePerJin: Double?,
    val lossByUnit: List<ProductHistoryQuantitySummary>,
    val latestRemainingByUnit: List<ProductHistoryQuantitySummary>,
    val latestRetailPriceUnit: String = "斤"
)

data class ProductHistoryPurchaseEntry(
    val itemId: Long,
    val date: String,
    val orderId: Long,
    val buyerName: String,
    val storeName: String,
    val unit: String,
    val quantity: Double,
    val totalCost: Double,
    val unitPrice: Double?,
    val unitWeightJin: Double?,
    val estimatedWeightJin: Double?
)

data class ProductHistoryRetailEntry(
    val date: String,
    val pricePerJin: Double,
    val priceUnit: String = "斤"
)

data class ProductHistoryInventoryEntry(
    val date: String,
    val unit: String,
    val lossQuantity: Double,
    val remainingQuantity: Double
)

data class ProductHistoryDetail(
    val summary: ProductHistorySummary,
    val purchases: List<ProductHistoryPurchaseEntry>,
    val retailPrices: List<ProductHistoryRetailEntry>,
    val inventory: List<ProductHistoryInventoryEntry>
)

data class ReceiptSplitRecord(
    val partnerId: Long,
    val partnerName: String,
    val amount: Double,
    val wechatIncome: Double = 0.0,
    val alipayIncome: Double = 0.0,
    val cashIncome: Double = 0.0
)

data class StoreDailyRecord(
    val id: Long,
    val date: String,
    val storeId: Long,
    val storeName: String,
    val wechatIncome: Double,
    val wechatCollectorId: Long,
    val wechatCollectorName: String,
    val alipayIncome: Double,
    val alipayCollectorId: Long,
    val alipayCollectorName: String,
    val cashIncome: Double,
    val cashCollectorId: Long,
    val cashCollectorName: String,
    val receiptSplits: List<ReceiptSplitRecord>,
    val revenue: Double,
    val expense: Double,
    val expensePayerId: Long,
    val expensePayerName: String,
    val openingStockValue: Double,
    val stockLeftValue: Double,
    val purchaseCost: Double,
    val profit: Double,
    val newCustomer: Int,
    val oldCustomer: Int,
    val actualStartTime: String = "",
    val actualEndTime: String = ""
) {
    val customerTotal: Int get() = newCustomer + oldCustomer
}

data class RankingRecord(
    val storeName: String,
    val revenue: Double,
    val profit: Double,
    val customers: Int,
    val days: Int
)

data class PartnerMoneySummary(
    val partnerId: Long,
    val partnerName: String,
    val amount: Double
)

data class DailySummary(
    val date: String,
    val revenue: Double,
    val purchaseCost: Double,
    val expense: Double,
    val openingStockValue: Double,
    val closingStockValue: Double,
    val profit: Double,
    val customers: Int,
    val storeCount: Int
)

data class ProfitDistributionRecord(
    val id: Long,
    val date: String,
    val partnerId: Long,
    val partnerName: String,
    val role: String,
    val ratio: Double,
    val weight: Int,
    val sourceProfit: Double,
    val allocatedProfit: Double
)

data class ProfitRuleRecord(
    val partnerId: Long,
    val partnerName: String,
    val percent: Double
)

data class CashSettlementPartnerRecord(
    val id: Long,
    val settlementId: Long,
    val date: String,
    val partnerId: Long,
    val partnerName: String,
    val purchasePaid: Double,
    val expensePaid: Double,
    val revenueReceived: Double,
    val profitShare: Double,
    val shouldKeep: Double,
    val balance: Double
)

data class SettlementTransferRecord(
    val id: Long,
    val settlementId: Long,
    val date: String,
    val fromPartnerId: Long,
    val fromPartnerName: String,
    val toPartnerId: Long,
    val toPartnerName: String,
    val amount: Double,
    val settledAmount: Double,
    val settlementKind: String = "DAILY",
    val batchKey: String = "",
    val rangeStartDate: String = "",
    val rangeEndDate: String = "",
    val businessDayCount: Int = 1,
    val confirmedAt: Long = 0L,
    val focusPartnerId: Long = 0L,
    val focusPartnerName: String = ""
) {
    val pendingAmount: Double
        get() = (amount - settledAmount).coerceAtLeast(0.0)
}

data class PartnerFundBalanceSummary(
    val partnerId: Long,
    val partnerName: String,
    val purchasePaid: Double,
    val expensePaid: Double,
    val revenueReceived: Double,
    val profitShare: Double,
    val settlementSent: Double,
    val settlementReceived: Double,
    val currentBalance: Double
)


data class FundPeriodSummary(
    val startDate: String,
    val endDate: String,
    val businessDayCount: Int,
    val purchaseAmount: Double,
    val revenueAmount: Double,
    val profitAmount: Double,
    val settlementAmount: Double
)

data class PartnerFundPeriodSummary(
    val partnerId: Long,
    val partnerName: String,
    val purchasePaid: Double,
    val expensePaid: Double,
    val revenueReceived: Double,
    val profitShare: Double,
    val settlementSent: Double,
    val settlementReceived: Double
)

data class PartnerDailyFundBalanceRecord(
    val date: String,
    val partnerId: Long,
    val partnerName: String,
    val purchasePaid: Double,
    val expensePaid: Double,
    val revenueReceived: Double,
    val profitShare: Double,
    val dayBalance: Double,
    val settledAmount: Double,
    val remainingBalance: Double,
    val settlementId: Long,
    val transfers: List<SettlementTransferRecord>
) {
    val status: Int
        get() = when {
            kotlin.math.abs(dayBalance) <= 0.005 -> 3 // 无需结算
            settledAmount <= 0.005 -> 0 // 未结算
            kotlin.math.abs(remainingBalance) <= 0.005 -> 1 // 已结清
            else -> 2 // 部分结算
        }
}

data class PartnerDateSettlementResult(
    val success: Boolean,
    val message: String
)

data class FundBalanceSettlementResult(
    val success: Boolean,
    val message: String,
    val totalAmount: Double = 0.0,
    val transferCount: Int = 0
)


data class PartnerOutstandingWindow(
    val partnerId: Long,
    val partnerName: String,
    val endDate: String,
    val currentBalance: Double,
    val rangeStartDate: String,
    val rangeEndDate: String,
    val businessDayCount: Int,
    val lastClearedDate: String,
    val settledTransferAmount: Double
)

data class FundSettlementHistoryRecord(
    val recordKey: String,
    val kind: String,
    val settlementDate: String,
    val periodStart: String,
    val periodEnd: String,
    val businessDayCount: Int,
    val focusPartnerId: Long,
    val focusPartnerName: String,
    val totalAmount: Double,
    val settledAmount: Double,
    val status: Int,
    val confirmedAt: Long,
    val transfers: List<SettlementTransferRecord>
)

data class DailyCashSettlementRecord(
    val id: Long,
    val date: String,
    val revenue: Double,
    val purchaseCost: Double,
    val expense: Double,
    val profit: Double,
    val status: Int,
    val createdAt: Long,
    val updatedAt: Long,
    val confirmedAt: Long = 0L,
    val effectiveStatusSourceDate: String = ""
)

data class CashSettlementBundle(
    val settlement: DailyCashSettlementRecord,
    val partners: List<CashSettlementPartnerRecord>,
    val transfers: List<SettlementTransferRecord>
)

data class CashSettlementResult(
    val success: Boolean,
    val message: String,
    val bundle: CashSettlementBundle? = null
)

data class ProfitSettlementBatchRecord(
    val id: Long,
    val settlementDate: String,
    val periodStart: String,
    val periodEnd: String,
    val totalAmount: Double,
    val note: String,
    val createdAt: Long
)

data class ProfitSettlementItemRecord(
    val id: Long,
    val batchId: Long,
    val profitDate: String,
    val partnerId: Long,
    val partnerName: String,
    val profitAmount: Double,
    val createdAt: Long
)

data class DailyPartnerProfitSettlement(
    val date: String,
    val partnerId: Long,
    val partnerName: String,
    val earnedProfit: Double,
    val settledProfit: Double,
    val pendingProfit: Double,
    val lastSettlementDate: String
)

data class PartnerProfitSettlementSummary(
    val partnerId: Long,
    val partnerName: String,
    val earnedProfit: Double,
    val settledProfit: Double,
    val pendingProfit: Double
)

data class ProfitSettlementCreateResult(
    val success: Boolean,
    val message: String,
    val batchId: Long = -1L,
    val totalAmount: Double = 0.0,
    val itemCount: Int = 0
)

data class StoreDailySaveResult(
    val success: Boolean,
    val message: String,
    val recordId: Long = -1L,
    val profitDistributionInvalidated: Boolean = false,
    val cashSettlementInvalidated: Boolean = false
)


data class FruitAdminRecord(
    val id: Long,
    val name: String,
    val defaultUnit: String,
    val enabled: Boolean
)

data class PurchasePlanLineInput(
    val fruit: FruitOption,
    val quantity: Double,
    val unit: String,
    val remark: String = "",
    val status: Int = 0,
    val estimatedAmount: Double = 0.0,
    val unitWeightJin: Double = 0.0
)

data class PurchasePlanRecord(
    val id: Long,
    val planDate: String,
    val status: Int,
    val note: String
)

data class PurchasePlanItemRecord(
    val id: Long,
    val planId: Long,
    val fruitId: Long,
    val fruitName: String,
    val quantity: Double,
    val unit: String,
    val remark: String,
    val status: Int,
    val syncId: String = "",
    val estimatedAmount: Double = 0.0,
    val actualQuantity: Double = 0.0,
    val actualAmount: Double = 0.0,
    val buyerId: Long = 0L,
    val buyerName: String = "",
    val completedByUsername: String = "",
    val completedByDisplayName: String = "",
    val completedAt: Long = 0L,
    val purchaseOrderSyncId: String = "",
    val unitWeightJin: Double = 0.0
)

data class PurchasePlanDetail(
    val plan: PurchasePlanRecord,
    val items: List<PurchasePlanItemRecord>
)

data class CollaborationCompleteResult(
    val success: Boolean,
    val message: String,
    val orderId: Long = -1L
)

private data class CollaborationLinkTarget(
    val itemId: Long,
    val itemSyncId: String,
    val planId: Long,
    val line: PurchaseLineInput
)

data class SyncFoundationStatus(
    val bookId: String,
    val bookName: String,
    val deviceId: String,
    val pendingChanges: Int,
    val lastChangeAt: Long
)

data class SyncChangeRecord(
    val id: Long,
    val tableName: String,
    val recordSyncId: String,
    val operation: String,
    val rowVersion: Long,
    val deviceId: String,
    val changedAt: Long
)

data class CloudSyncLocalStatus(
    val serverCursor: Long,
    val lastSyncAt: Long,
    val lastError: String
)

data class SyncConflictRecord(
    val id: Long,
    val tableName: String,
    val recordSyncId: String,
    val localVersion: Long,
    val serverVersion: Long,
    val serverDeleted: Boolean,
    val manualRequired: Boolean,
    val localPayload: String,
    val serverPayload: String,
    val detectedAt: Long
)

class AppDatabase(
    context: Context,
    val dbFileName: String = DB_NAME,
    val ledgerId: String = "local-default",
    val ledgerName: String = "我的账本",
    private val deviceId: String = "legacy-device",
    private val deviceName: String = "Android设备",
    private val seedDefaults: Boolean = true
) : SQLiteOpenHelper(
    context,
    dbFileName,
    null,
    DB_VERSION
) {
    private val appContext: Context = context.applicationContext

    override fun onConfigure(
        db: SQLiteDatabase
    ) {
        super.onConfigure(db)
        db.execSQL(
            "PRAGMA recursive_triggers=OFF"
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        createFruitTable(db)
        createStoreTable(db)
        createV2Tables(db)
        createV3Tables(db)
        createV4Tables(db)
        createV5Tables(db)
        migrateV5ToV6(db)
        createV7Tables(db)
        createV12PurchaseActivityTable(
            db
        )
        createV13PurchaseCollaborationTable(
            db
        )
        createV14SortOrder(
            db
        )
        createV15MultiReceipt(
            db
        )
        createV17SettlementProgress(
            db
        )
        // ROLLBACK1: keep the DB20 schema envelope so this FIX6-functionality
        // build can safely open databases already upgraded by FIX7-FIX11.
        // These columns are compatibility-only here; FIX6 business logic ignores them.
        createV18CompatibilitySchema(
            db
        )
        createV19CompatibilitySchema(
            db
        )
        createV20CompatibilitySchema(
            db
        )
        createV21FundSettlementExtension(
            db
        )
        createV22SettlementCenterCleanup(
            db
        )
        createV23InventoryTrial(
            db
        )
        createV25Weather(
            db
        )
        createV8SyncFoundation(
            db,
            initialData = false
        )
        createV26WeatherSyncAndCache(
            db
        )
        createV27StoreWeatherSettings(db)
        createV28ServerWeatherArchive(db)
        createV29InventoryLoss(db)
        createV30AnalysisFoundation(db)
        createV31BusinessScore(db)
        createV32FruitSeasonLibrary(db)
        createV36CustomerPayments(db)
        createV37HistoricalPurchaseAssist(db)
        createV38CustomerAnalysisExclusion(db)
        createV39StableBusinessIdentity(db)
        createV40FundPerformanceIndexes(db)
        createV41CustomerImportCoverageIndex(db)
        createV42CustomerCloudState(db)
        createV43CustomerStoreDayAssignment(db)
        createV44CustomerCollectorAssignment(db)
        createV45CustomerPaymentSourceLinks(db)
        createV9CloudSync(db)
        createV10SyncTriggerFix(db)
        createV11ConflictSupport(db)
        createV33SyncConflictPolicy(db)
        createV12PurchaseActivity(
            db
        )
        createV13PurchaseCollaboration(
            db
        )

        if (seedDefaults) {
            seedFruits(db)
            seedPartners(db)
            autoLinkFruitSeasonCatalog(db)
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) migrateV1ToV2(db)
        if (oldVersion < 3) createV3Tables(db)
        if (oldVersion < 4) createV4Tables(db)
        if (oldVersion < 5) createV5Tables(db)
        if (oldVersion < 6) migrateV5ToV6(db)
        if (oldVersion < 7) createV7Tables(db)
        if (oldVersion < 8) {
            createV8SyncFoundation(
                db,
                initialData = true
            )
        }
        if (oldVersion < 9) {
            createV9CloudSync(db)
        }
        if (oldVersion < 10) {
            createV10SyncTriggerFix(db)
        }
        if (oldVersion < 11) {
            createV11ConflictSupport(db)
        }
        if (oldVersion < 12) {
            createV12PurchaseActivity(
                db
            )
        }
        if (oldVersion < 13) {
            createV13PurchaseCollaboration(
                db
            )
        }
        if (oldVersion < 14) {
            createV14SortOrder(
                db
            )
        }
        if (oldVersion < 15) {
            createV15MultiReceipt(
                db
            )
        }
        if (oldVersion < 16) {
            createV16ReceiptDetailResync(
                db
            )
        }
        if (oldVersion < 17) {
            createV17SettlementProgress(
                db
            )
        }
        if (oldVersion < 18) {
            createV18CompatibilitySchema(
                db
            )
        }
        if (oldVersion < 19) {
            createV19CompatibilitySchema(
                db
            )
        }
        if (oldVersion < 20) {
            createV20CompatibilitySchema(
                db
            )
        }
        if (oldVersion < 21) {
            createV21FundSettlementExtension(
                db
            )
        }
        if (oldVersion < 22) {
            createV22SettlementCenterCleanup(
                db
            )
        }
        if (oldVersion < 23) {
            createV23InventoryTrial(
                db
            )
        }
        if (oldVersion < 24) {
            createV24InventorySync(
                db
            )
        }
        if (oldVersion < 25) {
            createV25Weather(
                db
            )
        }
        if (oldVersion < 26) {
            createV26WeatherSyncAndCache(
                db
            )
        }
        if (oldVersion < 27) {
            createV27StoreWeatherSettings(db)
        }
        if (oldVersion < 28) {
            createV28ServerWeatherArchive(db)
        }
        if (oldVersion < 29) {
            createV29InventoryLoss(db)
        }
        if (oldVersion < 30) {
            createV30AnalysisFoundation(db)
        }
        if (oldVersion < 31) {
            createV31BusinessScore(db)
        }
        if (oldVersion < 32) {
            createV32FruitSeasonLibrary(db)
        }
        if (oldVersion < 33) {
            createV33SyncConflictPolicy(db)
        }
        if (oldVersion < 34) {
            createSyncTriggers(db)
        }
        if (oldVersion < 35) {
            // V35: operating advice is local-only; rebuild sync triggers and
            // purge any legacy queued/conflict rows for local-only tables.
            createSyncTriggers(db)
        }
        if (oldVersion < 36) {
            // V36: imported payment receipts are local analysis data only.
            // They never alter business revenue, settlement or profit distribution.
            createV36CustomerPayments(db)
        }
        if (oldVersion < 37) {
            // V37: historical purchase recognition stays local-only and never
            // writes formal purchase orders, inventory, profit or settlement.
            createV37HistoricalPurchaseAssist(db)
        }
        if (oldVersion < 38) {
            // V38: customer-analysis exclusions are local-only and never change
            // formal business revenue, settlement or profit distribution.
            createV38CustomerAnalysisExclusion(db)
        }
        if (oldVersion < 39) {
            // V39: business identity is date + stable store sync id. Remove any
            // local legacy aliases first, then enforce one active row per key.
            createV39StableBusinessIdentity(db)
        }
        if (oldVersion < 40) {
            // Only adds read-performance indexes. No ledger values or synced rows change.
            createV40FundPerformanceIndexes(db)
        }
        if (oldVersion < 41) {
            // Receipt source-batch index enables date-range introspection for old
            // and new imports without touching any signed business/ledger data.
            createV41CustomerImportCoverageIndex(db)
        }
        if (oldVersion < 42) {
            createV42CustomerCloudState(db)
        }
        if (oldVersion < 43) {
            createV43CustomerStoreDayAssignment(db)
        }
        if (oldVersion < 44) {
            createV44CustomerCollectorAssignment(db)
        }
        if (oldVersion < 45) {
            createV45CustomerPaymentSourceLinks(db)
        }
    }

    private fun createV40FundPerformanceIndexes(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fund_transfer_from_date " +
                "ON settlement_transfer(from_partner_id,date,deleted)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fund_transfer_to_date " +
                "ON settlement_transfer(to_partner_id,date,deleted)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fund_cash_settlement_date " +
                "ON daily_cash_settlement(date,deleted)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fund_purchase_buyer_date " +
                "ON purchase_order(buyer_id,date,deleted)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_fund_profit_date_partner " +
                "ON profit_distribution(date,partner_id,deleted)"
        )
    }

    private fun createV39StableBusinessIdentity(
        db: SQLiteDatabase
    ) {
        if (!tableExists(db, "store_daily_record")) {
            return
        }
        if (!columnExists(db, "store_daily_record", "store_sync_id")) {
            db.execSQL(
                "ALTER TABLE store_daily_record ADD COLUMN store_sync_id TEXT NOT NULL DEFAULT ''"
            )
        }

        val canSuppressSync = tableExists(db, "sync_context")
        if (canSuppressSync) {
            setRemoteApply(db, true)
        }
        try {
            // Old records may still only carry this device's numeric store id.
            // Backfill the stable id before deduplicating so a restored/remapped
            // store cannot create two business rows for the same date.
            db.execSQL(
                """
                UPDATE store_daily_record
                SET store_sync_id=COALESCE(
                    (
                        SELECT s.sync_id
                        FROM store s
                        WHERE s.id=store_daily_record.store_id
                        LIMIT 1
                    ),
                    store_sync_id
                )
                WHERE TRIM(COALESCE(store_sync_id,''))=''
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE TEMP TABLE IF NOT EXISTS v39_store_daily_aliases(
                    id INTEGER PRIMARY KEY,
                    sync_id TEXT NOT NULL DEFAULT ''
                )
                """.trimIndent()
            )
            db.delete("v39_store_daily_aliases", null, null)

            // Keep the latest active record for each date + stable store.
            db.execSQL(
                """
                INSERT OR IGNORE INTO v39_store_daily_aliases(id,sync_id)
                SELECT older.id,older.sync_id
                FROM store_daily_record older
                WHERE
                    older.deleted=0
                    AND TRIM(COALESCE(older.store_sync_id,''))<>''
                    AND EXISTS(
                        SELECT 1
                        FROM store_daily_record newer
                        WHERE
                            newer.deleted=0
                            AND newer.date=older.date
                            AND newer.store_sync_id=older.store_sync_id
                            AND (
                                newer.updated_at>older.updated_at
                                OR (
                                    newer.updated_at=older.updated_at
                                    AND newer.id>older.id
                                )
                            )
                    )
                """.trimIndent()
            )

            // Once an active winner exists, old soft-deleted aliases for the
            // same stable key are no longer useful. Keeping them would let a
            // legacy cloud alias be "recovered" as a second local row later.
            db.execSQL(
                """
                INSERT OR IGNORE INTO v39_store_daily_aliases(id,sync_id)
                SELECT old.id,old.sync_id
                FROM store_daily_record old
                WHERE
                    old.deleted=1
                    AND TRIM(COALESCE(old.store_sync_id,''))<>''
                    AND EXISTS(
                        SELECT 1
                        FROM store_daily_record active
                        WHERE
                            active.deleted=0
                            AND active.date=old.date
                            AND active.store_sync_id=old.store_sync_id
                            AND active.id<>old.id
                    )
                """.trimIndent()
            )

            // Pending changes/conflicts for removed aliases would otherwise
            // refer to rows that no longer exist and could block all syncing.
            if (tableExists(db, "sync_change_log")) {
                db.execSQL(
                    """
                    DELETE FROM sync_change_log
                    WHERE
                        table_name='store_daily_record'
                        AND record_sync_id IN(
                            SELECT sync_id
                            FROM v39_store_daily_aliases
                            WHERE TRIM(sync_id)<>''
                        )
                    """.trimIndent()
                )
            }
            if (tableExists(db, "sync_conflict")) {
                db.execSQL(
                    """
                    DELETE FROM sync_conflict
                    WHERE
                        table_name='store_daily_record'
                        AND record_sync_id IN(
                            SELECT sync_id
                            FROM v39_store_daily_aliases
                            WHERE TRIM(sync_id)<>''
                        )
                    """.trimIndent()
                )
            }

            db.execSQL(
                """
                DELETE FROM store_daily_record
                WHERE id IN(
                    SELECT id
                    FROM v39_store_daily_aliases
                )
                """.trimIndent()
            )
            db.execSQL("DROP TABLE IF EXISTS v39_store_daily_aliases")
        } finally {
            if (canSuppressSync) {
                setRemoteApply(db, false)
            }
        }

        // SQLite's old UNIQUE(date,store_id) protects one local store row. This
        // index adds the cross-device business identity and ignores tombstones.
        db.execSQL(
            """
            CREATE UNIQUE INDEX IF NOT EXISTS idx_store_daily_stable_business_key
            ON store_daily_record(date,store_sync_id)
            WHERE deleted=0 AND TRIM(store_sync_id)<>''
            """.trimIndent()
        )
    }

    private fun createV29InventoryLoss(
        db: SQLiteDatabase
    ) {
        if (!tableExists(db, "inventory_snapshot")) {
            createV23InventoryTrial(db)
        }
        if (!columnExists(db, "inventory_snapshot", "loss_quantity")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN loss_quantity REAL NOT NULL DEFAULT 0"
            )
        }
    }

    private fun createV30AnalysisFoundation(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "purchase_item", "unit_weight_jin")) {
            db.execSQL("ALTER TABLE purchase_item ADD COLUMN unit_weight_jin REAL NOT NULL DEFAULT 0")
        }
        if (!columnExists(db, "purchase_plan_item", "unit_weight_jin")) {
            db.execSQL("ALTER TABLE purchase_plan_item ADD COLUMN unit_weight_jin REAL NOT NULL DEFAULT 0")
        }
        if (!columnExists(db, "store_daily_record", "actual_start_time")) {
            db.execSQL("ALTER TABLE store_daily_record ADD COLUMN actual_start_time TEXT NOT NULL DEFAULT ''")
        }
        if (!columnExists(db, "store_daily_record", "actual_end_time")) {
            db.execSQL("ALTER TABLE store_daily_record ADD COLUMN actual_end_time TEXT NOT NULL DEFAULT ''")
        }

        db.execSQL(
            """
            UPDATE store_daily_record
            SET actual_start_time=COALESCE(NULLIF(actual_start_time,''),
                (SELECT default_start_time FROM store s WHERE s.id=store_daily_record.store_id LIMIT 1),'16:00'),
                actual_end_time=COALESCE(NULLIF(actual_end_time,''),
                (SELECT default_end_time FROM store s WHERE s.id=store_daily_record.store_id LIMIT 1),'24:00')
            WHERE COALESCE(actual_start_time,'')='' OR COALESCE(actual_end_time,'')=''
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS product_cost_reference(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                fruit_id INTEGER NOT NULL,
                fruit_name TEXT NOT NULL DEFAULT '',
                unit TEXT NOT NULL DEFAULT '件',
                manual_unit_cost REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(fruit_id,unit)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS daily_retail_price(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                fruit_id INTEGER NOT NULL,
                fruit_name TEXT NOT NULL DEFAULT '',
                price_per_jin REAL NOT NULL DEFAULT 0,
                price_unit TEXT NOT NULL DEFAULT '斤',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date,fruit_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS business_weather_history(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                store_id INTEGER NOT NULL DEFAULT 0,
                store_sync_id TEXT NOT NULL DEFAULT '',
                store_name TEXT NOT NULL DEFAULT '',
                latitude REAL NOT NULL DEFAULT 0,
                longitude REAL NOT NULL DEFAULT 0,
                actual_start_time TEXT NOT NULL DEFAULT '',
                actual_end_time TEXT NOT NULL DEFAULT '',
                window_start_time TEXT NOT NULL DEFAULT '',
                window_end_time TEXT NOT NULL DEFAULT '',
                payload_json TEXT NOT NULL DEFAULT '{}',
                source TEXT NOT NULL DEFAULT 'ARCHIVE',
                observed_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date,store_sync_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_retail_date_fruit ON daily_retail_price(date,fruit_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_weather_history_date_store ON business_weather_history(date,store_sync_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cost_reference_fruit_unit ON product_cost_reference(fruit_id,unit)")

        if (tableExists(db, "sync_context")) {
            createSyncTriggers(db)
        }
    }

    private fun createV31BusinessScore(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS daily_business_score(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                store_id INTEGER NOT NULL DEFAULT 0,
                store_sync_id TEXT NOT NULL DEFAULT '',
                store_name TEXT NOT NULL DEFAULT '',
                total_score INTEGER NOT NULL DEFAULT 0,
                weather_score REAL NOT NULL DEFAULT 0,
                history_score REAL NOT NULL DEFAULT 0,
                calendar_score REAL NOT NULL DEFAULT 0,
                trend_score REAL NOT NULL DEFAULT 0,
                confidence TEXT NOT NULL DEFAULT 'LOW',
                sample_count INTEGER NOT NULL DEFAULT 0,
                weather_summary TEXT NOT NULL DEFAULT '',
                history_summary TEXT NOT NULL DEFAULT '',
                calendar_summary TEXT NOT NULL DEFAULT '',
                trend_summary TEXT NOT NULL DEFAULT '',
                baseline_revenue REAL NOT NULL DEFAULT 0,
                baseline_customers REAL NOT NULL DEFAULT 0,
                baseline_ticket REAL NOT NULL DEFAULT 0,
                similar_revenue REAL NOT NULL DEFAULT 0,
                similar_customers REAL NOT NULL DEFAULT 0,
                similar_ticket REAL NOT NULL DEFAULT 0,
                details_json TEXT NOT NULL DEFAULT '{}',
                special_tag TEXT NOT NULL DEFAULT '',
                special_note TEXT NOT NULL DEFAULT '',
                snapshots_json TEXT NOT NULL DEFAULT '[]',
                actual_revenue REAL NOT NULL DEFAULT 0,
                actual_customers INTEGER NOT NULL DEFAULT 0,
                actual_ticket REAL NOT NULL DEFAULT 0,
                actual_profit REAL NOT NULL DEFAULT 0,
                score_generated_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date,store_sync_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_business_score_date_store " +
                "ON daily_business_score(date,store_sync_id)"
        )
        if (tableExists(db, "sync_context")) {
            createSyncTriggers(db)
        }
    }


    private fun createV32FruitSeasonLibrary(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "fruit", "season_catalog_sync_id")) {
            db.execSQL("ALTER TABLE fruit ADD COLUMN season_catalog_sync_id TEXT NOT NULL DEFAULT ''")
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fruit_season_catalog(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                standard_name TEXT NOT NULL,
                category TEXT NOT NULL DEFAULT '其他',
                variety TEXT NOT NULL DEFAULT '',
                description TEXT NOT NULL DEFAULT '',
                seed_version INTEGER NOT NULL DEFAULT 1,
                enabled INTEGER NOT NULL DEFAULT 1,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(standard_name)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fruit_alias(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                catalog_sync_id TEXT NOT NULL,
                catalog_name TEXT NOT NULL DEFAULT '',
                alias TEXT NOT NULL,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(catalog_sync_id,alias)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fruit_season_region(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                catalog_sync_id TEXT NOT NULL,
                catalog_name TEXT NOT NULL DEFAULT '',
                country TEXT NOT NULL DEFAULT '中国',
                province TEXT NOT NULL DEFAULT '',
                region TEXT NOT NULL DEFAULT '',
                cultivation TEXT NOT NULL DEFAULT '露天/常规',
                early_start TEXT NOT NULL DEFAULT '',
                peak_start TEXT NOT NULL DEFAULT '',
                high_start TEXT NOT NULL DEFAULT '',
                high_end TEXT NOT NULL DEFAULT '',
                peak_end TEXT NOT NULL DEFAULT '',
                late_end TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                source_name TEXT NOT NULL DEFAULT '',
                source_url TEXT NOT NULL DEFAULT '',
                confidence TEXT NOT NULL DEFAULT 'MEDIUM',
                manual_override INTEGER NOT NULL DEFAULT 0,
                verified_at TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(catalog_sync_id,country,province,region,cultivation)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fruit_profile(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                catalog_sync_id TEXT NOT NULL,
                catalog_name TEXT NOT NULL DEFAULT '',
                storage_level TEXT NOT NULL DEFAULT '',
                room_days INTEGER NOT NULL DEFAULT 0,
                cold_days INTEGER NOT NULL DEFAULT 0,
                damage_level TEXT NOT NULL DEFAULT '',
                transport_level TEXT NOT NULL DEFAULT '',
                common_unit TEXT NOT NULL DEFAULT '箱',
                package_spec TEXT NOT NULL DEFAULT '',
                weight_range TEXT NOT NULL DEFAULT '',
                sweetness_note TEXT NOT NULL DEFAULT '',
                note TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(catalog_sync_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fruit_season_catalog_category ON fruit_season_catalog(category,enabled,deleted)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fruit_alias_alias ON fruit_alias(alias,deleted)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fruit_season_region_catalog ON fruit_season_region(catalog_sync_id,deleted)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fruit_profile_catalog ON fruit_profile(catalog_sync_id,deleted)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_fruit_catalog_link ON fruit(season_catalog_sync_id)")

        if (tableExists(db, "sync_context")) {
            createSyncTriggers(db)
        }
        seedFruitSeasonLibrary(db)
        autoLinkFruitSeasonCatalog(db)
    }

    private fun globalFruitLibrarySyncId(kind: String, key: String): String =
        UUID.nameUUIDFromBytes(("tianxian-fruit-library-v1|" + kind + "|" + key).toByteArray(Charsets.UTF_8)).toString()

    private fun seedFruitSeasonLibrary(db: SQLiteDatabase) {
        val root = runCatching {
            appContext.assets.open("fruit_season_seed.json").bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()) }
        }.getOrNull() ?: return
        val version = root.optInt("version", 1)
        val fruits = root.optJSONArray("fruits") ?: return
        val now = 1790280000000L // fixed seed timestamp: 2026-09-25 UTC-ish; avoids device-to-device seed drift

        val syncWasPresent = tableExists(db, "sync_context")
        if (syncWasPresent) db.execSQL("UPDATE sync_context SET remote_apply=1 WHERE id=1")
        try {
            for (i in 0 until fruits.length()) {
                val item = fruits.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isBlank()) continue
                val catalogSyncId = globalFruitLibrarySyncId("catalog", name)
                val catalogValues = ContentValues().apply {
                    put("standard_name", name)
                    put("category", item.optString("category", "其他"))
                    put("variety", item.optString("variety", ""))
                    put("description", item.optString("description", ""))
                    put("seed_version", version)
                    put("enabled", 1); put("deleted", 0)
                    put("sync_id", catalogSyncId); put("sync_status", 0); put("row_version", 1)
                    put("modified_by", "builtin-v$version"); put("created_at", now); put("updated_at", now)
                }
                db.insertWithOnConflict("fruit_season_catalog", null, catalogValues, SQLiteDatabase.CONFLICT_IGNORE)

                val aliases = item.optJSONArray("aliases") ?: JSONArray()
                for (a in 0 until aliases.length()) {
                    val alias = aliases.optString(a).trim()
                    if (alias.isBlank()) continue
                    val values = ContentValues().apply {
                        put("catalog_sync_id", catalogSyncId); put("catalog_name", name); put("alias", alias)
                        put("deleted", 0); put("sync_id", globalFruitLibrarySyncId("alias", "$name|$alias"))
                        put("sync_status", 0); put("row_version", 1); put("modified_by", "builtin-v$version")
                        put("created_at", now); put("updated_at", now)
                    }
                    db.insertWithOnConflict("fruit_alias", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }

                item.optJSONObject("profile")?.let { p ->
                    val values = ContentValues().apply {
                        put("catalog_sync_id", catalogSyncId); put("catalog_name", name)
                        put("storage_level", p.optString("storage_level", "")); put("room_days", p.optInt("room_days", 0))
                        put("cold_days", p.optInt("cold_days", 0)); put("damage_level", p.optString("damage_level", ""))
                        put("transport_level", p.optString("transport_level", "")); put("common_unit", p.optString("common_unit", "箱"))
                        put("package_spec", p.optString("package_spec", "")); put("weight_range", p.optString("weight_range", ""))
                        put("sweetness_note", p.optString("sweetness_note", "")); put("note", p.optString("note", ""))
                        put("deleted", 0); put("sync_id", globalFruitLibrarySyncId("profile", name))
                        put("sync_status", 0); put("row_version", 1); put("modified_by", "builtin-v$version")
                        put("created_at", now); put("updated_at", now)
                    }
                    db.insertWithOnConflict("fruit_profile", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }

                val regions = item.optJSONArray("regions") ?: JSONArray()
                for (r in 0 until regions.length()) {
                    val x = regions.optJSONObject(r) ?: continue
                    val country = x.optString("country", "中国")
                    val province = x.optString("province", "")
                    val region = x.optString("region", "")
                    val cultivation = x.optString("cultivation", "露天/常规")
                    val key = "$name|$country|$province|$region|$cultivation"
                    val values = ContentValues().apply {
                        put("catalog_sync_id", catalogSyncId); put("catalog_name", name)
                        put("country", country); put("province", province); put("region", region); put("cultivation", cultivation)
                        put("early_start", x.optString("early_start", "")); put("peak_start", x.optString("peak_start", ""))
                        put("high_start", x.optString("high_start", "")); put("high_end", x.optString("high_end", ""))
                        put("peak_end", x.optString("peak_end", "")); put("late_end", x.optString("late_end", ""))
                        put("note", x.optString("note", "")); put("source_name", x.optString("source_name", ""))
                        put("source_url", x.optString("source_url", "")); put("confidence", x.optString("confidence", "MEDIUM"))
                        put("manual_override", if (x.optBoolean("manual_override", false)) 1 else 0)
                        put("verified_at", x.optString("verified_at", "")); put("deleted", 0)
                        put("sync_id", globalFruitLibrarySyncId("region", key)); put("sync_status", 0); put("row_version", 1)
                        put("modified_by", "builtin-v$version"); put("created_at", now); put("updated_at", now)
                    }
                    db.insertWithOnConflict("fruit_season_region", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
        } finally {
            if (syncWasPresent) db.execSQL("UPDATE sync_context SET remote_apply=0 WHERE id=1")
        }
    }

    private fun autoLinkFruitSeasonCatalog(db: SQLiteDatabase) {
        db.execSQL(
            """
            UPDATE fruit
            SET season_catalog_sync_id=COALESCE(
                (SELECT c.sync_id FROM fruit_season_catalog c
                 WHERE c.deleted=0 AND c.enabled=1 AND c.standard_name=fruit.name LIMIT 1),
                (SELECT a.catalog_sync_id FROM fruit_alias a
                 WHERE a.deleted=0 AND a.alias=fruit.name LIMIT 1),
                season_catalog_sync_id
            )
            WHERE COALESCE(season_catalog_sync_id,'')=''
              AND name<>'总价'
            """.trimIndent()
        )
    }

    private fun createV25Weather(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "store", "latitude")) {
            db.execSQL("ALTER TABLE store ADD COLUMN latitude REAL NULL")
        }
        if (!columnExists(db, "store", "longitude")) {
            db.execSQL("ALTER TABLE store ADD COLUMN longitude REAL NULL")
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS weather_snapshot(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                store_id INTEGER NOT NULL DEFAULT 0,
                store_name TEXT NOT NULL DEFAULT '',
                latitude REAL NOT NULL DEFAULT 0,
                longitude REAL NOT NULL DEFAULT 0,
                snapshot_type TEXT NOT NULL DEFAULT 'FORECAST',
                payload_json TEXT NOT NULL DEFAULT '{}',
                observed_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date,store_id,snapshot_type)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_weather_snapshot_date_store " +
                "ON weather_snapshot(date,store_id,snapshot_type)"
        )

        if (tableExists(db, "sync_context")) {
            createSyncTriggers(db)
        }
    }

    private fun createV26WeatherSyncAndCache(
        db: SQLiteDatabase
    ) {
        if (!tableExists(db, "weather_snapshot")) {
            createV25Weather(db)
        }

        if (!columnExists(db, "weather_snapshot", "store_sync_id")) {
            db.execSQL(
                "ALTER TABLE weather_snapshot ADD COLUMN store_sync_id TEXT NOT NULL DEFAULT ''"
            )
        }

        val canSuppressSyncTriggers = tableExists(db, "sync_context")
        if (canSuppressSyncTriggers) {
            setRemoteApply(db, true)
        }
        try {
            val rows = db.rawQuery(
                "SELECT id,date,store_id,snapshot_type,row_version FROM weather_snapshot",
                null
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(
                            arrayOf<Any>(
                                c.long("id"),
                                c.str("date"),
                                c.long("store_id"),
                                c.str("snapshot_type"),
                                c.long("row_version")
                            )
                        )
                    }
                }
            }

            val now = System.currentTimeMillis()
            rows.forEach { row ->
                val id = row[0] as Long
                val date = row[1] as String
                val storeId = row[2] as Long
                val type = row[3] as String
                val rowVersion = row[4] as Long
                val storeSyncId = db.rawQuery(
                    "SELECT sync_id FROM store WHERE id=? LIMIT 1",
                    arrayOf(storeId.toString())
                ).use { c -> if (c.moveToFirst()) c.str("sync_id") else "" }
                val storeName = db.rawQuery(
                    "SELECT name FROM store WHERE id=? LIMIT 1",
                    arrayOf(storeId.toString())
                ).use { c -> if (c.moveToFirst()) c.str("name") else "" }
                val seed = "$ledgerId|weather|$date|${storeSyncId.ifBlank { storeName }}|${type.uppercase()}"
                val deterministicSyncId =
                    UUID.nameUUIDFromBytes(seed.toByteArray(Charsets.UTF_8)).toString()

                db.update(
                    "weather_snapshot",
                    ContentValues().apply {
                        put("store_sync_id", storeSyncId)
                        put("sync_id", deterministicSyncId)
                        put("sync_status", 2)
                        put("row_version", rowVersion.coerceAtLeast(1L) + 1L)
                        put("modified_by", deviceId)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(id.toString())
                )
            }

            if (tableExists(db, "sync_change_log")) {
                db.delete("sync_change_log", "table_name=?", arrayOf("weather_snapshot"))
                db.execSQL(
                    """
                    INSERT INTO sync_change_log(
                        table_name,record_sync_id,operation,row_version,device_id,changed_at,uploaded
                    )
                    SELECT
                        'weather_snapshot',sync_id,
                        CASE WHEN deleted=1 THEN 'DELETE' ELSE 'UPSERT' END,
                        row_version,modified_by,updated_at,0
                    FROM weather_snapshot
                    WHERE sync_id<>''
                    """.trimIndent()
                )
            }
        } finally {
            if (canSuppressSyncTriggers) {
                setRemoteApply(db, false)
            }
        }

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_weather_snapshot_store_sync " +
                "ON weather_snapshot(store_sync_id,date,snapshot_type)"
        )

        // weather_cache is deliberately local-only. Forecast/current weather is
        // disposable cache data. V28 makes both cache and legacy weather snapshots local-only; server owns hourly archives.
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS weather_cache(
                date TEXT NOT NULL,
                store_id INTEGER NOT NULL,
                payload_json TEXT NOT NULL DEFAULT '{}',
                fetched_at INTEGER NOT NULL DEFAULT 0,
                expires_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(date,store_id)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_weather_cache_expiry " +
                "ON weather_cache(expires_at)"
        )
    }

    private fun createV24InventorySync(
        db: SQLiteDatabase
    ) {
        if (!tableExists(db, "inventory_snapshot")) {
            createV23InventoryTrial(db)
        }

        if (!columnExists(db, "inventory_snapshot", "sync_id")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN sync_id TEXT NOT NULL DEFAULT ''"
            )
        }
        if (!columnExists(db, "inventory_snapshot", "sync_status")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN sync_status INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "inventory_snapshot", "row_version")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN row_version INTEGER NOT NULL DEFAULT 1"
            )
        }
        if (!columnExists(db, "inventory_snapshot", "modified_by")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN modified_by TEXT NOT NULL DEFAULT ''"
            )
        }
        if (!columnExists(db, "inventory_snapshot", "deleted")) {
            db.execSQL(
                "ALTER TABLE inventory_snapshot ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0"
            )
        }

        val now = System.currentTimeMillis()
        db.rawQuery(
            "SELECT id,date,fruit_id,unit FROM inventory_snapshot",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val deterministic = inventorySyncId(
                    c.str("date"),
                    c.long("fruit_id"),
                    c.str("unit")
                )
                db.update(
                    "inventory_snapshot",
                    ContentValues().apply {
                        put("sync_id", deterministic)
                        put("row_version", 1)
                        put("modified_by", deviceId)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(c.long("id").toString())
                )
            }
        }

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_inventory_snapshot_sync_id " +
                "ON inventory_snapshot(sync_id)"
        )

        if (tableExists(db, "sync_change_log")) {
            db.execSQL(
                """
                INSERT INTO sync_change_log(
                    table_name,record_sync_id,operation,row_version,device_id,changed_at,uploaded
                )
                SELECT
                    'inventory_snapshot',sync_id,
                    CASE WHEN deleted=1 THEN 'DELETE' ELSE 'UPSERT' END,
                    row_version,modified_by,updated_at,0
                FROM inventory_snapshot
                WHERE sync_id<>''
                """.trimIndent()
            )
        }

        if (tableExists(db, "sync_context")) {
            createSyncTriggers(db)
        }
    }

    private fun createV23InventoryTrial(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS inventory_snapshot(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                fruit_id INTEGER NOT NULL,
                fruit_name TEXT NOT NULL,
                unit TEXT NOT NULL DEFAULT '件',
                remaining_quantity REAL NOT NULL DEFAULT 0,
                loss_quantity REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL DEFAULT '',
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date,fruit_id,unit)
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_inventory_snapshot_date " +
                "ON inventory_snapshot(date)"
        )
    }

    private fun createV22SettlementCenterCleanup(
        db: SQLiteDatabase
    ) {
        // V1.4.7.15: classify old "结清截至今日" records once.
        // Records that already went through the configured settlement center stay valid;
        // old B<->C / C<->B cutoff records are retained for history but excluded from balances.
        var centerId =
            db.rawQuery(
                """
                SELECT r.partner_id
                FROM profit_rule r
                JOIN partner p ON p.id=r.partner_id
                WHERE r.deleted=0
                  AND p.deleted=0
                  AND p.enabled=1
                  AND COALESCE(r.is_settlement_center,0)=1
                ORDER BY r.id DESC
                LIMIT 1
                """.trimIndent(),
                null
            ).use { c ->
                if (c.moveToFirst()) c.long("partner_id") else 0L
            }

        if (centerId <= 0L) {
            centerId =
                db.rawQuery(
                    """
                    SELECT r.partner_id
                    FROM profit_rule r
                    JOIN partner p ON p.id=r.partner_id
                    WHERE r.deleted=0
                      AND p.deleted=0
                      AND p.enabled=1
                    ORDER BY r.id
                    LIMIT 1
                    """.trimIndent(),
                    null
                ).use { c ->
                    if (c.moveToFirst()) c.long("partner_id") else 0L
                }
        }
        if (centerId <= 0L) {
            centerId =
                db.rawQuery(
                    """
                    SELECT id
                    FROM partner
                    WHERE deleted=0 AND enabled=1
                    ORDER BY id
                    LIMIT 1
                    """.trimIndent(),
                    null
                ).use { c ->
                    if (c.moveToFirst()) c.long("id") else 0L
                }
        }

        if (centerId <= 0L) return

        val now = System.currentTimeMillis()
        db.execSQL(
            """
            UPDATE settlement_transfer
            SET settlement_kind=CASE
                    WHEN from_partner_id=? OR to_partner_id=?
                        THEN 'CUTOFF_CENTER'
                    ELSE 'CUTOFF_LEGACY_INVALID'
                END,
                sync_status=2,
                updated_at=?
            WHERE deleted=0
              AND settlement_id=0
              AND settlement_kind='CUTOFF'
              AND confirmed_at>0
            """.trimIndent(),
            arrayOf<Any?>(centerId, centerId, now)
        )
    }

    private fun createV21FundSettlementExtension(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "daily_cash_settlement", "confirmed_at")) {
            db.execSQL(
                "ALTER TABLE daily_cash_settlement ADD COLUMN confirmed_at INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "settlement_transfer", "settlement_kind")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN settlement_kind TEXT NOT NULL DEFAULT 'DAILY'"
            )
        }
        if (!columnExists(db, "settlement_transfer", "batch_key")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN batch_key TEXT NOT NULL DEFAULT ''"
            )
        }
        if (!columnExists(db, "settlement_transfer", "range_start_date")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN range_start_date TEXT NOT NULL DEFAULT ''"
            )
        }
        if (!columnExists(db, "settlement_transfer", "range_end_date")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN range_end_date TEXT NOT NULL DEFAULT ''"
            )
        }
        if (!columnExists(db, "settlement_transfer", "business_day_count")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN business_day_count INTEGER NOT NULL DEFAULT 1"
            )
        }
        if (!columnExists(db, "settlement_transfer", "confirmed_at")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN confirmed_at INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "settlement_transfer", "focus_partner_id")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN focus_partner_id INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "settlement_transfer", "focus_partner_name")) {
            db.execSQL(
                "ALTER TABLE settlement_transfer ADD COLUMN focus_partner_name TEXT NOT NULL DEFAULT ''"
            )
        }

        db.execSQL(
            """
            UPDATE daily_cash_settlement
            SET confirmed_at=CASE
                WHEN confirmed_at<=0 AND status IN(1,2) THEN updated_at
                ELSE confirmed_at
            END
            """.trimIndent()
        )
        db.execSQL(
            """
            UPDATE settlement_transfer
            SET
                settlement_kind=CASE
                    WHEN settlement_id=0 AND settlement_kind='DAILY' THEN 'LEGACY'
                    ELSE settlement_kind
                END,
                range_start_date=CASE
                    WHEN range_start_date='' THEN date
                    ELSE range_start_date
                END,
                range_end_date=CASE
                    WHEN range_end_date='' THEN date
                    ELSE range_end_date
                END,
                business_day_count=CASE
                    WHEN settlement_id=0 AND batch_key='' THEN 0
                    WHEN business_day_count<=0 THEN 1
                    ELSE business_day_count
                END,
                confirmed_at=CASE
                    WHEN confirmed_at<=0 AND settled_amount>0.005 THEN updated_at
                    ELSE confirmed_at
                END
            WHERE deleted=0
            """.trimIndent()
        )
    }

    // DB18-DB22 preserve compatibility while this branch evolves from the V1.4.7.6 baseline.
    // ROLLBACK1 preserves only their schema so an existing DB20 database can be
    // opened without downgrade/delete. No FIX7-FIX11 settlement behavior is enabled.
    private fun createV20CompatibilitySchema(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "partner",
                "sort_order"
            )
        ) {
            db.execSQL(
                "ALTER TABLE partner " +
                    "ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0"
            )
        }
        db.execSQL(
            "UPDATE partner SET sort_order=id WHERE sort_order<=0"
        )
    }

    private fun createV19CompatibilitySchema(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "profit_rule",
                "is_settlement_center"
            )
        ) {
            db.execSQL(
                "ALTER TABLE profit_rule " +
                    "ADD COLUMN is_settlement_center INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    private fun createV18CompatibilitySchema(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "profit_rule", "settlement_cycle")) {
            db.execSQL(
                "ALTER TABLE profit_rule ADD COLUMN settlement_cycle TEXT NOT NULL DEFAULT 'DAILY'"
            )
        }
        if (!columnExists(db, "profit_rule", "settlement_weekday")) {
            db.execSQL(
                "ALTER TABLE profit_rule ADD COLUMN settlement_weekday INTEGER NOT NULL DEFAULT 7"
            )
        }
        if (!columnExists(db, "profit_rule", "settlement_month_day")) {
            db.execSQL(
                "ALTER TABLE profit_rule ADD COLUMN settlement_month_day INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "profit_distribution", "settlement_cycle")) {
            db.execSQL(
                "ALTER TABLE profit_distribution ADD COLUMN settlement_cycle TEXT NOT NULL DEFAULT 'DAILY'"
            )
        }
        if (!columnExists(db, "profit_distribution", "settlement_weekday")) {
            db.execSQL(
                "ALTER TABLE profit_distribution ADD COLUMN settlement_weekday INTEGER NOT NULL DEFAULT 7"
            )
        }
        if (!columnExists(db, "profit_distribution", "settlement_month_day")) {
            db.execSQL(
                "ALTER TABLE profit_distribution ADD COLUMN settlement_month_day INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    private fun createV17SettlementProgress(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "settlement_transfer",
                "settled_amount"
            )
        ) {
            db.execSQL(
                "ALTER TABLE settlement_transfer " +
                    "ADD COLUMN settled_amount REAL NOT NULL DEFAULT 0"
            )
        }

        // FIX3 migration: settlements confirmed before this version were
        // all-or-nothing, therefore every planned transfer was actually settled.
        db.execSQL(
            """
            UPDATE settlement_transfer
            SET settled_amount=amount
            WHERE deleted=0
              AND settlement_id IN(
                    SELECT id
                    FROM daily_cash_settlement
                    WHERE deleted=0 AND status=1
              )
            """.trimIndent()
        )
    }

    private fun createV16ReceiptDetailResync(
        db: SQLiteDatabase
    ) {
        if (
            tableExists(db, "store_daily_record") &&
            columnExists(db, "store_daily_record", "receipt_splits_json")
        ) {
            // FIX1 重新触发已有多人收款记录的同步。
            // V1.4.7 初版已经有 receipt_splits_json，但部分另一台旧设备只显示
            // 兼容字段“多人收款”。升级后把真实明细重新推送一次。
            db.execSQL(
                "UPDATE store_daily_record " +
                    "SET receipt_splits_json=receipt_splits_json " +
                    "WHERE deleted=0 AND receipt_splits_json<>'[]'"
            )
        }
    }

    private fun createV15MultiReceipt(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "store_daily_record",
                "receipt_splits_json"
            )
        ) {
            db.execSQL(
                "ALTER TABLE store_daily_record " +
                    "ADD COLUMN receipt_splits_json TEXT NOT NULL DEFAULT '[]'"
            )
        }
    }

    private fun createV14SortOrder(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "fruit",
                "sort_order"
            )
        ) {
            db.execSQL(
                "ALTER TABLE fruit " +
                    "ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0"
            )
        }

        if (
            !columnExists(
                db,
                "store",
                "sort_order"
            )
        ) {
            db.execSQL(
                "ALTER TABLE store " +
                    "ADD COLUMN sort_order INTEGER NOT NULL DEFAULT 0"
            )
        }

        db.execSQL(
            """
            UPDATE fruit
            SET sort_order=
                CASE
                    WHEN created_at>0
                        THEN created_at
                    ELSE id
                END
            WHERE sort_order=0
            """.trimIndent()
        )

        db.execSQL(
            """
            UPDATE store
            SET sort_order=
                CASE
                    WHEN created_at>0
                        THEN -created_at
                    ELSE -id
                END
            WHERE sort_order=0
            """.trimIndent()
        )
    }

    override fun onOpen(
        db: SQLiteDatabase
    ) {
        super.onOpen(db)
        if (!db.isReadOnly) ensureV96BusinessFence(db)

        if (
            tableExists(
                db,
                "sync_context"
            )
        ) {
            ensureSyncContext(db)
            ensureBookMeta(db)
            ensureSyncRemoteIdMap(db)
        }

        if (seedDefaults && !db.isReadOnly && tableExists(db, "fruit")) {
            ensureTotalProduct(db)
        }
    }

    private fun createFruitTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS fruit(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                default_unit TEXT NOT NULL DEFAULT '件',
                enabled INTEGER NOT NULL DEFAULT 1,
                sort_order INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createStoreTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS store(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                address TEXT NOT NULL DEFAULT '',
                latitude REAL NULL,
                longitude REAL NULL,
                default_start_time TEXT NOT NULL DEFAULT '16:00',
                default_end_time TEXT NOT NULL DEFAULT '24:00',
                enabled INTEGER NOT NULL DEFAULT 1,
                deleted INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
    }

    private fun createV27StoreWeatherSettings(db: SQLiteDatabase) {
        if (!columnExists(db, "store", "default_start_time")) {
            db.execSQL(
                "ALTER TABLE store ADD COLUMN default_start_time TEXT NOT NULL DEFAULT '16:00'"
            )
        }
        if (!columnExists(db, "store", "default_end_time")) {
            db.execSQL(
                "ALTER TABLE store ADD COLUMN default_end_time TEXT NOT NULL DEFAULT '24:00'"
            )
        }

        // 本机星期固定位置仅用于首页计划/天气选择，不创建营业记录，也不参与云同步。
        // 使用 store_sync_id 而非本机自增 id，位置恢复后仍能匹配同一个经营位置。
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS weather_weekday_plan(
                weekday INTEGER PRIMARY KEY,
                store_sync_id TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createV28ServerWeatherArchive(db: SQLiteDatabase) {
        // V1.4.7.48: weather observations are server-owned data. Android keeps
        // only disposable cache; legacy weather_snapshot stays readable for
        // rollback compatibility but no longer participates in cloud sync.
        if (!columnExists(db, "store_daily_record", "store_sync_id")) {
            db.execSQL(
                "ALTER TABLE store_daily_record ADD COLUMN store_sync_id TEXT NOT NULL DEFAULT ''"
            )
        }

        val canSuppress = tableExists(db, "sync_context")
        if (canSuppress) setRemoteApply(db, true)
        try {
            db.execSQL(
                """
                UPDATE store_daily_record
                SET store_sync_id=COALESCE(
                    (SELECT s.sync_id FROM store s WHERE s.id=store_daily_record.store_id LIMIT 1),
                    store_sync_id
                )
                WHERE COALESCE(store_sync_id,'')=''
                """.trimIndent()
            )

            // Weather cache/snapshots must never inflate pending sync or create
            // multi-device conflicts from V28 onward.
            if (tableExists(db, "sync_change_log")) {
                db.delete("sync_change_log", "table_name=?", arrayOf("weather_snapshot"))
            }
            if (tableExists(db, "sync_conflict")) {
                db.delete("sync_conflict", "table_name=?", arrayOf("weather_snapshot"))
            }
            db.execSQL("DROP TRIGGER IF EXISTS sync_weather_snapshot_ai")
            db.execSQL("DROP TRIGGER IF EXISTS sync_weather_snapshot_au")
            if (tableExists(db, "weather_snapshot")) {
                db.execSQL("UPDATE weather_snapshot SET sync_status=0")
            }
            if (tableExists(db, "weather_cache")) {
                // Old cache rows may contain client-generated snapshots. Clear
                // them once so historical views cannot mistake them for the new
                // server-owned hourly archive.
                db.delete("weather_cache", null, null)
            }

            // Existing business records are NOT force-requeued here. Doing so on
            // several phones at the same time would manufacture version conflicts.
            // Old cloud rows remain readable through the server's store-name/id
            // fallback; the stable store_sync_id is uploaded naturally the next
            // time a business record is created or edited.
        } finally {
            if (canSuppress) setRemoteApply(db, false)
        }

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_store_daily_store_sync_date " +
                "ON store_daily_record(store_sync_id,date)"
        )
    }

    private fun createV2Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS partner(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_order(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                buyer_id INTEGER NOT NULL DEFAULT 0,
                buyer_name TEXT NOT NULL DEFAULT '未指定',
                store_id INTEGER NOT NULL DEFAULT 0,
                store_name TEXT NOT NULL DEFAULT '未指定',
                total_cost REAL NOT NULL DEFAULT 0,
                remark TEXT NOT NULL DEFAULT '',
                status INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_order_date ON purchase_order(date)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_order_buyer ON purchase_order(buyer_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_order_store ON purchase_order(store_id)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_item(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                order_id INTEGER NOT NULL,
                fruit_id INTEGER NOT NULL,
                fruit_name TEXT NOT NULL,
                unit TEXT NOT NULL,
                quantity REAL NOT NULL,
                total_cost REAL NOT NULL,
                unit_price REAL NOT NULL,
                unit_weight_jin REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_item_order ON purchase_item(order_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_item_fruit ON purchase_item(fruit_id)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS store_daily_record(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                store_id INTEGER NOT NULL,
                store_sync_id TEXT NOT NULL DEFAULT '',
                store_name TEXT NOT NULL,
                wechat_income REAL NOT NULL DEFAULT 0,
                wechat_collector_id INTEGER NOT NULL DEFAULT 0,
                wechat_collector_name TEXT NOT NULL DEFAULT '未指定',
                alipay_income REAL NOT NULL DEFAULT 0,
                alipay_collector_id INTEGER NOT NULL DEFAULT 0,
                alipay_collector_name TEXT NOT NULL DEFAULT '未指定',
                cash_income REAL NOT NULL DEFAULT 0,
                cash_collector_id INTEGER NOT NULL DEFAULT 0,
                cash_collector_name TEXT NOT NULL DEFAULT '未指定',
                receipt_splits_json TEXT NOT NULL DEFAULT '[]',
                revenue REAL NOT NULL DEFAULT 0,
                expense REAL NOT NULL DEFAULT 0,
                opening_stock_value REAL NOT NULL DEFAULT 0,
                stock_left_value REAL NOT NULL DEFAULT 0,
                purchase_cost REAL NOT NULL DEFAULT 0,
                profit REAL NOT NULL DEFAULT 0,
                new_customer INTEGER NOT NULL DEFAULT 0,
                old_customer INTEGER NOT NULL DEFAULT 0,
                actual_start_time TEXT NOT NULL DEFAULT '',
                actual_end_time TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                UNIQUE(date, store_id)
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_store_daily_date ON store_daily_record(date)")
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profit_distribution(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                partner_id INTEGER NOT NULL,
                partner_name TEXT NOT NULL,
                role TEXT NOT NULL,
                ratio REAL NOT NULL DEFAULT 0,
                weight INTEGER NOT NULL DEFAULT 0,
                source_profit REAL NOT NULL DEFAULT 0,
                allocated_profit REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_profit_distribution_date ON profit_distribution(date)")
    }

    private fun createV3Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profit_rule(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                partner_id INTEGER NOT NULL,
                percent REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_profit_rule_partner ON profit_rule(partner_id)")
    }

    private fun createV4Tables(db: SQLiteDatabase) {
        if (!columnExists(db, "store_daily_record", "expense_payer_id")) {
            db.execSQL("ALTER TABLE store_daily_record ADD COLUMN expense_payer_id INTEGER NOT NULL DEFAULT 0")
        }
        if (!columnExists(db, "store_daily_record", "expense_payer_name")) {
            db.execSQL("ALTER TABLE store_daily_record ADD COLUMN expense_payer_name TEXT NOT NULL DEFAULT '未指定'")
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS daily_cash_settlement(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                date TEXT NOT NULL,
                revenue REAL NOT NULL DEFAULT 0,
                purchase_cost REAL NOT NULL DEFAULT 0,
                expense REAL NOT NULL DEFAULT 0,
                profit REAL NOT NULL DEFAULT 0,
                status INTEGER NOT NULL DEFAULT 0,
                confirmed_at INTEGER NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_cash_settlement_date ON daily_cash_settlement(date)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS settlement_partner(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                settlement_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                partner_id INTEGER NOT NULL,
                partner_name TEXT NOT NULL,
                purchase_paid REAL NOT NULL DEFAULT 0,
                expense_paid REAL NOT NULL DEFAULT 0,
                revenue_received REAL NOT NULL DEFAULT 0,
                profit_share REAL NOT NULL DEFAULT 0,
                should_keep REAL NOT NULL DEFAULT 0,
                balance REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_settlement_partner_sid ON settlement_partner(settlement_id)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS settlement_transfer(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                settlement_id INTEGER NOT NULL,
                date TEXT NOT NULL,
                from_partner_id INTEGER NOT NULL,
                from_partner_name TEXT NOT NULL,
                to_partner_id INTEGER NOT NULL,
                to_partner_name TEXT NOT NULL,
                amount REAL NOT NULL DEFAULT 0,
                settled_amount REAL NOT NULL DEFAULT 0,
                settlement_kind TEXT NOT NULL DEFAULT 'DAILY',
                batch_key TEXT NOT NULL DEFAULT '',
                range_start_date TEXT NOT NULL DEFAULT '',
                range_end_date TEXT NOT NULL DEFAULT '',
                business_day_count INTEGER NOT NULL DEFAULT 1,
                confirmed_at INTEGER NOT NULL DEFAULT 0,
                focus_partner_id INTEGER NOT NULL DEFAULT 0,
                focus_partner_name TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_settlement_transfer_sid ON settlement_transfer(settlement_id)")
    }


    private fun createV5Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_plan(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                plan_date TEXT NOT NULL UNIQUE,
                status INTEGER NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_plan_date ON purchase_plan(plan_date)")

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_plan_item(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                plan_id INTEGER NOT NULL,
                fruit_id INTEGER NOT NULL,
                fruit_name TEXT NOT NULL,
                quantity REAL NOT NULL DEFAULT 0,
                unit TEXT NOT NULL DEFAULT '件',
                unit_weight_jin REAL NOT NULL DEFAULT 0,
                remark TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_purchase_plan_item_pid ON purchase_plan_item(plan_id)")
    }

    private fun migrateV5ToV6(db: SQLiteDatabase) {
        if (!columnExists(db, "purchase_plan_item", "status")) {
            db.execSQL(
                "ALTER TABLE purchase_plan_item ADD COLUMN status INTEGER NOT NULL DEFAULT 0"
            )
        }
    }

    private fun migrateV1ToV2(db: SQLiteDatabase) {
        db.beginTransaction()
        try {
            if (!columnExists(db, "store", "deleted")) {
                db.execSQL("ALTER TABLE store ADD COLUMN deleted INTEGER NOT NULL DEFAULT 0")
            }
            createV2Tables(db)
            seedPartners(db)

            if (tableExists(db, "purchase")) {
                db.rawQuery("SELECT * FROM purchase ORDER BY id", null).use { c ->
                    while (c.moveToNext()) {
                        val now = System.currentTimeMillis()
                        val orderValues = baseSyncValues().apply {
                            put("date", c.str("date"))
                            put("buyer_id", 0)
                            put("buyer_name", "历史未指定")
                            put("store_id", 0)
                            put("store_name", "历史未指定")
                            put("total_cost", c.dbl("total_cost"))
                            put("remark", c.str("remark"))
                            put("deleted", 0)
                        }
                        val orderId = db.insert("purchase_order", null, orderValues)
                        if (orderId > 0) {
                            val itemValues = baseSyncValues().apply {
                                put("order_id", orderId)
                                put("fruit_id", c.long("fruit_id"))
                                put("fruit_name", c.str("fruit_name"))
                                put("unit", c.str("unit"))
                                put("quantity", c.dbl("quantity"))
                                put("total_cost", c.dbl("total_cost"))
                                put("unit_price", c.dbl("unit_price"))
                                put("deleted", 0)
                            }
                            db.insert("purchase_item", null, itemValues)
                        }
                    }
                }
            }

            if (tableExists(db, "daily_session")) {
                db.rawQuery("SELECT * FROM daily_session ORDER BY id", null).use { c ->
                    while (c.moveToNext()) {
                        val values = baseSyncValues().apply {
                            put("date", c.str("date"))
                            put("store_id", c.long("store_id"))
                            put("store_name", c.str("store_name"))
                            put("wechat_income", c.dbl("wechat_income"))
                            put("wechat_collector_id", 0)
                            put("wechat_collector_name", "历史未指定")
                            put("alipay_income", c.dbl("alipay_income"))
                            put("alipay_collector_id", 0)
                            put("alipay_collector_name", "历史未指定")
                            put("cash_income", c.dbl("cash_income"))
                            put("cash_collector_id", 0)
                            put("cash_collector_name", "历史未指定")
                            put("receipt_splits_json", "[]")
                            put("revenue", c.dbl("revenue"))
                            put("expense", c.dbl("expense"))
                            put("opening_stock_value", c.dbl("opening_stock_value"))
                            put("stock_left_value", c.dbl("stock_left_value"))
                            put("purchase_cost", c.dbl("purchase_cost"))
                            put("profit", c.dbl("profit"))
                            put("new_customer", c.int("new_customer"))
                            put("old_customer", c.int("old_customer"))
                            put("deleted", 0)
                        }
                        db.insertWithOnConflict("store_daily_record", null, values, SQLiteDatabase.CONFLICT_IGNORE)
                    }
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun createV7Tables(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profit_settlement_batch(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                settlement_date TEXT NOT NULL,
                period_start TEXT NOT NULL,
                period_end TEXT NOT NULL,
                total_amount REAL NOT NULL DEFAULT 0,
                note TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_profit_settlement_batch_date " +
                "ON profit_settlement_batch(settlement_date)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_profit_settlement_batch_period " +
                "ON profit_settlement_batch(period_start,period_end)"
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS profit_settlement_item(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                batch_id INTEGER NOT NULL,
                profit_date TEXT NOT NULL,
                partner_id INTEGER NOT NULL,
                partner_name TEXT NOT NULL,
                profit_amount REAL NOT NULL DEFAULT 0,
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_profit_settlement_item_batch " +
                "ON profit_settlement_item(batch_id)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_profit_settlement_item_date_partner " +
                "ON profit_settlement_item(profit_date,partner_id)"
        )
    }

    private fun createV12PurchaseActivityTable(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_activity(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                order_sync_id TEXT NOT NULL UNIQUE,
                purchase_type TEXT NOT NULL DEFAULT 'PLANNED',
                recorder_username TEXT NOT NULL DEFAULT '',
                recorder_display_name TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                "idx_purchase_activity_order_sync " +
                "ON purchase_activity(order_sync_id)"
        )
    }

    private fun createV12PurchaseActivity(
        db: SQLiteDatabase
    ) {
        createV12PurchaseActivityTable(
            db
        )

        createSyncTriggers(
            db
        )
    }

    private fun createV13PurchaseCollaborationTable(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_collaboration(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                plan_item_sync_id TEXT NOT NULL UNIQUE,
                estimated_amount REAL NOT NULL DEFAULT 0,
                actual_quantity REAL NOT NULL DEFAULT 0,
                actual_amount REAL NOT NULL DEFAULT 0,
                buyer_id INTEGER NOT NULL DEFAULT 0,
                buyer_name TEXT NOT NULL DEFAULT '',
                completed_by_username TEXT NOT NULL DEFAULT '',
                completed_by_display_name TEXT NOT NULL DEFAULT '',
                completed_at INTEGER NOT NULL DEFAULT 0,
                purchase_order_sync_id TEXT NOT NULL DEFAULT '',
                deleted INTEGER NOT NULL DEFAULT 0,
                sync_id TEXT NOT NULL,
                sync_status INTEGER NOT NULL DEFAULT 0,
                row_version INTEGER NOT NULL DEFAULT 1,
                modified_by TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS " +
                "idx_purchase_collaboration_plan_item " +
                "ON purchase_collaboration(plan_item_sync_id)"
        )
    }

    private fun createV13PurchaseCollaboration(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "purchase_order",
                "status"
            )
        ) {
            db.execSQL(
                "ALTER TABLE purchase_order " +
                    "ADD COLUMN status INTEGER NOT NULL DEFAULT 0"
            )
        }

        createV13PurchaseCollaborationTable(
            db
        )

        createSyncTriggers(
            db
        )
    }

    private fun createV8SyncFoundation(
        db: SQLiteDatabase,
        initialData: Boolean
    ) {
        val now =
            System.currentTimeMillis()

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_context(
                id INTEGER PRIMARY KEY CHECK(id=1),
                book_id TEXT NOT NULL,
                book_name TEXT NOT NULL,
                device_id TEXT NOT NULL,
                device_name TEXT NOT NULL,
                updated_at INTEGER NOT NULL,
                remote_apply INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS book_meta(
                book_id TEXT PRIMARY KEY,
                book_name TEXT NOT NULL,
                owner_device_id TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_change_log(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                table_name TEXT NOT NULL,
                record_sync_id TEXT NOT NULL,
                operation TEXT NOT NULL,
                row_version INTEGER NOT NULL,
                device_id TEXT NOT NULL,
                changed_at INTEGER NOT NULL,
                uploaded INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS " +
                "idx_sync_change_pending " +
                "ON sync_change_log(" +
                "uploaded,changed_at)"
        )

        ensureSyncContext(db)
        ensureBookMeta(db)

        syncableTables().filter { tableExists(db, it) }.forEach {
            table ->
            if (
                !columnExists(
                    db,
                    table,
                    "row_version"
                )
            ) {
                db.execSQL(
                    "ALTER TABLE $table " +
                        "ADD COLUMN row_version " +
                        "INTEGER NOT NULL DEFAULT 1"
                )
            }

            if (
                !columnExists(
                    db,
                    table,
                    "modified_by"
                )
            ) {
                db.execSQL(
                    "ALTER TABLE $table " +
                        "ADD COLUMN modified_by " +
                        "TEXT NOT NULL DEFAULT ''"
                )
            }

            if (
                !columnExists(
                    db,
                    table,
                    "deleted"
                )
            ) {
                db.execSQL(
                    "ALTER TABLE $table " +
                        "ADD COLUMN deleted " +
                        "INTEGER NOT NULL DEFAULT 0"
                )
            }

            ensureSyncIds(
                db,
                table
            )

            db.execSQL(
                "CREATE INDEX IF NOT EXISTS " +
                    "idx_${table}_sync_id " +
                    "ON $table(sync_id)"
            )
        }

        if (initialData) {
            syncableTables().filter { tableExists(db, it) }.forEach {
                table ->
                db.execSQL(
                    "UPDATE $table SET " +
                        "row_version=" +
                        "CASE WHEN row_version<1 " +
                        "THEN 1 ELSE row_version END," +
                        "modified_by=?," +
                        "sync_status=2," +
                        "updated_at=" +
                        "CASE WHEN updated_at<=0 " +
                        "THEN ? ELSE updated_at END",
                    arrayOf<Any?>(
                        deviceId,
                        now
                    )
                )

                db.execSQL(
                    """
                    INSERT INTO sync_change_log(
                        table_name,
                        record_sync_id,
                        operation,
                        row_version,
                        device_id,
                        changed_at,
                        uploaded
                    )
                    SELECT
                        ?,
                        sync_id,
                        CASE
                            WHEN deleted=1
                                THEN 'DELETE'
                            ELSE 'UPSERT'
                        END,
                        row_version,
                        ?,
                        updated_at,
                        0
                    FROM $table
                    WHERE sync_id<>''
                    """.trimIndent(),
                    arrayOf(
                        table,
                        deviceId
                    )
                )
            }
        }

        createSyncTriggers(db)
    }

    /**
     * Local-only map for legacy cloud rows whose numeric SQLite primary keys
     * collide across devices. Cloud identity is sync_id; this map only keeps
     * parent/child numeric references valid on the current device.
     */
    private fun ensureSyncRemoteIdMap(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_remote_id_map(
                parent_table TEXT NOT NULL,
                remote_id INTEGER NOT NULL,
                record_date TEXT NOT NULL DEFAULT '',
                modified_by TEXT NOT NULL DEFAULT '',
                parent_sync_id TEXT NOT NULL DEFAULT '',
                local_id INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                PRIMARY KEY(parent_table,remote_id,record_date,modified_by)
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_sync_remote_id_map_lookup " +
                "ON sync_remote_id_map(parent_table,remote_id,record_date)"
        )
    }

    private fun rememberRemoteLocalId(
        db: SQLiteDatabase,
        parentTable: String,
        remoteId: Long,
        recordDate: String,
        modifiedBy: String,
        parentSyncId: String,
        localId: Long
    ) {
        if (remoteId <= 0L || localId <= 0L) return

        ensureSyncRemoteIdMap(db)

        db.insertWithOnConflict(
            "sync_remote_id_map",
            null,
            ContentValues().apply {
                put("parent_table", parentTable)
                put("remote_id", remoteId)
                put("record_date", recordDate)
                put("modified_by", modifiedBy)
                put("parent_sync_id", parentSyncId)
                put("local_id", localId)
                put("updated_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    private fun resolveRemoteCashSettlementId(
        db: SQLiteDatabase,
        remoteId: Long,
        recordDate: String,
        modifiedBy: String
    ): Long? {
        if (remoteId <= 0L) return null

        ensureSyncRemoteIdMap(db)

        fun mapped(extraWhere: String, args: Array<String>): Long? =
            db.rawQuery(
                "SELECT local_id FROM sync_remote_id_map " +
                    "WHERE parent_table='daily_cash_settlement' " +
                    "AND remote_id=? AND record_date=? $extraWhere " +
                    "ORDER BY updated_at DESC LIMIT 1",
                args
            ).use { c ->
                if (c.moveToFirst()) c.getLong(0) else null
            }

        if (modifiedBy.isNotBlank()) {
            mapped(
                "AND modified_by=?",
                arrayOf(remoteId.toString(), recordDate, modifiedBy)
            )?.let { return it }
        }

        mapped(
            "",
            arrayOf(remoteId.toString(), recordDate)
        )?.let { return it }

        // No collision/mapping case: the remote numeric id may already be the
        // correct local parent id.
        db.rawQuery(
            "SELECT id FROM daily_cash_settlement WHERE id=? LIMIT 1",
            arrayOf(remoteId.toString())
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }

        // Legacy fallback for old cloud payloads. Business logic keeps one
        // active daily cash settlement per date, so date is the safest local
        // parent recovery key when no map exists yet.
        if (recordDate.isNotBlank()) {
            db.rawQuery(
                "SELECT id FROM daily_cash_settlement WHERE date=? " +
                    "ORDER BY deleted ASC,updated_at DESC,id DESC LIMIT 1",
                arrayOf(recordDate)
            ).use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }
        }

        return null
    }

    private fun resolveRemotePurchaseOrderId(
        db: SQLiteDatabase,
        remoteId: Long,
        modifiedBy: String
    ): Long? {
        if (remoteId <= 0L) return null

        ensureSyncRemoteIdMap(db)

        if (modifiedBy.isNotBlank()) {
            db.rawQuery(
                "SELECT local_id FROM sync_remote_id_map " +
                    "WHERE parent_table='purchase_order' " +
                    "AND remote_id=? AND modified_by=? " +
                    "ORDER BY updated_at DESC LIMIT 1",
                arrayOf(remoteId.toString(), modifiedBy)
            ).use { c ->
                if (c.moveToFirst()) return c.getLong(0)
            }
        }

        db.rawQuery(
            "SELECT local_id FROM sync_remote_id_map " +
                "WHERE parent_table='purchase_order' AND remote_id=? " +
                "ORDER BY updated_at DESC LIMIT 1",
            arrayOf(remoteId.toString())
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }

        // No remap has been needed yet: the numeric id can still already be
        // the correct local parent id. This is only a fallback; future remote
        // purchase_order events always populate the map before child items.
        db.rawQuery(
            "SELECT id FROM purchase_order WHERE id=? LIMIT 1",
            arrayOf(remoteId.toString())
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }

        return null
    }

    private fun ensureSyncContext(
        db: SQLiteDatabase
    ) {
        val now =
            System.currentTimeMillis()

        db.execSQL(
            """
            INSERT OR REPLACE INTO sync_context(
                id,
                book_id,
                book_name,
                device_id,
                device_name,
                updated_at
            ) VALUES(1,?,?,?,?,?)
            """.trimIndent(),
            arrayOf<Any?>(
                ledgerId,
                ledgerName,
                deviceId,
                deviceName,
                now
            )
        )
    }

    private fun ensureBookMeta(
        db: SQLiteDatabase
    ) {
        val now =
            System.currentTimeMillis()

        val exists =
            db.rawQuery(
                "SELECT book_id " +
                    "FROM book_meta " +
                    "WHERE book_id=? LIMIT 1",
                arrayOf(ledgerId)
            ).use {
                it.moveToFirst()
            }

        if (!exists) {
            db.execSQL(
                """
                INSERT INTO book_meta(
                    book_id,
                    book_name,
                    owner_device_id,
                    created_at,
                    updated_at
                ) VALUES(?,?,?,?,?)
                """.trimIndent(),
                arrayOf<Any?>(
                    ledgerId,
                    ledgerName,
                    deviceId,
                    now,
                    now
                )
            )
        } else {
            db.execSQL(
                """
                UPDATE book_meta
                SET book_name=?,
                    updated_at=?
                WHERE book_id=?
                """.trimIndent(),
                arrayOf<Any?>(
                    ledgerName,
                    now,
                    ledgerId
                )
            )
        }
    }

    private fun ensureSyncIds(
        db: SQLiteDatabase,
        table: String
    ) {
        db.rawQuery(
            "SELECT id,sync_id " +
                "FROM $table " +
                "WHERE sync_id IS NULL " +
                "OR sync_id=''",
            null
        ).use {
            c ->
            while (c.moveToNext()) {
                db.update(
                    table,
                    ContentValues().apply {
                        put(
                            "sync_id",
                            UUID.randomUUID()
                                .toString()
                        )
                    },
                    "id=?",
                    arrayOf(
                        c.long("id")
                            .toString()
                    )
                )
            }
        }
    }

    private fun createV9CloudSync(
        db: SQLiteDatabase
    ) {
        if (
            !columnExists(
                db,
                "sync_context",
                "remote_apply"
            )
        ) {
            db.execSQL(
                "ALTER TABLE sync_context " +
                    "ADD COLUMN remote_apply " +
                    "INTEGER NOT NULL DEFAULT 0"
            )
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_cloud_state(
                book_id TEXT PRIMARY KEY,
                server_cursor INTEGER NOT NULL DEFAULT 0,
                last_sync_at INTEGER NOT NULL DEFAULT 0,
                last_error TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            INSERT OR IGNORE INTO sync_cloud_state(
                book_id,
                server_cursor,
                last_sync_at,
                last_error
            ) VALUES(?,0,0,'')
            """.trimIndent(),
            arrayOf(ledgerId)
        )

        createSyncTriggers(db)
    }

    private fun createV10SyncTriggerFix(
        db: SQLiteDatabase
    ) {
        createSyncTriggers(db)
    }

    private fun createV11ConflictSupport(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sync_conflict(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                table_name TEXT NOT NULL,
                record_sync_id TEXT NOT NULL,
                local_version INTEGER NOT NULL,
                server_version INTEGER NOT NULL,
                server_deleted INTEGER NOT NULL DEFAULT 0,
                manual_required INTEGER NOT NULL DEFAULT 0,
                local_payload TEXT NOT NULL DEFAULT '{}',
                server_payload TEXT NOT NULL DEFAULT '{}',
                detected_at INTEGER NOT NULL,
                UNIQUE(table_name,record_sync_id)
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS " +
                "idx_sync_conflict_detected " +
                "ON sync_conflict(detected_at)"
        )
    }

    private fun createV36CustomerPayments(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS payment_import_batch(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                platform TEXT NOT NULL DEFAULT '',
                file_name TEXT NOT NULL DEFAULT '',
                file_hash TEXT NOT NULL UNIQUE,
                total_rows INTEGER NOT NULL DEFAULT 0,
                accepted_rows INTEGER NOT NULL DEFAULT 0,
                duplicate_rows INTEGER NOT NULL DEFAULT 0,
                ignored_rows INTEGER NOT NULL DEFAULT 0,
                refund_rows INTEGER NOT NULL DEFAULT 0,
                error_rows INTEGER NOT NULL DEFAULT 0,
                imported_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS customer_payment_transaction(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                platform TEXT NOT NULL,
                dedupe_key TEXT NOT NULL UNIQUE,
                transaction_ref TEXT NOT NULL DEFAULT '',
                trade_time TEXT NOT NULL,
                business_date TEXT NOT NULL,
                amount REAL NOT NULL DEFAULT 0,
                refund_amount REAL NOT NULL DEFAULT 0,
                net_amount REAL NOT NULL DEFAULT 0,
                customer_key TEXT NOT NULL,
                customer_name TEXT NOT NULL DEFAULT '',
                identity_confidence TEXT NOT NULL DEFAULT 'LOW',
                transaction_type TEXT NOT NULL DEFAULT '',
                trade_status TEXT NOT NULL DEFAULT '',
                store_id INTEGER NOT NULL DEFAULT 0,
                store_name TEXT NOT NULL DEFAULT '',
                source_batch_id INTEGER NOT NULL DEFAULT 0,
                source_file TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0,
                analysis_excluded INTEGER NOT NULL DEFAULT 0,
                analysis_included_override INTEGER NOT NULL DEFAULT 0,
                exclusion_reason TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_payment_date " +
                "ON customer_payment_transaction(business_date,trade_time)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_payment_customer " +
                "ON customer_payment_transaction(customer_key,business_date)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_payment_store " +
                "ON customer_payment_transaction(store_id,business_date)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_payment_import_time " +
                "ON payment_import_batch(imported_at)"
        )
    }

    /**
     * Isolated customer-data sync state. Existing ledger cloud triggers and
     * official accounting tables are intentionally not changed.
     */
    /**
     * A deduplicated receipt may appear in several partially overlapping bill exports.
     * Keep every file link separately; never rewrite the first import's receipt.
     */
    private fun createV45CustomerPaymentSourceLinks(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS customer_payment_source_link(
                platform TEXT NOT NULL,
                dedupe_key TEXT NOT NULL,
                file_hash TEXT NOT NULL,
                PRIMARY KEY(platform,dedupe_key,file_hash)
            )
        """.trimIndent())
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_source_file " +
                "ON customer_payment_source_link(platform,file_hash)"
        )
        // Backfill first-import lineage without inventing missing historical file links.
        db.execSQL("""
            INSERT OR IGNORE INTO customer_payment_source_link(platform,dedupe_key,file_hash)
            SELECT t.platform,t.dedupe_key,b.file_hash
            FROM customer_payment_transaction t
            JOIN payment_import_batch b ON b.id=t.source_batch_id
            WHERE b.file_hash<>''
        """.trimIndent())
    }

    private fun createV44CustomerCollectorAssignment(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS customer_bill_collector_assignment (
                platform TEXT NOT NULL,
                file_hash TEXT NOT NULL,
                partner_sync_id TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(platform,file_hash)
            )
            """.trimIndent()
        )
    }

    private fun createV43CustomerStoreDayAssignment(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS customer_store_day_assignment (
                business_date TEXT PRIMARY KEY,
                store_sync_id TEXT NOT NULL DEFAULT '',
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    private fun createV42CustomerCloudState(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS customer_cloud_ack (
                kind TEXT NOT NULL,
                entity_key TEXT NOT NULL,
                payload_hash TEXT NOT NULL,
                remote_revision INTEGER NOT NULL DEFAULT 0,
                PRIMARY KEY(kind,entity_key)
            )
        """.trimIndent())
        db.execSQL("""
            CREATE TABLE IF NOT EXISTS customer_cloud_cursor (
                id INTEGER PRIMARY KEY CHECK(id=1),
                server_identity TEXT NOT NULL DEFAULT '',
                next_cursor INTEGER NOT NULL DEFAULT 0
            )
        """.trimIndent())
    }

    private fun createV41CustomerImportCoverageIndex(db: SQLiteDatabase) {
        // Parsed bill coverage must survive transaction de-duplication.
        // An overlapping second file may contain Oct 8-14 even if its only
        // NEW transactions start on Oct 11. Legacy batches get honest fallback.
        val columns = listOf(
            "observed_first_date" to "TEXT NOT NULL DEFAULT ''",
            "observed_last_date" to "TEXT NOT NULL DEFAULT ''",
            "observed_receipt_days" to "INTEGER NOT NULL DEFAULT 0",
            "observed_receipt_rows" to "INTEGER NOT NULL DEFAULT 0"
        )
        columns.forEach { (name, type) ->
            if (!columnExists(db, "payment_import_batch", name)) {
                db.execSQL("ALTER TABLE payment_import_batch ADD COLUMN $name $type")
            }
        }
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_payment_source_batch " +
                "ON customer_payment_transaction(source_batch_id,trade_time)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_customer_payment_platform_trade " +
                "ON customer_payment_transaction(platform,trade_time)"
        )
    }

    private fun createV38CustomerAnalysisExclusion(
        db: SQLiteDatabase
    ) {
        if (!columnExists(db, "customer_payment_transaction", "analysis_excluded")) {
            db.execSQL(
                "ALTER TABLE customer_payment_transaction " +
                    "ADD COLUMN analysis_excluded INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "customer_payment_transaction", "analysis_included_override")) {
            db.execSQL(
                "ALTER TABLE customer_payment_transaction " +
                    "ADD COLUMN analysis_included_override INTEGER NOT NULL DEFAULT 0"
            )
        }
        if (!columnExists(db, "customer_payment_transaction", "exclusion_reason")) {
            db.execSQL(
                "ALTER TABLE customer_payment_transaction " +
                    "ADD COLUMN exclusion_reason TEXT NOT NULL DEFAULT ''"
            )
        }

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS customer_analysis_setting(
                id INTEGER PRIMARY KEY CHECK(id=1),
                exclude_large_payments INTEGER NOT NULL DEFAULT 1,
                large_payment_threshold REAL NOT NULL DEFAULT 2000,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.insertWithOnConflict(
            "customer_analysis_setting",
            null,
            ContentValues().apply {
                put("id", 1)
                put("exclude_large_payments", 1)
                put("large_payment_threshold", 2000.0)
                put("updated_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    private fun createV37HistoricalPurchaseAssist(
        db: SQLiteDatabase
    ) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS historical_purchase_candidate(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                platform TEXT NOT NULL,
                dedupe_key TEXT NOT NULL UNIQUE,
                transaction_ref TEXT NOT NULL DEFAULT '',
                trade_time TEXT NOT NULL,
                business_date TEXT NOT NULL,
                amount REAL NOT NULL DEFAULT 0,
                counterparty_key TEXT NOT NULL,
                counterparty_name TEXT NOT NULL DEFAULT '',
                identity_confidence TEXT NOT NULL DEFAULT 'LOW',
                transaction_type TEXT NOT NULL DEFAULT '',
                trade_status TEXT NOT NULL DEFAULT '',
                status TEXT NOT NULL DEFAULT 'PENDING',
                source_batch_id INTEGER NOT NULL DEFAULT 0,
                source_file TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS purchase_supplier_identity(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                platform TEXT NOT NULL DEFAULT '',
                counterparty_key TEXT NOT NULL UNIQUE,
                counterparty_name TEXT NOT NULL DEFAULT '',
                enabled INTEGER NOT NULL DEFAULT 1,
                created_at INTEGER NOT NULL DEFAULT 0,
                updated_at INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_historical_purchase_date " +
                "ON historical_purchase_candidate(business_date,status,trade_time)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_historical_purchase_counterparty " +
                "ON historical_purchase_candidate(counterparty_key,status,business_date)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS idx_purchase_supplier_key " +
                "ON purchase_supplier_identity(counterparty_key,enabled)"
        )
    }

    private fun createV33SyncConflictPolicy(
        db: SQLiteDatabase
    ) {
        if (!tableExists(db, "sync_conflict")) {
            createV11ConflictSupport(db)
        }

        if (
            !columnExists(
                db,
                "sync_conflict",
                "manual_required"
            )
        ) {
            db.execSQL(
                "ALTER TABLE sync_conflict " +
                    "ADD COLUMN manual_required INTEGER NOT NULL DEFAULT 0"
            )
        }

        // 升级前若已经存在 2 条及以上云端删除冲突，保守地保留人工确认。
        db.execSQL(
            """
            UPDATE sync_conflict
            SET manual_required=1
            WHERE server_deleted=1
              AND (
                  SELECT COUNT(*)
                  FROM sync_conflict
                  WHERE server_deleted=1
              ) >= 2
            """.trimIndent()
        )

        // 旧版本留下的普通“版本冲突”错误不再需要占用同步状态；
        // 真正的批量删除保护会在下一次同步时重新写入明确提示。
        if (tableExists(db, "sync_cloud_state")) {
            db.execSQL(
                """
                UPDATE sync_cloud_state
                SET last_error=''
                WHERE last_error LIKE '%版本冲突%'
                  AND NOT EXISTS(
                      SELECT 1
                      FROM sync_conflict
                      WHERE manual_required=1
                  )
                """.trimIndent()
            )
        }
    }

    private fun createSyncTriggers(
        db: SQLiteDatabase
    ) {
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_sync_change_record_pending " +
            "ON sync_change_log(uploaded,table_name,record_sync_id,id)")

        // These tables are device-local derived/cache data. Rebuilding triggers
        // removes old queued changes/conflicts and prevents legacy sync triggers
        // from recreating them.
        SyncTablePolicy.localOnlyTables.forEach { table ->
            db.execSQL("DROP TRIGGER IF EXISTS sync_${table}_ai")
            db.execSQL("DROP TRIGGER IF EXISTS sync_${table}_au")
            if (tableExists(db, "sync_change_log")) {
                db.delete("sync_change_log", "table_name=?", arrayOf(table))
            }
            if (tableExists(db, "sync_conflict")) {
                db.delete("sync_conflict", "table_name=?", arrayOf(table))
            }
            if (tableExists(db, table) && columnExists(db, table, "sync_status")) {
                db.execSQL("UPDATE $table SET sync_status=0")
            }
        }

        syncableTables().filter { tableExists(db, it) }.forEach {
            table ->
            db.execSQL(
                "DROP TRIGGER IF EXISTS " +
                    "sync_${table}_ai"
            )
            db.execSQL(
                "DROP TRIGGER IF EXISTS " +
                    "sync_${table}_au"
            )

            db.execSQL(
                """
                CREATE TRIGGER sync_${table}_ai
                AFTER INSERT ON $table
                WHEN COALESCE(
                    (
                        SELECT remote_apply
                        FROM sync_context
                        WHERE id=1
                    ),
                    0
                )=0
                BEGIN
                    UPDATE $table
                    SET
                        row_version=
                            CASE
                                WHEN NEW.row_version<1
                                    THEN 1
                                ELSE NEW.row_version
                            END,
                        modified_by=(
                            SELECT device_id
                            FROM sync_context
                            WHERE id=1
                        ),
                        sync_status=2,
                        updated_at=MAX(
                            COALESCE(NEW.updated_at,0),
                            CAST(strftime('%s','now') AS INTEGER) * 1000 +
                                CAST(substr(strftime('%f','now'),4,3) AS INTEGER)
                        )
                    WHERE id=NEW.id;

                    INSERT INTO sync_change_log(
                        table_name,
                        record_sync_id,
                        operation,
                        row_version,
                        device_id,
                        changed_at,
                        uploaded
                    )
                    SELECT
                        '$table',
                        sync_id,
                        CASE
                            WHEN deleted=1
                                THEN 'DELETE'
                            ELSE 'UPSERT'
                        END,
                        row_version,
                        modified_by,
                        updated_at,
                        0
                    FROM $table
                    WHERE id=NEW.id;
                END
                """.trimIndent()
            )

            db.execSQL(
                """
                CREATE TRIGGER sync_${table}_au
                AFTER UPDATE ON $table
                WHEN
                    NEW.row_version=OLD.row_version
                    AND OLD.modified_by<>''
                    AND COALESCE(
                        (
                            SELECT remote_apply
                            FROM sync_context
                            WHERE id=1
                        ),
                        0
                    )=0
                BEGIN
                    UPDATE $table
                    SET
                        row_version=
                            OLD.row_version + 1,
                        modified_by=(
                            SELECT device_id
                            FROM sync_context
                            WHERE id=1
                        ),
                        sync_status=2,
                        updated_at=MAX(
                            COALESCE(NEW.updated_at,0), OLD.updated_at + 1,
                            CAST(strftime('%s','now') AS INTEGER) * 1000 +
                                CAST(substr(strftime('%f','now'),4,3) AS INTEGER)
                        )
                    WHERE id=NEW.id;

                    INSERT INTO sync_change_log(
                        table_name,
                        record_sync_id,
                        operation,
                        row_version,
                        device_id,
                        changed_at,
                        uploaded
                    )
                    SELECT
                        '$table',
                        sync_id,
                        CASE
                            WHEN deleted=1
                                THEN 'DELETE'
                            ELSE 'UPSERT'
                        END,
                        row_version,
                        modified_by,
                        updated_at,
                        0
                    FROM $table
                    WHERE id=NEW.id;
                END
                """.trimIndent()
            )
        }
    }

    private fun syncableTables(): List<String> =
        listOf(
            "fruit",
            "store",
            "partner",
            "purchase_plan",
            "purchase_plan_item",
            "purchase_order",
            "purchase_item",
            "purchase_activity",
            "purchase_collaboration",
            "store_daily_record",
            "profit_rule",
            "profit_distribution",
            "daily_cash_settlement",
            "settlement_partner",
            "settlement_transfer",
            "profit_settlement_batch",
            "profit_settlement_item",
            "inventory_snapshot",
            "product_cost_reference",
            "daily_retail_price",
            "business_weather_history",
            "fruit_season_catalog",
            "fruit_alias",
            "fruit_season_region",
            "fruit_profile"
        )

    fun getSyncFoundationStatus():
        SyncFoundationStatus {
        val pending =
            readableDatabase.rawQuery(
                "SELECT COUNT(*) AS c " +
                    "FROM sync_change_log " +
                    "WHERE uploaded=0",
                null
            ).use {
                if (it.moveToFirst()) {
                    it.int("c")
                } else {
                    0
                }
            }

        val lastChange =
            readableDatabase.rawQuery(
                "SELECT COALESCE(" +
                    "MAX(changed_at),0) AS t " +
                    "FROM sync_change_log",
                null
            ).use {
                if (it.moveToFirst()) {
                    it.long("t")
                } else {
                    0L
                }
            }

        return SyncFoundationStatus(
            bookId = ledgerId,
            bookName = ledgerName,
            deviceId = deviceId,
            pendingChanges = pending,
            lastChangeAt = lastChange
        )
    }

    fun getPendingSyncChanges(
        limit: Int = 200
    ): List<SyncChangeRecord> =
        readableDatabase.rawQuery(
            """
            SELECT
                id,
                table_name,
                record_sync_id,
                operation,
                row_version,
                device_id,
                changed_at
            FROM sync_change_log
            WHERE uploaded=0
            ORDER BY id
            LIMIT ?
            """.trimIndent(),
            arrayOf(
                limit.toString()
            )
        ).use {
            c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        SyncChangeRecord(
                            id =
                                c.long("id"),
                            tableName =
                                c.str(
                                    "table_name"
                                ),
                            recordSyncId =
                                c.str(
                                    "record_sync_id"
                                ),
                            operation =
                                c.str(
                                    "operation"
                                ),
                            rowVersion =
                                c.long(
                                    "row_version"
                                ),
                            deviceId =
                                c.str(
                                    "device_id"
                                ),
                            changedAt =
                                c.long(
                                    "changed_at"
                                )
                        )
                    )
                }
            }
        }

    // Local-only correction guard persists across process restarts and is
    // scoped to this exact local ledger. Never clears a previously seen tombstone.
    private val v64GuardPrefs get() = appContext.getSharedPreferences("v64_finance_correction_guard", Context.MODE_PRIVATE)
    private val v64GuardKey get() = ledgerId + "|" + dbFileName

    fun v64FinanceCorrection(): V64FinanceCorrection {
        val raw = v64GuardPrefs.getString(v64GuardKey, null) ?: return V64FinanceCorrection.empty
        return V64FinanceCorrectionJson.parse(JSONObject(raw), ledgerId)
    }

    internal fun rememberV64FinanceCorrection(raw: JSONObject): V64FinanceCorrection {
        val state = V64FinanceCorrectionJson.parse(raw, ledgerId)
        require(state.canReplace(v64FinanceCorrection())) { "云端历史更正保护记录缺失，停止同步" }
        check(v64GuardPrefs.edit().putString(v64GuardKey, raw.toString()).commit()) { "本机历史更正保护保存失败" }
        return state
    }

    fun isV64FinanceProtected(date: String): Boolean = date in v64FinanceCorrection().dates

    internal fun requireV64FinanceSyncSafe(state: V64FinanceCorrection = v64FinanceCorrection()) {
        if (state.dates.isEmpty()) return
        val db = readableDatabase
        for (table in V64FinanceCorrection.tables) {
            db.rawQuery(
                "SELECT DISTINCT q.record_sync_id,q.operation,r.date FROM sync_change_log q " +
                    "LEFT JOIN $table r ON r.sync_id=q.record_sync_id WHERE q.uploaded=0 AND q.table_name=?",
                arrayOf(table)
            ).use { c ->
                while (c.moveToNext()) {
                    if (state.blockedPending(table, c.getString(0), c.getString(2), c.getString(1))) {
                        throw IllegalStateException(V64FinanceCorrection.blocked)
                    }
                }
            }
        }
        // Never allow an automatic conflict chooser to discard a local
        // financial record associated with a corrected date.
        if (getSyncConflicts().any { conflict ->
            conflict.tableName in V64FinanceCorrection.tables &&
                (getSyncPayload(conflict.tableName, conflict.recordSyncId)?.optString("date") in state.dates ||
                    runCatching { JSONObject(conflict.serverPayload).optString("date") }.getOrNull() in state.dates ||
                    state.invalidated.any { it.key == (conflict.tableName to conflict.recordSyncId) })
        }) throw IllegalStateException(V64FinanceCorrection.blocked)
        for (row in state.invalidated) {
            val payload = getSyncPayload(row.table, row.syncId) ?: continue
            if (row.table == "settlement_transfer" &&
                (payload.optDouble("settled_amount", 0.0) > 0.005 || payload.optLong("confirmed_at", 0) > 0)) {
                throw IllegalStateException(V64FinanceCorrection.blocked)
            }
            if (row.table == "daily_cash_settlement" && payload.optLong("confirmed_at", 0) > 0) {
                throw IllegalStateException(V64FinanceCorrection.blocked)
            }
        }
    }

    // Only the exact authenticated correction tombstone bypasses the generic
    // multiple-delete prompt, and only if local evidence is absent.
    internal fun applyV64FinanceTombstone(table: String, id: String, version: Long,
        payload: JSONObject, modifiedBy: String): Boolean {
        val state = v64FinanceCorrection()
        if (!state.isInvalidated(table, id, version)) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            requireV64FinanceSyncSafe(state)
            val local = getSyncPayload(table, id)
            if (local != null) {
                val localVersion = local.optLong("row_version", 0)
                val deleted = local.optInt("deleted", 0) == 1
                check(localVersion < version || (localVersion == version && deleted)) {
                    V64FinanceCorrection.blocked
                }
                val pending = db.rawQuery(
                    "SELECT 1 FROM sync_change_log WHERE uploaded=0 AND table_name=? AND record_sync_id=? LIMIT 1",
                    arrayOf(table, id)
                ).use { it.moveToFirst() }
                check(!pending) { V64FinanceCorrection.blocked }
            }
            applyRemoteSyncEvent(table, id, version, "DELETE", payload, modifiedBy)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    internal fun requireV100FinanceReadback(state: V64FinanceCorrection) {
        if (state.dates.isEmpty()) return
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            requireV64FinanceSyncSafe(state)
            val live = mutableListOf<V64FinanceIdentity>()
            val tombstones = mutableListOf<V64FinanceIdentity>()
            val obsolete = state.invalidated.associateBy { it.key }
            for (table in V64FinanceCorrection.tables) {
                for (date in state.dates) {
                    sql.rawQuery("SELECT sync_id,row_version,deleted FROM $table WHERE date=?",
                        arrayOf(date)).use { c ->
                        while (c.moveToNext()) {
                            val row = V64FinanceIdentity(table, c.getString(0), c.getLong(1), date)
                            if (c.getInt(2) == 0) live += row
                            else if (row.key in obsolete) tombstones += row
                        }
                    }
                }
            }
            check(state.matchesReadback(live,tombstones)) {
                "云端更正后的财务方案尚未完整回读，请继续同步；原记录保留"
            }
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
    }

    fun getPendingSyncChangeCount(
        tableNames: Set<String> = emptySet()
    ): Int {
        val where =
            if (tableNames.isEmpty()) {
                "uploaded=0"
            } else {
                val placeholders =
                    tableNames.joinToString(",") { "?" }
                "uploaded=0 AND table_name IN($placeholders)"
            }

        val args =
            if (tableNames.isEmpty()) {
                null
            } else {
                tableNames.toTypedArray()
            }

        return readableDatabase.rawQuery(
            "SELECT COUNT(*) AS c FROM sync_change_log WHERE $where",
            args
        ).use { c ->
            if (c.moveToFirst()) c.int("c") else 0
        }
    }

    /** Snapshot full locally created purchase membership after the normal sync.
     * No inference from amounts or a pulled partial order; the server independently
     * checks the exact membership, versions and original recording device. */
    internal fun sharedPurchaseSourceSeals(skip: Set<String>, limit: Int = 20): List<JSONObject> {
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            if (getPendingSyncChangeCount(setOf("purchase_order", "purchase_item", "purchase_activity")) != 0 ||
                getManualSyncConflictCount() != 0) return emptyList()
            val out = mutableListOf<JSONObject>()
            val cutoff = System.currentTimeMillis() - 365L * 24 * 60 * 60 * 1000
            fun evidence(table: String, sid: String, version: Long): Boolean =
                sql.rawQuery("SELECT 1 FROM sync_change_log WHERE table_name=? AND record_sync_id=? AND row_version=? AND uploaded=1 AND operation='UPSERT' LIMIT 1",
                    arrayOf(table, sid, version.toString())).use { it.moveToFirst() }
            fun member(sid: String, version: Long) = JSONObject().put("sync_id", sid).put("row_version", version)
            sql.rawQuery("""
                SELECT po.id,po.sync_id,po.row_version FROM purchase_order po
                WHERE po.deleted=0 AND po.created_at>=? AND po.sync_id NOT LIKE 'shared-import-v84-%'
                AND po.sync_id NOT LIKE 'ios-order-%' AND po.sync_id NOT LIKE 'collab-v73-order-%'
                AND EXISTS (SELECT 1 FROM sync_change_log l WHERE l.table_name='purchase_order'
                    AND l.record_sync_id=po.sync_id AND l.row_version=1 AND l.uploaded=1 AND l.operation='UPSERT')
                ORDER BY po.created_at DESC,po.sync_id
            """.trimIndent(), arrayOf(cutoff.toString())).use { orders ->
                while (out.size < limit.coerceIn(1,20) && orders.moveToNext()) {
                    val sid = orders.getString(1)
                    val version = orders.getLong(2)
                    if (sid.isBlank() || !evidence("purchase_order", sid, version)) continue
                    val items = mutableListOf<JSONObject>()
                    var exact = true
                    sql.rawQuery("SELECT sync_id,row_version FROM purchase_item WHERE order_id=? AND deleted=0 ORDER BY sync_id",
                        arrayOf(orders.getLong(0).toString())).use { lines ->
                        while (lines.moveToNext()) {
                            val item = lines.getString(0); val rev = lines.getLong(1)
                            if (item.isBlank() || !evidence("purchase_item", item, rev) || items.size >= 100) {
                                exact = false; break
                            }
                            items += member(item, rev)
                        }
                    }
                    if (!exact || items.isEmpty()) continue
                    val activities = mutableListOf<JSONObject>()
                    sql.rawQuery("SELECT sync_id,row_version FROM purchase_activity WHERE order_sync_id=? AND deleted=0",
                        arrayOf(sid)).use { rows ->
                        while (rows.moveToNext()) {
                            val item = rows.getString(0); val rev = rows.getLong(1)
                            if (item.isBlank() || !evidence("purchase_activity", item, rev) || activities.isNotEmpty()) {
                                exact = false; break
                            }
                            activities += member(item, rev)
                        }
                    }
                    if (!exact || activities.size != 1) continue
                    val seal = JSONObject().put("order", member(sid, version))
                        .put("items", org.json.JSONArray(items)).put("activity", activities.single())
                    if (com.tianxian.fruit.sync.SharedPurchaseImportBridge.sealKey(seal) !in skip)
                        out += seal
                }
            }
            sql.setTransactionSuccessful()
            return out
        } finally { sql.endTransaction() }
    }

    fun getSyncableTableNames(): List<String> = syncableTables()

    fun getPendingSyncChangesExcludingTables(
        excludedTables: Set<String>,
        limit: Int = 200,
        allowedOperations: Set<Pair<String, String>>? = null
    ): List<SyncChangeRecord> {
        if (allowedOperations != null && allowedOperations.isEmpty()) return emptyList()
        val clauses = mutableListOf("q.uploaded=0", SyncQueueSql.LATEST_PENDING)
        val args = mutableListOf<String>()
        if (excludedTables.isNotEmpty()) {
            clauses += "q.table_name NOT IN(${excludedTables.joinToString(",") { "?" }})"
            args += excludedTables
        }
        if (allowedOperations != null) {
            clauses += allowedOperations.joinToString(" OR ", "(", ")") {
                "(q.table_name=? AND q.operation=?)"
            }
            allowedOperations.forEach { (table, operation) -> args += table; args += operation }
        }
        args += limit.coerceAtLeast(1).toString()
        return readableDatabase.rawQuery(
            "SELECT q.* FROM sync_change_log q WHERE ${clauses.joinToString(" AND ")} " +
                "ORDER BY ${SyncQueueSql.ORIGINAL_ORDER} LIMIT ?",
            args.toTypedArray()
        ).use { c -> buildList {
            while (c.moveToNext()) add(SyncChangeRecord(
                id = c.long("id"), tableName = c.str("table_name"),
                recordSyncId = c.str("record_sync_id"), operation = c.str("operation"),
                rowVersion = c.long("row_version"), deviceId = c.str("device_id"),
                changedAt = c.long("changed_at")
            ))
        } }
    }

    internal data class SyncUploadSnapshot(
        val change: SyncChangeRecord,
        val payload: JSONObject,
        val localChangeIds: List<Long>
    )

    /** Acknowledgement only; never recover a live row or infer a delete from a 409.
     * The caller has read the latest exact cloud DELETE from this ledger.
     * Recheck queue identity and complete payload inside one SQLite transaction. */
    internal fun confirmExactCloudBusinessDelete(expected: SyncUploadSnapshot,
        remoteSyncId: String, remoteVersion: Long, remoteOperation: String, remote: JSONObject): Boolean {
        val policy=com.tianxian.fruit.sync.ExactBusinessDeleteAckPolicy
        val change=expected.change
        if(change.tableName!="store_daily_record" || change.operation!="DELETE" ||
            expected.localChangeIds!=listOf(change.id) ||
            !policy.matches(change.recordSyncId,change.rowVersion,policy.fields(expected.payload),
                remoteSyncId,remoteVersion,remoteOperation,policy.fields(remote)))return false
        val sql=writableDatabase
        sql.beginTransaction()
        try {
            if(getSyncConflictCount()!=0 || getPendingSyncChanges(2)!=listOf(change))return false
            val fresh=getSyncPayload(change.tableName,change.recordSyncId)?:return false
            if(!policy.matches(change.recordSyncId,change.rowVersion,policy.fields(fresh),
                    remoteSyncId,remoteVersion,remoteOperation,policy.fields(remote)) ||
                !policy.samePayload(policy.fields(fresh),policy.fields(expected.payload)))return false
            setRemoteApply(sql,true)
            try {
                val updated=sql.update("store_daily_record",ContentValues().apply{put("sync_status",0)},
                    "sync_id=? AND row_version=? AND deleted=1",
                    arrayOf(change.recordSyncId,change.rowVersion.toString()))
                check(updated==1){"营业删除确认时本机记录已变化"}
                val count=sql.update("sync_change_log",ContentValues().apply{put("uploaded",1)},
                    "id=? AND uploaded=0 AND table_name=? AND record_sync_id=? AND operation='DELETE' AND row_version=?",
                    arrayOf(change.id.toString(),change.tableName,change.recordSyncId,change.rowVersion.toString()))
                check(count==1){"营业删除确认时本机队列已变化"}
            }finally{setRemoteApply(sql,false)}
            sql.setTransactionSuccessful()
            return true
        }finally{sql.endTransaction()}
    }

    internal fun getSyncUploadSnapshot(change: SyncChangeRecord): SyncUploadSnapshot? {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val payload = getSyncPayload(change.tableName, change.recordSyncId) ?: return null
            val version = payload.optLong("row_version", change.rowVersion)
            val ids = db.rawQuery(
                "SELECT id FROM sync_change_log WHERE table_name=? AND record_sync_id=? " +
                    "AND uploaded=0 AND row_version<=? ORDER BY id",
                arrayOf(change.tableName, change.recordSyncId, version.toString())
            ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }
            db.setTransactionSuccessful()
            return SyncUploadSnapshot(
                change.copy(
                    rowVersion = version,
                    operation = if (payload.optInt("deleted", 0) == 1) "DELETE" else "UPSERT",
                    changedAt = payload.optLong("updated_at", change.changedAt)
                ), payload, ids
            )
        } finally { db.endTransaction() }
    }

    /** Read the complete new temporary order in ONE SQLite transaction.
     * Including tombstones and previously acknowledged history is deliberate:
     * neither a partially sent legacy group nor an edited order may enter V92.
     * This is only a snapshot; no queue entries are acknowledged here.
     */
    internal fun standaloneAtomicPurchaseSnapshot(
        orderSyncId: String, username: String
    ): List<SyncUploadSnapshot>? {
        val policy = com.tianxian.fruit.sync.AtomicPurchaseV92Policy
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            if (getManualSyncConflictCount() != 0 ||
                getPendingSyncChangeCount(setOf("fruit","partner","store")) != 0) return null
            val order = getSyncPayload("purchase_order",orderSyncId) ?: return null
            val pk = policy.integer(order.opt("id"))?.takeIf { it > 0 } ?: return null
            if (sql.rawQuery("SELECT 1 FROM purchase_collaboration WHERE purchase_order_sync_id=? LIMIT 1",
                    arrayOf(orderSyncId)).use { it.moveToFirst() }) return null
            fun ids(query: String, arg: String): List<String> =
                sql.rawQuery(query,arrayOf(arg)).use { c ->
                    buildList { while (c.moveToNext()) add(c.getString(0)) }
                }
            val items = ids("SELECT sync_id FROM purchase_item WHERE order_id=? ORDER BY sync_id LIMIT 31",pk.toString())
            val activities = ids("SELECT sync_id FROM purchase_activity WHERE order_sync_id=? LIMIT 2",orderSyncId)
            if (items.size !in 1..policy.maxItems || activities.size != 1) return null
            val members = listOf("purchase_order" to orderSyncId) +
                items.map { "purchase_item" to it } + ("purchase_activity" to activities.single())
            val snapshots = members.map { (table,sid) ->
                val change = sql.rawQuery(
                    "SELECT * FROM sync_change_log WHERE table_name=? AND record_sync_id=? ORDER BY id LIMIT 2",
                    arrayOf(table,sid)
                ).use { c ->
                    if (!c.moveToFirst() || c.int("uploaded") != 0) return null
                    val row = SyncChangeRecord(c.long("id"),table,sid,c.str("operation"),
                        c.long("row_version"),c.str("device_id"),c.long("changed_at"))
                    if (c.moveToNext()) return null
                    row
                }
                if (change.deviceId != deviceId || change.rowVersion != 1L ||
                    change.operation != "UPSERT") return null
                val payload = getSyncPayload(table,sid) ?: return null
                if (payload.optString("modified_by") != deviceId) return null
                SyncUploadSnapshot(change,payload,listOf(change.id))
            }
            val rows = snapshots.map { s ->
                val c = s.change
                com.tianxian.fruit.sync.AtomicPurchaseV92Policy.Row(com.tianxian.fruit.sync.AtomicPurchaseV92Policy.Key(c.tableName,c.recordSyncId,c.rowVersion),c.operation,
                    s.payload.keys().asSequence().associateWith { s.payload.get(it) })
            }
            if (!policy.validGroup(rows,username)) return null
            sql.setTransactionSuccessful()
            return snapshots
        } finally { sql.endTransaction() }
    }

    internal fun atomicPurchaseParentSyncId(table: String, sid: String): String? {
        val row = getSyncPayload(table,sid) ?: return null
        return when (table) {
            "purchase_order" -> sid
            "purchase_activity" -> row.optString("order_sync_id").takeIf { it.isNotBlank() }
            "purchase_item" -> parentSyncId("purchase_order",row.optLong("order_id"))
            else -> null
        }
    }

    /** Only acknowledge original, exact local log IDs; later edits stay pending.
     * The check also prevents acknowledging unrelated IDs after a database replacement.
     */
    internal fun acknowledgeAtomicPurchaseV92(
        keys: List<com.tianxian.fruit.sync.AtomicPurchaseV92Policy.Key>, ids: List<Long>
    ) {
        require(keys.size in 3..32 && keys.size == ids.size && ids.toSet().size == ids.size)
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            for ((key,id) in keys.zip(ids)) {
                check(sql.rawQuery("SELECT 1 FROM sync_change_log WHERE id=? AND table_name=? AND record_sync_id=? AND row_version=? AND operation='UPSERT' AND device_id=?",
                    arrayOf(id.toString(),key.table,key.syncId,key.version.toString(),deviceId)).use { it.moveToFirst() }) {
                    "原子采购原始本机日志已变化，请核对；不确认其他记录"
                }
            }
            markSyncChangesUploaded(ids)
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
    }

    internal fun getDeleteBusinessKey(table: String, syncId: String, payload: JSONObject): String? {
        val local = getSyncPayload(table, syncId) ?: payload
        val parent = when (table) {
            "purchase_activity" -> local.optString("order_sync_id").takeIf { it.isNotBlank() }
            "purchase_collaboration" -> local.optString("plan_item_sync_id").takeIf { it.isNotBlank() }?.let {
                getSyncPayload("purchase_plan_item", it)?.let { row ->
                    parentSyncId("purchase_plan", row.optLong("plan_id"))
                }
            }
            "purchase_item" -> parentSyncId("purchase_order", local.optLong("order_id"))
            "purchase_plan_item" -> parentSyncId("purchase_plan", local.optLong("plan_id"))
            "profit_settlement_item" -> parentSyncId("profit_settlement_batch", local.optLong("batch_id"))
            else -> null
        }
        return SyncDeletePolicy.businessKey(table, syncId, parent)
    }

    private fun parentSyncId(table: String, id: Long): String? = readableDatabase.rawQuery(
        "SELECT sync_id FROM $table WHERE id=? LIMIT 1", arrayOf(id.toString())
    ).use { c -> if (c.moveToFirst()) c.getString(0) else null }

    fun markSyncChangesUploaded(
        ids: List<Long>
    ) {
        if (ids.isEmpty()) return

        val placeholders =
            ids.joinToString(",") {
                "?"
            }

        writableDatabase.execSQL(
            "UPDATE sync_change_log " +
                "SET uploaded=1 " +
                "WHERE id IN(" +
                placeholders +
                ")",
            ids.toTypedArray()
        )
    }

    /** Resolve business day from the actual local row/parent, including a
     * queued tombstone. Never infer from changed_at or a name. */
    internal data class PendingPlanMasterReference(val group: String, val date: String, val problem: String?,
        val fruitId: Long, val fruitSyncId: String, val fruitVersion: Long, val fruitName: String)

    /** Resolve only the original live, uncompleted plan item's identity.
     * This is read-only and never changes a master, queue row or cloud cursor.
     */
    internal fun pendingPlanMasterReference(table: String, sid: String): PendingPlanMasterReference? {
        val source = when (table) {
            "purchase_plan_item" -> "purchase_plan_item i JOIN purchase_plan p ON p.id=i.plan_id"
            "purchase_collaboration" -> "purchase_collaboration c JOIN purchase_plan_item i ON i.sync_id=c.plan_item_sync_id JOIN purchase_plan p ON p.id=i.plan_id"
            else -> return null
        }
        val predicate = if (table == "purchase_plan_item") "i.sync_id=?" else
            "c.sync_id=? AND c.deleted=0 AND COALESCE(c.purchase_order_sync_id,'')='' AND c.completed_at=0 AND c.actual_quantity=0 AND c.actual_amount=0"
        return readableDatabase.rawQuery(
            "SELECT i.sync_id,p.plan_date,i.fruit_name,f.id,f.enabled,f.deleted,f.sync_id,f.row_version,i.fruit_id FROM $source " +
                "LEFT JOIN fruit f ON f.id=i.fruit_id WHERE $predicate AND i.status=0 AND i.deleted=0 AND p.deleted=0 LIMIT 2",
            arrayOf(sid)
        ).use { c ->
            if (!c.moveToFirst()) null else {
                val name = c.getString(2)
                val issue = when {
                    c.isNull(3) -> "$name 商品资料不存在"
                    c.isNull(5) || c.getInt(5) != 0 -> "$name 已删除"
                    c.isNull(4) || c.getInt(4) != 1 -> "$name 已停用"
                    else -> null
                }
                val row = PendingPlanMasterReference(c.getString(0),c.getString(1),issue,
                    c.getLong(8),if (c.isNull(6)) "" else c.getString(6),c.getLong(7),name)
                if (c.moveToNext()) null else row
            }
        }
    }

    internal fun sharedIsolationDate(table: String, syncId: String): String? {
        val query = when (table) {
            "purchase_plan" -> "SELECT plan_date FROM purchase_plan WHERE sync_id=?"
            "purchase_plan_item" -> "SELECT p.plan_date FROM purchase_plan_item i JOIN purchase_plan p ON p.id=i.plan_id WHERE i.sync_id=?"
            "purchase_collaboration" -> "SELECT p.plan_date FROM purchase_collaboration c JOIN purchase_plan_item i ON i.sync_id=c.plan_item_sync_id JOIN purchase_plan p ON p.id=i.plan_id WHERE c.sync_id=?"
            "purchase_order" -> "SELECT date FROM purchase_order WHERE sync_id=?"
            "purchase_item" -> "SELECT o.date FROM purchase_item i JOIN purchase_order o ON o.id=i.order_id WHERE i.sync_id=?"
            "purchase_activity" -> "SELECT o.date FROM purchase_activity a JOIN purchase_order o ON o.sync_id=a.order_sync_id WHERE a.sync_id=?"
            else -> return null
        }
        return readableDatabase.rawQuery("$query LIMIT 2",arrayOf(syncId)).use { c ->
            if (!c.moveToFirst()) null else {
                val date = c.getString(0)
                if (c.moveToNext()) null else date
            }
        }
    }

    internal fun sharedPurchaseResetDate(collaborationSyncId: String): String? =
        readableDatabase.rawQuery(
            "SELECT pp.plan_date FROM purchase_collaboration pc " +
                "JOIN purchase_plan_item pi ON pi.sync_id=pc.plan_item_sync_id " +
                "JOIN purchase_plan pp ON pp.id=pi.plan_id " +
                "WHERE pc.sync_id=? LIMIT 2", arrayOf(collaborationSyncId)
        ).use { c ->
            if (!c.moveToFirst()) null else {
                val date = c.getString(0)
                if (c.moveToNext()) null else date
            }
        }

    fun getSyncPayload(
        tableName: String,
        syncId: String
    ): JSONObject? {
        if (
            tableName !in
                syncableTables()
        ) {
            return null
        }

        return readableDatabase
            .rawQuery(
                "SELECT * FROM $tableName " +
                    "WHERE sync_id=? LIMIT 1",
                arrayOf(syncId)
            )
            .use {
                c ->
                if (!c.moveToFirst()) {
                    null
                } else {
                    cursorRowAsJson(c)
                }
            }
    }

    fun getServerCursor(): Long =
        readableDatabase.rawQuery(
            """
            SELECT server_cursor
            FROM sync_cloud_state
            WHERE book_id=?
            LIMIT 1
            """.trimIndent(),
            arrayOf(ledgerId)
        ).use {
            c ->
            if (c.moveToFirst()) {
                c.long(
                    "server_cursor"
                )
            } else {
                0L
            }
        }

    fun setServerCursor(
        cursor: Long
    ) {
        writableDatabase.execSQL(
            """
            INSERT INTO sync_cloud_state(
                book_id,
                server_cursor,
                last_sync_at,
                last_error
            ) VALUES(?,?,0,'')
            ON CONFLICT(book_id)
            DO UPDATE SET
                server_cursor=excluded.server_cursor
            """.trimIndent(),
            arrayOf<Any?>(
                ledgerId,
                cursor
            )
        )
    }

    fun getCloudSyncLocalStatus():
        CloudSyncLocalStatus =
        readableDatabase.rawQuery(
            """
            SELECT
                server_cursor,
                last_sync_at,
                last_error
            FROM sync_cloud_state
            WHERE book_id=?
            LIMIT 1
            """.trimIndent(),
            arrayOf(ledgerId)
        ).use {
            c ->
            if (c.moveToFirst()) {
                CloudSyncLocalStatus(
                    serverCursor =
                        c.long(
                            "server_cursor"
                        ),
                    lastSyncAt =
                        c.long(
                            "last_sync_at"
                        ),
                    lastError =
                        c.str(
                            "last_error"
                        )
                )
            } else {
                CloudSyncLocalStatus(
                    serverCursor = 0L,
                    lastSyncAt = 0L,
                    lastError = ""
                )
            }
        }

    fun getLastCloudSyncAt(): Long =
        getCloudSyncLocalStatus()
            .lastSyncAt

    fun setLastCloudSync(
        time: Long,
        error: String
    ) {
        writableDatabase.execSQL(
            """
            INSERT INTO sync_cloud_state(
                book_id,
                server_cursor,
                last_sync_at,
                last_error
            ) VALUES(
                ?,
                COALESCE(
                    (
                        SELECT server_cursor
                        FROM sync_cloud_state
                        WHERE book_id=?
                    ),
                    0
                ),
                ?,
                ?
            )
            ON CONFLICT(book_id)
            DO UPDATE SET
                last_sync_at=excluded.last_sync_at,
                last_error=excluded.last_error
            """.trimIndent(),
            arrayOf<Any?>(
                ledgerId,
                ledgerId,
                time,
                error
            )
        )
    }

    fun saveSyncConflict(
        tableName: String,
        syncId: String,
        localVersion: Long,
        serverVersion: Long,
        serverDeleted: Boolean,
        serverPayload: JSONObject,
        manualRequired: Boolean = false
    ) {
        if (
            tableName !in
                syncableTables()
        ) {
            return
        }

        val localPayload =
            getSyncPayload(
                tableName,
                syncId
            )
                ?: JSONObject()

        writableDatabase.execSQL(
            """
            INSERT INTO sync_conflict(
                table_name,
                record_sync_id,
                local_version,
                server_version,
                server_deleted,
                manual_required,
                local_payload,
                server_payload,
                detected_at
            ) VALUES(?,?,?,?,?,?,?,?,?)
            ON CONFLICT(table_name,record_sync_id)
            DO UPDATE SET
                local_version=excluded.local_version,
                server_version=excluded.server_version,
                server_deleted=excluded.server_deleted,
                manual_required=excluded.manual_required,
                local_payload=excluded.local_payload,
                server_payload=excluded.server_payload,
                detected_at=excluded.detected_at
            """.trimIndent(),
            arrayOf<Any?>(
                tableName,
                syncId,
                localVersion,
                serverVersion,
                if (serverDeleted) 1 else 0,
                if (manualRequired) 1 else 0,
                localPayload.toString(),
                serverPayload.toString(),
                System.currentTimeMillis()
            )
        )
    }

    fun getSyncConflicts():
        List<SyncConflictRecord> =
        readableDatabase.rawQuery(
            """
            SELECT
                id,
                table_name,
                record_sync_id,
                local_version,
                server_version,
                server_deleted,
                manual_required,
                local_payload,
                server_payload,
                detected_at
            FROM sync_conflict
            ORDER BY detected_at
            """.trimIndent(),
            null
        ).use {
            c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        SyncConflictRecord(
                            id =
                                c.long("id"),
                            tableName =
                                c.str(
                                    "table_name"
                                ),
                            recordSyncId =
                                c.str(
                                    "record_sync_id"
                                ),
                            localVersion =
                                c.long(
                                    "local_version"
                                ),
                            serverVersion =
                                c.long(
                                    "server_version"
                                ),
                            serverDeleted =
                                c.int(
                                    "server_deleted"
                                ) == 1,
                            manualRequired =
                                c.int(
                                    "manual_required"
                                ) == 1,
                            localPayload =
                                c.str(
                                    "local_payload"
                                ),
                            serverPayload =
                                c.str(
                                    "server_payload"
                                ),
                            detectedAt =
                                c.long(
                                    "detected_at"
                                )
                        )
                    )
                }
            }
        }

    fun getSyncConflictCount(): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) AS c " +
                "FROM sync_conflict",
            null
        ).use {
            c ->
            if (c.moveToFirst()) {
                c.int("c")
            } else {
                0
            }
        }

    fun getManualSyncConflicts():
        List<SyncConflictRecord> =
        getSyncConflicts()
            .filter { it.manualRequired }

    fun getManualSyncConflictCount(): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) AS c " +
                "FROM sync_conflict " +
                "WHERE manual_required=1",
            null
        ).use { c ->
            if (c.moveToFirst()) {
                c.int("c")
            } else {
                0
            }
        }

    fun markServerDeleteConflictsManual() {
        val deletes = getSyncConflicts().filter { it.serverDeleted }
        val manual = SyncDeletePolicy.requiresConfirmation(deletes.map {
            getDeleteBusinessKey(it.tableName, it.recordSyncId, runCatching {
                JSONObject(it.serverPayload)
            }.getOrDefault(JSONObject()))
        })
        writableDatabase.execSQL(
            "UPDATE sync_conflict SET manual_required=CASE WHEN table_name IN ('fruit','store','partner') THEN 1 ELSE ? END WHERE server_deleted=1",
            arrayOf<Any>(if (manual) 1 else 0)
        )
    }

    fun clearSyncConflict(
        tableName: String,
        syncId: String
    ) {
        writableDatabase.delete(
            "sync_conflict",
            "table_name=? " +
                "AND record_sync_id=?",
            arrayOf(
                tableName,
                syncId
            )
        )
    }

    fun resolveConflictUseCloud(conflict: SyncConflictRecord) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val payload = runCatching { JSONObject(conflict.serverPayload) }.getOrDefault(JSONObject())
            val reviewedLocal = runCatching { JSONObject(conflict.localPayload) }.getOrDefault(JSONObject())
            val currentLocal = getSyncPayload(conflict.tableName, conflict.recordSyncId)
            if (currentLocal != null && (
                    currentLocal.optLong("row_version") != reviewedLocal.optLong("row_version") ||
                    currentLocal.optLong("updated_at") != reviewedLocal.optLong("updated_at")
                )) {
                // Refresh arbitration if an edit was made after this conflict snapshot.
                saveSyncConflict(conflict.tableName, conflict.recordSyncId,
                    currentLocal.optLong("row_version"), conflict.serverVersion,
                    conflict.serverDeleted, payload, conflict.manualRequired)
            } else {
                markRecordChangesUploaded(conflict.tableName, conflict.recordSyncId)
                applyRemoteRecord(
                    tableName = conflict.tableName, syncId = conflict.recordSyncId,
                    rowVersion = conflict.serverVersion,
                    operation = if (conflict.serverDeleted) "DELETE" else "UPSERT",
                    payload = payload, modifiedBy = "cloud-conflict", force = true
                )
                clearSyncConflict(conflict.tableName, conflict.recordSyncId)
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }

    internal fun completeLocalConflictResolution(
        conflict: SyncConflictRecord,
        acceptedVersion: Long,
        snapshot: SyncUploadSnapshot
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = getSyncPayload(conflict.tableName, conflict.recordSyncId)
            val currentVersion = current?.optLong("row_version", 0L) ?: 0L
            val editedDuringUpload = currentVersion != snapshot.change.rowVersion
            val nextVersion = if (editedDuringUpload) {
                maxOf(currentVersion, acceptedVersion) + 1
            } else acceptedVersion
            setRemoteApply(db, true)
            db.update(conflict.tableName, ContentValues().apply {
                put("row_version", nextVersion)
                put("modified_by", deviceId)
                put("sync_status", if (editedDuringUpload) 1 else 0)
            }, "sync_id=?", arrayOf(conflict.recordSyncId))
            // Acknowledge only the immutable snapshot sent to the server.
            snapshot.localChangeIds.forEach { id ->
                db.execSQL("UPDATE sync_change_log SET uploaded=1 WHERE id=?", arrayOf(id))
            }
            if (editedDuringUpload) {
                db.execSQL(
                    "UPDATE sync_change_log SET row_version=? WHERE table_name=? AND record_sync_id=? AND uploaded=0",
                    arrayOf<Any?>(nextVersion, conflict.tableName, conflict.recordSyncId)
                )
            }
            db.delete("sync_conflict", "table_name=? AND record_sync_id=?",
                arrayOf(conflict.tableName, conflict.recordSyncId))
            setRemoteApply(db, false)
            db.setTransactionSuccessful()
        } finally {
            runCatching { setRemoteApply(db, false) }
            db.endTransaction()
        }
    }

    // V94 receipt acknowledges only the selected fruit, never the pull cursor.
    // Preserve any local business edits made before/during the request by rebasing
    // them onto the acknowledged server version instead of overwriting local data.
    internal fun completeFruitRestore(
        conflict: SyncConflictRecord,
        acceptedVersion: Long,
        serverPayload: JSONObject,
        snapshot: SyncUploadSnapshot
    ) {
        require(conflict.tableName == "fruit" && acceptedVersion == conflict.serverVersion + 1)
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = getSyncPayload("fruit", conflict.recordSyncId)
                ?: error("商品已不存在，恢复回执需重新核对")
            check(MasterRecordIdentity.exactWireId(current.opt("id")) ==
                MasterRecordIdentity.exactWireId(serverPayload.opt("id"))) { "商品恢复回执身份不一致" }
            val metadata = setOf("row_version", "updated_at", "modified_by", "sync_status")
            val localKeys = current.keys().asSequence().toSet() - metadata
            val serverKeys = serverPayload.keys().asSequence().toSet() - metadata
            val changed = (localKeys + serverKeys).any {
                current.opt(it)?.toString() != serverPayload.opt(it)?.toString()
            } || current.optLong("row_version") != snapshot.change.rowVersion
            val nextVersion = if (changed) acceptedVersion + 1 else acceptedVersion
            val now = maxOf(System.currentTimeMillis(), serverPayload.optLong("updated_at"))
            setRemoteApply(db, true)
            check(db.update("fruit", ContentValues().apply {
                put("row_version", nextVersion)
                put("modified_by", if (changed) deviceId else serverPayload.optString("modified_by"))
                put("updated_at", if (changed) now else serverPayload.optLong("updated_at"))
                put("sync_status", if (changed) 2 else 0)
            }, "sync_id=?", arrayOf(conflict.recordSyncId)) == 1)
            snapshot.localChangeIds.forEach { id ->
                db.execSQL("UPDATE sync_change_log SET uploaded=1 WHERE id=?", arrayOf(id))
            }
            if (changed) {
                val operation = if (current.optInt("deleted") == 1) "DELETE" else "UPSERT"
                db.execSQL("UPDATE sync_change_log SET row_version=?,operation=? WHERE table_name='fruit' AND record_sync_id=? AND uploaded=0",
                    arrayOf<Any>(nextVersion,operation,conflict.recordSyncId))
                db.execSQL("INSERT INTO sync_change_log(table_name,record_sync_id,operation,row_version,device_id,changed_at,uploaded) VALUES('fruit',?,?,?,?,?,0)",
                    arrayOf<Any>(conflict.recordSyncId,operation,nextVersion,deviceId,now))
            }
            db.delete("sync_conflict", "table_name='fruit' AND record_sync_id=?", arrayOf(conflict.recordSyncId))
            setRemoteApply(db, false)
            db.setTransactionSuccessful()
        } finally {
            runCatching { setRemoteApply(db, false) }
            db.endTransaction()
        }
    }

    private fun markRecordChangesUploaded(
        tableName: String,
        syncId: String
    ) {
        writableDatabase.execSQL(
            """
            UPDATE sync_change_log
            SET uploaded=1
            WHERE table_name=?
              AND record_sync_id=?
            """.trimIndent(),
            arrayOf<Any?>(
                tableName,
                syncId
            )
        )
    }

    fun applyRemoteSyncEvent(
        tableName: String,
        syncId: String,
        rowVersion: Long,
        operation: String,
        payload: JSONObject,
        modifiedBy: String
    ) {
        applyRemoteRecord(
            tableName =
                tableName,
            syncId =
                syncId,
            rowVersion =
                rowVersion,
            operation =
                operation,
            payload =
                payload,
            modifiedBy =
                modifiedBy,
            force = false,
            allowStoreDailyRecovery = false
        )
    }

    fun applyRemoteStoreDailyBackfillEvent(
        syncId: String,
        rowVersion: Long,
        operation: String,
        payload: JSONObject,
        modifiedBy: String
    ) {
        val db = readableDatabase
        val pendingSameSync =
            db.rawQuery(
                "SELECT 1 FROM sync_change_log " +
                    "WHERE table_name='store_daily_record' " +
                    "AND record_sync_id=? AND uploaded=0 LIMIT 1",
                arrayOf(syncId)
            ).use {
                it.moveToFirst()
            }

        if (pendingSameSync) {
            return
        }

        val sameSyncDeleted =
            db.rawQuery(
                "SELECT deleted FROM store_daily_record " +
                    "WHERE sync_id=? LIMIT 1",
                arrayOf(syncId)
            ).use {
                c ->
                if (c.moveToFirst()) {
                    c.int("deleted") == 1
                } else {
                    false
                }
            }

        applyRemoteRecord(
            tableName =
                "store_daily_record",
            syncId =
                syncId,
            rowVersion =
                rowVersion,
            operation =
                operation,
            payload =
                payload,
            modifiedBy =
                modifiedBy,
            force =
                sameSyncDeleted ||
                    operation ==
                        "DELETE",
            allowStoreDailyRecovery =
                true
        )
    }

    private fun applyRemoteRecord(
        tableName: String,
        syncId: String,
        rowVersion: Long,
        operation: String,
        payload: JSONObject,
        modifiedBy: String,
        force: Boolean,
        allowStoreDailyRecovery: Boolean = false
    ) {
        if (
            tableName !in
                syncableTables()
        ) {
            return
        }

        val db =
            writableDatabase

        val existingState =
            db.rawQuery(
                "SELECT id,row_version FROM $tableName " +
                    "WHERE sync_id=? LIMIT 1",
                arrayOf(syncId)
            ).use {
                c ->
                if (c.moveToFirst()) {
                    c.long("id") to
                        c.long("row_version")
                } else {
                    null
                }
            }

        // Even a replay of an equal/older version must not silently hide a
        // different numeric identity in the local master tables.
        if (tableName in MasterRecordIdentity.tables &&
            (operation != "DELETE" || payload.length() > 0 || existingState != null)
        ) {
            requireRemoteMasterIdentity(db, tableName, syncId, existingState?.first, operation, payload)
        }

        if (
            !force &&
            existingState != null &&
            existingState.second >=
                rowVersion
        ) {
            return
        }

        db.beginTransaction()

        try {
            // A local registration may arrive after sync preflight. Do not
            // replace a protected finance row while its local queue is dirty.
            if (tableName in V64FinanceCorrection.tables && isV64FinanceProtected(payload.optString("date"))) {
                val pending = db.rawQuery(
                    "SELECT 1 FROM sync_change_log WHERE uploaded=0 AND table_name=? AND record_sync_id=? LIMIT 1",
                    arrayOf(tableName, syncId)
                ).use { it.moveToFirst() }
                check(!pending) { V64FinanceCorrection.blocked }
            }
            setRemoteApply(
                db,
                true
            )

            var existingId =
                existingState?.first

            val values =
                jsonToContentValues(
                    payload,
                    tableColumns(
                        db,
                        tableName
                    ),
                    tableName
                ).apply {
                    remove("sync_status")
                    put(
                        "sync_id",
                        syncId
                    )
                    put(
                        "row_version",
                        rowVersion
                    )
                    put(
                        "modified_by",
                        modifiedBy
                    )
                    put(
                        "sync_status",
                        0
                    )

                    if (
                        operation ==
                        "DELETE"
                    ) {
                        put(
                            "deleted",
                            1
                        )
                    } else if (
                        allowStoreDailyRecovery &&
                        tableName ==
                            "store_daily_record"
                    ) {
                        put(
                            "deleted",
                            0
                        )
                    }
                }

            val remoteNumericId =
                values.getAsLong("id") ?: 0L
            val recordDate =
                values.getAsString("date") ?: ""

            // Revalidate within the write transaction. Never remap master
            // identity or its dependent foreign keys on either platform.
            if (tableName in MasterRecordIdentity.tables &&
                (operation != "DELETE" || payload.length() > 0 || existingId != null)
            ) {
                val identity = requireRemoteMasterIdentity(db, tableName, syncId, existingId, operation, payload)
                values.put("id", identity)
            }

            if (tableName == "store_daily_record") {
                val stableStoreSyncId =
                    values.getAsString("store_sync_id")
                        ?.trim()
                        .orEmpty()
                val remoteStoreId = values.getAsLong("store_id") ?: 0L
                val storeName =
                    values.getAsString("store_name")
                        ?.trim()
                        .orEmpty()

                resolveLocalWeatherStoreId(
                    db = db,
                    storeSyncId = stableStoreSyncId,
                    remoteStoreId = remoteStoreId,
                    storeName = storeName
                )?.let { localStoreId ->
                    values.put("store_id", localStoreId)
                    if (stableStoreSyncId.isBlank()) {
                        values.put("store_sync_id", getStoreSyncId(localStoreId))
                    }
                }

                // V1.4.7.50: older builds generated a random sync_id for each
                // device. Two devices could therefore create different cloud
                // identities for the same logical business row (same date +
                // same store), even though SQLite correctly keeps that pair
                // unique. Merge that remote alias into the existing logical
                // row instead of attempting another INSERT.
                if (existingId == null) {
                    val localStoreId =
                        values.getAsLong("store_id") ?: 0L
                    val logicalState =
                        if (
                            recordDate.isNotBlank() &&
                            localStoreId > 0L
                        ) {
                            db.rawQuery(
                                "SELECT id,sync_id,updated_at,deleted " +
                                    "FROM store_daily_record " +
                                    "WHERE date=? AND store_id=? LIMIT 1",
                                arrayOf(
                                    recordDate,
                                    localStoreId.toString()
                                )
                            ).use { c ->
                                if (c.moveToFirst()) {
                                    listOf(
                                        c.long("id"),
                                        c.str("sync_id"),
                                        c.long("updated_at"),
                                        c.int("deleted")
                                    )
                                } else {
                                    null
                                }
                            }
                        } else {
                            null
                        }

                    if (logicalState != null) {
                        val logicalId =
                            logicalState[0] as Long
                        val logicalSyncId =
                            logicalState[1] as String
                        val localUpdatedAt =
                            logicalState[2] as Long
                        val logicalDeleted =
                            logicalState[3] as Int == 1

                        if (logicalSyncId != syncId) {
                            // A tombstone for only one historical alias must
                            // not delete the surviving logical business row.
                            if (operation == "DELETE") {
                                return
                            }

                            val remoteUpdatedAt =
                                values.getAsLong("updated_at") ?: 0L

                            // Never overwrite an actually pending local edit
                            // with an unrelated legacy alias. sync_status is a
                            // legacy dirty marker and is not cleared for every
                            // accepted upload, so the authoritative check is the
                            // pending change log itself.
                            val hasPendingLocalChange =
                                db.rawQuery(
                                    "SELECT 1 FROM sync_change_log " +
                                        "WHERE table_name='store_daily_record' " +
                                        "AND record_sync_id=? AND uploaded=0 LIMIT 1",
                                    arrayOf(logicalSyncId)
                                ).use { it.moveToFirst() }

                            // When both aliases are already synced, updated_at is
                            // the only comparable ordering signal: row_version is
                            // scoped to each sync_id and must not be compared.
                            if (
                                hasPendingLocalChange ||
                                (
                                    remoteUpdatedAt > 0L &&
                                    localUpdatedAt > remoteUpdatedAt &&
                                    !(
                                        allowStoreDailyRecovery &&
                                            logicalDeleted
                                        )
                                )
                            ) {
                                return
                            }

                            existingId = logicalId

                            // Keep this device's surviving cloud identity and
                            // its version metadata. Only merge business fields
                            // from the legacy alias payload.
                            values.remove("sync_id")
                            values.remove("row_version")
                            values.remove("modified_by")
                            values.remove("sync_status")
                        }
                    }
                }
            }

            if (tableName == "business_weather_history") {
                val stableStoreSyncId = values.getAsString("store_sync_id")?.trim().orEmpty()
                val remoteStoreId = values.getAsLong("store_id") ?: 0L
                val storeName = values.getAsString("store_name")?.trim().orEmpty()
                resolveLocalWeatherStoreId(db, stableStoreSyncId, remoteStoreId, storeName)?.let {
                    values.put("store_id", it)
                }
                if (existingId == null) {
                    val localStoreId = values.getAsLong("store_id") ?: 0L
                    if (recordDate.isNotBlank() && stableStoreSyncId.isNotBlank()) {
                        existingId = db.rawQuery(
                            "SELECT id FROM business_weather_history WHERE date=? AND store_sync_id=? LIMIT 1",
                            arrayOf(recordDate, stableStoreSyncId)
                        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
                    } else if (recordDate.isNotBlank() && localStoreId > 0) {
                        existingId = db.rawQuery(
                            "SELECT id FROM business_weather_history WHERE date=? AND store_id=? LIMIT 1",
                            arrayOf(recordDate, localStoreId.toString())
                        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
                    }
                }
            }

            if (tableName == "daily_business_score") {
                val stableStoreSyncId = values.getAsString("store_sync_id")?.trim().orEmpty()
                val remoteStoreId = values.getAsLong("store_id") ?: 0L
                val storeName = values.getAsString("store_name")?.trim().orEmpty()
                resolveLocalWeatherStoreId(db, stableStoreSyncId, remoteStoreId, storeName)?.let {
                    values.put("store_id", it)
                }
                if (existingId == null) {
                    val localStoreId = values.getAsLong("store_id") ?: 0L
                    if (recordDate.isNotBlank() && stableStoreSyncId.isNotBlank()) {
                        existingId = db.rawQuery(
                            "SELECT id FROM daily_business_score WHERE date=? AND store_sync_id=? LIMIT 1",
                            arrayOf(recordDate, stableStoreSyncId)
                        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
                    } else if (recordDate.isNotBlank() && localStoreId > 0) {
                        existingId = db.rawQuery(
                            "SELECT id FROM daily_business_score WHERE date=? AND store_id=? LIMIT 1",
                            arrayOf(recordDate, localStoreId.toString())
                        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
                    }
                }
            }

            if (tableName == "weather_snapshot") {
                val stableStoreSyncId =
                    values.getAsString("store_sync_id")
                        ?.trim()
                        .orEmpty()
                val remoteStoreId =
                    values.getAsLong("store_id") ?: 0L
                val storeName =
                    values.getAsString("store_name")
                        ?.trim()
                        .orEmpty()

                resolveLocalWeatherStoreId(
                    db = db,
                    storeSyncId = stableStoreSyncId,
                    remoteStoreId = remoteStoreId,
                    storeName = storeName
                )?.let { localStoreId ->
                    values.put("store_id", localStoreId)
                }

                if (existingId == null) {
                    val localStoreId = values.getAsLong("store_id") ?: 0L
                    val snapshotType = values.getAsString("snapshot_type")?.trim().orEmpty()
                    val logicalState = if (recordDate.isNotBlank() && localStoreId > 0 && snapshotType.isNotBlank()) {
                        db.rawQuery(
                            "SELECT id,row_version FROM weather_snapshot WHERE date=? AND store_id=? AND snapshot_type=? LIMIT 1",
                            arrayOf(recordDate, localStoreId.toString(), snapshotType)
                        ).use { c ->
                            if (c.moveToFirst()) c.long("id") to c.long("row_version") else null
                        }
                    } else {
                        null
                    }
                    if (logicalState != null) {
                        if (!force && logicalState.second >= rowVersion) {
                            return
                        }
                        existingId = logicalState.first
                    }
                }
            }

            // purchase_item.order_id is also a device-local numeric parent
            // reference. A cloud purchase_order may keep a different local id
            // on this device when the same sync_id already existed here. Always
            // translate the remote order_id through the parent map before the
            // child row is written, otherwise the item can become orphaned and
            // disappear from inventory/purchase queries that JOIN its order.
            if (tableName == "purchase_item") {
                val remoteOrderId =
                    values.getAsLong("order_id") ?: 0L

                resolveRemotePurchaseOrderId(
                    db = db,
                    remoteId = remoteOrderId,
                    modifiedBy = modifiedBy
                )?.let { localOrderId ->
                    values.put("order_id", localOrderId)
                }
            }

            // daily_cash_settlement is a parent table whose local numeric id is
            // referenced by settlement_partner / settlement_transfer. The cloud
            // identity is sync_id, so the parent itself must use a local id when
            // a legacy numeric id collides. Child payloads are remapped back to
            // that local parent id before being written.
            if (
                tableName == "settlement_partner" ||
                tableName == "settlement_transfer"
            ) {
                val remoteSettlementId =
                    values.getAsLong("settlement_id") ?: 0L

                resolveRemoteCashSettlementId(
                    db = db,
                    remoteId = remoteSettlementId,
                    recordDate = recordDate,
                    modifiedBy = modifiedBy
                )?.let { localSettlementId ->
                    values.put(
                        "settlement_id",
                        localSettlementId
                    )
                }
            }

            if (existingId != null) {
                values.remove("id")

                db.update(
                    tableName,
                    values,
                    "id=?",
                    arrayOf(
                        existingId.toString()
                    )
                )

                if (tableName == "daily_cash_settlement" || tableName == "purchase_order") {
                    rememberRemoteLocalId(
                        db = db,
                        parentTable = tableName,
                        remoteId = remoteNumericId,
                        recordDate = recordDate,
                        modifiedBy = modifiedBy,
                        parentSyncId = syncId,
                        localId = existingId
                    )
                }
            } else if (
                operation != "DELETE" ||
                payload.length() > 0
            ) {
                // These ids are device-local SQLite primary keys. Cloud identity
                // is sync_id, so importing legacy numeric ids can collide across
                // devices. For settlement child rows, settlement_id is remapped
                // above so their parent/child relationship remains intact.
                if (
                    tableName == "purchase_order" ||
                    tableName == "purchase_item" ||
                    tableName == "store_daily_record" ||
                    tableName == "profit_distribution" ||
                    tableName == "daily_cash_settlement" ||
                    tableName == "settlement_partner" ||
                    tableName == "settlement_transfer" ||
                    tableName == "inventory_snapshot" ||
                    tableName == "product_cost_reference" ||
                    tableName == "daily_retail_price" ||
                    tableName == "business_weather_history" ||
                    tableName == "daily_business_score" ||
                    tableName == "fruit_season_catalog" ||
                    tableName == "fruit_alias" ||
                    tableName == "fruit_season_region" ||
                    tableName == "fruit_profile" ||
                    tableName == "weather_snapshot"
                ) {
                    values.remove("id")
                }

                val inserted =
                    db.insertWithOnConflict(
                        tableName,
                        null,
                        values,
                        SQLiteDatabase
                            .CONFLICT_ABORT
                    )

                if (inserted < 0) {
                    throw IllegalStateException(
                        "云端记录写入失败：$tableName / $syncId"
                    )
                }

                if (tableName == "daily_cash_settlement" || tableName == "purchase_order") {
                    rememberRemoteLocalId(
                        db = db,
                        parentTable = tableName,
                        remoteId = remoteNumericId,
                        recordDate = recordDate,
                        modifiedBy = modifiedBy,
                        parentSyncId = syncId,
                        localId = inserted
                    )
                }
            }

            setRemoteApply(
                db,
                false
            )

            db.setTransactionSuccessful()
        } finally {
            runCatching {
                setRemoteApply(
                    db,
                    false
                )
            }
            db.endTransaction()
        }
    }

    private fun requireRemoteMasterIdentity(
        db: SQLiteDatabase, table: String, syncId: String, existingId: Long?,
        operation: String, payload: JSONObject
    ): Long {
        require(table in MasterRecordIdentity.tables)
        val current = db.rawQuery(
            "SELECT id FROM $table WHERE sync_id=? LIMIT 1", arrayOf(syncId)
        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
        val id = if (operation == "DELETE" && !payload.has("id")) current
                 else MasterRecordIdentity.exactWireId(payload.opt("id"))
        val occupied = id != null && db.rawQuery(
            "SELECT 1 FROM $table WHERE id=? AND sync_id<>? LIMIT 1",
            arrayOf(id.toString(), syncId)
        ).use { it.moveToFirst() }
        check(id != null && current == existingId &&
            MasterRecordIdentity.remoteIdentityValid(id, current, occupied)) {
            "云端基础资料编号冲突：$table / $syncId；保留原记录，请核对"
        }
        return id
    }

    private fun resolveLocalWeatherStoreId(
        db: SQLiteDatabase,
        storeSyncId: String,
        remoteStoreId: Long,
        storeName: String
    ): Long? {
        if (storeSyncId.isNotBlank()) {
            val bySync = db.rawQuery(
                "SELECT id FROM store WHERE sync_id=? LIMIT 1",
                arrayOf(storeSyncId)
            ).use { c -> if (c.moveToFirst()) c.long("id") else null }
            if (bySync != null) return bySync
        }

        if (storeName.isNotBlank()) {
            val byName =
                db.rawQuery(
                    "SELECT id FROM store " +
                        "WHERE name=? AND deleted=0 " +
                        "ORDER BY enabled DESC,id LIMIT 1",
                    arrayOf(storeName)
                ).use {
                    c ->
                    if (c.moveToFirst()) {
                        c.long("id")
                    } else {
                        null
                    }
                }
            if (byName != null) return byName
        }

        if (remoteStoreId > 0) {
            return db.rawQuery(
                "SELECT id,name FROM store WHERE id=? LIMIT 1",
                arrayOf(remoteStoreId.toString())
            ).use {
                c ->
                if (!c.moveToFirst()) {
                    null
                } else {
                    val localName =
                        c.str("name")
                    c.long("id")
                        .takeIf {
                            storeName.isBlank() ||
                                localName ==
                                    storeName
                        }
                }
            }
        }

        return null
    }

    fun hasActiveStoreDailyForRemotePayload(
        syncId: String,
        payload: JSONObject
    ): Boolean {
        val db = readableDatabase
        val date =
            payload.optString(
                "date",
                ""
            )
                .trim()
        if (date.isBlank()) {
            return false
        }

        val storeSyncId =
            payload.optString(
                "store_sync_id",
                ""
            )
                .trim()
        val remoteStoreId =
            payload.optLong(
                "store_id",
                0L
            )
        val storeName =
            payload.optString(
                "store_name",
                ""
            )
                .trim()

        val localStoreId =
            resolveLocalWeatherStoreId(
                db = db,
                storeSyncId =
                    storeSyncId,
                remoteStoreId =
                    remoteStoreId,
                storeName =
                    storeName
            )

        if (localStoreId != null) {
            return db.rawQuery(
                """
                SELECT 1
                FROM store_daily_record
                WHERE date=?
                  AND store_id=?
                  AND deleted=0
                LIMIT 1
                """.trimIndent(),
                arrayOf(
                    date,
                    localStoreId.toString()
                )
            ).use {
                it.moveToFirst()
            }
        }

        if (syncId.isNotBlank()) {
            val bySync =
                db.rawQuery(
                    """
                    SELECT 1
                    FROM store_daily_record
                    WHERE sync_id=?
                      AND deleted=0
                    LIMIT 1
                    """.trimIndent(),
                    arrayOf(syncId)
                ).use {
                    it.moveToFirst()
                }
            if (bySync) {
                return true
            }
        }

        if (storeName.isNotBlank()) {
            return db.rawQuery(
                """
                SELECT 1
                FROM store_daily_record
                WHERE date=?
                  AND store_name=?
                  AND deleted=0
                LIMIT 1
                """.trimIndent(),
                arrayOf(
                    date,
                    storeName
                )
            ).use {
                it.moveToFirst()
            }
        }

        return false
    }

    fun prepareCloudIdRanges() {
        val prefix =
            deviceIdRangePrefix()

        val base =
            (prefix + 1L) *
                1_000_000_000L

        val db =
            writableDatabase

        syncableTables().filter { tableExists(db, it) }.forEach {
            table ->
            val currentSeq =
                db.rawQuery(
                    "SELECT seq FROM sqlite_sequence " +
                        "WHERE name=? LIMIT 1",
                    arrayOf(table)
                ).use {
                    c ->
                    if (c.moveToFirst()) {
                        c.getLong(0)
                    } else {
                        0L
                    }
                }

            val maxId =
                db.rawQuery(
                    "SELECT COALESCE(MAX(id),0) " +
                        "FROM $table",
                    null
                ).use {
                    c ->
                    if (c.moveToFirst()) {
                        c.getLong(0)
                    } else {
                        0L
                    }
                }

            val target =
                maxOf(
                    currentSeq,
                    maxId,
                    base
                )

            val changed =
                db.update(
                    "sqlite_sequence",
                    ContentValues().apply {
                        put(
                            "seq",
                            target
                        )
                    },
                    "name=?",
                    arrayOf(table)
                )

            if (changed == 0) {
                db.insert(
                    "sqlite_sequence",
                    null,
                    ContentValues().apply {
                        put(
                            "name",
                            table
                        )
                        put(
                            "seq",
                            target
                        )
                    }
                )
            }
        }
    }

    private fun deviceIdRangePrefix():
        Long {
        val digest =
            java.security.MessageDigest
                .getInstance("SHA-256")
                .digest(
                    deviceId.toByteArray(
                        Charsets.UTF_8
                    )
                )

        var value = 0L

        for (i in 0 until 8) {
            value =
                (value shl 8) or
                    (
                        digest[i]
                            .toLong() and
                            0xffL
                        )
        }

        return (
            value and
                Long.MAX_VALUE
            ) %
            100_000_000L
    }

    private fun setRemoteApply(
        db: SQLiteDatabase,
        enabled: Boolean
    ) {
        db.execSQL(
            """
            UPDATE sync_context
            SET remote_apply=?,
                updated_at=?
            WHERE id=1
            """.trimIndent(),
            arrayOf<Any?>(
                if (enabled) 1 else 0,
                System.currentTimeMillis()
            )
        )
    }

    private fun cursorRowAsJson(
        c: Cursor
    ): JSONObject {
        val obj =
            JSONObject()

        for (
            i in 0 until
                c.columnCount
        ) {
            val name =
                c.getColumnName(i)

            if (
                name ==
                "sync_status"
            ) {
                continue
            }

            when (
                c.getType(i)
            ) {
                Cursor.FIELD_TYPE_INTEGER ->
                    obj.put(
                        name,
                        c.getLong(i)
                    )

                Cursor.FIELD_TYPE_FLOAT ->
                    obj.put(
                        name,
                        c.getDouble(i)
                    )

                Cursor.FIELD_TYPE_STRING ->
                    obj.put(
                        name,
                        c.getString(i)
                    )

                Cursor.FIELD_TYPE_NULL ->
                    obj.put(
                        name,
                        JSONObject.NULL
                    )

                else ->
                    obj.put(
                        name,
                        c.getString(i)
                    )
            }
        }

        return obj
    }

    private fun jsonToContentValues(
        obj: JSONObject,
        allowedColumns: Set<String>? = null,
        tableName: String = ""
    ): ContentValues {
        val values =
            ContentValues()

        val keys =
            obj.keys()

        while (keys.hasNext()) {
            val key =
                keys.next()

            if (
                allowedColumns != null &&
                key !in allowedColumns
            ) {
                Log.w(
                    "TianXianSync",
                    "忽略未知云端字段 " +
                        "$tableName.$key"
                )
                continue
            }

            val value =
                obj.opt(key)

            when (value) {
                null,
                JSONObject.NULL ->
                    values.putNull(key)

                is Int ->
                    values.put(
                        key,
                        value
                    )

                is Long ->
                    values.put(
                        key,
                        value
                    )

                is Double ->
                    values.put(
                        key,
                        value
                    )

                is Float ->
                    values.put(
                        key,
                        value
                    )

                is Boolean ->
                    values.put(
                        key,
                        if (value) 1 else 0
                    )

                else ->
                    values.put(
                        key,
                        value.toString()
                    )
            }
        }

        return values
    }

    fun updateLedgerMetaName(
        name: String
    ) {
        val clean = name.trim()
        if (clean.isBlank()) return

        writableDatabase.execSQL(
            """
            UPDATE book_meta
            SET book_name=?,
                updated_at=?
            WHERE book_id=?
            """.trimIndent(),
            arrayOf<Any?>(
                clean,
                System.currentTimeMillis(),
                ledgerId
            )
        )

        writableDatabase.execSQL(
            """
            UPDATE sync_context
            SET book_name=?,
                updated_at=?
            WHERE id=1
            """.trimIndent(),
            arrayOf<Any?>(
                clean,
                System.currentTimeMillis()
            )
        )
    }

    private fun totalProductSyncId(): String =
        UUID.nameUUIDFromBytes(
            "tianxian-system-total:$ledgerId".toByteArray(Charsets.UTF_8)
        ).toString()

    private fun ensureTotalProduct(db: SQLiteDatabase) {
        val existing =
            db.rawQuery(
                "SELECT id,enabled FROM fruit WHERE name=? AND deleted=0 LIMIT 1",
                arrayOf("总价")
            ).use { c ->
                if (c.moveToFirst()) {
                    c.long("id") to c.int("enabled")
                } else {
                    null
                }
            }

        if (existing == null) {
            db.insertWithOnConflict(
                "fruit",
                null,
                baseSyncValues().apply {
                    put("sync_id", totalProductSyncId())
                    put("name", "总价")
                    put("default_unit", "件")
                    put("enabled", 1)
                    put("sort_order", -1L)
                },
                SQLiteDatabase.CONFLICT_IGNORE
            )
        } else if (existing.second != 1) {
            db.update(
                "fruit",
                ContentValues().apply {
                    put("enabled", 1)
                    put("sync_status", 2)
                    put("updated_at", System.currentTimeMillis())
                },
                "id=? AND deleted=0",
                arrayOf(existing.first.toString())
            )
        }
    }

    private fun seedFruits(db: SQLiteDatabase) {
        // 新账本只预置“总价”，具体商品由用户按实际经营自行添加。
        // 这里只影响新建数据库，不迁移、不删除已有账本中的商品。
        listOf(
            "总价"
        ).forEachIndexed {
            index,
            name ->
            val values = baseSyncValues().apply {
                if (name == "总价") {
                    put("sync_id", totalProductSyncId())
                }
                put("name", name)
                put("default_unit", "件")
                put("enabled", 1)
                put(
                    "sort_order",
                    index.toLong()
                )
            }
            db.insertWithOnConflict(
                "fruit",
                null,
                values,
                SQLiteDatabase.CONFLICT_IGNORE
            )
        }
    }

    private fun seedPartners(db: SQLiteDatabase) {
        val count = db.rawQuery("SELECT COUNT(*) AS c FROM partner WHERE deleted=0", null).use { c -> if (c.moveToFirst()) c.int("c") else 0 }
        if (count == 0) {
            listOf("合伙人1", "合伙人2", "合伙人3", "合伙人4").forEach { name ->
                db.insert("partner", null, baseSyncValues().apply {
                    put("name", name)
                    put("enabled", 1)
                    put("deleted", 0)
                })
            }
        }
    }

    /** New procurement can only use a live, enabled, exact local master.
     * Historical snapshots retain their original product ID and display name.
     */
    internal fun activePurchaseFruit(db: SQLiteDatabase, fruit: FruitOption): Boolean =
        db.rawQuery("SELECT 1 FROM fruit WHERE id=? AND name=? AND enabled=1 AND deleted=0 LIMIT 1",
            arrayOf(fruit.id.toString(),fruit.name)).use { it.moveToFirst() }

    fun purchaseFruitProblem(fruitId: Long): String? =
        readableDatabase.rawQuery("SELECT name,enabled,deleted FROM fruit WHERE id=? LIMIT 1",
            arrayOf(fruitId.toString())).use { c ->
            if (!c.moveToFirst()) "商品不存在，请重新选择"
            else when {
                c.int("deleted") != 0 -> "${c.str("name")} 已删除，请更换商品或取消待采购"
                c.int("enabled") != 1 -> "${c.str("name")} 已停用，请更换商品或取消待采购"
                else -> null
            }
        }

    fun getFruits(): List<FruitOption> = readableDatabase.rawQuery(
        "SELECT id,name,default_unit FROM fruit " +
            "WHERE enabled=1 AND deleted=0 " +
            "ORDER BY sort_order ASC,id ASC",
        null
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    FruitOption(
                        c.long("id"),
                        c.str("name"),
                        c.str("default_unit")
                    )
                )
            }
        }
    }

    data class FruitAddMatch(
        val id: Long,
        val name: String,
        val defaultUnit: String,
        val enabled: Int,
        val deleted: Int,
        val syncId: String,
        val rowVersion: Long
    )

    private fun fruitAddMatch(db: SQLiteDatabase, name: String): FruitAddMatch? =
        db.rawQuery(
            "SELECT id,name,default_unit,enabled,deleted,sync_id,row_version FROM fruit WHERE name=? LIMIT 1",
            arrayOf(name.trim())
        ).use { c ->
            if (!c.moveToFirst()) null else FruitAddMatch(
                c.long("id"), c.str("name"), c.str("default_unit"), c.int("enabled"),
                c.int("deleted"), c.str("sync_id"), c.long("row_version")
            )
        }

    fun fruitAddMatch(name: String): FruitAddMatch? = fruitAddMatch(readableDatabase, name)

    fun addFruit(name: String, defaultUnit: String): Long {
        val clean = name.trim()
        if (clean.isBlank()) return -1
        val db = writableDatabase
        db.beginTransaction()
        try {
            // A same-name row owns the name even if it is hidden. Never overwrite it here.
            if (fruitAddMatch(db, clean) != null) return -1
            val nextOrder = db.rawQuery(
                "SELECT COALESCE(MAX(sort_order),0)+1 AS n FROM fruit", null
            ).use { c -> if (c.moveToFirst()) c.long("n") else 1L }
            val id = insertNewMasterRow(db, "fruit", baseSyncValues().apply {
                put("name", clean)
                put("default_unit", defaultUnit)
                put("enabled", 1)
                put("sort_order", nextOrder)
            })
            if (id <= 0) return -1
            db.setTransactionSuccessful()
            return id
        } finally {
            db.endTransaction()
        }
    }

    // Only called after explicit confirmation. Preserve UUID, numeric ID, unit and history.
    // Recheck the exact snapshot in the write transaction; never overwrite a newer cloud row.
    fun restoreFruitForAdd(expected: FruitAddMatch): Boolean {
        if (expected.name == "总价" || expected.syncId.isBlank() ||
            (expected.deleted == 0 && expected.enabled == 1)) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = fruitAddMatch(db, expected.name)
            if (current != expected) return false
            val nextOrder = db.rawQuery(
                "SELECT COALESCE(MAX(sort_order),0)+1 AS n FROM fruit WHERE enabled=1 AND deleted=0",
                null
            ).use { c -> if (c.moveToFirst()) c.long("n") else 1L }
            val changed = db.update("fruit", ContentValues().apply {
                put("enabled", 1)
                put("deleted", 0)
                put("sort_order", nextOrder)
                put("sync_status", 2)
                put("updated_at", System.currentTimeMillis())
            }, "id=? AND sync_id=? AND row_version=? AND name=? AND enabled=? AND deleted=?",
                arrayOf(expected.id.toString(), expected.syncId, expected.rowVersion.toString(),
                    expected.name, expected.enabled.toString(), expected.deleted.toString()))
            if (changed != 1) return false
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun getAllFruits(includeDisabled: Boolean = false): List<FruitOption> =
        readableDatabase.rawQuery(
            if (includeDisabled)
                "SELECT id,name,default_unit FROM fruit WHERE deleted=0 " +
                    "ORDER BY enabled DESC,sort_order ASC,id ASC"
            else
                "SELECT id,name,default_unit FROM fruit " +
                    "WHERE enabled=1 AND deleted=0 " +
                    "ORDER BY sort_order ASC,id ASC",
            null
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(FruitOption(c.long("id"), c.str("name"), c.str("default_unit")))
                }
            }
        }

    fun getFruitAdminRecords(): List<FruitAdminRecord> = readableDatabase.rawQuery(
        "SELECT id,name,default_unit,enabled FROM fruit WHERE deleted=0 " +
            "ORDER BY enabled DESC,sort_order ASC,id ASC",
        null
    ).use { c ->
        buildList {
            while (c.moveToNext()) {
                add(
                    FruitAdminRecord(
                        c.long("id"),
                        c.str("name"),
                        c.str("default_unit"),
                        c.int("enabled") == 1
                    )
                )
            }
        }
    }

    fun reorderFruits(
        orderedIds: List<Long>
    ): Boolean {
        if (orderedIds.isEmpty()) {
            return true
        }

        val db =
            writableDatabase

        db.beginTransaction()

        return try {
            val now =
                System.currentTimeMillis()

            orderedIds.forEachIndexed {
                index,
                id ->
                db.update(
                    "fruit",
                    ContentValues().apply {
                        put(
                            "sort_order",
                            index.toLong()
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=? AND deleted=0",
                    arrayOf(
                        id.toString()
                    )
                )
            }

            db.setTransactionSuccessful()
            true
        } finally {
            db.endTransaction()
        }
    }

    fun updateFruit(id: Long, name: String, defaultUnit: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        val currentName =
            readableDatabase.rawQuery(
                "SELECT name FROM fruit WHERE id=? AND deleted=0 LIMIT 1",
                arrayOf(id.toString())
            ).use { c -> if (c.moveToFirst()) c.str("name") else "" }
        if (currentName == "总价" && clean != "总价") return false
        if (currentName != "总价" && clean == "总价") return false
        return writableDatabase.update(
            "fruit",
            ContentValues().apply {
                put("name", clean)
                put("default_unit", defaultUnit)
                put("updated_at", System.currentTimeMillis())
                put("sync_status", 2)
            },
            "id=? AND deleted=0",
            arrayOf(id.toString())
        ) > 0
    }

    // 商品删除采用停用，不删除历史账。“总价”是系统默认项，不允许停用。
    fun disableFruit(id: Long): Boolean {
        val isTotal =
            readableDatabase.rawQuery(
                "SELECT 1 FROM fruit WHERE id=? AND name='总价' LIMIT 1",
                arrayOf(id.toString())
            ).use { it.moveToFirst() }
        if (isTotal) return false
        return writableDatabase.update(
            "fruit",
            ContentValues().apply {
                put("enabled", 0)
                put("sync_status", 2)
                put("updated_at", System.currentTimeMillis())
            },
            "id=? AND deleted=0 AND NOT EXISTS (" +
                "SELECT 1 FROM purchase_plan_item i JOIN purchase_plan p ON p.id=i.plan_id " +
                "WHERE i.fruit_id=fruit.id AND i.status=0 AND i.deleted=0 AND p.deleted=0)",
            arrayOf(id.toString())
        ) > 0
    }

    fun restoreFruit(
        id: Long
    ): Boolean {
        val nextOrder =
            readableDatabase.rawQuery(
                "SELECT COALESCE(MAX(sort_order),0)+1 AS n " +
                    "FROM fruit WHERE enabled=1 AND deleted=0",
                null
            ).use {
                c ->
                if (c.moveToFirst()) {
                    c.long("n")
                } else {
                    1L
                }
            }

        return writableDatabase.update(
            "fruit",
            ContentValues().apply {
                put("enabled", 1)
                put(
                    "sort_order",
                    nextOrder
                )
                put("sync_status", 2)
                put("updated_at", System.currentTimeMillis())
            },
            "id=? AND deleted=0",
            arrayOf(id.toString())
        ) > 0
    }

    private fun storeFromCursor(c: Cursor): StoreOption {
        val latIndex = c.getColumnIndex("latitude")
        val lonIndex = c.getColumnIndex("longitude")
        val syncIndex = c.getColumnIndex("sync_id")
        val startIndex = c.getColumnIndex("default_start_time")
        val endIndex = c.getColumnIndex("default_end_time")
        return StoreOption(
            id = c.long("id"),
            name = c.str("name"),
            address = c.str("address"),
            latitude = if (latIndex >= 0 && !c.isNull(latIndex)) c.getDouble(latIndex) else null,
            longitude = if (lonIndex >= 0 && !c.isNull(lonIndex)) c.getDouble(lonIndex) else null,
            syncId = if (syncIndex >= 0 && !c.isNull(syncIndex)) c.getString(syncIndex) else "",
            defaultStartTime = if (startIndex >= 0 && !c.isNull(startIndex)) c.getString(startIndex) else "16:00",
            defaultEndTime = if (endIndex >= 0 && !c.isNull(endIndex)) c.getString(endIndex) else "24:00"
        )
    }

    fun getStores(): List<StoreOption> = readableDatabase.rawQuery(
        "SELECT id,name,address,latitude,longitude,sync_id,default_start_time,default_end_time FROM store " +
            "WHERE enabled=1 AND deleted=0 " +
            "ORDER BY sort_order ASC,id ASC",
        null
    ).use { c ->
        buildList {
            while (c.moveToNext()) add(storeFromCursor(c))
        }
    }

    fun getStoreById(id: Long): StoreOption? = readableDatabase.rawQuery(
        "SELECT id,name,address,latitude,longitude,sync_id,default_start_time,default_end_time FROM store WHERE id=? AND enabled=1 AND deleted=0 LIMIT 1",
        arrayOf(id.toString())
    ).use { c ->
        if (c.moveToFirst()) storeFromCursor(c) else null
    }

    fun getStoreByIdIncludingDeleted(id: Long): StoreOption? = readableDatabase.rawQuery(
        "SELECT id,name,address,latitude,longitude,sync_id,default_start_time,default_end_time FROM store WHERE id=? LIMIT 1",
        arrayOf(id.toString())
    ).use { c ->
        if (c.moveToFirst()) storeFromCursor(c) else null
    }

    fun addStore(
        name: String,
        address: String,
        latitude: Double? = null,
        longitude: Double? = null,
        defaultStartTime: String = "16:00",
        defaultEndTime: String = "24:00"
    ): Long {
        val clean =
            name.trim()

        if (clean.isBlank()) {
            return -1
        }

        val firstOrder =
            readableDatabase.rawQuery(
                "SELECT COALESCE(MIN(sort_order),0)-1 AS n FROM store",
                null
            ).use {
                c ->
                if (c.moveToFirst()) {
                    c.long("n")
                } else {
                    -1L
                }
            }

        return insertNewMasterRow(
            writableDatabase,
            "store",
            baseSyncValues().apply {
                put("name", clean)
                put(
                    "address",
                    address.trim()
                )
                if (latitude != null) put("latitude", latitude) else putNull("latitude")
                if (longitude != null) put("longitude", longitude) else putNull("longitude")
                put("default_start_time", normalizeStoreTime(defaultStartTime, "16:00"))
                put("default_end_time", normalizeStoreTime(defaultEndTime, "24:00"))
                put("enabled", 1)
                put("deleted", 0)
                put(
                    "sort_order",
                    firstOrder
                )
            },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun updateStore(
        id: Long,
        name: String,
        address: String,
        latitude: Double?,
        longitude: Double?,
        defaultStartTime: String = "16:00",
        defaultEndTime: String = "24:00"
    ): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        return writableDatabase.update(
            "store",
            ContentValues().apply {
                put("name", clean)
                put("address", address.trim())
                if (latitude != null) put("latitude", latitude) else putNull("latitude")
                if (longitude != null) put("longitude", longitude) else putNull("longitude")
                put("default_start_time", normalizeStoreTime(defaultStartTime, "16:00"))
                put("default_end_time", normalizeStoreTime(defaultEndTime, "24:00"))
                put("sync_status", 2)
                put("updated_at", System.currentTimeMillis())
            },
            "id=? AND deleted=0",
            arrayOf(id.toString())
        ) > 0
    }

    private fun normalizeStoreTime(value: String, fallback: String): String {
        val clean = value.trim()
        if (clean == "24:00") return clean
        val parts = clean.split(':')
        if (parts.size != 2) return fallback
        val hour = parts[0].toIntOrNull() ?: return fallback
        val minute = parts[1].toIntOrNull() ?: return fallback
        if (hour !in 0..23 || minute !in 0..59) return fallback
        return String.format(Locale.CHINA, "%02d:%02d", hour, minute)
    }

    fun setWeekdayWeatherStore(weekday: Int, storeId: Long?) {
        if (weekday !in 1..7) return
        val syncId = storeId?.let { getStoreById(it)?.syncId }.orEmpty()
        writableDatabase.insertWithOnConflict(
            "weather_weekday_plan",
            null,
            ContentValues().apply {
                put("weekday", weekday)
                put("store_sync_id", syncId)
                put("updated_at", System.currentTimeMillis())
            },
            SQLiteDatabase.CONFLICT_REPLACE
        )
    }

    fun getWeekdayWeatherStore(weekday: Int): StoreOption? {
        if (weekday !in 1..7 || !tableExists(readableDatabase, "weather_weekday_plan")) return null
        val syncId = readableDatabase.rawQuery(
            "SELECT store_sync_id FROM weather_weekday_plan WHERE weekday=? LIMIT 1",
            arrayOf(weekday.toString())
        ).use { c -> if (c.moveToFirst()) c.str("store_sync_id") else "" }
        if (syncId.isBlank()) return null
        return readableDatabase.rawQuery(
            "SELECT id,name,address,latitude,longitude,sync_id,default_start_time,default_end_time FROM store WHERE sync_id=? AND enabled=1 AND deleted=0 LIMIT 1",
            arrayOf(syncId)
        ).use { c -> if (c.moveToFirst()) storeFromCursor(c) else null }
    }

    fun getBusinessStoresForDate(date: String): List<StoreOption> = readableDatabase.rawQuery(
        """
        SELECT s.id,s.name,s.address,s.latitude,s.longitude,s.sync_id,s.default_start_time,s.default_end_time,
               MIN(r.id) AS first_record_id
        FROM store_daily_record r
        JOIN store s ON s.id=r.store_id
        WHERE r.date=? AND r.deleted=0 AND s.enabled=1 AND s.deleted=0
        GROUP BY s.id,s.name,s.address,s.latitude,s.longitude,s.sync_id,s.default_start_time,s.default_end_time
        ORDER BY first_record_id ASC
        """.trimIndent(),
        arrayOf(date)
    ).use { c ->
        buildList { while (c.moveToNext()) add(storeFromCursor(c)) }
    }

    fun resolveWeatherStore(date: String): WeatherStoreResolution {
        val exact = readableDatabase.rawQuery(
            """
            SELECT s.id,s.name,s.address,s.latitude,s.longitude,s.sync_id,s.default_start_time,s.default_end_time
            FROM store_daily_record r
            JOIN store s ON s.id=r.store_id
            WHERE r.date=? AND r.deleted=0 AND s.deleted=0 AND s.enabled=1
            ORDER BY r.id ASC
            LIMIT 1
            """.trimIndent(),
            arrayOf(date)
        ).use { c -> if (c.moveToFirst()) storeFromCursor(c) else null }
        if (exact != null) {
            return WeatherStoreResolution(exact, "ACTUAL_RECORD", 1.0, 1)
        }

        val target = runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now() }
        val weekday = target.dayOfWeek.value

        val fixed = getWeekdayWeatherStore(weekday)
        if (fixed != null) {
            return WeatherStoreResolution(fixed, "WEEKDAY_FIXED", 1.0, 0)
        }

        val from = target.minusWeeks(10).toString()
        val candidates = readableDatabase.rawQuery(
            """
            SELECT r.store_id,r.store_name,COUNT(*) AS cnt,MAX(r.date) AS latest
            FROM store_daily_record r
            WHERE r.deleted=0 AND r.date<? AND r.date>=?
              AND CAST(strftime('%w',r.date) AS INTEGER)=?
            GROUP BY r.store_id,r.store_name
            ORDER BY cnt DESC,latest DESC
            """.trimIndent(),
            arrayOf(date, from, (weekday % 7).toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(Triple(c.long("store_id"), c.str("store_name"), c.int("cnt")))
                }
            }
        }
        val total = candidates.sumOf { it.third }
        val best = candidates.firstOrNull()
        val inferred = best?.first?.let { getStoreById(it) }
        if (inferred != null) {
            return WeatherStoreResolution(
                inferred,
                "WEEKDAY_HISTORY",
                if (total > 0) best.third.toDouble() / total.toDouble() else 0.0,
                total
            )
        }

        val recentStoreId = readableDatabase.rawQuery(
            """
            SELECT store_id
            FROM store_daily_record
            WHERE deleted=0 AND date<?
            ORDER BY date DESC,id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(date)
        ).use { c -> if (c.moveToFirst()) c.long("store_id") else 0L }
        val recent = recentStoreId.takeIf { it > 0L }?.let { getStoreById(it) }
        if (recent != null) {
            return WeatherStoreResolution(recent, "RECENT_BUSINESS", 0.0, 1)
        }

        val fallback = getStores().firstOrNull { it.latitude != null && it.longitude != null }
            ?: getStores().firstOrNull()
        return WeatherStoreResolution(fallback, "FALLBACK", 0.0, 0)
    }

    fun saveWeatherSnapshot(
        date: String,
        store: StoreOption,
        snapshotType: String,
        payloadJson: String,
        observedAt: Long = System.currentTimeMillis(),
        replaceExisting: Boolean = true
    ): Boolean {
        val lat = store.latitude ?: return false
        val lon = store.longitude ?: return false
        val type = snapshotType.uppercase().let { if (it == "ACTUAL") "ACTUAL" else "FORECAST" }
        val db = writableDatabase
        val storeSyncId = getStoreSyncId(store.id)
        val existing = db.rawQuery(
            "SELECT id FROM weather_snapshot WHERE date=? AND store_id=? AND snapshot_type=? LIMIT 1",
            arrayOf(date, store.id.toString(), type)
        ).use { c -> if (c.moveToFirst()) c.long("id") else null }
        if (existing != null && !replaceExisting) return true

        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("date", date)
            put("store_id", store.id)
            put("store_sync_id", storeSyncId)
            put("store_name", store.name)
            put("latitude", lat)
            put("longitude", lon)
            put("snapshot_type", type)
            put("payload_json", payloadJson)
            put("observed_at", observedAt)
            put("deleted", 0)
            put("sync_status", 2)
            put("updated_at", now)
        }
        return if (existing != null) {
            db.update("weather_snapshot", values, "id=?", arrayOf(existing.toString())) > 0
        } else {
            val stableSeed = "$ledgerId|weather|$date|${storeSyncId.ifBlank { store.name }}|$type"
            db.insert(
                "weather_snapshot",
                null,
                baseSyncValues().apply {
                    putAll(values)
                    put("sync_id", UUID.nameUUIDFromBytes(stableSeed.toByteArray(Charsets.UTF_8)).toString())
                    put("row_version", 1)
                    put("modified_by", deviceId)
                }
            ) > 0
        }
    }

    fun getWeatherSnapshot(
        date: String,
        storeId: Long,
        preferredType: String? = null
    ): WeatherSnapshotRecord? {
        val whereType = if (preferredType.isNullOrBlank()) "" else " AND snapshot_type=?"
        val args = buildList {
            add(date)
            add(storeId.toString())
            if (!preferredType.isNullOrBlank()) add(preferredType.uppercase())
        }.toTypedArray()
        return readableDatabase.rawQuery(
            "SELECT date,store_id,store_name,latitude,longitude,snapshot_type,payload_json,observed_at,updated_at " +
                "FROM weather_snapshot WHERE date=? AND store_id=? AND deleted=0$whereType " +
                "ORDER BY CASE snapshot_type WHEN 'ACTUAL' THEN 0 ELSE 1 END,updated_at DESC LIMIT 1",
            args
        ).use { c ->
            if (!c.moveToFirst()) null else WeatherSnapshotRecord(
                date = c.str("date"),
                storeId = c.long("store_id"),
                storeName = c.str("store_name"),
                latitude = c.dbl("latitude"),
                longitude = c.dbl("longitude"),
                snapshotType = c.str("snapshot_type"),
                payloadJson = c.str("payload_json"),
                observedAt = c.long("observed_at"),
                updatedAt = c.long("updated_at")
            )
        }
    }

    fun saveWeatherCache(
        date: String,
        storeId: Long,
        payloadJson: String,
        ttlMs: Long,
        fetchedAt: Long = System.currentTimeMillis()
    ) {
        val expiresAt = fetchedAt + ttlMs.coerceAtLeast(60_000L)
        writableDatabase.execSQL(
            """
            INSERT INTO weather_cache(date,store_id,payload_json,fetched_at,expires_at)
            VALUES(?,?,?,?,?)
            ON CONFLICT(date,store_id)
            DO UPDATE SET
                payload_json=excluded.payload_json,
                fetched_at=excluded.fetched_at,
                expires_at=excluded.expires_at
            """.trimIndent(),
            arrayOf<Any?>(date, storeId, payloadJson, fetchedAt, expiresAt)
        )
        writableDatabase.delete(
            "weather_cache",
            "fetched_at<?",
            arrayOf((fetchedAt - 7L * 24L * 60L * 60L * 1000L).toString())
        )
    }

    fun getWeatherCache(
        date: String,
        storeId: Long
    ): WeatherCacheRecord? =
        readableDatabase.rawQuery(
            "SELECT date,store_id,payload_json,fetched_at,expires_at FROM weather_cache WHERE date=? AND store_id=? LIMIT 1",
            arrayOf(date, storeId.toString())
        ).use { c ->
            if (!c.moveToFirst()) null else WeatherCacheRecord(
                date = c.str("date"),
                storeId = c.long("store_id"),
                payloadJson = c.str("payload_json"),
                fetchedAt = c.long("fetched_at"),
                expiresAt = c.long("expires_at")
            )
        }

    fun getStoreSyncId(storeId: Long): String =
        readableDatabase.rawQuery(
            "SELECT sync_id FROM store WHERE id=? LIMIT 1",
            arrayOf(storeId.toString())
        ).use { c -> if (c.moveToFirst()) c.str("sync_id") else "" }

    fun reorderStores(
        orderedIds: List<Long>
    ): Boolean {
        if (orderedIds.isEmpty()) {
            return true
        }

        val db =
            writableDatabase

        db.beginTransaction()

        return try {
            val now =
                System.currentTimeMillis()

            orderedIds.forEachIndexed {
                index,
                id ->
                db.update(
                    "store",
                    ContentValues().apply {
                        put(
                            "sort_order",
                            index.toLong()
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=?",
                    arrayOf(
                        id.toString()
                    )
                )
            }

            db.setTransactionSuccessful()
            true
        } finally {
            db.endTransaction()
        }
    }

    fun deleteStore(id: Long) {
        writableDatabase.update("store", ContentValues().apply {
            put("enabled", 0); put("deleted", 1); put("sync_status", 2); put("updated_at", System.currentTimeMillis())
        }, "id=?", arrayOf(id.toString()))
    }

    fun getPartners(): List<PartnerOption> = readableDatabase.rawQuery(
        "SELECT id,name FROM partner WHERE enabled=1 AND deleted=0 ORDER BY id", null
    ).use { c -> buildList { while (c.moveToNext()) add(PartnerOption(c.long("id"), c.str("name"))) } }

    fun getPartnerById(id: Long): PartnerOption? = readableDatabase.rawQuery(
        "SELECT id,name FROM partner WHERE id=? AND enabled=1 AND deleted=0 LIMIT 1",
        arrayOf(id.toString())
    ).use { c ->
        if (c.moveToFirst()) PartnerOption(c.long("id"), c.str("name")) else null
    }

    fun getPartnerByIdIncludingDeleted(id: Long): PartnerOption? = readableDatabase.rawQuery(
        "SELECT id,name FROM partner WHERE id=? LIMIT 1",
        arrayOf(id.toString())
    ).use { c ->
        if (c.moveToFirst()) PartnerOption(c.long("id"), c.str("name")) else null
    }

    fun addPartner(name: String): Long {
        val clean = name.trim()
        if (clean.isBlank()) return -1
        val duplicate = readableDatabase.rawQuery("SELECT id FROM partner WHERE name=? AND deleted=0 LIMIT 1", arrayOf(clean)).use { it.moveToFirst() }
        if (duplicate) return -1
        return insertNewMasterRow(writableDatabase, "partner", baseSyncValues().apply {
            put("name", clean); put("enabled", 1); put("deleted", 0)
        })
    }

    fun updatePartnerName(id: Long, name: String): Boolean {
        val clean = name.trim()
        if (clean.isBlank()) return false
        val duplicate = readableDatabase.rawQuery(
            "SELECT id FROM partner WHERE name=? AND deleted=0 AND id<>? LIMIT 1",
            arrayOf(clean, id.toString())
        ).use { it.moveToFirst() }
        if (duplicate) return false
        return writableDatabase.update("partner", ContentValues().apply {
            put("name", clean)
            put("sync_status", 2)
            put("updated_at", System.currentTimeMillis())
        }, "id=?", arrayOf(id.toString())) > 0
    }

    fun deletePartner(id: Long) {
        writableDatabase.update("partner", ContentValues().apply {
            put("enabled", 0); put("deleted", 1); put("sync_status", 2); put("updated_at", System.currentTimeMillis())
        }, "id=?", arrayOf(id.toString()))
    }

    fun addPurchaseOrder(
        date: String,
        buyer: PartnerOption,
        lines: List<PurchaseLineInput>,
        remark: String,
        purchaseType: String =
            PurchaseTypes.PLANNED,
        recorderUsername: String = "",
        recorderDisplayName: String = ""
    ): Long {
        if (lines.isEmpty()) return -1

        val activeBuyer =
            getPartnerById(
                buyer.id
            )
                ?: return -1

        val db =
            writableDatabase

        db.beginTransaction()

        try {
            if (lines.any { !activePurchaseFruit(db,it.fruit) }) return -1
            val total =
                lines.sumOf {
                    it.totalCost
                }

            val orderId =
                db.insertOrThrow(
                    "purchase_order",
                    null,
                    baseSyncValues().apply {
                        put(
                            "date",
                            date
                        )
                        put(
                            "buyer_id",
                            activeBuyer.id
                        )
                        put(
                            "buyer_name",
                            activeBuyer.name
                        )
                        put(
                            "store_id",
                            0
                        )
                        put(
                            "store_name",
                            "共用货品"
                        )
                        put(
                            "total_cost",
                            total
                        )
                        put(
                            "remark",
                            remark.trim()
                        )
                        put(
                            "deleted",
                            0
                        )
                    }
                )

            if (orderId <= 0) {
                return -1
            }

            lines.forEach {
                line ->
                val price =
                    if (
                        line.quantity >
                        0
                    ) {
                        line.totalCost /
                            line.quantity
                    } else {
                        0.0
                    }

                db.insertOrThrow(
                    "purchase_item",
                    null,
                    baseSyncValues().apply {
                        put(
                            "order_id",
                            orderId
                        )
                        put(
                            "fruit_id",
                            line.fruit.id
                        )
                        put(
                            "fruit_name",
                            line.fruit.name
                        )
                        put(
                            "unit",
                            line.unit
                        )
                        put(
                            "quantity",
                            line.quantity
                        )
                        put(
                            "total_cost",
                            line.totalCost
                        )
                        put(
                            "unit_price",
                            price
                        )
                        put(
                            "unit_weight_jin",
                            line.unitWeightJin.coerceAtLeast(0.0)
                        )
                        put(
                            "deleted",
                            0
                        )
                    }
                )
            }

            // A new temporary purchase must have its activity in the same local transaction.
            // Preserve the actual recorder; never synthesize a username during sync.
            if (purchaseType == PurchaseTypes.TEMPORARY) {
                check(getPurchaseOrderSyncId(db, orderId).isNotBlank())
                upsertPurchaseActivity(db, orderId, purchaseType, recorderUsername, recorderDisplayName)
            }

            // Purchase changes affect both profit allocation and the daily cash/fund settlement.
            // If the day was already settled, force derived results to be regenerated
            // instead of keeping a stale settlement against the old purchase amount.
            invalidateProfitDistributionForDate(db, date)
            invalidateCashSettlementForDate(db, date)

            db.setTransactionSuccessful()

            return orderId
        } finally {
            db.endTransaction()
        }
    }

    /** Display-only identity snapshot; each line must belong to its live mirror
     * header. A stale or deleted mirror never suppresses a shared projection.
     */
    internal fun activeSharedMirrorLines(date: String): Map<String,Set<String>> =
        readableDatabase.rawQuery(
            "SELECT o.sync_id,i.sync_id FROM purchase_order o JOIN purchase_item i ON i.order_id=o.id " +
                "WHERE o.date=? AND o.deleted=0 AND i.deleted=0 AND o.sync_id LIKE 'shared-import-v84-%'",
            arrayOf(date)
        ).use { c ->
            val result=linkedMapOf<String,MutableSet<String>>()
            while (c.moveToNext()) result.getOrPut(c.getString(0)) { linkedSetOf() }.add(c.getString(1))
            result.mapValues { it.value.toSet() }
        }

    /** Only a live line of the exact imported header on the requested date.
     * This snapshot is for routing; the server independently authorizes writes. */
    internal fun sharedMirrorIdentity(date: String, orderId: Long, itemId: Long): Pair<String,String>? =
        readableDatabase.rawQuery(
            "SELECT o.sync_id,i.sync_id FROM purchase_order o JOIN purchase_item i ON i.order_id=o.id " +
                "WHERE o.id=? AND i.id=? AND o.date=? AND o.deleted=0 AND i.deleted=0 " +
                "AND o.sync_id LIKE 'shared-import-v84-%' AND i.sync_id LIKE 'shared-import-v84-%'",
            arrayOf(orderId.toString(),itemId.toString(),date)
        ).use { c -> if (c.moveToFirst()) c.getString(0) to c.getString(1) else null }

    fun isSharedImportedPurchase(id: Long): Boolean =
        com.tianxian.fruit.sync.SharedPurchaseMirrorPolicy.isMirror(getPurchaseOrderSyncId(readableDatabase, id))

    /** Conservative local veto. Server independently verifies the same date
     * and source/target finance under book locks. This is not a cross-device lock. */
    internal fun sharedImportTargetReady(date: String): Boolean {
        if (runCatching { java.time.LocalDate.parse(date).toString() == date }.getOrDefault(false).not())
            return false
        val sql = writableDatabase
        sql.beginTransaction()
        try {
            if (getPendingSyncChangeCount() != 0 || getManualSyncConflictCount() != 0) return false
            val protected = listOf("profit_distribution", "daily_cash_settlement", "settlement_partner", "settlement_transfer")
                .any { table -> sql.rawQuery("SELECT 1 FROM $table WHERE deleted=0 AND date=? LIMIT 1",
                    arrayOf(date)).use { it.moveToFirst() } } ||
                sql.rawQuery("SELECT 1 FROM profit_settlement_batch WHERE deleted=0 AND (settlement_date=? OR (period_start<=? AND period_end>=?)) LIMIT 1",
                    arrayOf(date,date,date)).use { it.moveToFirst() } ||
                sql.rawQuery("SELECT 1 FROM profit_settlement_item WHERE deleted=0 AND profit_date=? LIMIT 1",
                    arrayOf(date)).use { it.moveToFirst() }
            sql.setTransactionSuccessful()
            return !protected
        } finally { sql.endTransaction() }
    }

    fun updatePurchaseOrder(
        id: Long,
        date: String,
        buyer: PartnerOption,
        lines: List<PurchaseLineInput>,
        remark: String,
        purchaseType: String =
            PurchaseTypes.PLANNED,
        recorderUsername: String = "",
        recorderDisplayName: String = ""
    ): Boolean {
        if (lines.isEmpty()) return false

        val oldSnapshot =
            readableDatabase.rawQuery(
                "SELECT date,buyer_id,buyer_name " +
                    "FROM purchase_order " +
                    "WHERE id=? AND deleted=0 LIMIT 1",
                arrayOf(
                    id.toString()
                )
            ).use {
                c ->
                if (c.moveToFirst()) {
                    Triple(
                        c.str("date"),
                        c.long("buyer_id"),
                        c.str("buyer_name")
                    )
                } else {
                    null
                }
            }
                ?: return false

        val oldDate = oldSnapshot.first
        val oldBuyer =
            PartnerOption(
                oldSnapshot.second,
                oldSnapshot.third
            )

        val activeBuyer =
            getPartnerById(
                buyer.id
            )

        val resolvedBuyer =
            when {
                activeBuyer != null ->
                    activeBuyer

                buyer.id ==
                    oldBuyer.id ->
                    oldBuyer

                else ->
                    return false
            }

        val db =
            writableDatabase

        db.beginTransaction()

        try {
            if (com.tianxian.fruit.sync.SharedPurchaseMirrorPolicy.isMirror(getPurchaseOrderSyncId(db, id)))
                return false
            // A historical protected product may only be corrected in its
            // original live line, with the exact original product identity.
            // Never recreate a deleted/stopped product as a new business row.
            val originals = getPurchaseItems(id).associateBy { it.id }
            val protectedLines = mutableMapOf<Int,Long>()
            val retainedIds = mutableSetOf<Long>()
            for ((index,line) in lines.withIndex()) {
                if (activePurchaseFruit(db,line.fruit)) continue
                if (oldDate != date) return false
                val original = line.historicalItemId?.let { originals[it] } ?: return false
                if (original.fruitId != line.fruit.id || original.fruitName != line.fruit.name ||
                    !retainedIds.add(original.id)) return false
                protectedLines[index] = original.id
            }

            val now =
                System.currentTimeMillis()

            val total =
                lines.sumOf {
                    it.totalCost
                }

            val changed =
                db.update(
                    "purchase_order",
                    ContentValues().apply {
                        put(
                            "date",
                            date
                        )
                        put(
                            "buyer_id",
                            resolvedBuyer.id
                        )
                        put(
                            "buyer_name",
                            resolvedBuyer.name
                        )
                        put(
                            "store_id",
                            0
                        )
                        put(
                            "store_name",
                            "共用货品"
                        )
                        put(
                            "total_cost",
                            total
                        )
                        put(
                            "remark",
                            remark.trim()
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=? AND deleted=0",
                    arrayOf(
                        id.toString()
                    )
                )

            if (changed <= 0) {
                return false
            }

            db.update(
                "purchase_item",
                ContentValues().apply {
                    put(
                        "deleted",
                        1
                    )
                    put(
                        "sync_status",
                        2
                    )
                    put(
                        "updated_at",
                        now
                    )
                },
                "order_id=? AND deleted=0" +
                    if (retainedIds.isEmpty()) "" else " AND id NOT IN(${retainedIds.joinToString(",") { "?" }})",
                (listOf(id.toString()) + retainedIds.map { it.toString() }).toTypedArray()
            )

            lines.forEachIndexed { index, line ->
                val price =
                    if (
                        line.quantity >
                        0
                    ) {
                        line.totalCost /
                            line.quantity
                    } else {
                        0.0
                    }

                val retained = protectedLines[index]
                if (retained != null) {
                    // Leave fruit_id, fruit_name, sync_id and parent unchanged.
                    val count = db.update("purchase_item",ContentValues().apply {
                        put("unit",line.unit)
                        put("quantity",line.quantity)
                        put("total_cost",line.totalCost)
                        put("unit_price",price)
                        put("unit_weight_jin",line.unitWeightJin.coerceAtLeast(0.0))
                        put("sync_status",2)
                        put("updated_at",now)
                    },"id=? AND order_id=? AND deleted=0",
                        arrayOf(retained.toString(),id.toString()))
                    if (count != 1) return false
                    return@forEachIndexed
                }
                db.insertOrThrow(
                    "purchase_item",
                    null,
                    baseSyncValues().apply {
                        put(
                            "order_id",
                            id
                        )
                        put(
                            "fruit_id",
                            line.fruit.id
                        )
                        put(
                            "fruit_name",
                            line.fruit.name
                        )
                        put(
                            "unit",
                            line.unit
                        )
                        put(
                            "quantity",
                            line.quantity
                        )
                        put(
                            "total_cost",
                            line.totalCost
                        )
                        put(
                            "unit_price",
                            price
                        )
                        put(
                            "unit_weight_jin",
                            line.unitWeightJin.coerceAtLeast(0.0)
                        )
                        put(
                            "deleted",
                            0
                        )
                    }
                )
            }

            invalidateProfitDistributionForDate(db, date)
            invalidateCashSettlementForDate(db, date)
            if (oldDate != date) {
                invalidateProfitDistributionForDate(db, oldDate)
                invalidateCashSettlementForDate(db, oldDate)
            }

            db.setTransactionSuccessful()

            return true
        } finally {
            db.endTransaction()
        }
    }

    fun deletePurchaseOrder(
        id: Long
    ): Boolean {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        val orderSyncId = getPurchaseOrderSyncId(db, id)
        val oldDate =
            db.rawQuery(
                "SELECT date FROM purchase_order WHERE id=? LIMIT 1",
                arrayOf(id.toString())
            ).use { c ->
                if (c.moveToFirst()) c.str("date") else ""
            }

        db.beginTransaction()

        try {
            val currentSyncId = getPurchaseOrderSyncId(db, id)
            if (currentSyncId.isBlank() || currentSyncId != orderSyncId ||
                com.tianxian.fruit.sync.SharedPurchaseMirrorPolicy.isMirror(currentSyncId)) return false
            // Queue the original order tombstone before its plan/collaboration reset.
            db.update(
                "purchase_order",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "id=?",
                arrayOf(id.toString())
            )

            db.update(
                "purchase_item",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "order_id=?",
                arrayOf(id.toString())
            )

            if (orderSyncId.isNotBlank()) {
                db.update(
                    "purchase_activity",
                    ContentValues().apply {
                        put("deleted", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "order_sync_id=?",
                    arrayOf(orderSyncId)
                )
            }

            val affectedPlanIds = mutableSetOf<Long>()

            if (orderSyncId.isNotBlank()) {
                val linkedPlanItems =
                    db.rawQuery(
                        "SELECT ppi.id,ppi.plan_id,ppi.sync_id " +
                            "FROM purchase_plan_item ppi " +
                            "JOIN purchase_collaboration pc " +
                            "ON pc.plan_item_sync_id=ppi.sync_id " +
                            "WHERE pc.purchase_order_sync_id=? " +
                            "AND pc.deleted=0 AND ppi.deleted=0",
                        arrayOf(orderSyncId)
                    ).use { c ->
                        buildList {
                            while (c.moveToNext()) {
                                add(
                                    Triple(
                                        c.long("id"),
                                        c.long("plan_id"),
                                        c.str("sync_id")
                                    )
                                )
                            }
                        }
                    }

                linkedPlanItems.forEach { linked ->
                    affectedPlanIds += linked.second
                    db.update(
                        "purchase_plan_item",
                        ContentValues().apply {
                            put("status", 0)
                            put("sync_status", 2)
                            put("updated_at", now)
                        },
                        "id=?",
                        arrayOf(linked.first.toString())
                    )

                    db.update(
                        "purchase_collaboration",
                        ContentValues().apply {
                            put("actual_quantity", 0)
                            put("actual_amount", 0)
                            put("completed_by_username", "")
                            put("completed_by_display_name", "")
                            put("completed_at", 0)
                            put("purchase_order_sync_id", "")
                            put("sync_status", 2)
                            put("updated_at", now)
                        },
                        "plan_item_sync_id=? AND deleted=0",
                        arrayOf(linked.third)
                    )
                }
            }

            affectedPlanIds.forEach { planId ->
                refreshPurchasePlanStatus(db, planId)
            }

            if (oldDate.isNotBlank()) {
                invalidateProfitDistributionForDate(db, oldDate)
                invalidateCashSettlementForDate(db, oldDate)
            }

            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun getPurchasePlan(
        date: String
    ): PurchasePlanDetail? {
        val plan =
            readableDatabase.rawQuery(
                "SELECT * FROM purchase_plan " +
                    "WHERE plan_date=? AND deleted=0 LIMIT 1",
                arrayOf(
                    date
                )
            ).use {
                c ->
                if (
                    !c.moveToFirst()
                ) {
                    null
                } else {
                    PurchasePlanRecord(
                        c.long("id"),
                        c.str("plan_date"),
                        c.int("status"),
                        c.str("note")
                    )
                }
            }
                ?: return null

        val items =
            readableDatabase.rawQuery(
                """
                SELECT
                    ppi.*,
                    COALESCE(pc.estimated_amount,0) AS estimated_amount,
                    COALESCE(pc.actual_quantity,0) AS actual_quantity,
                    COALESCE(pc.actual_amount,0) AS actual_amount,
                    COALESCE(pc.buyer_id,0) AS collab_buyer_id,
                    COALESCE(pc.buyer_name,'') AS collab_buyer_name,
                    COALESCE(pc.completed_by_username,'') AS completed_by_username,
                    COALESCE(pc.completed_by_display_name,'') AS completed_by_display_name,
                    COALESCE(pc.completed_at,0) AS completed_at,
                    COALESCE(pc.purchase_order_sync_id,'') AS purchase_order_sync_id
                FROM purchase_plan_item ppi
                LEFT JOIN purchase_collaboration pc
                  ON pc.plan_item_sync_id=ppi.sync_id
                 AND pc.deleted=0
                WHERE
                    ppi.plan_id=?
                    AND ppi.deleted=0
                ORDER BY
                    CASE WHEN ppi.status=0 THEN 0 ELSE 1 END,
                    ppi.id
                """.trimIndent(),
                arrayOf(
                    plan.id.toString()
                )
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            PurchasePlanItemRecord(
                                id =
                                    c.long("id"),
                                planId =
                                    c.long("plan_id"),
                                fruitId =
                                    c.long("fruit_id"),
                                fruitName =
                                    c.str("fruit_name"),
                                quantity =
                                    c.dbl("quantity"),
                                unit =
                                    c.str("unit"),
                                remark =
                                    c.str("remark"),
                                status =
                                    c.int("status"),
                                syncId =
                                    c.str("sync_id"),
                                estimatedAmount =
                                    c.dbl("estimated_amount"),
                                actualQuantity =
                                    c.dbl("actual_quantity"),
                                actualAmount =
                                    c.dbl("actual_amount"),
                                buyerId =
                                    c.long("collab_buyer_id"),
                                buyerName =
                                    c.str("collab_buyer_name"),
                                completedByUsername =
                                    c.str("completed_by_username"),
                                completedByDisplayName =
                                    c.str("completed_by_display_name"),
                                completedAt =
                                    c.long("completed_at"),
                                purchaseOrderSyncId =
                                    c.str("purchase_order_sync_id"),
                                unitWeightJin =
                                    c.dbl("unit_weight_jin")
                            )
                        )
                    }
                }
            }

        return PurchasePlanDetail(
            plan,
            items
        )
    }

    fun upsertCollaborationPlanItem(
        date: String,
        itemId: Long?,
        fruit: FruitOption,
        quantity: Double,
        unit: String,
        estimatedAmount: Double,
        unitWeightJin: Double = 0.0,
        remark: String = "",
        mergePendingSameProduct: Boolean = true
    ): Long {
        if (
            quantity <= 0 ||
            estimatedAmount < 0
        ) {
            return -1
        }

        val db =
            writableDatabase
        val now =
            System.currentTimeMillis()

        db.beginTransaction()

        try {
            if (!activePurchaseFruit(db,fruit)) return -1
            val existingPlanId =
                db.rawQuery(
                    "SELECT id FROM purchase_plan " +
                        "WHERE plan_date=? LIMIT 1",
                    arrayOf(
                        date
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        c.long("id")
                    } else {
                        null
                    }
                }

            val planId =
                if (
                    existingPlanId == null
                ) {
                    db.insert(
                        "purchase_plan",
                        null,
                        baseSyncValues().apply {
                            put(
                                "plan_date",
                                date
                            )
                            put(
                                "status",
                                0
                            )
                            put(
                                "note",
                                ""
                            )
                            put(
                                "deleted",
                                0
                            )
                        }
                    )
                } else {
                    db.update(
                        "purchase_plan",
                        ContentValues().apply {
                            put(
                                "deleted",
                                0
                            )
                            put(
                                "sync_status",
                                2
                            )
                            put(
                                "updated_at",
                                now
                            )
                        },
                        "id=?",
                        arrayOf(
                            existingPlanId
                                .toString()
                        )
                    )
                    existingPlanId
                }

            if (
                planId <= 0
            ) {
                return -1
            }

            val resolvedItemId =
                if (
                    itemId != null
                ) {
                    val currentStatus =
                        db.rawQuery(
                            "SELECT status FROM purchase_plan_item " +
                                "WHERE id=? AND plan_id=? " +
                                "AND deleted=0 LIMIT 1",
                            arrayOf(
                                itemId.toString(),
                                planId.toString()
                            )
                        ).use {
                            c ->
                            if (
                                c.moveToFirst()
                            ) {
                                c.int("status")
                            } else {
                                null
                            }
                        }

                    if (
                        currentStatus == null ||
                        currentStatus != 0
                    ) {
                        return -1
                    }

                    val changed =
                        db.update(
                            "purchase_plan_item",
                            ContentValues().apply {
                                put(
                                    "fruit_id",
                                    fruit.id
                                )
                                put(
                                    "fruit_name",
                                    fruit.name
                                )
                                put(
                                    "quantity",
                                    quantity
                                )
                                put(
                                    "unit",
                                    unit
                                )
                                put(
                                    "unit_weight_jin",
                                    unitWeightJin.coerceAtLeast(0.0)
                                )
                                put(
                                    "remark",
                                    remark.trim()
                                )
                                put(
                                    "sync_status",
                                    2
                                )
                                put(
                                    "updated_at",
                                    now
                                )
                            },
                            "id=? AND deleted=0",
                            arrayOf(
                                itemId.toString()
                            )
                        )

                    if (
                        changed <= 0
                    ) {
                        return -1
                    }

                    itemId
                } else {
                    val duplicateId =
                        if (mergePendingSameProduct) {
                            db.rawQuery(
                                """
                                SELECT ppi.id
                                FROM purchase_plan_item ppi
                                WHERE
                                    ppi.plan_id=?
                                    AND ppi.fruit_id=?
                                    AND ppi.unit=?
                                    AND ppi.status=0
                                    AND ppi.deleted=0
                                LIMIT 1
                                """.trimIndent(),
                                arrayOf(
                                    planId.toString(),
                                    fruit.id.toString(),
                                    unit
                                )
                            ).use {
                                c ->
                                if (c.moveToFirst()) c.long("id") else null
                            }
                        } else {
                            null
                        }

                    if (
                        duplicateId != null
                    ) {
                        db.update(
                            "purchase_plan_item",
                            ContentValues().apply {
                                put(
                                    "fruit_name",
                                    fruit.name
                                )
                                put(
                                    "quantity",
                                    quantity
                                )
                                put(
                                    "unit_weight_jin",
                                    unitWeightJin.coerceAtLeast(0.0)
                                )
                                put(
                                    "remark",
                                    remark.trim()
                                )
                                put(
                                    "sync_status",
                                    2
                                )
                                put(
                                    "updated_at",
                                    now
                                )
                            },
                            "id=?",
                            arrayOf(
                                duplicateId.toString()
                            )
                        )
                        duplicateId
                    } else {
                        db.insert(
                            "purchase_plan_item",
                            null,
                            baseSyncValues().apply {
                                put(
                                    "plan_id",
                                    planId
                                )
                                put(
                                    "fruit_id",
                                    fruit.id
                                )
                                put(
                                    "fruit_name",
                                    fruit.name
                                )
                                put(
                                    "quantity",
                                    quantity
                                )
                                put(
                                    "unit",
                                    unit
                                )
                                put(
                                    "unit_weight_jin",
                                    unitWeightJin.coerceAtLeast(0.0)
                                )
                                put(
                                    "remark",
                                    remark.trim()
                                )
                                put(
                                    "status",
                                    0
                                )
                                put(
                                    "deleted",
                                    0
                                )
                            }
                        )
                    }
                }

            if (
                resolvedItemId <= 0
            ) {
                return -1
            }

            val planItemSyncId =
                db.rawQuery(
                    "SELECT sync_id FROM purchase_plan_item " +
                        "WHERE id=? LIMIT 1",
                    arrayOf(
                        resolvedItemId.toString()
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        c.str("sync_id")
                    } else {
                        ""
                    }
                }

            if (
                planItemSyncId.isBlank()
            ) {
                return -1
            }

            val collaborationId =
                db.rawQuery(
                    "SELECT id FROM purchase_collaboration " +
                        "WHERE plan_item_sync_id=? LIMIT 1",
                    arrayOf(
                        planItemSyncId
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        c.long("id")
                    } else {
                        null
                    }
                }

            if (
                collaborationId == null
            ) {
                val insertedCollaboration =
                    db.insert(
                    "purchase_collaboration",
                    null,
                    baseSyncValues().apply {
                        put(
                            "plan_item_sync_id",
                            planItemSyncId
                        )
                        put(
                            "estimated_amount",
                            roundMoney(
                                estimatedAmount
                            )
                        )
                        put(
                            "actual_quantity",
                            0
                        )
                        put(
                            "actual_amount",
                            0
                        )
                        put(
                            "buyer_id",
                            0
                        )
                        put(
                            "buyer_name",
                            ""
                        )
                        put(
                            "completed_by_username",
                            ""
                        )
                        put(
                            "completed_by_display_name",
                            ""
                        )
                        put(
                            "completed_at",
                            0
                        )
                        put(
                            "purchase_order_sync_id",
                            ""
                        )
                        put(
                            "deleted",
                            0
                        )
                    }
                )

                if (
                    insertedCollaboration <= 0
                ) {
                    return -1
                }
            } else {
                db.update(
                    "purchase_collaboration",
                    ContentValues().apply {
                        put(
                            "estimated_amount",
                            roundMoney(
                                estimatedAmount
                            )
                        )
                        put(
                            "deleted",
                            0
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=?",
                    arrayOf(
                        collaborationId
                            .toString()
                    )
                )
            }

            refreshPurchasePlanStatus(
                db,
                planId
            )

            db.setTransactionSuccessful()

            return resolvedItemId
        } finally {
            db.endTransaction()
        }
    }

    fun upsertPurchaseDraftToCollaboration(
        date: String,
        itemId: Long?,
        fruit: FruitOption,
        quantity: Double,
        unit: String,
        estimatedAmount: Double,
        unitWeightJin: Double = 0.0,
        buyer: PartnerOption? = null,
        mergePendingSameProduct: Boolean = true
    ): Long {
        if (quantity <= 0 || estimatedAmount < 0) {
            return -1
        }

        val db = writableDatabase
        db.beginTransaction()
        try {
        if (!activePurchaseFruit(db,fruit)) return -1
        if (buyer != null && getPartnerById(buyer.id) != buyer) return -1
        val existing =
            if (itemId != null) {
                readableDatabase.rawQuery(
                    "SELECT ppi.id,ppi.remark " +
                        "FROM purchase_plan_item ppi " +
                        "JOIN purchase_plan pp ON pp.id=ppi.plan_id " +
                        "WHERE ppi.id=? AND pp.plan_date=? " +
                        "AND ppi.deleted=0 AND ppi.status=0 LIMIT 1",
                    arrayOf(
                        itemId.toString(),
                        date
                    )
                ).use { c ->
                    if (c.moveToFirst()) {
                        c.long("id") to c.str("remark")
                    } else {
                        null
                    }
                }
            } else if (mergePendingSameProduct) {
                readableDatabase.rawQuery(
                    "SELECT ppi.id,ppi.remark " +
                        "FROM purchase_plan_item ppi " +
                        "JOIN purchase_plan pp ON pp.id=ppi.plan_id " +
                        "WHERE pp.plan_date=? AND pp.deleted=0 " +
                        "AND ppi.fruit_id=? AND ppi.deleted=0 " +
                        "AND ppi.status=0 ORDER BY ppi.id LIMIT 1",
                    arrayOf(
                        date,
                        fruit.id.toString()
                    )
                ).use { c ->
                    if (c.moveToFirst()) {
                        c.long("id") to c.str("remark")
                    } else {
                        null
                    }
                }
            } else {
                null
            }

        if (itemId != null && existing == null) return -1
        val resolvedItemId =
            upsertCollaborationPlanItem(
                date = date,
                itemId = existing?.first,
                fruit = fruit,
                quantity = quantity,
                unit = unit,
                estimatedAmount = estimatedAmount,
                unitWeightJin = unitWeightJin,
                remark = existing?.second.orEmpty(),
                mergePendingSameProduct = mergePendingSameProduct
            )

        if (resolvedItemId <= 0) {
            return resolvedItemId
        }

        val now = System.currentTimeMillis()
        val planItemSyncId =
            readableDatabase.rawQuery(
                "SELECT sync_id FROM purchase_plan_item " +
                    "WHERE id=? AND deleted=0 AND status=0 LIMIT 1",
                arrayOf(resolvedItemId.toString())
            ).use { c ->
                if (c.moveToFirst()) c.str("sync_id") else ""
            }

        if (planItemSyncId.isBlank()) return -1
        val assigned = db.update(
                "purchase_collaboration",
                ContentValues().apply {
                    put("buyer_id", buyer?.id ?: 0L)
                    put("buyer_name", buyer?.name.orEmpty())
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "plan_item_sync_id=? AND deleted=0",
                arrayOf(planItemSyncId)
            )
        if (assigned != 1) return -1
        db.setTransactionSuccessful()
        return resolvedItemId
        } finally { db.endTransaction() }
    }

    /**
     * Assign the ORIGINAL pending purchase record to an existing book partner.
     * Not a claim and not a separate collaborative task or ledger member.
     * Existing purchases/settlements are never changed.
     */
    fun assignPendingCollaborationBuyer(itemId: Long, buyer: PartnerOption): Boolean {
        val actual = getPartnerById(buyer.id) ?: return false
        if (actual.name != buyer.name || buyer.id <= 0L) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val sid = db.rawQuery(
                """
                SELECT ppi.sync_id
                  FROM purchase_plan_item ppi
                  JOIN purchase_plan pp ON pp.id=ppi.plan_id
                 WHERE ppi.id=? AND ppi.status=0 AND ppi.deleted=0 AND pp.deleted=0
                 LIMIT 1
                """.trimIndent(), arrayOf(itemId.toString())
            ).use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: return false
            val changed = db.update(
                "purchase_collaboration",
                ContentValues().apply {
                    put("buyer_id", actual.id)
                    put("buyer_name", actual.name)
                    put("sync_status", 2)
                    put("updated_at", System.currentTimeMillis())
                },
                "plan_item_sync_id=? AND deleted=0",
                arrayOf(sid)
            )
            if (changed != 1) return false
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun updatePurchasePlanNote(
        date: String,
        note: String
    ): Boolean {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val planId =
            db.rawQuery(
                "SELECT id FROM purchase_plan WHERE plan_date=? AND deleted=0 LIMIT 1",
                arrayOf(date)
            ).use { c ->
                if (c.moveToFirst()) c.long("id") else null
            } ?: return note.isBlank()

        return db.update(
            "purchase_plan",
            ContentValues().apply {
                put("note", note.trim())
                put("sync_status", 2)
                put("updated_at", now)
            },
            "id=?",
            arrayOf(planId.toString())
        ) > 0
    }

    fun deleteCollaborationPlanItem(
        itemId: Long
    ): Boolean {
        val db =
            writableDatabase
        val now =
            System.currentTimeMillis()

        db.beginTransaction()
        try {
        val item =
            db.rawQuery(
                "SELECT plan_id,sync_id,status " +
                    "FROM purchase_plan_item " +
                    "WHERE id=? AND deleted=0 LIMIT 1",
                arrayOf(
                    itemId.toString()
                )
            ).use {
                c ->
                if (
                    c.moveToFirst()
                ) {
                    Triple(
                        c.long("plan_id"),
                        c.str("sync_id"),
                        c.int("status")
                    )
                } else {
                    null
                }
            }
                ?: return false

        if (
            item.third != 0
        ) {
            return false
        }

            // Recheck under the write lock; never cancel a completed
            // order through the pending-item path.
            val linkedCompletion = db.rawQuery(
                "SELECT 1 FROM purchase_collaboration WHERE plan_item_sync_id=? AND deleted=0 AND " +
                    "(COALESCE(purchase_order_sync_id,'')<>'' OR completed_at<>0 OR actual_quantity<>0 OR actual_amount<>0) LIMIT 1",
                arrayOf(item.second)
            ).use { it.moveToFirst() }
            if (linkedCompletion) return false
            val changed =
                db.update(
                    "purchase_plan_item",
                    ContentValues().apply {
                        put(
                            "deleted",
                            1
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=? AND deleted=0 AND status=0",
                    arrayOf(
                        itemId.toString()
                    )
                )
            if (changed != 1) return false

            db.update(
                "purchase_collaboration",
                ContentValues().apply {
                    put(
                        "deleted",
                        1
                    )
                    put(
                        "sync_status",
                        2
                    )
                    put(
                        "updated_at",
                        now
                    )
                },
                "plan_item_sync_id=? AND deleted=0",
                arrayOf(
                    item.second
                )
            )

            refreshPurchasePlanStatus(
                db,
                item.first
            )

            db.setTransactionSuccessful()

            return changed > 0
        } finally {
            db.endTransaction()
        }
    }

    fun completeCollaborationPlanItem(
        itemId: Long,
        buyer: PartnerOption,
        actualQuantity: Double,
        actualAmount: Double,
        actualUnitWeightJin: Double? = null,
        recorderUsername: String = "",
        recorderDisplayName: String = ""
    ): CollaborationCompleteResult {
        if (
            actualQuantity <= 0 ||
            actualAmount < 0
        ) {
            return CollaborationCompleteResult(
                false,
                "实际数量必须大于0，金额不能小于0"
            )
        }

        val activeBuyer =
            getPartnerById(
                buyer.id
            )
                ?: return CollaborationCompleteResult(
                    false,
                    "采购人已失效，请重新选择"
                )

        val db =
            writableDatabase

        db.beginTransaction()

        try {
            val row =
                db.rawQuery(
                    """
                    SELECT
                        ppi.plan_id,
                        ppi.fruit_id,
                        ppi.fruit_name,
                        ppi.unit,
                        ppi.unit_weight_jin,
                        ppi.status,
                        ppi.sync_id,
                        pp.plan_date
                    FROM purchase_plan_item ppi
                    JOIN purchase_plan pp
                      ON pp.id=ppi.plan_id
                    WHERE
                        ppi.id=?
                        AND ppi.deleted=0
                        AND pp.deleted=0
                    LIMIT 1
                    """.trimIndent(),
                    arrayOf(
                        itemId.toString()
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        arrayOf<Any>(
                            c.long("plan_id"),
                            c.long("fruit_id"),
                            c.str("fruit_name"),
                            c.str("unit"),
                            c.dbl("unit_weight_jin"),
                            c.int("status"),
                            c.str("sync_id"),
                            c.str("plan_date")
                        )
                    } else {
                        null
                    }
                }
                    ?: return CollaborationCompleteResult(
                        false,
                        "采购计划项目不存在"
                    )

            val planId =
                row[0] as Long
            val fruitId =
                row[1] as Long
            val fruitName =
                row[2] as String
            val unit =
                row[3] as String
            val unitWeightJin =
                (actualUnitWeightJin ?: (row[4] as Double)).coerceAtLeast(0.0)
            val status =
                row[5] as Int
            val planItemSyncId =
                row[6] as String
            val date =
                row[7] as String

            if (
                status == 1
            ) {
                return CollaborationCompleteResult(
                    false,
                    "该商品已经完成采购，请刷新后查看"
                )
            }

            if (
                status != 0
            ) {
                return CollaborationCompleteResult(
                    false,
                    "当前项目不可完成采购"
                )
            }

            if (!activePurchaseFruit(db,FruitOption(fruitId,fruitName,unit)))
                return CollaborationCompleteResult(false,"$fruitName 已删除、停用或身份改变，请先修改待采购")

            val orderSyncId =
                "collab-order-" +
                    planItemSyncId
            val purchaseItemSyncId =
                "collab-item-" +
                    planItemSyncId
            val now =
                System.currentTimeMillis()

            var orderId =
                db.rawQuery(
                    "SELECT id FROM purchase_order " +
                        "WHERE sync_id=? LIMIT 1",
                    arrayOf(
                        orderSyncId
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        c.long("id")
                    } else {
                        -1L
                    }
                }

            if (
                orderId <= 0
            ) {
                orderId =
                    db.insert(
                        "purchase_order",
                        null,
                        baseSyncValues().apply {
                            put(
                                "sync_id",
                                orderSyncId
                            )
                            put(
                                "date",
                                date
                            )
                            put(
                                "buyer_id",
                                activeBuyer.id
                            )
                            put(
                                "buyer_name",
                                activeBuyer.name
                            )
                            put(
                                "store_id",
                                0
                            )
                            put(
                                "store_name",
                                "共用货品"
                            )
                            put(
                                "total_cost",
                                roundMoney(
                                    actualAmount
                                )
                            )
                            put(
                                "remark",
                                "协作采购：$fruitName"
                            )
                            put(
                                "status",
                                0
                            )
                            put(
                                "deleted",
                                0
                            )
                        }
                    )
            } else {
                db.update(
                    "purchase_order",
                    ContentValues().apply {
                        put("date", date)
                        put("buyer_id", activeBuyer.id)
                        put("buyer_name", activeBuyer.name)
                        put("store_id", 0)
                        put("store_name", "共用货品")
                        put("total_cost", roundMoney(actualAmount))
                        put("remark", "协作采购：$fruitName")
                        put("status", 0)
                        put("deleted", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(orderId.toString())
                )
            }

            if (
                orderId <= 0
            ) {
                return CollaborationCompleteResult(
                    false,
                    "正式采购单生成失败"
                )
            }

            val existingPurchaseItemId =
                db.rawQuery(
                    "SELECT id FROM purchase_item " +
                        "WHERE sync_id=? LIMIT 1",
                    arrayOf(
                        purchaseItemSyncId
                    )
                ).use { c ->
                    if (c.moveToFirst()) {
                        c.long("id")
                    } else {
                        -1L
                    }
                }

            val unitPrice =
                actualAmount /
                    actualQuantity

            if (
                existingPurchaseItemId <= 0
            ) {
                val purchaseItemId =
                    db.insert(
                        "purchase_item",
                        null,
                        baseSyncValues().apply {
                            put(
                                "sync_id",
                                purchaseItemSyncId
                            )
                            put(
                                "order_id",
                                orderId
                            )
                            put(
                                "fruit_id",
                                fruitId
                            )
                            put(
                                "fruit_name",
                                fruitName
                            )
                            put(
                                "unit",
                                unit
                            )
                            put(
                                "quantity",
                                actualQuantity
                            )
                            put(
                                "total_cost",
                                roundMoney(
                                    actualAmount
                                )
                            )
                            put(
                                "unit_price",
                                roundMoney(
                                    unitPrice
                                )
                            )
                            put(
                                "unit_weight_jin",
                                unitWeightJin.coerceAtLeast(0.0)
                            )
                            put(
                                "deleted",
                                0
                            )
                        }
                    )

                if (
                    purchaseItemId <= 0
                ) {
                    return CollaborationCompleteResult(
                        false,
                        "正式采购商品生成失败"
                    )
                }
            } else {
                db.update(
                    "purchase_item",
                    ContentValues().apply {
                        put("order_id", orderId)
                        put("fruit_id", fruitId)
                        put("fruit_name", fruitName)
                        put("unit", unit)
                        put("quantity", actualQuantity)
                        put("total_cost", roundMoney(actualAmount))
                        put("unit_price", roundMoney(unitPrice))
                        put("unit_weight_jin", unitWeightJin.coerceAtLeast(0.0))
                        put("deleted", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(existingPurchaseItemId.toString())
                )
            }

            val collaborationId =
                db.rawQuery(
                    "SELECT id FROM purchase_collaboration " +
                        "WHERE plan_item_sync_id=? LIMIT 1",
                    arrayOf(
                        planItemSyncId
                    )
                ).use {
                    c ->
                    if (
                        c.moveToFirst()
                    ) {
                        c.long("id")
                    } else {
                        null
                    }
                }

            if (
                collaborationId == null
            ) {
                val insertedCollaboration =
                    db.insert(
                    "purchase_collaboration",
                    null,
                    baseSyncValues().apply {
                        put(
                            "plan_item_sync_id",
                            planItemSyncId
                        )
                        put(
                            "estimated_amount",
                            0
                        )
                        put(
                            "actual_quantity",
                            actualQuantity
                        )
                        put(
                            "actual_amount",
                            roundMoney(
                                actualAmount
                            )
                        )
                        put(
                            "buyer_id",
                            activeBuyer.id
                        )
                        put(
                            "buyer_name",
                            activeBuyer.name
                        )
                        put(
                            "completed_by_username",
                            recorderUsername.trim()
                        )
                        put(
                            "completed_by_display_name",
                            recorderDisplayName.trim()
                        )
                        put(
                            "completed_at",
                            now
                        )
                        put(
                            "purchase_order_sync_id",
                            orderSyncId
                        )
                        put(
                            "deleted",
                            0
                        )
                    }
                )

                if (
                    insertedCollaboration <= 0
                ) {
                    return CollaborationCompleteResult(
                        false,
                        "协作采购状态保存失败"
                    )
                }
            } else {
                db.update(
                    "purchase_collaboration",
                    ContentValues().apply {
                        put(
                            "actual_quantity",
                            actualQuantity
                        )
                        put(
                            "actual_amount",
                            roundMoney(
                                actualAmount
                            )
                        )
                        put(
                            "buyer_id",
                            activeBuyer.id
                        )
                        put(
                            "buyer_name",
                            activeBuyer.name
                        )
                        put(
                            "completed_by_username",
                            recorderUsername.trim()
                        )
                        put(
                            "completed_by_display_name",
                            recorderDisplayName.trim()
                        )
                        put(
                            "completed_at",
                            now
                        )
                        put(
                            "purchase_order_sync_id",
                            orderSyncId
                        )
                        put(
                            "deleted",
                            0
                        )
                        put(
                            "sync_status",
                            2
                        )
                        put(
                            "updated_at",
                            now
                        )
                    },
                    "id=?",
                    arrayOf(
                        collaborationId.toString()
                    )
                )
            }

            db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put(
                        "status",
                        1
                    )
                    put(
                        "unit_weight_jin",
                        unitWeightJin
                    )
                    put(
                        "sync_status",
                        2
                    )
                    put(
                        "updated_at",
                        now
                    )
                },
                "id=? AND status=0 AND deleted=0",
                arrayOf(
                    itemId.toString()
                )
            )

            refreshPurchasePlanStatus(
                db,
                planId
            )

            db.setTransactionSuccessful()

            return CollaborationCompleteResult(
                true,
                "$fruitName 已完成采购并加入采购表",
                orderId
            )
        } finally {
            db.endTransaction()
        }
    }

    fun linkPurchaseOrderToCollaboration(
        orderId: Long,
        date: String,
        buyer: PartnerOption,
        lines: List<PurchaseLineInput>,
        recorderUsername: String = "",
        recorderDisplayName: String = ""
    ): Int {
        if (orderId <= 0 || lines.isEmpty()) {
            return 0
        }

        val activeBuyer =
            getPartnerById(buyer.id)
                ?: return 0

        val orderSyncId =
            getPurchaseOrderSyncId(
                writableDatabase,
                orderId
            )

        if (orderSyncId.isBlank()) {
            return 0
        }

        val targets =
            lines.mapNotNull { line ->
                val existing =
                    readableDatabase.rawQuery(
                        "SELECT ppi.id,ppi.sync_id,ppi.plan_id " +
                            "FROM purchase_plan_item ppi " +
                            "JOIN purchase_plan pp ON pp.id=ppi.plan_id " +
                            "WHERE pp.plan_date=? AND pp.deleted=0 " +
                            "AND ppi.fruit_id=? AND ppi.deleted=0 " +
                            "AND ppi.status=0 ORDER BY ppi.id LIMIT 1",
                        arrayOf(
                            date,
                            line.fruit.id.toString()
                        )
                    ).use { c ->
                        if (c.moveToFirst()) {
                            Triple(
                                c.long("id"),
                                c.str("sync_id"),
                                c.long("plan_id")
                            )
                        } else {
                            null
                        }
                    }

                val resolved =
                    existing ?: run {
                        val createdId =
                            upsertPurchaseDraftToCollaboration(
                                date = date,
                                itemId = null,
                                fruit = line.fruit,
                                quantity = line.quantity,
                                unit = line.unit,
                                estimatedAmount = line.totalCost
                            )

                        if (createdId <= 0) {
                            null
                        } else {
                            readableDatabase.rawQuery(
                                "SELECT id,sync_id,plan_id FROM purchase_plan_item " +
                                    "WHERE id=? AND deleted=0 LIMIT 1",
                                arrayOf(createdId.toString())
                            ).use { c ->
                                if (c.moveToFirst()) {
                                    Triple(
                                        c.long("id"),
                                        c.str("sync_id"),
                                        c.long("plan_id")
                                    )
                                } else {
                                    null
                                }
                            }
                        }
                    }

                resolved?.let {
                    CollaborationLinkTarget(
                        itemId = it.first,
                        itemSyncId = it.second,
                        planId = it.third,
                        line = line
                    )
                }
            }

        if (targets.isEmpty()) {
            return 0
        }

        val db = writableDatabase
        val now = System.currentTimeMillis()
        var linked = 0

        db.beginTransaction()
        try {
            targets.forEach { target ->
                val collaborationId =
                    db.rawQuery(
                        "SELECT id FROM purchase_collaboration " +
                            "WHERE plan_item_sync_id=? LIMIT 1",
                        arrayOf(target.itemSyncId)
                    ).use { c ->
                        if (c.moveToFirst()) c.long("id") else null
                    }

                val values =
                    ContentValues().apply {
                        put("estimated_amount", roundMoney(target.line.totalCost))
                        put("actual_quantity", target.line.quantity)
                        put("actual_amount", roundMoney(target.line.totalCost))
                        put("buyer_id", activeBuyer.id)
                        put("buyer_name", activeBuyer.name)
                        put("completed_by_username", recorderUsername.trim())
                        put("completed_by_display_name", recorderDisplayName.trim())
                        put("completed_at", now)
                        put("purchase_order_sync_id", orderSyncId)
                        put("deleted", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    }

                if (collaborationId == null) {
                    db.insert(
                        "purchase_collaboration",
                        null,
                        baseSyncValues().apply {
                            put("plan_item_sync_id", target.itemSyncId)
                            putAll(values)
                        }
                    )
                } else {
                    db.update(
                        "purchase_collaboration",
                        values,
                        "id=?",
                        arrayOf(collaborationId.toString())
                    )
                }

                val changed =
                    db.update(
                        "purchase_plan_item",
                        ContentValues().apply {
                            put("status", 1)
                            put("sync_status", 2)
                            put("updated_at", now)
                        },
                        "id=? AND status=0 AND deleted=0",
                        arrayOf(target.itemId.toString())
                    )

                if (changed > 0) {
                    linked++
                }
            }

            targets.map { it.planId }.distinct().forEach { planId ->
                refreshPurchasePlanStatus(db, planId)
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return linked
    }

    fun updateCompletedCollaborationPlanItem(
        itemId: Long,
        buyer: PartnerOption,
        actualQuantity: Double,
        actualAmount: Double,
        actualUnitWeightJin: Double = 0.0,
        recorderUsername: String = "",
        recorderDisplayName: String = ""
    ): CollaborationCompleteResult {
        if (actualQuantity <= 0 || actualAmount < 0) {
            return CollaborationCompleteResult(
                false,
                "实际数量必须大于0，金额不能小于0"
            )
        }

        val activeBuyer =
            getPartnerById(buyer.id)
                ?: return CollaborationCompleteResult(
                    false,
                    "采购人已失效，请重新选择"
                )

        val row =
            readableDatabase.rawQuery(
                "SELECT ppi.plan_id,ppi.fruit_id,ppi.fruit_name,ppi.unit,ppi.unit_weight_jin," +
                    "ppi.status,ppi.sync_id," +
                    "COALESCE(pc.purchase_order_sync_id,'') AS order_sync_id " +
                    "FROM purchase_plan_item ppi " +
                    "LEFT JOIN purchase_collaboration pc " +
                    "ON pc.plan_item_sync_id=ppi.sync_id AND pc.deleted=0 " +
                    "WHERE ppi.id=? AND ppi.deleted=0 LIMIT 1",
                arrayOf(itemId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    arrayOf<Any>(
                        c.long("plan_id"),
                        c.long("fruit_id"),
                        c.str("fruit_name"),
                        c.str("unit"),
                        c.dbl("unit_weight_jin"),
                        c.int("status"),
                        c.str("sync_id"),
                        c.str("order_sync_id")
                    )
                } else {
                    null
                }
            } ?: return CollaborationCompleteResult(false, "协作采购记录不存在")

        if ((row[5] as Int) != 1) {
            return CollaborationCompleteResult(false, "只有已完成采购才能修改")
        }

        val fruitId = row[1] as Long
        val orderSyncId = row[7] as String
        if (orderSyncId.isBlank()) {
            return CollaborationCompleteResult(false, "未找到对应正式采购记录")
        }

        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            val order =
                db.rawQuery(
                    "SELECT id,buyer_id FROM purchase_order " +
                        "WHERE sync_id=? AND deleted=0 LIMIT 1",
                    arrayOf(orderSyncId)
                ).use { c ->
                    if (c.moveToFirst()) {
                        c.long("id") to c.long("buyer_id")
                    } else {
                        null
                    }
                } ?: return CollaborationCompleteResult(false, "对应采购单不存在")

            val matchingCount =
                db.rawQuery(
                    "SELECT COUNT(*) AS cnt FROM purchase_item " +
                        "WHERE order_id=? AND fruit_id=? AND deleted=0",
                    arrayOf(order.first.toString(), fruitId.toString())
                ).use { c -> if (c.moveToFirst()) c.int("cnt") else 0 }

            if (matchingCount != 1) {
                return CollaborationCompleteResult(
                    false,
                    "同一采购单存在多个同名商品，请到采购历史修改"
                )
            }

            val activeItemCount =
                db.rawQuery(
                    "SELECT COUNT(*) AS cnt FROM purchase_item " +
                        "WHERE order_id=? AND deleted=0",
                    arrayOf(order.first.toString())
                ).use { c -> if (c.moveToFirst()) c.int("cnt") else 0 }

            if (activeItemCount > 1 && order.second != activeBuyer.id) {
                return CollaborationCompleteResult(
                    false,
                    "该采购单包含多个商品，采购人请到采购历史修改整单"
                )
            }

            val unitPrice = actualAmount / actualQuantity
            db.update(
                "purchase_item",
                ContentValues().apply {
                    put("quantity", actualQuantity)
                    put("total_cost", roundMoney(actualAmount))
                    put("unit_price", roundMoney(unitPrice))
                    put("unit_weight_jin", actualUnitWeightJin.coerceAtLeast(0.0))
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "order_id=? AND fruit_id=? AND deleted=0",
                arrayOf(order.first.toString(), fruitId.toString())
            )

            val newTotal =
                db.rawQuery(
                    "SELECT COALESCE(SUM(total_cost),0) AS total FROM purchase_item " +
                        "WHERE order_id=? AND deleted=0",
                    arrayOf(order.first.toString())
                ).use { c -> if (c.moveToFirst()) c.dbl("total") else 0.0 }

            db.update(
                "purchase_order",
                ContentValues().apply {
                    put("total_cost", roundMoney(newTotal))
                    if (activeItemCount == 1) {
                        put("buyer_id", activeBuyer.id)
                        put("buyer_name", activeBuyer.name)
                    }
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "id=?",
                arrayOf(order.first.toString())
            )

            db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put("unit_weight_jin", actualUnitWeightJin.coerceAtLeast(0.0))
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "id=?",
                arrayOf(itemId.toString())
            )

            db.update(
                "purchase_collaboration",
                ContentValues().apply {
                    put("actual_quantity", actualQuantity)
                    put("actual_amount", roundMoney(actualAmount))
                    put("buyer_id", activeBuyer.id)
                    put("buyer_name", activeBuyer.name)
                    if (recorderUsername.isNotBlank()) {
                        put("completed_by_username", recorderUsername.trim())
                    }
                    if (recorderDisplayName.isNotBlank()) {
                        put("completed_by_display_name", recorderDisplayName.trim())
                    }
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "plan_item_sync_id=? AND deleted=0",
                arrayOf(row[6] as String)
            )

            db.setTransactionSuccessful()
            return CollaborationCompleteResult(
                true,
                "${row[2] as String} 已更新",
                order.first
            )
        } finally {
            db.endTransaction()
        }
    }

    fun restoreCompletedCollaborationPlanItem(
        itemId: Long
    ): CollaborationCompleteResult =
        changeCompletedCollaborationState(
            itemId = itemId,
            deletePlanItem = false
        )

    fun deleteCompletedCollaborationPlanItem(
        itemId: Long
    ): CollaborationCompleteResult =
        changeCompletedCollaborationState(
            itemId = itemId,
            deletePlanItem = true
        )

    private fun changeCompletedCollaborationState(
        itemId: Long,
        deletePlanItem: Boolean
    ): CollaborationCompleteResult {
        val row =
            readableDatabase.rawQuery(
                "SELECT ppi.plan_id,ppi.fruit_id,ppi.fruit_name,ppi.status,ppi.sync_id," +
                    "COALESCE(pc.purchase_order_sync_id,'') AS order_sync_id " +
                    "FROM purchase_plan_item ppi " +
                    "LEFT JOIN purchase_collaboration pc " +
                    "ON pc.plan_item_sync_id=ppi.sync_id AND pc.deleted=0 " +
                    "WHERE ppi.id=? AND ppi.deleted=0 LIMIT 1",
                arrayOf(itemId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    arrayOf<Any>(
                        c.long("plan_id"),
                        c.long("fruit_id"),
                        c.str("fruit_name"),
                        c.int("status"),
                        c.str("sync_id"),
                        c.str("order_sync_id")
                    )
                } else {
                    null
                }
            } ?: return CollaborationCompleteResult(false, "协作采购记录不存在")

        if ((row[3] as Int) != 1) {
            return CollaborationCompleteResult(false, "该商品还没有完成采购")
        }

        val planId = row[0] as Long
        val fruitId = row[1] as Long
        val fruitName = row[2] as String
        val planItemSyncId = row[4] as String
        val orderSyncId = row[5] as String
        val db = writableDatabase
        val now = System.currentTimeMillis()

        db.beginTransaction()
        try {
            if (orderSyncId.isNotBlank()) {
                val orderId =
                    db.rawQuery(
                        "SELECT id FROM purchase_order " +
                            "WHERE sync_id=? AND deleted=0 LIMIT 1",
                        arrayOf(orderSyncId)
                    ).use { c -> if (c.moveToFirst()) c.long("id") else -1L }

                if (orderId > 0) {
                    val matchingCount =
                        db.rawQuery(
                            "SELECT COUNT(*) AS cnt FROM purchase_item " +
                                "WHERE order_id=? AND fruit_id=? AND deleted=0",
                            arrayOf(orderId.toString(), fruitId.toString())
                        ).use { c -> if (c.moveToFirst()) c.int("cnt") else 0 }

                    if (matchingCount > 1) {
                        return CollaborationCompleteResult(
                            false,
                            "同一采购单存在多个同名商品，请到采购历史处理"
                        )
                    }

                    if (matchingCount == 1) {
                        db.update(
                            "purchase_item",
                            ContentValues().apply {
                                put("deleted", 1)
                                put("sync_status", 2)
                                put("updated_at", now)
                            },
                            "order_id=? AND fruit_id=? AND deleted=0",
                            arrayOf(orderId.toString(), fruitId.toString())
                        )
                    }

                    val remaining =
                        db.rawQuery(
                            "SELECT COUNT(*) AS cnt,COALESCE(SUM(total_cost),0) AS total " +
                                "FROM purchase_item WHERE order_id=? AND deleted=0",
                            arrayOf(orderId.toString())
                        ).use { c ->
                            if (c.moveToFirst()) {
                                c.int("cnt") to c.dbl("total")
                            } else {
                                0 to 0.0
                            }
                        }

                    if (remaining.first == 0) {
                        db.update(
                            "purchase_order",
                            ContentValues().apply {
                                put("deleted", 1)
                                put("sync_status", 2)
                                put("updated_at", now)
                            },
                            "id=?",
                            arrayOf(orderId.toString())
                        )

                        db.update(
                            "purchase_activity",
                            ContentValues().apply {
                                put("deleted", 1)
                                put("sync_status", 2)
                                put("updated_at", now)
                            },
                            "order_sync_id=?",
                            arrayOf(orderSyncId)
                        )
                    } else {
                        db.update(
                            "purchase_order",
                            ContentValues().apply {
                                put("total_cost", roundMoney(remaining.second))
                                put("sync_status", 2)
                                put("updated_at", now)
                            },
                            "id=?",
                            arrayOf(orderId.toString())
                        )
                    }
                }
            }

            if (deletePlanItem) {
                db.update(
                    "purchase_plan_item",
                    ContentValues().apply {
                        put("deleted", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(itemId.toString())
                )

                db.update(
                    "purchase_collaboration",
                    ContentValues().apply {
                        put("deleted", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "plan_item_sync_id=?",
                    arrayOf(planItemSyncId)
                )
            } else {
                db.update(
                    "purchase_plan_item",
                    ContentValues().apply {
                        put("status", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(itemId.toString())
                )

                db.update(
                    "purchase_collaboration",
                    ContentValues().apply {
                        put("actual_quantity", 0)
                        put("actual_amount", 0)
                        put("buyer_id", 0)
                        put("buyer_name", "")
                        put("completed_by_username", "")
                        put("completed_by_display_name", "")
                        put("completed_at", 0)
                        put("purchase_order_sync_id", "")
                        put("deleted", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "plan_item_sync_id=?",
                    arrayOf(planItemSyncId)
                )
            }

            refreshPurchasePlanStatus(db, planId)
            db.setTransactionSuccessful()

            return CollaborationCompleteResult(
                true,
                if (deletePlanItem) {
                    "$fruitName 已删除"
                } else {
                    "$fruitName 已恢复为未完成"
                }
            )
        } finally {
            db.endTransaction()
        }
    }

    fun savePurchasePlan(
        date: String,
        lines: List<PurchasePlanLineInput>,
        note: String = ""
    ): Long {
        if (lines.isEmpty()) return -1
        val db = writableDatabase
        val now = System.currentTimeMillis()

        db.beginTransaction()
        try {
            if (lines.any { !activePurchaseFruit(db,it.fruit) }) return -1
            val existingId = db.rawQuery(
                "SELECT id FROM purchase_plan WHERE plan_date=? LIMIT 1",
                arrayOf(date)
            ).use { c -> if (c.moveToFirst()) c.long("id") else null }

            val planId = if (existingId == null) {
                db.insert("purchase_plan", null, baseSyncValues().apply {
                    put("plan_date", date)
                    put("status", 0)
                    put("note", note.trim())
                    put("deleted", 0)
                })
            } else {
                db.update(
                    "purchase_plan",
                    ContentValues().apply {
                        put("status", 0)
                        put("note", note.trim())
                        put("deleted", 0)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=?",
                    arrayOf(existingId.toString())
                )
                existingId
            }

            if (planId <= 0) return -1

            db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "plan_id=? AND deleted=0",
                arrayOf(planId.toString())
            )

            lines.forEach { line ->
                db.insert("purchase_plan_item", null, baseSyncValues().apply {
                    put("plan_id", planId)
                    put("fruit_id", line.fruit.id)
                    put("fruit_name", line.fruit.name)
                    put("quantity", line.quantity)
                    put("unit", line.unit)
                    put("unit_weight_jin", line.unitWeightJin.coerceAtLeast(0.0))
                    put("remark", line.remark.trim())
                    put("status", line.status.coerceIn(0, 2))
                    put("deleted", 0)
                })
            }

            refreshPurchasePlanStatus(db, planId)
            db.setTransactionSuccessful()
            return planId
        } finally {
            db.endTransaction()
        }
    }

    private fun refreshPurchasePlanStatus(db: SQLiteDatabase, planId: Long) {
        val counts = db.rawQuery(
            """
            SELECT
                COUNT(*) AS total,
                SUM(CASE WHEN status=0 THEN 1 ELSE 0 END) AS pending,
                SUM(CASE WHEN status=1 THEN 1 ELSE 0 END) AS purchased,
                SUM(CASE WHEN status=2 THEN 1 ELSE 0 END) AS cancelled
            FROM purchase_plan_item
            WHERE plan_id=? AND deleted=0
            """.trimIndent(),
            arrayOf(planId.toString())
        ).use { c ->
            if (c.moveToFirst()) {
                intArrayOf(
                    c.int("total"),
                    c.int("pending"),
                    c.int("purchased"),
                    c.int("cancelled")
                )
            } else intArrayOf(0, 0, 0, 0)
        }

        val total = counts[0]
        val pending = counts[1]
        val purchased = counts[2]
        val cancelled = counts[3]

        val aggregateStatus = when {
            total == 0 -> 0
            cancelled == total -> 2
            pending == 0 && purchased > 0 -> 1
            else -> 0
        }

        db.update(
            "purchase_plan",
            ContentValues().apply {
                put("status", aggregateStatus)
                put("sync_status", 2)
                put("updated_at", System.currentTimeMillis())
            },
            "id=?",
            arrayOf(planId.toString())
        )
    }

    fun updatePurchasePlanItemStatus(itemId: Long, status: Int): Boolean {
        if (status !in 0..2) return false
        val db = writableDatabase
        val planId = db.rawQuery(
            "SELECT plan_id FROM purchase_plan_item WHERE id=? AND deleted=0 LIMIT 1",
            arrayOf(itemId.toString())
        ).use { c -> if (c.moveToFirst()) c.long("plan_id") else null } ?: return false

        db.beginTransaction()
        try {
            val changed = db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put("status", status)
                    put("sync_status", 2)
                    put("updated_at", System.currentTimeMillis())
                },
                "id=? AND deleted=0",
                arrayOf(itemId.toString())
            )
            if (changed <= 0) return false
            refreshPurchasePlanStatus(db, planId)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun updatePurchasePlanStatus(planId: Long, status: Int): Boolean {
        if (status !in 0..2) return false
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val changed = db.update(
                "purchase_plan",
                ContentValues().apply {
                    put("status", status)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "id=? AND deleted=0",
                arrayOf(planId.toString())
            )
            db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put("status", status)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "plan_id=? AND deleted=0",
                arrayOf(planId.toString())
            )
            db.setTransactionSuccessful()
            return changed > 0
        } finally {
            db.endTransaction()
        }
    }

    fun deletePurchasePlan(planId: Long): Boolean {
        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            val changed = db.update(
                "purchase_plan",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "id=?",
                arrayOf(planId.toString())
            )
            db.update(
                "purchase_plan_item",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "plan_id=?",
                arrayOf(planId.toString())
            )
            db.setTransactionSuccessful()
            return changed > 0
        } finally {
            db.endTransaction()
        }
    }

    fun getRecentPurchasePlans(limit: Int = 30): List<PurchasePlanDetail> =
        readableDatabase.rawQuery(
            "SELECT plan_date FROM purchase_plan WHERE deleted=0 ORDER BY plan_date DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    getPurchasePlan(c.str("plan_date"))?.let { add(it) }
                }
            }
        }

    fun getPurchasePlansBetween(start: String?, end: String?): List<PurchasePlanDetail> {
        val where = if (start != null && end != null) "AND plan_date>=? AND plan_date<=?" else ""
        val args = if (start != null && end != null) arrayOf(start, end) else emptyArray()
        return readableDatabase.rawQuery(
            "SELECT plan_date FROM purchase_plan WHERE deleted=0 $where ORDER BY plan_date DESC",
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    getPurchasePlan(c.str("plan_date"))?.let { add(it) }
                }
            }
        }
    }

    fun getPurchaseOrders(
        limit: Int = 100
    ): List<PurchaseOrderDetail> {
        val orders =
            readableDatabase.rawQuery(
                "SELECT * FROM purchase_order " +
                    "WHERE deleted=0 " +
                    "ORDER BY date DESC,created_at DESC,id DESC " +
                    "LIMIT ?",
                arrayOf(
                    limit.toString()
                )
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            order(c)
                        )
                    }
                }
            }

        return orders.map {
            row ->
            PurchaseOrderDetail(
                order = row,
                items =
                    getPurchaseItems(
                        row.id
                    ),
                activity =
                    getPurchaseActivity(
                        row.id
                    )
            )
        }
    }

    fun getPurchaseOrdersForDate(
        date: String
    ): List<PurchaseOrderDetail> {
        val orders =
            readableDatabase.rawQuery(
                "SELECT * FROM purchase_order " +
                    "WHERE date=? AND deleted=0 " +
                    "ORDER BY created_at DESC,id DESC",
                arrayOf(
                    date
                )
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            order(c)
                        )
                    }
                }
            }

        return orders.map {
            row ->
            PurchaseOrderDetail(
                order = row,
                items =
                    getPurchaseItems(
                        row.id
                    ),
                activity =
                    getPurchaseActivity(
                        row.id
                    )
            )
        }
    }


    fun getRecentPurchaseOrdersBeforeDate(
        beforeDateExclusive: String,
        dayLimit: Int = 7
    ): List<PurchaseOrderDetail> {
        if (
            beforeDateExclusive.isBlank() ||
            dayLimit <= 0
        ) {
            return emptyList()
        }

        val dates =
            readableDatabase.rawQuery(
                """
                SELECT DISTINCT date
                FROM purchase_order
                WHERE
                    deleted=0
                    AND date<?
                ORDER BY date DESC
                LIMIT ?
                """.trimIndent(),
                arrayOf(
                    beforeDateExclusive,
                    dayLimit.toString()
                )
            ).use {
                c ->
                buildList {
                    while (c.moveToNext()) {
                        add(c.str("date"))
                    }
                }
            }

        if (dates.isEmpty()) {
            return emptyList()
        }

        val placeholders =
            dates.joinToString(",") {
                "?"
            }

        val orders =
            readableDatabase.rawQuery(
                """
                SELECT *
                FROM purchase_order
                WHERE
                    deleted=0
                    AND date IN($placeholders)
                ORDER BY
                    date DESC,
                    created_at DESC,
                    id DESC
                """.trimIndent(),
                dates.toTypedArray()
            ).use {
                c ->
                buildList {
                    while (c.moveToNext()) {
                        add(order(c))
                    }
                }
            }

        return orders.map {
            row ->
            PurchaseOrderDetail(
                order = row,
                items =
                    getPurchaseItems(
                        row.id
                    ),
                activity =
                    getPurchaseActivity(
                        row.id
                    )
            )
        }
    }

    fun getRecentPurchaseOrdersByDays(
        dayLimit: Int = 7
    ): List<PurchaseOrderDetail> {
        if (dayLimit <= 0) {
            return emptyList()
        }

        val dates =
            readableDatabase.rawQuery(
                """
                SELECT DISTINCT date
                FROM purchase_order
                WHERE deleted=0
                ORDER BY date DESC
                LIMIT ?
                """.trimIndent(),
                arrayOf(
                    dayLimit.toString()
                )
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            c.str(
                                "date"
                            )
                        )
                    }
                }
            }

        if (dates.isEmpty()) {
            return emptyList()
        }

        val placeholders =
            dates.joinToString(
                ","
            ) {
                "?"
            }

        val orders =
            readableDatabase.rawQuery(
                """
                SELECT *
                FROM purchase_order
                WHERE
                    deleted=0
                    AND date IN($placeholders)
                ORDER BY
                    date DESC,
                    created_at DESC,
                    id DESC
                """.trimIndent(),
                dates.toTypedArray()
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            order(c)
                        )
                    }
                }
            }

        return orders.map {
            row ->
            PurchaseOrderDetail(
                order = row,
                items =
                    getPurchaseItems(
                        row.id
                    ),
                activity =
                    getPurchaseActivity(
                        row.id
                    )
            )
        }
    }

    fun getPurchaseOrdersBetween(
        start: String?,
        end: String?
    ): List<PurchaseOrderDetail> {
        val where =
            if (
                start != null &&
                end != null
            ) {
                "AND date>=? AND date<=?"
            } else {
                ""
            }

        val args =
            if (
                start != null &&
                end != null
            ) {
                arrayOf(
                    start,
                    end
                )
            } else {
                emptyArray()
            }

        val orders =
            readableDatabase.rawQuery(
                "SELECT * FROM purchase_order " +
                    "WHERE deleted=0 $where " +
                    "ORDER BY date DESC,created_at DESC,id DESC",
                args
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            order(c)
                        )
                    }
                }
            }

        return orders.map {
            row ->
            PurchaseOrderDetail(
                order = row,
                items =
                    getPurchaseItems(
                        row.id
                    ),
                activity =
                    getPurchaseActivity(
                        row.id
                    )
            )
        }
    }

    fun getDuplicatePurchases(
        date: String,
        fruitIds: List<Long>,
        excludeOrderId: Long? = null
    ): List<PurchaseDuplicateRecord> {
        val ids =
            fruitIds
                .distinct()
                .filter {
                    it > 0
                }

        if (ids.isEmpty()) {
            return emptyList()
        }

        val placeholders =
            ids.joinToString(
                ","
            ) {
                "?"
            }

        val args =
            buildList {
                add(date)
                ids.forEach {
                    add(
                        it.toString()
                    )
                }
                excludeOrderId
                    ?.let {
                        add(
                            it.toString()
                        )
                    }
            }

        val exclude =
            if (
                excludeOrderId != null
            ) {
                "AND po.id<>?"
            } else {
                ""
            }

        return readableDatabase.rawQuery(
            """
            SELECT
                po.id AS order_id,
                po.date,
                po.buyer_name,
                pi.fruit_id,
                pi.fruit_name,
                pi.unit,
                pi.quantity,
                pi.total_cost,
                pi.unit_price,
                COALESCE(
                    pa.purchase_type,
                    'PLANNED'
                ) AS purchase_type,
                po.created_at
            FROM purchase_item pi
            JOIN purchase_order po
              ON po.id=pi.order_id
            LEFT JOIN purchase_activity pa
              ON pa.order_sync_id=po.sync_id
             AND pa.deleted=0
            WHERE
                po.date=?
                AND po.deleted=0
                AND pi.deleted=0
                AND pi.fruit_id IN($placeholders)
                $exclude
            ORDER BY
                po.created_at DESC,
                po.id DESC
            """.trimIndent(),
            args.toTypedArray()
        ).use {
            c ->
            buildList {
                while (
                    c.moveToNext()
                ) {
                    add(
                        PurchaseDuplicateRecord(
                            orderId =
                                c.long(
                                    "order_id"
                                ),
                            date =
                                c.str(
                                    "date"
                                ),
                            buyerName =
                                c.str(
                                    "buyer_name"
                                ),
                            fruitId =
                                c.long(
                                    "fruit_id"
                                ),
                            fruitName =
                                c.str(
                                    "fruit_name"
                                ),
                            unit =
                                c.str(
                                    "unit"
                                ),
                            quantity =
                                c.dbl(
                                    "quantity"
                                ),
                            totalCost =
                                c.dbl(
                                    "total_cost"
                                ),
                            unitPrice =
                                c.dbl(
                                    "unit_price"
                                ),
                            purchaseType =
                                PurchaseTypes
                                    .normalize(
                                        c.str(
                                            "purchase_type"
                                        )
                                    ),
                            createdAt =
                                c.long(
                                    "created_at"
                                )
                        )
                    )
                }
            }
        }
    }

    private fun getPurchaseActivity(
        orderId: Long
    ): PurchaseActivityMeta? =
        readableDatabase.rawQuery(
            """
            SELECT pa.*
            FROM purchase_activity pa
            JOIN purchase_order po
              ON po.sync_id=pa.order_sync_id
            WHERE
                po.id=?
                AND pa.deleted=0
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                orderId.toString()
            )
        ).use {
            c ->
            if (
                c.moveToFirst()
            ) {
                PurchaseActivityMeta(
                    id =
                        c.long(
                            "id"
                        ),
                    orderSyncId =
                        c.str(
                            "order_sync_id"
                        ),
                    purchaseType =
                        PurchaseTypes
                            .normalize(
                                c.str(
                                    "purchase_type"
                                )
                            ),
                    recorderUsername =
                        c.str(
                            "recorder_username"
                        ),
                    recorderDisplayName =
                        c.str(
                            "recorder_display_name"
                        ),
                    createdAt =
                        c.long(
                            "created_at"
                        ),
                    updatedAt =
                        c.long(
                            "updated_at"
                        )
                )
            } else {
                null
            }
        }

    private fun getPurchaseOrderSyncId(
        db: SQLiteDatabase,
        orderId: Long
    ): String =
        db.rawQuery(
            "SELECT sync_id " +
                "FROM purchase_order " +
                "WHERE id=? LIMIT 1",
            arrayOf(
                orderId.toString()
            )
        ).use {
            c ->
            if (
                c.moveToFirst()
            ) {
                c.str(
                    "sync_id"
                )
            } else {
                ""
            }
        }

    private fun upsertPurchaseActivity(
        db: SQLiteDatabase,
        orderId: Long,
        purchaseType: String,
        recorderUsername: String,
        recorderDisplayName: String
    ) {
        val orderSyncId =
            getPurchaseOrderSyncId(
                db,
                orderId
            )

        if (
            orderSyncId
                .isBlank()
        ) {
            return
        }

        val normalizedType =
            PurchaseTypes
                .normalize(
                    purchaseType
                )

        val existing =
            db.rawQuery(
                """
                SELECT
                    id,
                    recorder_username,
                    recorder_display_name
                FROM purchase_activity
                WHERE order_sync_id=?
                LIMIT 1
                """.trimIndent(),
                arrayOf(
                    orderSyncId
                )
            ).use {
                c ->
                if (
                    c.moveToFirst()
                ) {
                    Triple(
                        c.long(
                            "id"
                        ),
                        c.str(
                            "recorder_username"
                        ),
                        c.str(
                            "recorder_display_name"
                        )
                    )
                } else {
                    null
                }
            }

        if (existing == null) {
            db.insertOrThrow(
                "purchase_activity",
                null,
                baseSyncValues().apply {
                    put(
                        "order_sync_id",
                        orderSyncId
                    )
                    put(
                        "purchase_type",
                        normalizedType
                    )
                    put(
                        "recorder_username",
                        recorderUsername
                            .trim()
                    )
                    put(
                        "recorder_display_name",
                        recorderDisplayName
                            .trim()
                    )
                    put(
                        "deleted",
                        0
                    )
                }
            )
        } else {
            val now =
                System.currentTimeMillis()

            db.update(
                "purchase_activity",
                ContentValues().apply {
                    put(
                        "purchase_type",
                        normalizedType
                    )

                    if (
                        existing.second
                            .isBlank() &&
                        recorderUsername
                            .isNotBlank()
                    ) {
                        put(
                            "recorder_username",
                            recorderUsername
                                .trim()
                        )
                    }

                    if (
                        existing.third
                            .isBlank() &&
                        recorderDisplayName
                            .isNotBlank()
                    ) {
                        put(
                            "recorder_display_name",
                            recorderDisplayName
                                .trim()
                        )
                    }

                    put(
                        "deleted",
                        0
                    )
                    put(
                        "sync_status",
                        2
                    )
                    put(
                        "updated_at",
                        now
                    )
                },
                "id=?",
                arrayOf(
                    existing.first
                        .toString()
                )
            )
        }
    }

    private fun getPurchaseItems(orderId: Long): List<PurchaseItemRecord> = readableDatabase.rawQuery(
        "SELECT * FROM purchase_item WHERE order_id=? AND deleted=0 ORDER BY id", arrayOf(orderId.toString())
    ).use { c -> buildList {
        while (c.moveToNext()) add(PurchaseItemRecord(
            c.long("id"), c.long("order_id"), c.long("fruit_id"), c.str("fruit_name"), c.str("unit"),
            c.dbl("quantity"), c.dbl("total_cost"), c.dbl("unit_price"), c.dbl("unit_weight_jin")
        ))
    } }

    /**
     * Repairs historical device-local purchase_item.order_id references without
     * producing new cloud changes. V1.4.7.50 and earlier could overwrite the
     * local parent id with another device's numeric id during sync. Collaborative
     * purchase rows have deterministic sync ids, so they can always be restored;
     * generic rows can also be restored when a remote-id map is available.
     */
    private fun repairPurchaseItemOrderLinks() {
        val db = writableDatabase
        runCatching {
            ensureSyncRemoteIdMap(db)
            setRemoteApply(db, true)
            try {
                db.execSQL(
                    """
                    UPDATE purchase_item
                    SET order_id=(
                        SELECT po.id
                        FROM purchase_order po
                        WHERE po.sync_id=
                            'collab-order-' ||
                            substr(purchase_item.sync_id, length('collab-item-') + 1)
                        LIMIT 1
                    )
                    WHERE deleted=0
                      AND sync_id LIKE 'collab-item-%'
                      AND EXISTS(
                          SELECT 1
                          FROM purchase_order po
                          WHERE po.sync_id=
                              'collab-order-' ||
                              substr(purchase_item.sync_id, length('collab-item-') + 1)
                            AND po.deleted=0
                      )
                      AND order_id<>(
                          SELECT po.id
                          FROM purchase_order po
                          WHERE po.sync_id=
                              'collab-order-' ||
                              substr(purchase_item.sync_id, length('collab-item-') + 1)
                          LIMIT 1
                      )
                    """.trimIndent()
                )

                db.execSQL(
                    """
                    UPDATE purchase_item
                    SET order_id=(
                        SELECT m.local_id
                        FROM sync_remote_id_map m
                        WHERE m.parent_table='purchase_order'
                          AND m.remote_id=purchase_item.order_id
                        ORDER BY m.updated_at DESC
                        LIMIT 1
                    )
                    WHERE deleted=0
                      AND NOT EXISTS(
                          SELECT 1 FROM purchase_order po
                          WHERE po.id=purchase_item.order_id
                      )
                      AND EXISTS(
                          SELECT 1
                          FROM sync_remote_id_map m
                          WHERE m.parent_table='purchase_order'
                            AND m.remote_id=purchase_item.order_id
                      )
                    """.trimIndent()
                )
            } finally {
                setRemoteApply(db, false)
            }
        }
    }

    private fun inventorySyncId(
        date: String,
        fruitId: Long,
        unit: String
    ): String =
        UUID.nameUUIDFromBytes(
            (ledgerId + "|inventory_snapshot|" + date + "|" + fruitId + "|" + unit.trim())
                .toByteArray(Charsets.UTF_8)
        ).toString()

    fun getInventoryDayItems(date: String): List<InventoryDayItemRecord> {
        repairPurchaseItemOrderLinks()

        data class InventoryKey(
            val fruitId: Long,
            val unit: String
        )

        data class InventorySource(
            val fruitId: Long,
            val fruitName: String,
            val unit: String,
            val quantity: Double,
            val lossQuantity: Double = 0.0
        )

        val purchased =
            readableDatabase.rawQuery(
                """
                SELECT
                    pi.fruit_id,
                    MAX(pi.fruit_name) AS fruit_name,
                    pi.unit,
                    COALESCE(SUM(pi.quantity),0) AS quantity
                FROM purchase_item pi
                JOIN purchase_order po ON po.id=(
                    CASE
                        WHEN pi.sync_id LIKE 'collab-item-%' THEN
                            COALESCE(
                                (
                                    SELECT p2.id
                                    FROM purchase_order p2
                                    WHERE p2.sync_id=
                                        'collab-order-' ||
                                        substr(pi.sync_id, length('collab-item-') + 1)
                                    LIMIT 1
                                ),
                                pi.order_id
                            )
                        ELSE pi.order_id
                    END
                )
                WHERE po.date=?
                  AND po.deleted=0
                  AND pi.deleted=0
                  AND TRIM(pi.fruit_name)<>'总价'
                GROUP BY pi.fruit_id,pi.unit
                ORDER BY MIN(pi.id)
                """.trimIndent(),
                arrayOf(date)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(
                            InventorySource(
                                fruitId = c.long("fruit_id"),
                                fruitName = c.str("fruit_name"),
                                unit = c.str("unit"),
                                quantity = c.dbl("quantity")
                            )
                        )
                    }
                }
            }

        val previous = linkedMapOf<InventoryKey, InventorySource>()
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,fruit_name,unit,remaining_quantity
            FROM inventory_snapshot
            WHERE date<? AND deleted=0
            ORDER BY date DESC,id DESC
            """.trimIndent(),
            arrayOf(date)
        ).use { c ->
            while (c.moveToNext()) {
                val key = InventoryKey(c.long("fruit_id"), c.str("unit"))
                if (!previous.containsKey(key)) {
                    previous[key] =
                        InventorySource(
                            fruitId = c.long("fruit_id"),
                            fruitName = c.str("fruit_name"),
                            unit = c.str("unit"),
                            quantity = c.dbl("remaining_quantity")
                        )
                }
            }
        }

        val current = linkedMapOf<InventoryKey, InventorySource>()
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,fruit_name,unit,remaining_quantity,loss_quantity
            FROM inventory_snapshot
            WHERE date=? AND deleted=0
            ORDER BY id
            """.trimIndent(),
            arrayOf(date)
        ).use { c ->
            while (c.moveToNext()) {
                val key = InventoryKey(c.long("fruit_id"), c.str("unit"))
                current[key] =
                    InventorySource(
                        fruitId = c.long("fruit_id"),
                        fruitName = c.str("fruit_name"),
                        unit = c.str("unit"),
                        quantity = c.dbl("remaining_quantity"),
                        lossQuantity = c.dbl("loss_quantity").coerceAtLeast(0.0)
                    )
            }
        }

        val purchasedMap =
            purchased.associateBy { InventoryKey(it.fruitId, it.unit) }
        val keys = linkedSetOf<InventoryKey>()
        purchased.forEach { keys += InventoryKey(it.fruitId, it.unit) }
        previous.forEach { (key, value) ->
            if (value.quantity > 0.000001) keys += key
        }
        current.keys.forEach { keys += it }

        return keys.mapNotNull { key ->
            val purchase = purchasedMap[key]
            val prior = previous[key]
            val saved = current[key]
            val fruitName =
                purchase?.fruitName
                    ?: saved?.fruitName
                    ?: prior?.fruitName
                    ?: return@mapNotNull null
            if (fruitName.trim() == "总价") return@mapNotNull null

            val opening = (prior?.quantity ?: 0.0).coerceAtLeast(0.0)
            val purchasedQuantity = (purchase?.quantity ?: 0.0).coerceAtLeast(0.0)
            // V1.4.7.56：未盘点时“剩余库存”默认 0。
            // 不再默认成可售合计，避免每天都要手动清零；已保存历史值仍原样读取。
            val remaining =
                saved?.quantity?.coerceAtLeast(0.0)
                    ?: 0.0
            val cost = getEffectiveUnitCost(key.fruitId, fruitName, key.unit, date)
            val retail = getDailyRetailPrice(date, key.fruitId, fruitName)
            val unitWeight = getLatestUnitWeightJin(key.fruitId, key.unit, date)

            InventoryDayItemRecord(
                fruitId = key.fruitId,
                fruitName = fruitName,
                unit = key.unit,
                openingQuantity = opening,
                purchasedQuantity = purchasedQuantity,
                lossQuantity = saved?.lossQuantity?.coerceAtLeast(0.0) ?: 0.0,
                remainingQuantity = remaining,
                saved = saved != null,
                effectiveUnitCost = cost.unitCost,
                costSource = cost.source,
                retailPricePerJin = retail?.pricePerJin,
                unitWeightJin = unitWeight,
                retailPriceUnit = retail?.priceUnit ?: "斤"
            )
        }.sortedWith(
            compareByDescending<InventoryDayItemRecord> { it.purchasedQuantity > 0.000001 }
                .thenBy { it.fruitName }
                .thenBy { it.unit }
        )
    }

    fun getLatestInventorySnapshotBefore(
        date: String
    ): InventoryImportSnapshot? {
        if (runCatching { LocalDate.parse(date) }.isFailure) return null

        val snapshotDate =
            readableDatabase.rawQuery(
                """
                SELECT MAX(i.date) AS snapshot_date
                FROM inventory_snapshot i
                JOIN fruit f ON f.id=i.fruit_id
                WHERE i.date<?
                  AND i.deleted=0
                  AND f.deleted=0
                  AND TRIM(i.fruit_name)<>'总价'
                """.trimIndent(),
                arrayOf(date)
            ).use { c ->
                if (c.moveToFirst()) c.str("snapshot_date").takeIf { it.isNotBlank() } else null
            } ?: return null

        val items =
            readableDatabase.rawQuery(
                """
                SELECT i.fruit_id,i.fruit_name,i.unit,i.remaining_quantity
                FROM inventory_snapshot i
                JOIN fruit f ON f.id=i.fruit_id
                WHERE i.date=?
                  AND i.deleted=0
                  AND f.deleted=0
                  AND TRIM(i.fruit_name)<>'总价'
                ORDER BY i.id
                """.trimIndent(),
                arrayOf(snapshotDate)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(
                            InventoryImportItemRecord(
                                fruitId = c.long("fruit_id"),
                                fruitName = c.str("fruit_name"),
                                unit = c.str("unit").ifBlank { "件" },
                                remainingQuantity = c.dbl("remaining_quantity").coerceAtLeast(0.0)
                            )
                        )
                    }
                }
            }

        if (items.isEmpty()) return null
        return InventoryImportSnapshot(snapshotDate, items)
    }

    fun getLatestPurchaseUnitPrice(
        fruitId: Long,
        unit: String,
        onOrBeforeDate: String
    ): Double? {
        if (fruitId <= 0L || unit.isBlank()) return null
        if (runCatching { LocalDate.parse(onOrBeforeDate) }.isFailure) return null

        return readableDatabase.rawQuery(
            """
            SELECT
                CASE
                    WHEN pi.unit_price>0.000001 THEN pi.unit_price
                    WHEN pi.quantity>0.000001 AND pi.total_cost>0.000001
                        THEN pi.total_cost/pi.quantity
                    ELSE NULL
                END AS effective_unit_price
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.fruit_id=?
              AND pi.unit=?
              AND po.date<=?
              AND pi.deleted=0
              AND po.deleted=0
              AND TRIM(pi.fruit_name)<>'总价'
              AND (
                    pi.unit_price>0.000001
                    OR (pi.quantity>0.000001 AND pi.total_cost>0.000001)
                  )
            ORDER BY po.date DESC,po.created_at DESC,pi.id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                fruitId.toString(),
                unit.trim(),
                onOrBeforeDate
            )
        ).use { c ->
            if (c.moveToFirst()) {
                c.dbl("effective_unit_price").takeIf { it > 0.000001 }
            } else {
                null
            }
        }
    }


    fun getFruitSeasonCategories(): List<String> =
        readableDatabase.rawQuery(
            "SELECT DISTINCT category FROM fruit_season_catalog WHERE deleted=0 AND enabled=1 ORDER BY category",
            null
        ).use { c -> buildList { while (c.moveToNext()) add(c.str("category")) } }

    fun getFruitSeasonOverviews(
        search: String = "",
        category: String = ""
    ): List<FruitSeasonOverviewRecord> {
        val cleanSearch = search.trim()
        val cleanCategory = category.trim()
        val args = mutableListOf<String>()
        val where = StringBuilder(" WHERE c.deleted=0 AND c.enabled=1 ")
        if (cleanCategory.isNotBlank()) {
            where.append(" AND c.category=? ")
            args += cleanCategory
        }
        if (cleanSearch.isNotBlank()) {
            where.append(" AND (c.standard_name LIKE ? OR c.variety LIKE ? OR EXISTS(SELECT 1 FROM fruit_alias a WHERE a.catalog_sync_id=c.sync_id AND a.deleted=0 AND a.alias LIKE ?)) ")
            repeat(3) { args += "%$cleanSearch%" }
        }
        val catalogs = readableDatabase.rawQuery(
            "SELECT c.id,c.sync_id,c.standard_name,c.category,c.variety,c.description,c.seed_version,c.enabled FROM fruit_season_catalog c" + where + " ORDER BY c.category,c.standard_name",
            args.toTypedArray()
        ).use { c -> buildList {
            while (c.moveToNext()) add(FruitSeasonCatalogRecord(
                c.long("id"), c.str("sync_id"), c.str("standard_name"), c.str("category"),
                c.str("variety"), c.str("description"), c.int("seed_version"), c.int("enabled") == 1
            ))
        }}
        if (catalogs.isEmpty()) return emptyList()
        val ids = catalogs.map { it.syncId }.toSet()
        val aliases = mutableMapOf<String, MutableList<String>>()
        readableDatabase.rawQuery("SELECT catalog_sync_id,alias FROM fruit_alias WHERE deleted=0 ORDER BY alias", null).use { c ->
            while (c.moveToNext()) if (c.str("catalog_sync_id") in ids) aliases.getOrPut(c.str("catalog_sync_id")) { mutableListOf() }.add(c.str("alias"))
        }
        val regions = mutableMapOf<String, MutableList<FruitSeasonRegionRecord>>()
        readableDatabase.rawQuery("SELECT * FROM fruit_season_region WHERE deleted=0 ORDER BY country,province,region", null).use { c ->
            while (c.moveToNext()) {
                val cid = c.str("catalog_sync_id"); if (cid !in ids) continue
                regions.getOrPut(cid) { mutableListOf() }.add(fruitSeasonRegionFromCursor(c))
            }
        }
        val profiles = mutableMapOf<String, FruitProfileRecord>()
        readableDatabase.rawQuery("SELECT * FROM fruit_profile WHERE deleted=0", null).use { c ->
            while (c.moveToNext()) { val cid=c.str("catalog_sync_id"); if (cid in ids) profiles[cid]=fruitProfileFromCursor(c) }
        }
        val links = mutableMapOf<String, MutableList<FruitOption>>()
        readableDatabase.rawQuery("SELECT id,name,default_unit,season_catalog_sync_id FROM fruit WHERE enabled=1 AND deleted=0 AND COALESCE(season_catalog_sync_id,'')<>'' ORDER BY sort_order,id", null).use { c ->
            while (c.moveToNext()) { val cid=c.str("season_catalog_sync_id"); if (cid in ids) links.getOrPut(cid){mutableListOf()}.add(FruitOption(c.long("id"),c.str("name"),c.str("default_unit"))) }
        }
        return catalogs.map { FruitSeasonOverviewRecord(it, aliases[it.syncId].orEmpty(), regions[it.syncId].orEmpty(), profiles[it.syncId], links[it.syncId].orEmpty()) }
    }

    fun getFruitSeasonOverview(catalogSyncId: String): FruitSeasonOverviewRecord? =
        getFruitSeasonOverviews().firstOrNull { it.catalog.syncId == catalogSyncId }

    fun updateFruitSeasonRegion(
        id: Long,
        country: String,
        province: String,
        region: String,
        cultivation: String,
        earlyStart: String,
        peakStart: String,
        highStart: String,
        highEnd: String,
        peakEnd: String,
        lateEnd: String,
        sourceName: String,
        sourceUrl: String,
        confidence: String,
        note: String
    ): Boolean = writableDatabase.update(
        "fruit_season_region",
        ContentValues().apply {
            put("country", country.trim()); put("province", province.trim()); put("region", region.trim())
            put("cultivation", cultivation.trim()); put("early_start", earlyStart.trim()); put("peak_start", peakStart.trim())
            put("high_start", highStart.trim()); put("high_end", highEnd.trim()); put("peak_end", peakEnd.trim()); put("late_end", lateEnd.trim())
            put("source_name", sourceName.trim()); put("source_url", sourceUrl.trim()); put("confidence", confidence.trim().ifBlank { "MEDIUM" })
            put("note", note.trim()); put("manual_override", 1); put("verified_at", LocalDate.now().toString())
            put("sync_status", 2); put("updated_at", System.currentTimeMillis())
        },
        "id=? AND deleted=0", arrayOf(id.toString())
    ) > 0

    fun setFruitSeasonLink(fruitId: Long, catalogSyncId: String): Boolean =
        writableDatabase.update(
            "fruit",
            ContentValues().apply {
                put("season_catalog_sync_id", catalogSyncId.trim())
                put("sync_status", 2); put("updated_at", System.currentTimeMillis())
            },
            "id=?", arrayOf(fruitId.toString())
        ) > 0

    fun addFruitSeasonCatalog(
        standardName: String,
        category: String,
        variety: String,
        description: String = ""
    ): String? {
        val clean = standardName.trim(); if (clean.isBlank()) return null
        val syncId = UUID.randomUUID().toString()
        val id = writableDatabase.insertWithOnConflict(
            "fruit_season_catalog", null,
            baseSyncValues().apply {
                put("standard_name", clean); put("category", category.trim().ifBlank { "其他" })
                put("variety", variety.trim()); put("description", description.trim()); put("seed_version", 0)
                put("enabled", 1); put("deleted", 0); put("sync_id", syncId)
            }, SQLiteDatabase.CONFLICT_IGNORE
        )
        return if (id > 0) syncId else null
    }

    fun addFruitSeasonRegion(
        catalogSyncId: String,
        catalogName: String,
        country: String = "中国",
        province: String = "",
        region: String = ""
    ): Long = writableDatabase.insertWithOnConflict(
        "fruit_season_region", null,
        baseSyncValues().apply {
            put("catalog_sync_id", catalogSyncId); put("catalog_name", catalogName)
            put("country", country); put("province", province); put("region", region); put("cultivation", "露天/常规")
            put("early_start", ""); put("peak_start", ""); put("high_start", ""); put("high_end", ""); put("peak_end", ""); put("late_end", "")
            put("note", ""); put("source_name", "人工补录"); put("source_url", ""); put("confidence", "MEDIUM")
            put("manual_override", 1); put("verified_at", LocalDate.now().toString()); put("deleted", 0)
        }, SQLiteDatabase.CONFLICT_IGNORE
    )

    private fun fruitSeasonRegionFromCursor(c: Cursor) = FruitSeasonRegionRecord(
        c.long("id"), c.str("sync_id"), c.str("catalog_sync_id"), c.str("catalog_name"),
        c.str("country"), c.str("province"), c.str("region"), c.str("cultivation"),
        c.str("early_start"), c.str("peak_start"), c.str("high_start"), c.str("high_end"),
        c.str("peak_end"), c.str("late_end"), c.str("note"), c.str("source_name"), c.str("source_url"),
        c.str("confidence"), c.int("manual_override") == 1, c.str("verified_at")
    )

    private fun fruitProfileFromCursor(c: Cursor) = FruitProfileRecord(
        c.str("catalog_sync_id"), c.str("catalog_name"), c.str("storage_level"), c.int("room_days"),
        c.int("cold_days"), c.str("damage_level"), c.str("transport_level"), c.str("common_unit"),
        c.str("package_spec"), c.str("weight_range"), c.str("sweetness_note"), c.str("note")
    )

    private fun deterministicSyncId(kind: String, key: String): String =
        UUID.nameUUIDFromBytes((ledgerId + "|" + kind + "|" + key).toByteArray(Charsets.UTF_8)).toString()

    fun getEffectiveUnitCost(
        fruitId: Long,
        fruitName: String,
        unit: String,
        onOrBeforeDate: String
    ): EffectiveCostRecord {
        val purchasePrice = getLatestPurchaseUnitPrice(fruitId, unit, onOrBeforeDate)
        if (purchasePrice != null && purchasePrice > 0.000001) {
            val sourceDate = readableDatabase.rawQuery(
                """
                SELECT po.date FROM purchase_item pi
                JOIN purchase_order po ON po.id=pi.order_id
                WHERE pi.fruit_id=? AND pi.unit=? AND po.date<=?
                  AND pi.deleted=0 AND po.deleted=0
                  AND (pi.unit_price>0.000001 OR (pi.quantity>0.000001 AND pi.total_cost>0.000001))
                ORDER BY po.date DESC,po.created_at DESC,pi.id DESC LIMIT 1
                """.trimIndent(),
                arrayOf(fruitId.toString(), unit.trim(), onOrBeforeDate)
            ).use { c -> if (c.moveToFirst()) c.str("date") else "" }
            return EffectiveCostRecord(purchasePrice, "PURCHASE", sourceDate.takeIf { it.isNotBlank() })
        }
        val manual = readableDatabase.rawQuery(
            "SELECT manual_unit_cost FROM product_cost_reference WHERE fruit_id=? AND unit=? AND deleted=0 LIMIT 1",
            arrayOf(fruitId.toString(), unit.trim())
        ).use { c -> if (c.moveToFirst()) c.dbl("manual_unit_cost").takeIf { it > 0.000001 } else null }
        return if (manual != null) EffectiveCostRecord(manual, "MANUAL", null)
        else EffectiveCostRecord(null, "NONE", null)
    }

    fun saveManualCostReference(fruitId: Long, fruitName: String, unit: String, unitCost: Double): Boolean {
        if (fruitId <= 0L || unit.isBlank() || !unitCost.isFinite() || unitCost < 0) return false
        val db = writableDatabase
        val cleanUnit = unit.trim()
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("fruit_name", fruitName.trim())
            put("manual_unit_cost", unitCost.coerceAtLeast(0.0))
            put("deleted", 0)
            put("sync_status", 2)
            put("updated_at", now)
        }
        val changed = db.update("product_cost_reference", values, "fruit_id=? AND unit=?", arrayOf(fruitId.toString(), cleanUnit))
        if (changed > 0) return true
        return db.insert("product_cost_reference", null, ContentValues(values).apply {
            put("fruit_id", fruitId)
            put("unit", cleanUnit)
            put("sync_id", deterministicSyncId("product_cost_reference", "$fruitId|$cleanUnit"))
            put("sync_status", 0)
            put("row_version", 1)
            put("modified_by", deviceId)
            put("created_at", now)
        }) > 0
    }

    fun getDailyRetailPrice(date: String, fruitId: Long, fruitName: String = ""): DailyRetailPriceRecord? {
        if (fruitId <= 0L) return null
        val exact = readableDatabase.rawQuery(
            "SELECT date,fruit_name,price_per_jin,price_unit FROM daily_retail_price WHERE date=? AND fruit_id=? AND deleted=0 LIMIT 1",
            arrayOf(date, fruitId.toString())
        ).use { c ->
            if (c.moveToFirst()) DailyRetailPriceRecord(c.str("date"), fruitId, c.str("fruit_name").ifBlank { fruitName }, c.dbl("price_per_jin"), false, c.str("price_unit").ifBlank { "斤" }) else null
        }
        if (exact != null) return exact
        return readableDatabase.rawQuery(
            "SELECT date,fruit_name,price_per_jin,price_unit FROM daily_retail_price WHERE date<? AND fruit_id=? AND deleted=0 AND price_per_jin>0 ORDER BY date DESC,id DESC LIMIT 1",
            arrayOf(date, fruitId.toString())
        ).use { c ->
            if (c.moveToFirst()) DailyRetailPriceRecord(date, fruitId, c.str("fruit_name").ifBlank { fruitName }, c.dbl("price_per_jin"), true, c.str("price_unit").ifBlank { "斤" }) else null
        }
    }

    fun saveDailyRetailPrice(
        date: String, fruitId: Long, fruitName: String,
        pricePerJin: Double, priceUnit: String = "斤"
    ): Boolean {
        val cleanUnit = priceUnit.trim()
        if (runCatching { LocalDate.parse(date) }.isFailure || fruitId <= 0L ||
            !pricePerJin.isFinite() || pricePerJin < 0 || cleanUnit.isBlank() || cleanUnit.length > 16) return false
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val values = ContentValues().apply {
            put("fruit_name", fruitName.trim())
            put("price_per_jin", pricePerJin.coerceAtLeast(0.0))
            put("price_unit", cleanUnit)
            put("deleted", 0)
            put("sync_status", 2)
            put("updated_at", now)
        }
        val changed = db.update("daily_retail_price", values, "date=? AND fruit_id=?", arrayOf(date, fruitId.toString()))
        if (changed > 0) return true
        return db.insert("daily_retail_price", null, ContentValues(values).apply {
            put("date", date)
            put("fruit_id", fruitId)
            put("sync_id", deterministicSyncId("daily_retail_price", "$date|$fruitId"))
            put("sync_status", 0)
            put("row_version", 1)
            put("modified_by", deviceId)
            put("created_at", now)
        }) > 0
    }

    fun getLatestUnitWeightJin(fruitId: Long, unit: String, onOrBeforeDate: String): Double? {
        if (fruitId <= 0L || unit.isBlank()) return null
        return readableDatabase.rawQuery(
            """
            SELECT pi.unit_weight_jin FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.fruit_id=? AND pi.unit=? AND po.date<=?
              AND pi.deleted=0 AND po.deleted=0 AND pi.unit_weight_jin>0.000001
            ORDER BY po.date DESC,po.created_at DESC,pi.id DESC LIMIT 1
            """.trimIndent(),
            arrayOf(fruitId.toString(), unit.trim(), onOrBeforeDate)
        ).use { c -> if (c.moveToFirst()) c.dbl("unit_weight_jin").takeIf { it > 0.000001 } else null }
    }

    fun getProductHistorySummaries(
        startDate: String? = null,
        endDate: String? = null
    ): List<ProductHistorySummary> {
        data class UnitAcc(
            val unit: String,
            var purchaseCount: Int = 0,
            var quantity: Double = 0.0,
            var totalCost: Double = 0.0,
            var weightedPrice: Double? = null,
            var minPrice: Double? = null,
            var maxPrice: Double? = null,
            var latestPrice: Double? = null,
            var latestWeight: Double? = null,
            var estimatedWeight: Double = 0.0
        )

        data class ProductAcc(
            val fruitId: Long,
            var fruitName: String,
            var purchaseCount: Int = 0,
            var purchaseDayCount: Int = 0,
            var totalPurchaseAmount: Double = 0.0,
            var totalKnownWeightJin: Double = 0.0,
            val units: LinkedHashMap<String, UnitAcc> = linkedMapOf(),
            var latestPurchaseDate: String = "",
            var latestPurchaseUnit: String = "",
            var latestPurchasePrice: Double? = null,
            var retailDayCount: Int = 0,
            var latestRetailDate: String = "",
            var latestRetailPrice: Double? = null,
            var latestRetailPriceUnit: String = "斤",
            var minRetailPrice: Double? = null,
            var maxRetailPrice: Double? = null,
            val lossByUnit: LinkedHashMap<String, Double> = linkedMapOf(),
            val latestRemainingByUnit: LinkedHashMap<String, Double> = linkedMapOf()
        )

        val products = linkedMapOf<Long, ProductAcc>()
        fun product(id: Long, name: String): ProductAcc {
            val row = products.getOrPut(id) { ProductAcc(id, name.ifBlank { "商品$id" }) }
            if (name.isNotBlank()) row.fruitName = name
            return row
        }

        fun rangeSql(column: String): Pair<String, Array<String>> {
            val clauses = mutableListOf<String>()
            val args = mutableListOf<String>()
            startDate?.let { clauses += "$column>=?"; args += it }
            endDate?.let { clauses += "$column<=?"; args += it }
            return (if (clauses.isEmpty()) "" else " AND " + clauses.joinToString(" AND ")) to args.toTypedArray()
        }

        val (purchaseRange, purchaseArgs) = rangeSql("po.date")
        val priceExpr = "CASE WHEN pi.unit_price>0.000001 THEN pi.unit_price WHEN pi.quantity>0.000001 AND pi.total_cost>0.000001 THEN pi.total_cost/pi.quantity ELSE NULL END"
        val costExpr = "CASE WHEN pi.total_cost>0.000001 THEN pi.total_cost WHEN pi.quantity>0.000001 AND pi.unit_price>0.000001 THEN pi.quantity*pi.unit_price ELSE 0 END"
        readableDatabase.rawQuery(
            """
            SELECT pi.fruit_id,
                   MAX(pi.fruit_name) AS fruit_name,
                   pi.unit,
                   COUNT(DISTINCT pi.order_id) AS purchase_count,
                   COUNT(DISTINCT po.date) AS purchase_day_count,
                   COALESCE(SUM(pi.quantity),0) AS quantity,
                   COALESCE(SUM($costExpr),0) AS total_cost,
                   CASE
                       WHEN SUM(CASE WHEN ($priceExpr) IS NOT NULL THEN pi.quantity ELSE 0 END)>0.000001
                       THEN SUM(CASE WHEN ($priceExpr) IS NOT NULL THEN ($priceExpr)*pi.quantity ELSE 0 END)
                            / SUM(CASE WHEN ($priceExpr) IS NOT NULL THEN pi.quantity ELSE 0 END)
                       ELSE NULL
                   END AS weighted_price,
                   MIN($priceExpr) AS min_price,
                   MAX($priceExpr) AS max_price,
                   COALESCE(SUM(
                       CASE
                           WHEN pi.unit='斤' THEN pi.quantity
                           WHEN pi.unit_weight_jin>0.000001 THEN pi.quantity*pi.unit_weight_jin
                           ELSE 0
                       END
                   ),0) AS known_weight
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.deleted=0
              AND po.deleted=0
              AND TRIM(pi.fruit_name)<>'总价'
              $purchaseRange
            GROUP BY pi.fruit_id,pi.unit
            ORDER BY MAX(po.date) DESC,pi.fruit_id
            """.trimIndent(),
            purchaseArgs
        ).use { c ->
            while (c.moveToNext()) {
                val fruitId = c.long("fruit_id")
                val fruitName = c.str("fruit_name")
                val unit = c.str("unit").ifBlank { "件" }
                val acc = product(fruitId, fruitName)
                val unitAcc = UnitAcc(
                    unit = unit,
                    purchaseCount = c.int("purchase_count"),
                    quantity = c.dbl("quantity"),
                    totalCost = c.dbl("total_cost"),
                    weightedPrice = if (c.isNull(c.getColumnIndexOrThrow("weighted_price"))) null else c.dbl("weighted_price"),
                    minPrice = if (c.isNull(c.getColumnIndexOrThrow("min_price"))) null else c.dbl("min_price"),
                    maxPrice = if (c.isNull(c.getColumnIndexOrThrow("max_price"))) null else c.dbl("max_price"),
                    estimatedWeight = c.dbl("known_weight")
                )
                acc.units[unit] = unitAcc
                acc.totalPurchaseAmount += unitAcc.totalCost
                acc.totalKnownWeightJin += unitAcc.estimatedWeight
            }
        }

        // 商品总采购次数/采购日不能简单把各单位相加，否则同一采购单多单位会重复。
        readableDatabase.rawQuery(
            """
            SELECT pi.fruit_id,MAX(pi.fruit_name) AS fruit_name,
                   COUNT(DISTINCT pi.order_id) AS purchase_count,
                   COUNT(DISTINCT po.date) AS purchase_day_count
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.deleted=0 AND po.deleted=0 AND TRIM(pi.fruit_name)<>'总价'
              $purchaseRange
            GROUP BY pi.fruit_id
            """.trimIndent(),
            purchaseArgs
        ).use { c ->
            while (c.moveToNext()) {
                val acc = product(c.long("fruit_id"), c.str("fruit_name"))
                acc.purchaseCount = c.int("purchase_count")
                acc.purchaseDayCount = c.int("purchase_day_count")
            }
        }

        // 最近一次采购价与规格重量，按日期/创建时间/明细 id 倒序，只取每商品/单位第一条。
        val latestSeen = mutableSetOf<Pair<Long, String>>()
        val latestProductSeen = mutableSetOf<Long>()
        readableDatabase.rawQuery(
            """
            SELECT pi.fruit_id,pi.fruit_name,pi.unit,po.date,pi.unit_weight_jin,
                   $priceExpr AS effective_price
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.deleted=0 AND po.deleted=0 AND TRIM(pi.fruit_name)<>'总价'
              $purchaseRange
            ORDER BY po.date DESC,po.created_at DESC,pi.id DESC
            """.trimIndent(),
            purchaseArgs
        ).use { c ->
            while (c.moveToNext()) {
                val fruitId = c.long("fruit_id")
                val unit = c.str("unit").ifBlank { "件" }
                val acc = product(fruitId, c.str("fruit_name"))
                val price = if (c.isNull(c.getColumnIndexOrThrow("effective_price"))) null else c.dbl("effective_price")
                val weight = c.dbl("unit_weight_jin").takeIf { it > 0.000001 }
                val key = fruitId to unit
                if (latestSeen.add(key)) {
                    acc.units[unit]?.let {
                        it.latestPrice = price
                        it.latestWeight = weight
                    }
                }
                if (latestProductSeen.add(fruitId)) {
                    acc.latestPurchaseDate = c.str("date")
                    acc.latestPurchaseUnit = unit
                    acc.latestPurchasePrice = price
                }
            }
        }

        val (retailRange, retailArgs) = rangeSql("date")
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,MAX(fruit_name) AS fruit_name,
                   COUNT(DISTINCT date) AS retail_days,
                   MIN(CASE WHEN price_unit='斤' AND price_per_jin>0.000001 THEN price_per_jin END) AS min_price,
                   MAX(CASE WHEN price_unit='斤' AND price_per_jin>0.000001 THEN price_per_jin END) AS max_price
            FROM daily_retail_price
            WHERE deleted=0 AND price_per_jin>0.000001
              $retailRange
            GROUP BY fruit_id
            """.trimIndent(),
            retailArgs
        ).use { c ->
            while (c.moveToNext()) {
                val acc = product(c.long("fruit_id"), c.str("fruit_name"))
                acc.retailDayCount = c.int("retail_days")
                acc.minRetailPrice = if (c.isNull(c.getColumnIndexOrThrow("min_price"))) null else c.dbl("min_price")
                acc.maxRetailPrice = if (c.isNull(c.getColumnIndexOrThrow("max_price"))) null else c.dbl("max_price")
            }
        }

        val retailLatestSeen = mutableSetOf<Long>()
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,fruit_name,date,price_per_jin,price_unit
            FROM daily_retail_price
            WHERE deleted=0 AND price_per_jin>0.000001
              $retailRange
            ORDER BY date DESC,id DESC
            """.trimIndent(),
            retailArgs
        ).use { c ->
            while (c.moveToNext()) {
                val fruitId = c.long("fruit_id")
                if (!retailLatestSeen.add(fruitId)) continue
                val acc = product(fruitId, c.str("fruit_name"))
                acc.latestRetailDate = c.str("date")
                acc.latestRetailPrice = c.dbl("price_per_jin")
                acc.latestRetailPriceUnit = c.str("price_unit").ifBlank { "斤" }
            }
        }

        val (inventoryRange, inventoryArgs) = rangeSql("date")
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,MAX(fruit_name) AS fruit_name,unit,
                   COALESCE(SUM(loss_quantity),0) AS loss_quantity
            FROM inventory_snapshot
            WHERE deleted=0 $inventoryRange
            GROUP BY fruit_id,unit
            """.trimIndent(),
            inventoryArgs
        ).use { c ->
            while (c.moveToNext()) {
                val acc = product(c.long("fruit_id"), c.str("fruit_name"))
                val unit = c.str("unit").ifBlank { "件" }
                acc.lossByUnit[unit] = c.dbl("loss_quantity").coerceAtLeast(0.0)
            }
        }

        val remainingSeen = mutableSetOf<Pair<Long, String>>()
        readableDatabase.rawQuery(
            """
            SELECT fruit_id,fruit_name,unit,date,remaining_quantity
            FROM inventory_snapshot
            WHERE deleted=0 $inventoryRange
            ORDER BY date DESC,id DESC
            """.trimIndent(),
            inventoryArgs
        ).use { c ->
            while (c.moveToNext()) {
                val fruitId = c.long("fruit_id")
                val unit = c.str("unit").ifBlank { "件" }
                val key = fruitId to unit
                if (!remainingSeen.add(key)) continue
                val acc = product(fruitId, c.str("fruit_name"))
                acc.latestRemainingByUnit[unit] = c.dbl("remaining_quantity").coerceAtLeast(0.0)
            }
        }

        return products.values
            .map { acc ->
                ProductHistorySummary(
                    fruitId = acc.fruitId,
                    fruitName = acc.fruitName,
                    purchaseCount = acc.purchaseCount,
                    purchaseDayCount = acc.purchaseDayCount,
                    totalPurchaseAmount = roundMoney(acc.totalPurchaseAmount),
                    totalKnownWeightJin = roundMoney(acc.totalKnownWeightJin),
                    unitSummaries = acc.units.values.map { u ->
                        ProductHistoryUnitSummary(
                            unit = u.unit,
                            purchaseCount = u.purchaseCount,
                            quantity = roundMoney(u.quantity),
                            totalCost = roundMoney(u.totalCost),
                            weightedAverageUnitPrice = u.weightedPrice?.let(::roundMoney),
                            minUnitPrice = u.minPrice?.let(::roundMoney),
                            maxUnitPrice = u.maxPrice?.let(::roundMoney),
                            latestUnitPrice = u.latestPrice?.let(::roundMoney),
                            latestUnitWeightJin = u.latestWeight?.let(::roundMoney),
                            estimatedWeightJin = roundMoney(u.estimatedWeight)
                        )
                    }.sortedBy { it.unit },
                    latestPurchaseDate = acc.latestPurchaseDate,
                    latestPurchaseUnit = acc.latestPurchaseUnit,
                    latestPurchaseUnitPrice = acc.latestPurchasePrice?.let(::roundMoney),
                    retailDayCount = acc.retailDayCount,
                    latestRetailDate = acc.latestRetailDate,
                    latestRetailPricePerJin = acc.latestRetailPrice?.let(::roundMoney),
                    latestRetailPriceUnit = acc.latestRetailPriceUnit,
                    minRetailPricePerJin = acc.minRetailPrice?.let(::roundMoney),
                    maxRetailPricePerJin = acc.maxRetailPrice?.let(::roundMoney),
                    lossByUnit = acc.lossByUnit.map { ProductHistoryQuantitySummary(it.key, roundMoney(it.value)) },
                    latestRemainingByUnit = acc.latestRemainingByUnit.map { ProductHistoryQuantitySummary(it.key, roundMoney(it.value)) }
                )
            }
            .filter { it.purchaseCount > 0 || it.retailDayCount > 0 || it.lossByUnit.any { q -> q.quantity > 0.000001 } || it.latestRemainingByUnit.isNotEmpty() }
            .sortedWith(compareByDescending<ProductHistorySummary> { it.latestPurchaseDate }.thenBy { it.fruitName })
    }

    fun getProductHistoryDetail(
        fruitId: Long,
        startDate: String? = null,
        endDate: String? = null
    ): ProductHistoryDetail? {
        val summary = getProductHistorySummaries(startDate, endDate).firstOrNull { it.fruitId == fruitId } ?: return null

        fun rangeSql(column: String): Pair<String, Array<String>> {
            val clauses = mutableListOf<String>()
            val args = mutableListOf<String>()
            startDate?.let { clauses += "$column>=?"; args += it }
            endDate?.let { clauses += "$column<=?"; args += it }
            return (if (clauses.isEmpty()) "" else " AND " + clauses.joinToString(" AND ")) to args.toTypedArray()
        }

        val (purchaseRange, purchaseRangeArgs) = rangeSql("po.date")
        val priceExpr = "CASE WHEN pi.unit_price>0.000001 THEN pi.unit_price WHEN pi.quantity>0.000001 AND pi.total_cost>0.000001 THEN pi.total_cost/pi.quantity ELSE NULL END"
        val purchaseArgs = arrayOf(fruitId.toString(), *purchaseRangeArgs)
        val purchases = readableDatabase.rawQuery(
            """
            SELECT pi.id AS item_id,po.date,po.id AS order_id,po.buyer_name,po.store_name,
                   pi.unit,pi.quantity,pi.total_cost,pi.unit_weight_jin,
                   $priceExpr AS effective_price
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.fruit_id=? AND pi.deleted=0 AND po.deleted=0
              AND TRIM(pi.fruit_name)<>'总价'
              $purchaseRange
            ORDER BY po.date DESC,po.created_at DESC,pi.id DESC
            """.trimIndent(),
            purchaseArgs
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val unit = c.str("unit").ifBlank { "件" }
                    val quantity = c.dbl("quantity").coerceAtLeast(0.0)
                    val unitWeight = c.dbl("unit_weight_jin").takeIf { it > 0.000001 }
                    val estimatedWeight = when {
                        unit == "斤" -> quantity
                        unitWeight != null -> quantity * unitWeight
                        else -> null
                    }
                    add(
                        ProductHistoryPurchaseEntry(
                            itemId = c.long("item_id"),
                            date = c.str("date"),
                            orderId = c.long("order_id"),
                            buyerName = c.str("buyer_name"),
                            storeName = c.str("store_name"),
                            unit = unit,
                            quantity = roundMoney(quantity),
                            totalCost = roundMoney(c.dbl("total_cost").coerceAtLeast(0.0)),
                            unitPrice = if (c.isNull(c.getColumnIndexOrThrow("effective_price"))) null else roundMoney(c.dbl("effective_price")),
                            unitWeightJin = unitWeight?.let(::roundMoney),
                            estimatedWeightJin = estimatedWeight?.let(::roundMoney)
                        )
                    )
                }
            }
        }

        val (retailRange, retailRangeArgs) = rangeSql("date")
        val retailArgs = arrayOf(fruitId.toString(), *retailRangeArgs)
        val retail = readableDatabase.rawQuery(
            """
            SELECT date,price_per_jin,price_unit
            FROM daily_retail_price
            WHERE fruit_id=? AND deleted=0 AND price_per_jin>0.000001
              $retailRange
            ORDER BY date DESC,id DESC
            """.trimIndent(),
            retailArgs
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(ProductHistoryRetailEntry(
                    c.str("date"), roundMoney(c.dbl("price_per_jin")), c.str("price_unit").ifBlank { "斤" }
                ))
            }
        }

        val (inventoryRange, inventoryRangeArgs) = rangeSql("date")
        val inventoryArgs = arrayOf(fruitId.toString(), *inventoryRangeArgs)
        val inventory = readableDatabase.rawQuery(
            """
            SELECT date,unit,loss_quantity,remaining_quantity
            FROM inventory_snapshot
            WHERE fruit_id=? AND deleted=0 $inventoryRange
            ORDER BY date DESC,id DESC
            """.trimIndent(),
            inventoryArgs
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ProductHistoryInventoryEntry(
                            date = c.str("date"),
                            unit = c.str("unit").ifBlank { "件" },
                            lossQuantity = roundMoney(c.dbl("loss_quantity").coerceAtLeast(0.0)),
                            remainingQuantity = roundMoney(c.dbl("remaining_quantity").coerceAtLeast(0.0))
                        )
                    )
                }
            }
        }

        return ProductHistoryDetail(summary, purchases, retail, inventory)
    }

    fun getBusinessWeatherHistory(date: String, storeId: Long): BusinessWeatherHistoryRecord? {
        val storeSyncId =
            getStoreSyncId(
                storeId
            )
        return readableDatabase.rawQuery(
            """
            SELECT *
            FROM business_weather_history
            WHERE
                date=?
                AND deleted=0
                AND (
                    store_id=?
                    OR (?<>'' AND store_sync_id=?)
                )
            ORDER BY
                CASE WHEN store_id=? THEN 0 ELSE 1 END,
                updated_at DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                date,
                storeId.toString(),
                storeSyncId,
                storeSyncId,
                storeId.toString()
            )
        ).use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                BusinessWeatherHistoryRecord(
                    date=c.str("date"), storeId=c.long("store_id"), storeSyncId=c.str("store_sync_id"), storeName=c.str("store_name"),
                    latitude=c.dbl("latitude"), longitude=c.dbl("longitude"), actualStartTime=c.str("actual_start_time"), actualEndTime=c.str("actual_end_time"),
                    windowStartTime=c.str("window_start_time"), windowEndTime=c.str("window_end_time"), payloadJson=c.str("payload_json"),
                    source=c.str("source"), observedAt=c.long("observed_at"), updatedAt=c.long("updated_at")
                )
            }
        }
    }

    fun getStoreDailyRecordsBefore(
        storeId: Long,
        beforeDateExclusive: String,
        limit: Int = 180
    ): List<StoreDailyRecord> {
        if (storeId <= 0L || beforeDateExclusive.isBlank() || limit <= 0) return emptyList()
        return readableDatabase.rawQuery(
            """
            SELECT * FROM store_daily_record
            WHERE store_id=? AND date<? AND deleted=0
            ORDER BY date DESC,id DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(storeId.toString(), beforeDateExclusive, limit.toString())
        ).use { c -> buildList { while (c.moveToNext()) add(dailyRecord(c)) } }
    }

    private fun businessScoreFromCursor(c: Cursor): BusinessScoreRecord =
        BusinessScoreRecord(
            date = c.str("date"),
            storeId = c.long("store_id"),
            storeSyncId = c.str("store_sync_id"),
            storeName = c.str("store_name"),
            totalScore = c.int("total_score"),
            weatherScore = c.dbl("weather_score"),
            historyScore = c.dbl("history_score"),
            calendarScore = c.dbl("calendar_score"),
            trendScore = c.dbl("trend_score"),
            confidence = c.str("confidence"),
            sampleCount = c.int("sample_count"),
            weatherSummary = c.str("weather_summary"),
            historySummary = c.str("history_summary"),
            calendarSummary = c.str("calendar_summary"),
            trendSummary = c.str("trend_summary"),
            baselineRevenue = c.dbl("baseline_revenue"),
            baselineCustomers = c.dbl("baseline_customers"),
            baselineTicket = c.dbl("baseline_ticket"),
            similarRevenue = c.dbl("similar_revenue"),
            similarCustomers = c.dbl("similar_customers"),
            similarTicket = c.dbl("similar_ticket"),
            detailsJson = c.str("details_json"),
            specialTag = c.str("special_tag"),
            specialNote = c.str("special_note"),
            snapshotsJson = c.str("snapshots_json"),
            actualRevenue = c.dbl("actual_revenue"),
            actualCustomers = c.int("actual_customers"),
            actualTicket = c.dbl("actual_ticket"),
            actualProfit = c.dbl("actual_profit"),
            generatedAt = c.long("score_generated_at"),
            updatedAt = c.long("updated_at")
        )

    fun getBusinessScore(date: String, storeId: Long): BusinessScoreRecord? =
        readableDatabase.rawQuery(
            "SELECT * FROM daily_business_score WHERE date=? AND store_id=? AND deleted=0 ORDER BY updated_at DESC LIMIT 1",
            arrayOf(date, storeId.toString())
        ).use { c -> if (c.moveToFirst()) businessScoreFromCursor(c) else null }

    fun getBusinessScoresBefore(
        storeId: Long,
        date: String,
        limit: Int = 30
    ): List<BusinessScoreRecord> {
        if (storeId <= 0L || runCatching { LocalDate.parse(date) }.isFailure) return emptyList()
        val safeLimit = limit.coerceIn(1, 180)
        return readableDatabase.rawQuery(
            "SELECT * FROM daily_business_score WHERE store_id=? AND date<? AND deleted=0 ORDER BY date DESC,updated_at DESC LIMIT $safeLimit",
            arrayOf(storeId.toString(), date)
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(businessScoreFromCursor(c))
            }
        }
    }

    fun saveBusinessScore(score: BusinessScoreRecord): BusinessScoreRecord? {
        val store = getStoreById(score.storeId) ?: return null
        val stableStoreSyncId = store.syncId.trim().ifBlank { score.storeSyncId.trim() }
        if (stableStoreSyncId.isBlank()) return null

        val db = writableDatabase
        val now = System.currentTimeMillis()
        val existing = getBusinessScore(score.date, store.id)
        val actual = getStoreDailyRecord(score.date, store.id)
        val actualRevenue = actual?.revenue ?: existing?.actualRevenue ?: 0.0
        val actualCustomers = actual?.customerTotal ?: existing?.actualCustomers ?: 0
        val actualTicket = if (actualCustomers > 0) actualRevenue / actualCustomers.toDouble() else 0.0
        val actualProfit = actual?.profit ?: existing?.actualProfit ?: 0.0

        val snapshots = runCatching {
            JSONArray(existing?.snapshotsJson?.ifBlank { "[]" } ?: "[]")
        }.getOrElse { JSONArray() }
        val existingScoreVersion = runCatching {
            JSONObject(existing?.detailsJson?.ifBlank { "{}" } ?: "{}").optString("score_version", "V1")
        }.getOrDefault("V1")
        val newScoreVersion = runCatching {
            JSONObject(score.detailsJson.ifBlank { "{}" }).optString("score_version", "V1")
        }.getOrDefault("V1")
        val materiallyChanged = existing == null ||
            existingScoreVersion != newScoreVersion ||
            existing.totalScore != score.totalScore ||
            existing.weatherSummary != score.weatherSummary ||
            existing.historySummary != score.historySummary ||
            existing.calendarSummary != score.calendarSummary ||
            existing.trendSummary != score.trendSummary
        val scoreDetails =
            runCatching {
                JSONObject(score.detailsJson.ifBlank { "{}" })
            }.getOrElse { JSONObject() }
        val snapshotStage =
            scoreDetails.optString("snapshot_stage", "")
        val latestSnapshotStage =
            if (snapshots.length() > 0) {
                snapshots.optJSONObject(snapshots.length() - 1)
                    ?.optString("stage", "")
                    .orEmpty()
            } else {
                ""
            }
        val stageChanged =
            snapshotStage.isNotBlank() &&
                snapshotStage != latestSnapshotStage
        val staleSnapshot = existing == null || now - existing.generatedAt >= 30L * 60L * 1000L
        val actualChanged = existing != null && (
            kotlin.math.abs(existing.actualRevenue - actualRevenue) > 0.005 ||
                existing.actualCustomers != actualCustomers ||
                kotlin.math.abs(existing.actualTicket - actualTicket) > 0.005 ||
                kotlin.math.abs(existing.actualProfit - actualProfit) > 0.005
            )
        // 首页会多次进入；评分和实绩都没有变化时直接复用，避免无意义本地重复写入。
        if (existing != null && !materiallyChanged && !staleSnapshot && !actualChanged) {
            return existing
        }
        if (materiallyChanged || staleSnapshot || stageChanged) {
            snapshots.put(
                JSONObject().apply {
                    put("at", now)
                    put("stage", snapshotStage.ifBlank { "LEGACY" })
                    put("score", score.totalScore)
                    put("baseline_revenue", score.baselineRevenue)
                    put("weather_score", score.weatherScore)
                    put("history_score", score.historyScore)
                    put("calendar_score", score.calendarScore)
                    put("trend_score", score.trendScore)
                    put("weather_summary", score.weatherSummary)
                    put("history_summary", score.historySummary)
                    put("confidence", score.confidence)
                    put(
                        "recommendation",
                        scoreDetails.optString(
                            "recommendation",
                            ""
                        )
                    )
                    put(
                        "weather_evidence_status",
                        scoreDetails.optJSONObject("weather")
                            ?.optString(
                                "evidence_status",
                                ""
                            )
                            .orEmpty()
                    )
                }
            )
        }
        val trimmedSnapshots = JSONArray().apply {
            val start = (snapshots.length() - 24).coerceAtLeast(0)
            for (i in start until snapshots.length()) put(snapshots.opt(i))
        }

        val values = ContentValues().apply {
            put("date", score.date)
            put("store_id", store.id)
            put("store_sync_id", stableStoreSyncId)
            put("store_name", store.name)
            put("total_score", score.totalScore)
            put("weather_score", score.weatherScore)
            put("history_score", score.historyScore)
            put("calendar_score", score.calendarScore)
            put("trend_score", score.trendScore)
            put("confidence", score.confidence)
            put("sample_count", score.sampleCount)
            put("weather_summary", score.weatherSummary)
            put("history_summary", score.historySummary)
            put("calendar_summary", score.calendarSummary)
            put("trend_summary", score.trendSummary)
            put("baseline_revenue", score.baselineRevenue)
            put("baseline_customers", score.baselineCustomers)
            put("baseline_ticket", score.baselineTicket)
            put("similar_revenue", score.similarRevenue)
            put("similar_customers", score.similarCustomers)
            put("similar_ticket", score.similarTicket)
            put("details_json", score.detailsJson)
            put("special_tag", existing?.specialTag.orEmpty())
            put("special_note", existing?.specialNote.orEmpty())
            put("snapshots_json", trimmedSnapshots.toString())
            put("actual_revenue", actualRevenue)
            put("actual_customers", actualCustomers)
            put("actual_ticket", actualTicket)
            put("actual_profit", actualProfit)
            put(
                "score_generated_at",
                if (materiallyChanged || staleSnapshot || stageChanged) {
                    now
                } else {
                    existing?.generatedAt ?: now
                }
            )
            put("deleted", 0)
            put("sync_status", 0)
            put("updated_at", now)
        }

        if (existing == null) {
            values.put("sync_id", deterministicSyncId("daily_business_score", "${score.date}|$stableStoreSyncId"))
            values.put("row_version", 1)
            values.put("modified_by", deviceId)
            values.put("created_at", now)
            if (db.insert("daily_business_score", null, values) <= 0) return null
        } else {
            if (db.update(
                    "daily_business_score",
                    values,
                    "date=? AND store_sync_id=?",
                    arrayOf(score.date, stableStoreSyncId)
                ) <= 0
            ) return null
        }
        return getBusinessScore(score.date, store.id)
    }

    fun updateBusinessScoreSpecialTag(
        date: String,
        storeId: Long,
        tag: String,
        note: String = ""
    ): Boolean {
        val current = getBusinessScore(date, storeId) ?: return false
        val changed = writableDatabase.update(
            "daily_business_score",
            ContentValues().apply {
                put("special_tag", tag.trim())
                put("special_note", note.trim())
                put("sync_status", 0)
                put("updated_at", System.currentTimeMillis())
            },
            "date=? AND store_sync_id=?",
            arrayOf(date, current.storeSyncId)
        )
        return changed > 0
    }

    private fun updateBusinessScoreActualOutcome(
        db: SQLiteDatabase,
        date: String,
        storeId: Long
    ) {
        if (!tableExists(db, "daily_business_score")) return
        val actual = db.rawQuery(
            "SELECT revenue,profit,new_customer,old_customer FROM store_daily_record WHERE date=? AND store_id=? AND deleted=0 LIMIT 1",
            arrayOf(date, storeId.toString())
        ).use { c ->
            if (!c.moveToFirst()) null else {
                val revenue = c.dbl("revenue")
                val customers = c.int("new_customer") + c.int("old_customer")
                arrayOf(revenue, customers.toDouble(), c.dbl("profit"))
            }
        }
        val revenue = actual?.get(0) ?: 0.0
        val customers = actual?.get(1)?.toInt() ?: 0
        val profit = actual?.get(2) ?: 0.0
        val ticket = if (customers > 0) revenue / customers.toDouble() else 0.0
        db.update(
            "daily_business_score",
            ContentValues().apply {
                put("actual_revenue", revenue)
                put("actual_customers", customers)
                put("actual_ticket", ticket)
                put("actual_profit", profit)
                put("sync_status", 0)
                put("updated_at", System.currentTimeMillis())
            },
            "date=? AND store_id=? AND deleted=0",
            arrayOf(date, storeId.toString())
        )
    }

    fun cacheBusinessWeatherHistory(
        date: String, store: StoreOption, actualStartTime: String, actualEndTime: String,
        payloadJson: String, source: String = "SERVER_ARCHIVE", observedAt: Long = System.currentTimeMillis()
    ): Boolean {
        val storeSyncId = store.syncId.trim()
        if (storeSyncId.isBlank() || payloadJson.isBlank()) return false
        val db = writableDatabase
        val now = System.currentTimeMillis()
        val syncId = deterministicSyncId("business_weather_history", "$date|$storeSyncId")
        val windowStart = runCatching {
            val h = actualStartTime.substringBefore(':').toInt().coerceIn(0, 24)
            val m = actualStartTime.substringAfter(':', "00").toInt().coerceIn(0, 59)
            val totalMinutes = (h * 60 + m - 180).coerceAtLeast(0)
            "%02d:%02d".format(totalMinutes / 60, totalMinutes % 60)
        }.getOrDefault("")
        setRemoteApply(db, true)
        return try {
            val values = ContentValues().apply {
                put("date", date); put("store_id", store.id); put("store_sync_id", storeSyncId); put("store_name", store.name)
                put("latitude", store.latitude ?: 0.0); put("longitude", store.longitude ?: 0.0)
                put("actual_start_time", actualStartTime); put("actual_end_time", actualEndTime); put("window_start_time", windowStart); put("window_end_time", actualEndTime)
                put("payload_json", payloadJson); put("source", source); put("observed_at", observedAt); put("deleted", 0); put("sync_status", 0); put("updated_at", now)
            }
            val changed = db.update("business_weather_history", values, "date=? AND store_sync_id=?", arrayOf(date, storeSyncId))
            if (changed > 0) true else db.insert("business_weather_history", null, ContentValues(values).apply {
                put("sync_id", syncId); put("row_version", 1); put("modified_by", "server-weather"); put("created_at", now)
            }) > 0
        } finally {
            setRemoteApply(db, false)
        }
    }

    private data class InventoryCostBasis(
        val unitCost: Double?,
        val costAvailable: Boolean
    )

    private fun latestInventorySnapshotDateBeforeForItem(
        date: String,
        fruitId: Long,
        unit: String
    ): String? =
        readableDatabase.rawQuery(
            """
            SELECT MAX(date) AS snapshot_date
            FROM inventory_snapshot
            WHERE date<?
              AND fruit_id=?
              AND unit=?
              AND deleted=0
            """.trimIndent(),
            arrayOf(date, fruitId.toString(), unit)
        ).use { c ->
            if (c.moveToFirst()) c.str("snapshot_date").takeIf { it.isNotBlank() } else null
        }

    private fun estimateInventoryCostBasisAtSnapshot(
        snapshotDate: String,
        fruitId: Long,
        unit: String
    ): InventoryCostBasis {
        data class PurchaseAgg(val quantity: Double, val cost: Double, val costKnown: Boolean)

        val purchases = linkedMapOf<String, PurchaseAgg>()
        readableDatabase.rawQuery(
            """
            SELECT po.date,
                   pi.quantity,
                   pi.total_cost,
                   pi.unit_price,
                   pi.unit_weight_jin
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.fruit_id=?
              AND pi.unit=?
              AND po.date<=?
              AND po.deleted=0
              AND pi.deleted=0
              AND TRIM(pi.fruit_name)<>'总价'
            ORDER BY po.date,po.created_at,pi.id
            """.trimIndent(),
            arrayOf(fruitId.toString(), unit, snapshotDate)
        ).use { c ->
            while (c.moveToNext()) {
                val day = c.str("date")
                val quantity = c.dbl("quantity").coerceAtLeast(0.0)
                val recordedUnitPrice = c.dbl("unit_price").coerceAtLeast(0.0)
                val recordedTotal = c.dbl("total_cost").coerceAtLeast(0.0)
                val effectiveUnitPrice =
                    when {
                        recordedUnitPrice > 0.000001 -> recordedUnitPrice
                        quantity > 0.000001 && recordedTotal > 0.000001 ->
                            recordedTotal / quantity
                        else ->
                            getEffectiveUnitCost(
                                fruitId = fruitId,
                                fruitName = "",
                                unit = unit,
                                onOrBeforeDate = day
                            ).unitCost ?: 0.0
                    }
                val effectiveCost =
                    if (quantity > 0.000001 && effectiveUnitPrice > 0.000001) {
                        quantity * effectiveUnitPrice
                    } else {
                        0.0
                    }
                val existing = purchases[day]
                purchases[day] =
                    PurchaseAgg(
                        quantity = (existing?.quantity ?: 0.0) + quantity,
                        cost = (existing?.cost ?: 0.0) + effectiveCost,
                        costKnown = (existing?.costKnown ?: true) &&
                            (quantity <= 0.000001 || effectiveUnitPrice > 0.000001)
                    )
            }
        }

        val snapshots = linkedMapOf<String, Double>()
        readableDatabase.rawQuery(
            """
            SELECT date,remaining_quantity
            FROM inventory_snapshot
            WHERE fruit_id=?
              AND unit=?
              AND date<=?
              AND deleted=0
            ORDER BY date,id
            """.trimIndent(),
            arrayOf(fruitId.toString(), unit, snapshotDate)
        ).use { c ->
            while (c.moveToNext()) {
                snapshots[c.str("date")] = c.dbl("remaining_quantity").coerceAtLeast(0.0)
            }
        }

        val dates = (purchases.keys + snapshots.keys).toSortedSet()
        if (dates.isEmpty()) {
            val effective = getEffectiveUnitCost(fruitId, "", unit, snapshotDate)
            return InventoryCostBasis(effective.unitCost, effective.unitCost != null)
        }

        val tracker = InventoryCostTracker()
        dates.forEach { day ->
            purchases[day]?.let { purchase ->
                tracker.purchase(purchase.quantity, purchase.cost, purchase.costKnown)
            }
            snapshots[day]?.let(tracker::snapshot)
        }
        val finalUnitCost = tracker.unitCost
        val fallback = finalUnitCost ?: getEffectiveUnitCost(fruitId, "", unit, snapshotDate).unitCost
        return InventoryCostBasis(fallback, tracker.complete && fallback != null)
    }

    fun getOperatingAnalysis(date: String): OperatingAnalysisRecord {
        val parsedDate = runCatching { LocalDate.parse(date) }.getOrElse { LocalDate.now() }
        val inventoryItems = getInventoryDayItems(date)
        val dailyRecords = getDailyRecords(date)
        val revenue = roundMoney(dailyRecords.sumOf { it.revenue })
        val expense = roundMoney(dailyRecords.sumOf { it.expense })

        data class PurchaseAgg(
            val fruitId: Long,
            val fruitName: String,
            val unit: String,
            val quantity: Double,
            val cost: Double,
            val costAvailable: Boolean
        )

        val purchaseByKey = linkedMapOf<Pair<Long, String>, PurchaseAgg>()
        readableDatabase.rawQuery(
            """
            SELECT pi.fruit_id,
                   pi.fruit_name,
                   pi.unit,
                   pi.quantity,
                   pi.total_cost,
                   pi.unit_price
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE po.date=?
              AND po.deleted=0
              AND pi.deleted=0
              AND TRIM(pi.fruit_name)<>'总价'
            ORDER BY pi.id
            """.trimIndent(),
            arrayOf(date)
        ).use { c ->
            while (c.moveToNext()) {
                val fruitId = c.long("fruit_id")
                val fruitName = c.str("fruit_name")
                val unit = c.str("unit")
                val quantity = c.dbl("quantity").coerceAtLeast(0.0)
                val recordedUnitPrice = c.dbl("unit_price").coerceAtLeast(0.0)
                val recordedTotal = c.dbl("total_cost").coerceAtLeast(0.0)
                val effectiveUnitPrice =
                    when {
                        recordedUnitPrice > 0.000001 -> recordedUnitPrice
                        quantity > 0.000001 && recordedTotal > 0.000001 ->
                            recordedTotal / quantity
                        else ->
                            getEffectiveUnitCost(
                                fruitId = fruitId,
                                fruitName = fruitName,
                                unit = unit,
                                onOrBeforeDate = date
                            ).unitCost
                    }
                val rowCostAvailable =
                    quantity <= 0.000001 || (effectiveUnitPrice != null && effectiveUnitPrice > 0.000001)
                val rowCost =
                    if (quantity > 0.000001 && effectiveUnitPrice != null) {
                        quantity * effectiveUnitPrice
                    } else {
                        0.0
                    }

                val key = fruitId to unit
                val existing = purchaseByKey[key]
                purchaseByKey[key] =
                    PurchaseAgg(
                        fruitId = fruitId,
                        fruitName = fruitName.ifBlank { existing?.fruitName.orEmpty() },
                        unit = unit,
                        quantity = (existing?.quantity ?: 0.0) + quantity,
                        cost = (existing?.cost ?: 0.0) + rowCost,
                        costAvailable = (existing?.costAvailable ?: true) && rowCostAvailable
                    )
            }
        }

        val analysisItems = inventoryItems.map { item ->
            val key = item.fruitId to item.unit
            val purchase = purchaseByKey[key]
            val previousSnapshotDate =
                if (item.openingQuantity > 0.000001) {
                    latestInventorySnapshotDateBeforeForItem(date, item.fruitId, item.unit)
                } else {
                    null
                }
            // A nonzero carried opening quantity without a verifiable prior
            // snapshot is unknown cost, never a free/zero-cost batch. This
            // guard only changes read-only inventory profit estimates, not
            // formal sales, purchase accounting or settlement amounts.
            val openingBasis =
                if (item.openingQuantity > 0.000001 && previousSnapshotDate != null) {
                    estimateInventoryCostBasisAtSnapshot(
                        previousSnapshotDate,
                        item.fruitId,
                        item.unit
                    )
                } else if (InventoryOpeningCostEvidencePolicy.sourceMissing(
                        item.openingQuantity, previousSnapshotDate)) {
                    InventoryCostBasis(null, false)
                } else {
                    InventoryCostBasis(0.0, true)
                }
            val openingCost =
                if (openingBasis.costAvailable && openingBasis.unitCost != null) {
                    roundMoney(item.openingQuantity * openingBasis.unitCost)
                } else {
                    null
                }
            val purchasedQuantity = purchase?.quantity ?: item.purchasedQuantity
            // Positive purchase quantity without a matching completed
            // purchase row is UNKNOWN cost, not a free/zero-cost purchase.
            // This only gates read-only profit estimates and warning flags.
            val purchaseCostAvailable = InventoryPurchaseCostEvidencePolicy.isAvailable(
                item.purchasedQuantity, purchase != null, purchase?.costAvailable ?: false
            )
            val purchaseCost = roundMoney(purchase?.cost ?: 0.0)
            val availableQuantity = item.openingQuantity + purchasedQuantity
            val costAvailable =
                openingCost != null && purchaseCostAvailable
            val availableCost =
                if (costAvailable) {
                    (openingCost ?: 0.0) + purchaseCost
                } else {
                    null
                }
            val averageUnitCost =
                when {
                    !costAvailable -> null
                    availableQuantity > 0.000001 -> (availableCost ?: 0.0) / availableQuantity
                    else -> openingBasis.unitCost ?: 0.0
                }
            val loss = item.lossQuantity.coerceAtLeast(0.0)
            val remaining = item.remainingQuantity.coerceAtLeast(0.0)
            val quantityAnomaly =
                remaining + loss > availableQuantity + 0.000001
            val soldQuantity =
                (availableQuantity - remaining - loss).coerceAtLeast(0.0)
            val closingCost =
                if (averageUnitCost != null) {
                    roundMoney(remaining * averageUnitCost)
                } else {
                    null
                }
            val lossCost =
                if (averageUnitCost != null) {
                    roundMoney(loss * averageUnitCost)
                } else {
                    null
                }
            val consumedCost =
                if (averageUnitCost != null) {
                    roundMoney(soldQuantity * averageUnitCost)
                } else {
                    null
                }
            val unitWeightJin = getLatestUnitWeightJin(item.fruitId, item.unit, date)
            val retail = getDailyRetailPrice(date, item.fruitId, item.fruitName)
            val retailPrice = retail?.pricePerJin
            val retailUnit = retail?.priceUnit ?: "斤"
            val estimatedSoldWeightJin = unitWeightJin?.let { roundMoney(soldQuantity * it) }
            val estimatedSalesRevenue = when {
                retailPrice == null || retailPrice <= 0.0 -> null
                retailUnit == "斤" && estimatedSoldWeightJin != null ->
                    roundMoney(estimatedSoldWeightJin * retailPrice)
                retailUnit == item.unit -> roundMoney(soldQuantity * retailPrice)
                else -> null
            }
            val estimatedProductGrossProfit =
                if (estimatedSalesRevenue != null && consumedCost != null) roundMoney(estimatedSalesRevenue - consumedCost) else null
            val effectiveCost = getEffectiveUnitCost(item.fruitId, item.fruitName, item.unit, date)

            OperatingAnalysisItemRecord(
                fruitId = item.fruitId,
                fruitName = item.fruitName,
                unit = item.unit,
                openingQuantity = item.openingQuantity,
                openingUnitCost = openingBasis.unitCost,
                openingCost = openingCost,
                purchasedQuantity = purchasedQuantity,
                purchaseCost = purchaseCost,
                availableQuantity = availableQuantity,
                averageUnitCost = averageUnitCost,
                lossQuantity = loss,
                lossCost = lossCost,
                remainingQuantity = remaining,
                closingCost = closingCost,
                consumedQuantity = soldQuantity,
                consumedCost = consumedCost,
                inventorySaved = item.saved,
                previousSnapshotDate = previousSnapshotDate,
                quantityAnomaly = quantityAnomaly,
                costAvailable = costAvailable,
                unitWeightJin = unitWeightJin,
                retailPricePerJin = retailPrice,
                retailPriceUnit = retailUnit,
                estimatedSoldWeightJin = estimatedSoldWeightJin,
                estimatedSalesRevenue = estimatedSalesRevenue,
                estimatedProductGrossProfit = estimatedProductGrossProfit,
                costSource = effectiveCost.source,
                purchaseCostAvailable = purchaseCostAvailable
            )
        }

        val purchaseCost = roundMoney(purchaseByKey.values.sumOf { it.cost })
        val hasBusinessData =
            revenue > 0.000001 ||
                expense > 0.000001 ||
                purchaseCost > 0.000001 ||
                inventoryItems.isNotEmpty()
        val inventoryComplete =
            if (!hasBusinessData) {
                true
            } else {
                inventoryItems.isNotEmpty() &&
                    inventoryItems.all { it.saved } &&
                    analysisItems.none { it.quantityAnomaly }
            }
        val costRelevantItems =
            analysisItems.filter {
                it.availableQuantity > 0.000001 ||
                    it.lossQuantity > 0.000001 ||
                    it.remainingQuantity > 0.000001 ||
                    it.consumedQuantity > 0.000001
            }
        val costComplete = costRelevantItems.all { it.costAvailable }
        val expectedPreviousDate = parsedDate.minusDays(1).toString()
        val previousDayAligned =
            analysisItems
                .filter { it.openingQuantity > 0.000001 }
                .all { it.previousSnapshotDate == expectedPreviousDate }

        // V1.4.7.57：缺少个别商品成本时，已知商品继续计算，不再整页全部变成“—”。
        // costComplete=false 时这些总额属于“已知成本口径”，UI 必须明确提示，避免误当成完整利润。
        val openingInventoryCost =
            roundMoney(analysisItems.sumOf { it.openingCost ?: 0.0 })
        val closingInventoryCost =
            roundMoney(analysisItems.sumOf { it.closingCost ?: 0.0 })
        val consumedCost =
            roundMoney(analysisItems.sumOf { it.consumedCost ?: 0.0 })
        val lossCost =
            roundMoney(analysisItems.sumOf { it.lossCost ?: 0.0 })
        val grossProfit = roundMoney(revenue - consumedCost)
        val operatingProfit = roundMoney(grossProfit - lossCost - expense)
        val grossMargin =
            if (grossProfit != null && revenue > 0.000001) grossProfit / revenue else null
        val operatingMargin =
            if (operatingProfit != null && revenue > 0.000001) operatingProfit / revenue else null

        return OperatingAnalysisRecord(
            date = date,
            revenue = revenue,
            expense = expense,
            purchaseCost = purchaseCost,
            openingInventoryCost = openingInventoryCost,
            closingInventoryCost = closingInventoryCost,
            consumedCost = consumedCost,
            lossCost = lossCost,
            grossProfit = grossProfit,
            grossMargin = grossMargin,
            operatingProfit = operatingProfit,
            operatingMargin = operatingMargin,
            inventoryComplete = inventoryComplete,
            costComplete = costComplete,
            previousDayAligned = previousDayAligned,
            hasBusinessData = hasBusinessData,
            items = analysisItems
        )
    }

    fun saveInventoryDay(
        date: String,
        items: List<InventorySaveInput>,
        expected: List<InventoryDayItemRecord>? = null
    ): Boolean {
        if (runCatching { LocalDate.parse(date) }.isFailure) return false
        if (
            items.any {
                it.fruitId <= 0L ||
                    it.fruitName.isBlank() ||
                    it.fruitName.trim() == "总价" ||
                    it.unit.isBlank() ||
                    !it.lossQuantity.isFinite() ||
                    it.lossQuantity < 0 ||
                    !it.remainingQuantity.isFinite() ||
                    it.remainingQuantity < 0
            }
        ) {
            return false
        }

        val db = writableDatabase
        val now = System.currentTimeMillis()
        db.beginTransaction()
        try {
            if (expected != null) {
                val live = getInventoryDayItems(date).associateBy { it.fruitId to it.unit }
                val originals = expected.associateBy { it.fruitId to it.unit }
                if (items.any { item ->
                    val key = item.fruitId to item.unit
                    val old = originals[key]
                    val latest = live[key]
                    old == null || latest == null || !InventoryEditEvidencePolicy.sameSource(old, latest) ||
                        !InventoryEditEvidencePolicy.validQuantity(item.remainingQuantity, item.lossQuantity,
                            latest.openingQuantity + latest.purchasedQuantity)
                }) return false
            }
            items.forEach { item ->
                val cleanName = item.fruitName.trim()
                val cleanUnit = item.unit.trim().ifBlank { "件" }
                val values =
                    ContentValues().apply {
                        put("fruit_name", cleanName)
                        put("remaining_quantity", item.remainingQuantity)
                        put("loss_quantity", item.lossQuantity)
                        put("deleted", 0)
                        put("updated_at", now)
                    }
                val changed =
                    db.update(
                        "inventory_snapshot",
                        values,
                        "date=? AND fruit_id=? AND unit=?",
                        arrayOf(date, item.fruitId.toString(), cleanUnit)
                    )
                if (changed <= 0) {
                    val inserted =
                        db.insert(
                            "inventory_snapshot",
                            null,
                            ContentValues(values).apply {
                                put("date", date)
                                put("fruit_id", item.fruitId)
                                put("unit", cleanUnit)
                                put(
                                    "sync_id",
                                    inventorySyncId(date, item.fruitId, cleanUnit)
                                )
                                put("sync_status", 0)
                                put("row_version", 1)
                                put("modified_by", "")
                                put("created_at", now)
                            }
                        )
                    if (inserted <= 0) return false
                }
            }
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    fun getPurchaseTotal(date: String): Double = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(total_cost),0) AS total FROM purchase_order WHERE date=? AND deleted=0", arrayOf(date)
    ).use { c -> if (c.moveToFirst()) c.dbl("total") else 0.0 }

    fun getPurchaseTotalsBetween(
        start: String,
        end: String
    ): Map<String, Double> =
        readableDatabase.rawQuery(
            """
            SELECT date,COALESCE(SUM(total_cost),0) AS total
            FROM purchase_order
            WHERE deleted=0 AND date>=? AND date<=?
            GROUP BY date
            """.trimIndent(),
            arrayOf(start, end)
        ).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    put(
                        c.str("date"),
                        c.dbl("total")
                    )
                }
            }
        }

    fun getRevenueTotalsBetween(
        start: String,
        end: String
    ): Map<String, Double> =
        readableDatabase.rawQuery(
            """
            SELECT date,COALESCE(SUM(revenue),0) AS total
            FROM store_daily_record
            WHERE deleted=0 AND date>=? AND date<=?
            GROUP BY date
            """.trimIndent(),
            arrayOf(start, end)
        ).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    put(
                        c.str("date"),
                        c.dbl("total")
                    )
                }
            }
        }

    fun getPurchaseTotalByStore(date: String, storeId: Long): Double = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(total_cost),0) AS total FROM purchase_order WHERE date=? AND store_id=? AND deleted=0",
        arrayOf(date, storeId.toString())
    ).use { c -> if (c.moveToFirst()) c.dbl("total") else 0.0 }

    fun getPurchaseTotalsByPartner(date: String): List<PartnerMoneySummary> = readableDatabase.rawQuery(
        """
        SELECT buyer_id,buyer_name,COALESCE(SUM(total_cost),0) amount
        FROM purchase_order WHERE date=? AND deleted=0
        GROUP BY buyer_id,buyer_name ORDER BY amount DESC
        """.trimIndent(), arrayOf(date)
    ).use { c -> buildList { while (c.moveToNext()) add(PartnerMoneySummary(c.long("buyer_id"), c.str("buyer_name"), c.dbl("amount"))) } }
        .let { rows -> PartnerMoneyIdentity.mergeHistoricalNames(rows) { id -> getPartnerByIdIncludingDeleted(id)?.name } }

    fun getFruitPriceHistory(fruitId: Long, limit: Int = 20): List<PriceHistoryRecord> = readableDatabase.rawQuery(
        """
        SELECT po.date,pi.fruit_name,pi.unit,pi.quantity,pi.total_cost,pi.unit_price,po.buyer_name,po.store_name
        FROM purchase_item pi JOIN purchase_order po ON po.id=pi.order_id
        WHERE pi.fruit_id=? AND pi.deleted=0 AND po.deleted=0
        ORDER BY po.date DESC,pi.id DESC LIMIT ?
        """.trimIndent(), arrayOf(fruitId.toString(), limit.toString())
    ).use { c -> buildList {
        while (c.moveToNext()) add(PriceHistoryRecord(
            c.str("date"), c.str("fruit_name"), c.str("unit"), c.dbl("quantity"), c.dbl("total_cost"),
            c.dbl("unit_price"), c.str("buyer_name"), c.str("store_name")
        ))
    } }

    fun getFruitPriceHistoryBetween(
        fruitId: Long,
        start: String?,
        end: String?,
        limit: Int = 100
    ): List<PriceHistoryRecord> {
        val rangeWhere =
            if (start != null && end != null) "AND po.date>=? AND po.date<=?" else ""
        val args =
            if (start != null && end != null) {
                arrayOf(fruitId.toString(), start, end, limit.toString())
            } else {
                arrayOf(fruitId.toString(), limit.toString())
            }

        return readableDatabase.rawQuery(
            """
            SELECT po.date,pi.fruit_name,pi.unit,pi.quantity,pi.total_cost,pi.unit_price,
                   po.buyer_name,po.store_name
            FROM purchase_item pi
            JOIN purchase_order po ON po.id=pi.order_id
            WHERE pi.fruit_id=? AND pi.deleted=0 AND po.deleted=0 $rangeWhere
            ORDER BY po.date DESC,pi.id DESC
            LIMIT ?
            """.trimIndent(),
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        PriceHistoryRecord(
                            c.str("date"),
                            c.str("fruit_name"),
                            c.str("unit"),
                            c.dbl("quantity"),
                            c.dbl("total_cost"),
                            c.dbl("unit_price"),
                            c.str("buyer_name"),
                            c.str("store_name")
                        )
                    )
                }
            }
        }
    }

    fun getStoreDailyRecord(date: String, storeId: Long): StoreDailyRecord? = readableDatabase.rawQuery(
        "SELECT * FROM store_daily_record WHERE date=? AND store_id=? AND deleted=0 LIMIT 1", arrayOf(date, storeId.toString())
    ).use { c -> if (c.moveToFirst()) dailyRecord(c) else null }

    fun getPreviousClosingStock(storeId: Long, date: String): Double = readableDatabase.rawQuery(
        "SELECT stock_left_value FROM store_daily_record WHERE store_id=? AND date<? AND deleted=0 ORDER BY date DESC LIMIT 1",
        arrayOf(storeId.toString(), date)
    ).use { c -> if (c.moveToFirst()) c.dbl("stock_left_value") else 0.0 }

    fun getStoreDailyRecordById(id: Long): StoreDailyRecord? = readableDatabase.rawQuery(
        "SELECT * FROM store_daily_record WHERE id=? AND deleted=0 LIMIT 1",
        arrayOf(id.toString())
    ).use { c -> if (c.moveToFirst()) dailyRecord(c) else null }

    private fun invalidateCashSettlementForDate(db: SQLiteDatabase, date: String): Boolean {
        val now = System.currentTimeMillis()
        val ids = db.rawQuery(
            "SELECT id FROM daily_cash_settlement WHERE date=? AND deleted=0",
            arrayOf(date)
        ).use { c -> buildList { while (c.moveToNext()) add(c.long("id")) } }

        if (ids.isEmpty()) return false

        var invalidated = false

        ids.forEach { settlementId ->
            val settledAmount =
                db.rawQuery(
                    """
                    SELECT COALESCE(SUM(settled_amount),0) AS amount
                    FROM settlement_transfer
                    WHERE settlement_id=? AND deleted=0
                    """.trimIndent(),
                    arrayOf(settlementId.toString())
                ).use { c ->
                    if (c.moveToFirst()) c.dbl("amount") else 0.0
                }

            // Once money was actually transferred, keep that transfer as an
            // immutable cash movement. Source-data edits may change the current
            // balance, but must not make a real payment disappear from history.
            if (settledAmount > 0.005) {
                return@forEach
            }

            db.update("daily_cash_settlement", ContentValues().apply {
                put("deleted", 1)
                put("sync_status", 2)
                put("updated_at", now)
            }, "id=?", arrayOf(settlementId.toString()))

            db.update("settlement_partner", ContentValues().apply {
                put("deleted", 1)
                put("sync_status", 2)
                put("updated_at", now)
            }, "settlement_id=?", arrayOf(settlementId.toString()))

            db.update("settlement_transfer", ContentValues().apply {
                put("deleted", 1)
                put("sync_status", 2)
                put("updated_at", now)
            }, "settlement_id=?", arrayOf(settlementId.toString()))
            invalidated = true
        }
        return invalidated
    }

    private fun invalidateProfitDistributionForDate(db: SQLiteDatabase, date: String): Boolean {
        val now = System.currentTimeMillis()
        val count = db.update("profit_distribution", ContentValues().apply {
            put("deleted", 1)
            put("sync_status", 2)
            put("updated_at", now)
        }, "date=? AND deleted=0", arrayOf(date))
        return count > 0
    }

    /**
     * V1.4.7.59: after a cloud pull, source accounting rows may arrive later than
     * an older cash-settlement snapshot. Re-check every active snapshot against
     * the current formal DailySummary. Unsettled stale snapshots are invalidated;
     * snapshots with real transferred money are preserved for audit and the UI
     * will show the difference instead of silently rewriting history.
     */
    fun invalidateStaleUnsettledCashSettlements(): Int {
        val db = writableDatabase
        val dates = db.rawQuery(
            "SELECT DISTINCT date FROM daily_cash_settlement WHERE deleted=0 ORDER BY date",
            emptyArray()
        ).use { c -> buildList { while (c.moveToNext()) add(c.str("date")) } }
        var changed = 0
        dates.forEach { date ->
            if (isV64FinanceProtected(date)) return@forEach // dedicated correction receipts own invalidation
            val bundle = getCashSettlement(date) ?: return@forEach
            val current = getDailySummary(date)
            val old = bundle.settlement
            val stale =
                kotlin.math.abs(old.revenue - current.revenue) > 0.005 ||
                    kotlin.math.abs(old.purchaseCost - current.purchaseCost) > 0.005 ||
                    kotlin.math.abs(old.expense - current.expense) > 0.005 ||
                    kotlin.math.abs(old.profit - current.profit) > 0.005
            if (!stale) return@forEach

            val hasRealTransfer = bundle.transfers.any { it.settledAmount > 0.005 || it.confirmedAt > 0L }
            if (hasRealTransfer) return@forEach

            val p = invalidateProfitDistributionForDate(db, date)
            val c = invalidateCashSettlementForDate(db, date)
            if (p || c) changed++
        }
        return changed
    }

    // Local-only versioned evidence. Old/offline/absent responses never clear it.
    private fun ensureV96BusinessFence(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS v96_shared_business_fence(ledger_id TEXT NOT NULL, business_day TEXT NOT NULL, store_sync_id TEXT NOT NULL, record_sync_id TEXT NOT NULL, fence_version INTEGER NOT NULL DEFAULT 0, active INTEGER NOT NULL DEFAULT 1, PRIMARY KEY(ledger_id,business_day,store_sync_id))")
        if (!columnExists(db,"v96_shared_business_fence","fence_version"))
            db.execSQL("ALTER TABLE v96_shared_business_fence ADD COLUMN fence_version INTEGER NOT NULL DEFAULT 0")
        if (!columnExists(db,"v96_shared_business_fence","active"))
            db.execSQL("ALTER TABLE v96_shared_business_fence ADD COLUMN active INTEGER NOT NULL DEFAULT 1")
    }

    private fun v96FenceIdentity(expectedLedger:String,day:String,storeSyncId:String):String {
        require(ledgerId == expectedLedger && java.time.LocalDate.parse(day).toString() == day)
        require(storeSyncId.isNotBlank() && storeSyncId.length <= 80 && storeSyncId == storeSyncId.trim())
        return UUID.nameUUIDFromBytes(("store_daily_record|" + day + "|" + storeSyncId).toByteArray(Charsets.UTF_8)).toString()
    }

    internal fun rememberV96SharedPosition(expectedLedger:String,day:String,storeSyncId:String,version:Long=0L) {
        require(version>=0)
        val sid=v96FenceIdentity(expectedLedger,day,storeSyncId)
        val db=writableDatabase
        db.beginTransaction()
        try {
            db.execSQL("INSERT OR IGNORE INTO v96_shared_business_fence(ledger_id,business_day,store_sync_id,record_sync_id,fence_version,active) VALUES(?,?,?,?,?,1)",
                arrayOf(ledgerId,day,storeSyncId,sid,version.toString()))
            db.execSQL("UPDATE v96_shared_business_fence SET active=1,fence_version=? WHERE ledger_id=? AND business_day=? AND store_sync_id=? AND record_sync_id=? AND (fence_version<? OR (fence_version=? AND active=1))",
                arrayOf(version.toString(),ledgerId,day,storeSyncId,sid,version.toString(),version.toString()))
            db.setTransactionSuccessful()
        }finally{db.endTransaction()}
    }

    // A release must accompany the exact server UPSERT, already present locally,
    // with no pending local edit or conflict. Preserve the version as a replay fence.
    internal fun releaseV96SharedPosition(expectedLedger:String,day:String,storeSyncId:String,record:String,version:Long):Boolean {
        require(version>0 && record==v96FenceIdentity(expectedLedger,day,storeSyncId))
        val db=writableDatabase
        db.beginTransaction()
        try {
            val synced=db.rawQuery("SELECT 1 FROM store_daily_record WHERE sync_id=? AND date=? AND store_sync_id=? AND row_version=? AND deleted=0 AND sync_status=0 LIMIT 1",
                arrayOf(record,day,storeSyncId,version.toString())).use{it.moveToFirst()}
            val pending=db.rawQuery("SELECT 1 FROM sync_change_log WHERE table_name='store_daily_record' AND record_sync_id=? AND uploaded=0 LIMIT 1",arrayOf(record)).use{it.moveToFirst()}
            val conflict=db.rawQuery("SELECT 1 FROM sync_conflict WHERE table_name='store_daily_record' AND record_sync_id=? LIMIT 1",arrayOf(record)).use{it.moveToFirst()}
            if(synced && !pending && !conflict){
                db.execSQL("UPDATE v96_shared_business_fence SET active=0,fence_version=? WHERE ledger_id=? AND business_day=? AND store_sync_id=? AND record_sync_id=? AND fence_version<?",
                    arrayOf(version.toString(),ledgerId,day,storeSyncId,record,version.toString()))
            }
            db.setTransactionSuccessful()
            return synced && !pending && !conflict
        }finally{db.endTransaction()}
    }

    private fun v96LocationProtected(db: SQLiteDatabase, day: String, storeSyncId: String): Boolean =
        tableExists(db,"v96_shared_business_fence") && db.rawQuery(
            "SELECT 1 FROM v96_shared_business_fence WHERE ledger_id=? AND business_day=? AND store_sync_id=? AND active=1 LIMIT 1",
            arrayOf(ledgerId,day,storeSyncId)).use { it.moveToFirst() }

    private fun v96RecordProtected(db: SQLiteDatabase, id: Long): Boolean =
        tableExists(db,"v96_shared_business_fence") && db.rawQuery(
            "SELECT 1 FROM store_daily_record d JOIN v96_shared_business_fence f ON f.ledger_id=? AND f.active=1 AND (f.record_sync_id=d.sync_id OR (f.business_day=d.date AND (f.store_sync_id=d.store_sync_id OR EXISTS (SELECT 1 FROM store s WHERE s.id=d.store_id AND s.sync_id=f.store_sync_id)))) WHERE d.id=? LIMIT 1",
            arrayOf(ledgerId,id.toString())).use { it.moveToFirst() }

    internal fun isV96SharedBusinessProtected(id: Long): Boolean =
        v96RecordProtected(readableDatabase,id)

    /** Exact local identity for shared-list de-duplication; never match by name or amount. */
    internal fun businessRecordSyncIdentity(id: Long): String =
        readableDatabase.rawQuery(
            "SELECT sync_id FROM store_daily_record WHERE id=? AND deleted=0 LIMIT 1",
            arrayOf(id.toString())
        ).use { c -> if(c.moveToFirst()) c.str("sync_id") else "" }


    fun saveStoreDailyRecord(
        recordId: Long? = null,
        date: String,
        store: StoreOption,
        wechat: Double,
        wechatCollector: PartnerOption?,
        alipay: Double,
        alipayCollector: PartnerOption?,
        cash: Double,
        cashCollector: PartnerOption?,
        receiptSplits: List<ReceiptSplitRecord> = emptyList(),
        expense: Double,
        expensePayer: PartnerOption?,
        openingStock: Double,
        closingStock: Double,
        newCustomer: Int,
        oldCustomer: Int,
        actualStartTime: String = store.defaultStartTime,
        actualEndTime: String = store.defaultEndTime
    ): StoreDailySaveResult {
        val editingOld = recordId?.let { getStoreDailyRecordById(it) }

        if (
            editingOld != null &&
            editingOld.date != date
        ) {
            return StoreDailySaveResult(
                false,
                "保存失败：正在编辑的是 ${editingOld.date} 的营业记录，不能保存到 $date；请退出编辑后再切换日期"
            )
        }

        val activeStore = getStoreById(store.id)
        val freshStore = when {
            activeStore != null -> activeStore
            editingOld != null && editingOld.storeId == store.id ->
                StoreOption(editingOld.storeId, editingOld.storeName, "")
            else -> return StoreDailySaveResult(false, "保存失败：所选摊位不存在或已被删除")
        }

        fun freshPartner(p: PartnerOption?, oldId: Long, oldName: String): PartnerOption? {
            if (p == null) return null
            val active = getPartnerById(p.id)
            if (active != null) return active
            if (editingOld != null && p.id == oldId && oldId > 0) {
                return PartnerOption(oldId, oldName)
            }
            return null
        }

        val freshWechatCollector = freshPartner(
            wechatCollector,
            editingOld?.wechatCollectorId ?: 0L,
            editingOld?.wechatCollectorName ?: "未指定"
        )
        val freshAlipayCollector = freshPartner(
            alipayCollector,
            editingOld?.alipayCollectorId ?: 0L,
            editingOld?.alipayCollectorName ?: "未指定"
        )
        val freshCashCollector = freshPartner(
            cashCollector,
            editingOld?.cashCollectorId ?: 0L,
            editingOld?.cashCollectorName ?: "未指定"
        )
        val freshExpensePayer = freshPartner(
            expensePayer,
            editingOld?.expensePayerId ?: 0L,
            editingOld?.expensePayerName ?: "未指定"
        )

        val normalizedReceiptSplits =
            receiptSplits
                .mapNotNull { split ->
                    val wechatPart = roundMoney(split.wechatIncome)
                    val alipayPart = roundMoney(split.alipayIncome)
                    val cashPart = roundMoney(split.cashIncome)
                    val channelTotal = roundMoney(wechatPart + alipayPart + cashPart)
                    val normalizedAmount =
                        if (channelTotal > 0.005) channelTotal else roundMoney(split.amount)
                    if (normalizedAmount <= 0.005) {
                        null
                    } else if (split.partnerId <= 0L) {
                        split.copy(
                            partnerId = 0L,
                            partnerName = split.partnerName.ifBlank { "未指定" },
                            amount = normalizedAmount,
                            wechatIncome = wechatPart,
                            alipayIncome = alipayPart,
                            cashIncome = cashPart
                        )
                    } else {
                        val active = getPartnerById(split.partnerId)
                        val historical =
                            editingOld
                                ?.receiptSplits
                                ?.firstOrNull { it.partnerId == split.partnerId }
                                ?.let { PartnerOption(it.partnerId, it.partnerName) }
                                ?: editingOld?.let { old ->
                                    when (split.partnerId) {
                                        old.wechatCollectorId ->
                                            PartnerOption(old.wechatCollectorId, old.wechatCollectorName)
                                        old.alipayCollectorId ->
                                            PartnerOption(old.alipayCollectorId, old.alipayCollectorName)
                                        old.cashCollectorId ->
                                            PartnerOption(old.cashCollectorId, old.cashCollectorName)
                                        else -> null
                                    }
                                }
                        val resolved =
                            active
                                ?: historical
                                ?: return StoreDailySaveResult(
                                    false,
                                    "保存失败：收款人 ${split.partnerName.ifBlank { split.partnerId.toString() }} 已失效，请重新选择"
                                )
                        split.copy(
                            partnerId = resolved.id,
                            partnerName = resolved.name,
                            amount = normalizedAmount,
                            wechatIncome = wechatPart,
                            alipayIncome = alipayPart,
                            cashIncome = cashPart
                        )
                    }
                }

        if (wechat > 0 && wechatCollector != null && freshWechatCollector == null) {
            return StoreDailySaveResult(false, "保存失败：微信收款归属已失效，请重新选择")
        }
        if (alipay > 0 && alipayCollector != null && freshAlipayCollector == null) {
            return StoreDailySaveResult(false, "保存失败：支付宝收款归属已失效，请重新选择")
        }
        if (cash > 0 && cashCollector != null && freshCashCollector == null) {
            return StoreDailySaveResult(false, "保存失败：现金收款归属已失效，请重新选择")
        }
        if (expense > 0 && expensePayer != null && freshExpensePayer == null) {
            return StoreDailySaveResult(false, "保存失败：费用付款人已失效，请重新选择")
        }

        val db = writableDatabase
        val revenue = roundMoney(wechat + alipay + cash)
        val effectiveReceiptSplits =
            when {
                normalizedReceiptSplits.isNotEmpty() -> normalizedReceiptSplits
                revenue > 0.005 -> {
                    val legacyParts =
                        listOf(
                            ReceiptSplitRecord(
                                partnerId = freshWechatCollector?.id ?: 0L,
                                partnerName = freshWechatCollector?.name ?: "未指定",
                                amount = roundMoney(wechat),
                                wechatIncome = roundMoney(wechat)
                            ),
                            ReceiptSplitRecord(
                                partnerId = freshAlipayCollector?.id ?: 0L,
                                partnerName = freshAlipayCollector?.name ?: "未指定",
                                amount = roundMoney(alipay),
                                alipayIncome = roundMoney(alipay)
                            ),
                            ReceiptSplitRecord(
                                partnerId = freshCashCollector?.id ?: 0L,
                                partnerName = freshCashCollector?.name ?: "未指定",
                                amount = roundMoney(cash),
                                cashIncome = roundMoney(cash)
                            )
                        )
                            .filter { it.amount > 0.005 }

                    legacyParts
                        .groupBy { it.partnerId to it.partnerName }
                        .map { (key, parts) ->
                            val rowWechat = roundMoney(parts.sumOf { it.wechatIncome })
                            val rowAlipay = roundMoney(parts.sumOf { it.alipayIncome })
                            val rowCash = roundMoney(parts.sumOf { it.cashIncome })
                            ReceiptSplitRecord(
                                partnerId = key.first,
                                partnerName = key.second,
                                amount = roundMoney(rowWechat + rowAlipay + rowCash),
                                wechatIncome = rowWechat,
                                alipayIncome = rowAlipay,
                                cashIncome = rowCash
                            )
                        }
                }
                else -> emptyList()
            }
        val receiptSplitTotal = roundMoney(effectiveReceiptSplits.sumOf { it.amount })
        if (kotlin.math.abs(receiptSplitTotal - revenue) > 0.01) {
            return StoreDailySaveResult(
                false,
                "保存失败：收款归属合计 ${receiptSplitTotal} 元，与营业额 ${revenue} 元不一致"
            )
        }
        val receiptSplitsJson = encodeReceiptSplits(effectiveReceiptSplits)
        val profit = roundMoney(revenue + closingStock - openingStock - expense)
        val now = System.currentTimeMillis()
        val stableStoreSyncId =
            freshStore.syncId.ifBlank {
                getStoreSyncId(freshStore.id)
            }

        // V39: the real business key is date + stable store id. store_id is only
        // a device-local numeric id and may change after restore or sync.
        val activeConflictId =
            db.rawQuery(
                """
                SELECT id
                FROM store_daily_record
                WHERE
                    date=?
                    AND deleted=0
                    AND (
                        store_id=?
                        OR (?<>'' AND store_sync_id=?)
                    )
                    ${if (recordId != null) "AND id<>?" else ""}
                ORDER BY updated_at DESC,id DESC
                LIMIT 1
                """.trimIndent(),
                if (recordId == null) {
                    arrayOf(
                        date,
                        freshStore.id.toString(),
                        stableStoreSyncId,
                        stableStoreSyncId
                    )
                } else {
                    arrayOf(
                        date,
                        freshStore.id.toString(),
                        stableStoreSyncId,
                        stableStoreSyncId,
                        recordId.toString()
                    )
                }
            ).use { c ->
                if (c.moveToFirst()) {
                    c.long("id")
                } else {
                    null
                }
            }

        if (activeConflictId != null) {
            return StoreDailySaveResult(
                false,
                "保存失败：$date 的“${freshStore.name}”已经有营业记录，请点击下方该记录的“编辑”"
            )
        }

        // Reuse the logical tombstone even when this device's numeric store id
        // changed. This keeps a delete-then-restore edit on one cloud identity.
        val reusableDeletedId =
            if (recordId == null) {
                db.rawQuery(
                    """
                    SELECT id
                    FROM store_daily_record
                    WHERE
                        date=?
                        AND deleted=1
                        AND (
                            store_id=?
                            OR (?<>'' AND store_sync_id=?)
                        )
                    ORDER BY updated_at DESC,id DESC
                    LIMIT 1
                    """.trimIndent(),
                    arrayOf(
                        date,
                        freshStore.id.toString(),
                        stableStoreSyncId,
                        stableStoreSyncId
                    )
                ).use { c ->
                    if (c.moveToFirst()) {
                        c.long("id")
                    } else {
                        null
                    }
                }
            } else {
                null
            }

        val targetId = recordId ?: reusableDeletedId
        val oldRecord = when {
            editingOld != null -> editingOld
            targetId != null -> db.rawQuery(
                "SELECT * FROM store_daily_record WHERE id=? LIMIT 1",
                arrayOf(targetId.toString())
            ).use { c -> if (c.moveToFirst()) dailyRecord(c) else null }
            else -> null
        }

        val financialChanged = oldRecord == null ||
            kotlin.math.abs(oldRecord.revenue - revenue) > 0.005 ||
            kotlin.math.abs(oldRecord.expense - expense) > 0.005 ||
            kotlin.math.abs(oldRecord.openingStockValue - openingStock) > 0.005 ||
            kotlin.math.abs(oldRecord.stockLeftValue - closingStock) > 0.005

        val legacyCollector = effectiveReceiptSplits.singleOrNull()
        val legacyCollectorId = legacyCollector?.partnerId ?: 0L
        val legacyCollectorName =
            if (effectiveReceiptSplits.size > 1) "多人收款"
            else legacyCollector?.partnerName ?: "未指定"

        val ownershipChanged = oldRecord == null ||
            encodeReceiptSplits(oldRecord.receiptSplits) != receiptSplitsJson ||
            oldRecord.expensePayerId != (freshExpensePayer?.id ?: 0L)

        val deterministicRecordSyncId =
            UUID.nameUUIDFromBytes(
                (
                    "store_daily_record|" +
                        date + "|" +
                        stableStoreSyncId.ifBlank {
                            freshStore.name.trim()
                        }
                ).toByteArray(Charsets.UTF_8)
            ).toString()

        db.beginTransaction()
        try {
            // Check inside the same transaction as the original financial edit.
            if ((targetId != null && v96RecordProtected(db,targetId)) ||
                v96LocationProtected(db,date,stableStoreSyncId)) {
                return StoreDailySaveResult(false,"共享营业汇总受保护，请通过营业共享分项操作")
            }
            val values = ContentValues().apply {
                put("date", date)
                put("store_id", freshStore.id)
                put("store_sync_id", stableStoreSyncId)
                put("store_name", freshStore.name)

                put("wechat_income", wechat)
                put("wechat_collector_id", legacyCollectorId)
                put("wechat_collector_name", legacyCollectorName)

                put("alipay_income", alipay)
                put("alipay_collector_id", legacyCollectorId)
                put("alipay_collector_name", legacyCollectorName)

                put("cash_income", cash)
                put("cash_collector_id", legacyCollectorId)
                put("cash_collector_name", legacyCollectorName)
                put("receipt_splits_json", receiptSplitsJson)

                put("revenue", revenue)
                put("expense", expense)
                put("expense_payer_id", freshExpensePayer?.id ?: 0)
                put("expense_payer_name", freshExpensePayer?.name ?: "未指定")

                put("opening_stock_value", openingStock)
                put("stock_left_value", closingStock)
                put("purchase_cost", 0.0)
                put("profit", profit)
                put("new_customer", newCustomer)
                put("old_customer", oldCustomer)
                put("actual_start_time", actualStartTime.trim().ifBlank { freshStore.defaultStartTime })
                put("actual_end_time", actualEndTime.trim().ifBlank { freshStore.defaultEndTime })

                put("deleted", 0)
                put("sync_status", if (targetId == null) 0 else 2)
                put("updated_at", now)
            }

            val savedId: Long
            if (targetId == null) {
                // V1.4.7.50: same date + same stable store must have the same
                // cloud identity on every device, preventing logical duplicates.
                values.put("sync_id", deterministicRecordSyncId)
                values.put("created_at", now)
                savedId = db.insert("store_daily_record", null, values)
                if (savedId <= 0) {
                    return StoreDailySaveResult(false, "保存失败：数据库无法新增营业记录")
                }
            } else {
                val changed = db.update(
                    "store_daily_record",
                    values,
                    "id=?",
                    arrayOf(targetId.toString())
                )
                if (changed <= 0) {
                    return StoreDailySaveResult(false, "保存失败：找不到要修改的营业记录")
                }
                savedId = targetId
            }

            // Derived results must never block source-data edits.
            // If money/profit-driving fields changed, old profit distribution
            // and old cash settlement are stale, so soft-delete them.
            val profitInvalidated = if (financialChanged) {
                invalidateProfitDistributionForDate(db, date)
            } else false

            val cashInvalidated = if (financialChanged || ownershipChanged) {
                invalidateCashSettlementForDate(db, date)
            } else false

            // If an edited record was moved to another date, invalidate old date too.
            var oldDateProfitInvalidated = false
            var oldDateCashInvalidated = false
            if (editingOld != null && editingOld.date != date) {
                oldDateProfitInvalidated = invalidateProfitDistributionForDate(db, editingOld.date)
                oldDateCashInvalidated = invalidateCashSettlementForDate(db, editingOld.date)
            }

            // V1.4.7.54：营业实绩只回填到复盘字段，不参与开摊前经营指数。
            updateBusinessScoreActualOutcome(db, date, freshStore.id)
            if (editingOld != null && (editingOld.date != date || editingOld.storeId != freshStore.id)) {
                updateBusinessScoreActualOutcome(db, editingOld.date, editingOld.storeId)
            }

            db.setTransactionSuccessful()

            val pInvalid = profitInvalidated || oldDateProfitInvalidated
            val cInvalid = cashInvalidated || oldDateCashInvalidated
            val extra = when {
                pInvalid -> "；营业金额/库存/费用有变化，原利润分配和当日结算已自动作废，请重新生成"
                cInvalid -> "；收款或费用归属有变化，原当日资金结算已自动作废，请重新生成"
                else -> ""
            }
            return StoreDailySaveResult(
                true,
                if (recordId == null) "营业记录已保存$extra" else "营业记录已修改$extra",
                savedId,
                pInvalid,
                cInvalid
            )
        } finally {
            db.endTransaction()
        }
    }

    fun deleteStoreDailyRecord(id: Long): Boolean {
        val old = getStoreDailyRecordById(id) ?: return false
        val db = writableDatabase
        db.beginTransaction()
        val deleted = try {
            if (v96RecordProtected(db,id)) return false
            val now = System.currentTimeMillis()
            val changed = db.update("store_daily_record", ContentValues().apply {
                put("deleted", 1)
                put("sync_status", 2)
                put("updated_at", now)
            }, "id=?", arrayOf(id.toString()))
            if (changed <= 0) {
                false
            } else {
                invalidateProfitDistributionForDate(db, old.date)
                invalidateCashSettlementForDate(db, old.date)
                updateBusinessScoreActualOutcome(db, old.date, old.storeId)
                db.setTransactionSuccessful()
                true
            }
        } finally {
            db.endTransaction()
        }
        if (deleted) {
            // Clean only THIS stall's D+1 morning and D's natural-day draft.
            // Keep blank synced records (not a local-only delete), otherwise
            // CustomerCloudBridge could pull the old amount back on next sync.
            if (!OvernightReceiptDraftStore(appContext, ledgerId)
                    .clearForDeletedBusiness(old.date, old.storeId)) {
                Log.e("AppDatabase", "营业已删除，但凌晨收款辅助数据清理失败：${old.date}/${old.storeId}")
            }
        }
        return deleted
    }

    fun getDailyRecords(
        date: String
    ): List<StoreDailyRecord> =
        readableDatabase.rawQuery(
            """
            SELECT d.*
            FROM store_daily_record d
            LEFT JOIN store s
              ON s.id=d.store_id
            WHERE
                d.date=?
                AND d.deleted=0
            ORDER BY
                COALESCE(
                    s.sort_order,
                    d.id
                ) ASC,
                d.id ASC
            """.trimIndent(),
            arrayOf(date)
        ).use {
            c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        dailyRecord(c)
                    )
                }
            }
        }


    fun getRecentBusinessDayRecords(
        beforeDateExclusive: String,
        dayLimit: Int = 7
    ): List<StoreDailyRecord> {
        if (
            beforeDateExclusive.isBlank() ||
            dayLimit <= 0
        ) {
            return emptyList()
        }

        val dates =
            readableDatabase.rawQuery(
                """
                SELECT DISTINCT date
                FROM store_daily_record
                WHERE
                    deleted=0
                    AND date<?
                ORDER BY date DESC
                LIMIT ?
                """.trimIndent(),
                arrayOf(
                    beforeDateExclusive,
                    dayLimit.toString()
                )
            ).use {
                c ->
                buildList {
                    while (
                        c.moveToNext()
                    ) {
                        add(
                            c.str(
                                "date"
                            )
                        )
                    }
                }
            }

        if (dates.isEmpty()) {
            return emptyList()
        }

        val placeholders =
            dates.joinToString(
                ","
            ) {
                "?"
            }

        return readableDatabase.rawQuery(
            """
            SELECT d.*
            FROM store_daily_record d
            LEFT JOIN store s
              ON s.id=d.store_id
            WHERE
                d.deleted=0
                AND d.date IN($placeholders)
            ORDER BY
                d.date DESC,
                COALESCE(
                    s.sort_order,
                    d.id
                ) ASC,
                d.id ASC
            """.trimIndent(),
            dates.toTypedArray()
        ).use {
            c ->
            buildList {
                while (
                    c.moveToNext()
                ) {
                    add(
                        dailyRecord(c)
                    )
                }
            }
        }
    }

    fun getRecentDailyRecords(limit: Int = 120): List<StoreDailyRecord> = readableDatabase.rawQuery(
        "SELECT * FROM store_daily_record WHERE deleted=0 ORDER BY date DESC,id DESC LIMIT ?", arrayOf(limit.toString())
    ).use { c -> buildList { while (c.moveToNext()) add(dailyRecord(c)) } }

    fun getDailyRecordsBetween(start: String?, end: String?): List<StoreDailyRecord> {
        val where = if (start != null && end != null) "AND date>=? AND date<=?" else ""
        val args = if (start != null && end != null) arrayOf(start, end) else emptyArray()
        return readableDatabase.rawQuery("SELECT * FROM store_daily_record WHERE deleted=0 $where ORDER BY date DESC,id DESC", args)
            .use { c -> buildList { while (c.moveToNext()) add(dailyRecord(c)) } }
    }

    fun getRankings(start: String? = null, end: String? = null): List<RankingRecord> {
        val records = getDailyRecordsBetween(start, end)
        if (records.isEmpty()) return emptyList()

        data class Acc(
            var revenue: Double = 0.0,
            var profit: Double = 0.0,
            var customers: Int = 0,
            val days: MutableSet<String> = mutableSetOf()
        )

        val acc = linkedMapOf<Pair<Long, String>, Acc>()
        records.groupBy { it.date }.forEach { (date, dayRecords) ->
            val commonPurchase = getPurchaseTotal(date)
            val dayRevenue = dayRecords.sumOf { it.revenue }

            dayRecords.forEach { r ->
                val allocatedPurchase = when {
                    commonPurchase == 0.0 -> 0.0
                    dayRevenue > 0.0 -> commonPurchase * (r.revenue / dayRevenue)
                    dayRecords.isNotEmpty() -> commonPurchase / dayRecords.size
                    else -> 0.0
                }
                val attributedProfit =
                    r.revenue + r.stockLeftValue - r.openingStockValue - r.expense - allocatedPurchase

                val key = r.storeId to r.storeName
                val a = acc.getOrPut(key) { Acc() }
                a.revenue += r.revenue
                a.profit += attributedProfit
                a.customers += r.customerTotal
                a.days += date
            }
        }

        return acc.map { (key, a) ->
            RankingRecord(
                storeName = key.second,
                revenue = roundMoney(a.revenue),
                profit = roundMoney(a.profit),
                customers = a.customers,
                days = a.days.size
            )
        }
    }

    fun getDailySummary(date: String): DailySummary {
        val records = getDailyRecords(date)
        val revenue = records.sumOf { it.revenue }
        val expense = records.sumOf { it.expense }
        val opening = records.sumOf { it.openingStockValue }
        val closing = records.sumOf { it.stockLeftValue }
        val purchase = getPurchaseTotal(date)
        val profit = revenue + closing - opening - purchase - expense
        return DailySummary(date, revenue, purchase, expense, opening, closing, profit, records.sumOf { it.customerTotal }, records.size)
    }

    fun getReceiptsByPartner(date: String): List<PartnerMoneySummary> {
        val map = linkedMapOf<Long, Pair<String, Double>>()
        fun add(id: Long, name: String, amount: Double) {
            if (amount == 0.0) return
            val old = map[id]
            map[id] = name to ((old?.second ?: 0.0) + amount)
        }
        getDailyRecords(date).forEach { r ->
            if (r.receiptSplits.isNotEmpty()) {
                r.receiptSplits.forEach { split ->
                    add(split.partnerId, split.partnerName, split.amount)
                }
            } else {
                add(r.wechatCollectorId, r.wechatCollectorName, r.wechatIncome)
                add(r.alipayCollectorId, r.alipayCollectorName, r.alipayIncome)
                add(r.cashCollectorId, r.cashCollectorName, r.cashIncome)
            }
        }
        return map.map { PartnerMoneySummary(it.key, it.value.first, it.value.second) }.sortedByDescending { it.amount }
    }

    fun getExpenseTotalsByPartner(date: String): List<PartnerMoneySummary> = readableDatabase.rawQuery(
        """
        SELECT expense_payer_id AS partner_id, expense_payer_name AS partner_name,
               COALESCE(SUM(expense),0) AS amount
        FROM store_daily_record
        WHERE date=? AND deleted=0 AND expense>0
        GROUP BY expense_payer_id,expense_payer_name
        ORDER BY amount DESC
        """.trimIndent(), arrayOf(date)
    ).use { c -> buildList {
        while (c.moveToNext()) add(PartnerMoneySummary(c.long("partner_id"), c.str("partner_name"), c.dbl("amount")))
    } }.let { rows -> PartnerMoneyIdentity.mergeHistoricalNames(rows) { id -> getPartnerByIdIncludingDeleted(id)?.name } }

    fun getCashSettlement(date: String): CashSettlementBundle? {
        val settlement = readableDatabase.rawQuery(
            "SELECT * FROM daily_cash_settlement WHERE date=? AND deleted=0 ORDER BY id DESC LIMIT 1",
            arrayOf(date)
        ).use { c ->
            if (!c.moveToFirst()) null else DailyCashSettlementRecord(
                c.long("id"), c.str("date"), c.dbl("revenue"), c.dbl("purchase_cost"),
                c.dbl("expense"), c.dbl("profit"), c.int("status"), c.long("created_at"),
                c.long("updated_at"), c.long("confirmed_at")
            )
        } ?: return null

        val partners = readableDatabase.rawQuery(
            "SELECT * FROM settlement_partner WHERE settlement_id=? AND deleted=0 ORDER BY id",
            arrayOf(settlement.id.toString())
        ).use { c -> buildList {
            while (c.moveToNext()) add(CashSettlementPartnerRecord(
                c.long("id"), c.long("settlement_id"), c.str("date"),
                c.long("partner_id"), c.str("partner_name"),
                c.dbl("purchase_paid"), c.dbl("expense_paid"), c.dbl("revenue_received"),
                c.dbl("profit_share"), c.dbl("should_keep"), c.dbl("balance")
            ))
        } }

        val transfers = readableDatabase.rawQuery(
            "SELECT * FROM settlement_transfer WHERE settlement_id=? AND deleted=0 ORDER BY id",
            arrayOf(settlement.id.toString())
        ).use { c -> buildList {
            while (c.moveToNext()) add(SettlementTransferRecord(
                c.long("id"), c.long("settlement_id"), c.str("date"),
                c.long("from_partner_id"), c.str("from_partner_name"),
                c.long("to_partner_id"), c.str("to_partner_name"), c.dbl("amount"),
                c.dbl("settled_amount"), c.str("settlement_kind"), c.str("batch_key"),
                c.str("range_start_date"), c.str("range_end_date"),
                c.int("business_day_count"), c.long("confirmed_at"),
                c.long("focus_partner_id"), c.str("focus_partner_name")
            ))
        } }

        return CashSettlementBundle(settlement, partners, transfers)
    }

    private fun cutoffCoveringDailyTransfer(
        transfer: SettlementTransferRecord,
        settlementDate: String
    ): String {
        val centerId = getSettlementCenter()?.id ?: 0L
        val focusPartnerId =
            when {
                centerId > 0L && transfer.fromPartnerId == centerId ->
                    transfer.toPartnerId
                centerId > 0L && transfer.toPartnerId == centerId ->
                    transfer.fromPartnerId
                else -> 0L
            }
        if (focusPartnerId <= 0L) return ""

        return readableDatabase.rawQuery(
            """
            SELECT date
            FROM settlement_transfer
            WHERE deleted=0
              AND settlement_id=0
              AND settlement_kind IN ('CUTOFF','CUTOFF_CENTER')
              AND settled_amount>0.005
              AND confirmed_at>0
              AND focus_partner_id=?
              AND range_start_date<>''
              AND range_end_date<>''
              AND range_start_date<=?
              AND range_end_date>=?
            ORDER BY date DESC,confirmed_at DESC,id DESC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                focusPartnerId.toString(),
                settlementDate,
                settlementDate
            )
        ).use { c ->
            if (c.moveToFirst()) c.str("date") else ""
        }
    }

    private fun effectiveDailyCashSettlementStatus(
        record: DailyCashSettlementRecord
    ): Pair<Int, String> {
        val bundle =
            getCashSettlement(record.date)
                ?.takeIf { it.settlement.id == record.id }
                ?: return record.status to ""

        if (bundle.transfers.isEmpty()) return 1 to ""

        var fullyCovered = 0
        var hasAnySettlement = false
        var latestCutoffDate = ""

        bundle.transfers.forEach { transfer ->
            val directFull =
                transfer.settledAmount + 0.005 >= transfer.amount
            if (directFull) {
                fullyCovered++
                hasAnySettlement = true
                return@forEach
            }

            if (transfer.settledAmount > 0.005) {
                hasAnySettlement = true
            }

            val cutoffDate =
                cutoffCoveringDailyTransfer(
                    transfer,
                    record.date
                )
            if (cutoffDate.isNotBlank()) {
                fullyCovered++
                hasAnySettlement = true
                if (
                    latestCutoffDate.isBlank() ||
                    cutoffDate > latestCutoffDate
                ) {
                    latestCutoffDate = cutoffDate
                }
            }
        }

        val status =
            when {
                fullyCovered == bundle.transfers.size -> 1
                hasAnySettlement -> 2
                else -> 0
            }
        return status to latestCutoffDate
    }

    fun getRecentCashSettlements(limit: Int = 20): List<DailyCashSettlementRecord> =
        readableDatabase.rawQuery(
            "SELECT * FROM daily_cash_settlement WHERE deleted=0 ORDER BY date DESC,id DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val raw =
                        DailyCashSettlementRecord(
                            c.long("id"),
                            c.str("date"),
                            c.dbl("revenue"),
                            c.dbl("purchase_cost"),
                            c.dbl("expense"),
                            c.dbl("profit"),
                            c.int("status"),
                            c.long("created_at"),
                            c.long("updated_at"),
                            c.long("confirmed_at")
                        )
                    val effective = effectiveDailyCashSettlementStatus(raw)
                    add(
                        raw.copy(
                            status = effective.first,
                            effectiveStatusSourceDate = effective.second
                        )
                    )
                }
            }
        }

    fun getCashSettlementsBetween(
        start: String?,
        end: String?
    ): List<CashSettlementBundle> {
        val where =
            if (start != null && end != null) {
                "AND date>=? AND date<=?"
            } else {
                ""
            }

        val args =
            if (start != null && end != null) {
                arrayOf(start, end)
            } else {
                emptyArray()
            }

        val dates = readableDatabase.rawQuery(
            "SELECT DISTINCT date FROM daily_cash_settlement " +
                "WHERE deleted=0 $where ORDER BY date DESC",
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(c.str("date"))
                }
            }
        }

        return dates.mapNotNull {
            getCashSettlement(it)
        }
    }

    fun generateCashSettlement(date: String): CashSettlementResult {
        if (isV64FinanceProtected(date)) return CashSettlementResult(false, "该日采购已更正，请使用云端受保护重建入口")
        val summary = getDailySummary(date)
        if (summary.revenue <= 0.0) return CashSettlementResult(false, "当天还没有营业额")

        val existingSettlement = getCashSettlement(date)
        if (
            existingSettlement != null &&
            existingSettlement.transfers.any {
                it.settledAmount > 0.005
            }
        ) {
            return CashSettlementResult(
                false,
                "当天已经有实际结算款，不能直接重新生成。若之前标记错误，请先把相关转账改为未结算后再重新生成。",
                existingSettlement
            )
        }

        val profitRows = getProfitDistribution(date)
        if (profitRows.isEmpty() && kotlin.math.abs(summary.profit) > 0.005) {
            return CashSettlementResult(
                false,
                if (summary.profit < 0) {
                    "请先到“更多 → 利润分配”保存当天亏损分担"
                } else {
                    "请先到“更多 → 利润分配”保存当天利润分配"
                }
            )
        }

        val records = getDailyRecords(date)
        val unassignedReceipts = records.sumOf { record ->
            if (record.receiptSplits.isNotEmpty()) {
                record.receiptSplits
                    .filter { it.partnerId <= 0L }
                    .sumOf { it.amount }
            } else {
                (if (record.wechatIncome > 0 && record.wechatCollectorId <= 0) record.wechatIncome else 0.0) +
                    (if (record.alipayIncome > 0 && record.alipayCollectorId <= 0) record.alipayIncome else 0.0) +
                    (if (record.cashIncome > 0 && record.cashCollectorId <= 0) record.cashIncome else 0.0)
            }
        }
        if (unassignedReceipts > 0.005) {
            return CashSettlementResult(false, "还有 ${roundMoney(unassignedReceipts)} 元收款没有指定归属")
        }

        val unassignedExpense = records.sumOf {
            if (it.expense > 0 && it.expensePayerId <= 0) it.expense else 0.0
        }
        if (unassignedExpense > 0.005) {
            return CashSettlementResult(false, "还有 ${roundMoney(unassignedExpense)} 元费用没有指定付款人")
        }

        val inventoryDelta = roundMoney(summary.closingStockValue - summary.openingStockValue)
        if (kotlin.math.abs(inventoryDelta) > 0.01) {
            return CashSettlementResult(
                false,
                "开摊/收摊库存相差 ${roundMoney(inventoryDelta)} 元。当天现金轧差要求库存差为0；请先核对库存或当天暂不做现金结清。"
            )
        }

        val purchaseMap = getPurchaseTotalsByPartner(date).associateBy { it.partnerId }
        val receiptMap = getReceiptsByPartner(date).associateBy { it.partnerId }
        val expenseMap = getExpenseTotalsByPartner(date).associateBy { it.partnerId }
        val profitMap = profitRows.associateBy { it.partnerId }
        val settlementCenter =
            getSettlementCenter()
                ?: return CashSettlementResult(
                    false,
                    "请先到“更多 → 利润分配”设置资金中心"
                )

        val partnerIds = linkedSetOf<Long>().apply {
            add(settlementCenter.id)
            addAll(purchaseMap.keys.filter { it > 0 })
            addAll(receiptMap.keys.filter { it > 0 })
            addAll(expenseMap.keys.filter { it > 0 })
            addAll(profitMap.keys.filter { it > 0 })
        }

        data class Row(
            val id: Long, val name: String, val purchase: Double, val expense: Double,
            val receipt: Double, val profit: Double, val keep: Double, val balance: Double
        )

        val rows = partnerIds.map { id ->
            val name = profitMap[id]?.partnerName
                ?: purchaseMap[id]?.partnerName
                ?: receiptMap[id]?.partnerName
                ?: expenseMap[id]?.partnerName
                ?: if (id == settlementCenter.id) {
                    settlementCenter.name
                } else {
                    "合伙人$id"
                }
            val purchase = purchaseMap[id]?.amount ?: 0.0
            val expense = expenseMap[id]?.amount ?: 0.0
            val receipt = receiptMap[id]?.amount ?: 0.0
            val profit = profitMap[id]?.allocatedProfit ?: 0.0
            val keep = roundMoney(purchase + expense + profit)
            Row(id, name, purchase, expense, receipt, profit, keep, roundMoney(keep - receipt))
        }

        val balanceTotal = roundMoney(rows.sumOf { it.balance })
        if (kotlin.math.abs(balanceTotal) > 0.01) {
            return CashSettlementResult(false, "当前账目还有 ${roundMoney(balanceTotal)} 元无法轧平，请核对进货、收款、费用和利润分配")
        }

        data class TransferTmp(
            val fromId: Long,
            val fromName: String,
            val toId: Long,
            val toName: String,
            val amount: Double
        )

        // 统一采用“资金中心 ↔ 合伙人”的星型结算。
        // 非资金中心之间永远不直接生成 B → C / C → B。
        val transfers =
            rows
                .filter {
                    it.id != settlementCenter.id &&
                        kotlin.math.abs(it.balance) > 0.005
                }
                .map { row ->
                    if (row.balance > 0.005) {
                        TransferTmp(
                            settlementCenter.id,
                            settlementCenter.name,
                            row.id,
                            row.name,
                            roundMoney(row.balance)
                        )
                    } else {
                        TransferTmp(
                            row.id,
                            row.name,
                            settlementCenter.id,
                            settlementCenter.name,
                            roundMoney(-row.balance)
                        )
                    }
                }


        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val oldIds = db.rawQuery(
                "SELECT id FROM daily_cash_settlement WHERE date=? AND deleted=0", arrayOf(date)
            ).use { c -> buildList { while (c.moveToNext()) add(c.long("id")) } }
            oldIds.forEach { oldId ->
                db.update("daily_cash_settlement", ContentValues().apply {
                    put("deleted", 1); put("sync_status", 2); put("updated_at", now)
                }, "id=?", arrayOf(oldId.toString()))
                db.update("settlement_partner", ContentValues().apply {
                    put("deleted", 1); put("sync_status", 2); put("updated_at", now)
                }, "settlement_id=?", arrayOf(oldId.toString()))
                db.update("settlement_transfer", ContentValues().apply {
                    put("deleted", 1); put("sync_status", 2); put("updated_at", now)
                }, "settlement_id=?", arrayOf(oldId.toString()))
            }

            val settlementId = db.insert("daily_cash_settlement", null, baseSyncValues().apply {
                put("date", date)
                put("revenue", summary.revenue)
                put("purchase_cost", summary.purchaseCost)
                put("expense", summary.expense)
                put("profit", summary.profit)
                put("status", 0)
                put("deleted", 0)
            })
            if (settlementId <= 0) return CashSettlementResult(false, "创建结算单失败")

            rows.forEach { r ->
                db.insert("settlement_partner", null, baseSyncValues().apply {
                    put("settlement_id", settlementId)
                    put("date", date)
                    put("partner_id", r.id)
                    put("partner_name", r.name)
                    put("purchase_paid", r.purchase)
                    put("expense_paid", r.expense)
                    put("revenue_received", r.receipt)
                    put("profit_share", r.profit)
                    put("should_keep", r.keep)
                    put("balance", r.balance)
                    put("deleted", 0)
                })
            }
            transfers.forEach { t ->
                db.insert("settlement_transfer", null, baseSyncValues().apply {
                    put("settlement_id", settlementId)
                    put("date", date)
                    put("from_partner_id", t.fromId)
                    put("from_partner_name", t.fromName)
                    put("to_partner_id", t.toId)
                    put("to_partner_name", t.toName)
                    put("amount", t.amount)
                    put("settled_amount", 0)
                    put("settlement_kind", "DAILY")
                    put("batch_key", "daily-$settlementId")
                    put("range_start_date", date)
                    put("range_end_date", date)
                    put("business_day_count", 1)
                    put("confirmed_at", 0)
                    put("focus_partner_id", 0)
                    put("focus_partner_name", "")
                    put("deleted", 0)
                })
            }

            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }

        return CashSettlementResult(true, "今日结算方案已生成", getCashSettlement(date))
    }

    fun confirmCashSettlement(id: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val now = System.currentTimeMillis()
            db.execSQL(
                """
                UPDATE settlement_transfer
                SET settled_amount=amount,
                    confirmed_at=?,
                    sync_status=2,
                    updated_at=?
                WHERE settlement_id=? AND deleted=0
                """.trimIndent(),
                arrayOf<Any?>(now, now, id)
            )
            val changed =
                db.update(
                    "daily_cash_settlement",
                    ContentValues().apply {
                        put("status", 1)
                        put("confirmed_at", now)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=? AND deleted=0",
                    arrayOf(id.toString())
                ) > 0
            db.setTransactionSuccessful()
            changed
        } finally {
            db.endTransaction()
        }
    }

    fun setCashSettlementTransferSettledAmount(
        transferId: Long,
        targetAmount: Double
    ): Boolean {
        val row =
            readableDatabase.rawQuery(
                """
                SELECT settlement_id,amount
                FROM settlement_transfer
                WHERE id=? AND deleted=0
                LIMIT 1
                """.trimIndent(),
                arrayOf(transferId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    c.long("settlement_id") to c.dbl("amount")
                } else {
                    null
                }
            } ?: return false

        val settlementId = row.first
        val maxAmount = roundMoney(row.second)
        val target =
            roundMoney(
                targetAmount.coerceIn(
                    0.0,
                    maxAmount
                )
            )

        val db = writableDatabase
        db.beginTransaction()
        return try {
            val now = System.currentTimeMillis()
            val changed =
                db.update(
                    "settlement_transfer",
                    ContentValues().apply {
                        put("settled_amount", target)
                        put("confirmed_at", if (target > 0.005) now else 0L)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=? AND deleted=0",
                    arrayOf(transferId.toString())
                ) > 0
            if (changed) {
                refreshCashSettlementStatus(
                    db,
                    settlementId,
                    now
                )
            }
            db.setTransactionSuccessful()
            changed
        } finally {
            db.endTransaction()
        }
    }

    fun setCashSettlementPartnerSettledAmount(
        settlementId: Long,
        partnerId: Long,
        targetAmount: Double
    ): Boolean {
        val bundle = getCashSettlementById(settlementId) ?: return false
        val partner =
            bundle.partners.firstOrNull { it.partnerId == partnerId }
                ?: return false

        val maxAmount = roundMoney(kotlin.math.abs(partner.balance))
        val target = roundMoney(targetAmount.coerceIn(0.0, maxAmount))
        val related =
            if (partner.balance >= 0) {
                bundle.transfers.filter { it.toPartnerId == partnerId }
            } else {
                bundle.transfers.filter { it.fromPartnerId == partnerId }
            }

        if (related.isEmpty() && maxAmount > 0.005) return false

        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            var remaining = target
            related.forEach { transfer ->
                val settled = roundMoney(minOf(transfer.amount, remaining))
                db.update(
                    "settlement_transfer",
                    ContentValues().apply {
                        put("settled_amount", settled)
                        put("confirmed_at", if (settled > 0.005) now else 0L)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=? AND deleted=0",
                    arrayOf(transfer.id.toString())
                )
                remaining = roundMoney((remaining - settled).coerceAtLeast(0.0))
            }
            refreshCashSettlementStatus(db, settlementId, now)
            db.setTransactionSuccessful()
            return true
        } finally {
            db.endTransaction()
        }
    }

    private fun refreshCashSettlementStatus(
        db: SQLiteDatabase,
        settlementId: Long,
        now: Long = System.currentTimeMillis()
    ) {
        val amounts =
            db.rawQuery(
                """
                SELECT
                    COALESCE(SUM(amount),0) AS total_amount,
                    COALESCE(SUM(settled_amount),0) AS settled_amount
                FROM settlement_transfer
                WHERE settlement_id=? AND deleted=0
                """.trimIndent(),
                arrayOf(settlementId.toString())
            ).use { c ->
                if (c.moveToFirst()) {
                    c.dbl("total_amount") to c.dbl("settled_amount")
                } else {
                    0.0 to 0.0
                }
            }

        val status =
            when {
                amounts.first <= 0.005 -> 1
                amounts.second <= 0.005 -> 0
                amounts.second + 0.005 >= amounts.first -> 1
                else -> 2
            }

        db.update(
            "daily_cash_settlement",
            ContentValues().apply {
                put("status", status)
                put(
                    "confirmed_at",
                    if (amounts.second > 0.005) now else 0L
                )
                put("sync_status", 2)
                put("updated_at", now)
            },
            "id=? AND deleted=0",
            arrayOf(settlementId.toString())
        )
    }

    private fun getCashSettlementById(id: Long): CashSettlementBundle? {
        val date =
            readableDatabase.rawQuery(
                "SELECT date FROM daily_cash_settlement WHERE id=? AND deleted=0 LIMIT 1",
                arrayOf(id.toString())
            ).use { c ->
                if (c.moveToFirst()) c.str("date") else ""
            }
        if (date.isBlank()) return null
        return getCashSettlement(date)?.takeIf { it.settlement.id == id }
    }

    /**
     * V1.4.7.17: every standalone historical transfer (settlement_id=0) must
     * involve the currently configured settlement center before it may affect
     * fund balances.
     *
     * Older builds did not always persist "结清截至今日" as CUTOFF. During
     * schema upgrades some of those rows were converted from DAILY to LEGACY.
     * Filtering only CUTOFF/CUTOFF_CENTER therefore missed exactly the old
     * B<->C rows we need to retire. The structural rule is more reliable:
     * settlement_id=0 + neither side is the current center = legacy invalid.
     *
     * Keep this as a runtime guard because cloud sync can restore an old row
     * after the DB migration has already finished.
     */
    private fun effectiveFundTransferPredicate(): String {
        val centerId = getSettlementCenter()?.id ?: 0L
        return if (centerId > 0L) {
            """
            settlement_kind!='CUTOFF_LEGACY_INVALID'
            AND NOT (
                settlement_id=0
                AND from_partner_id<>$centerId
                AND to_partner_id<>$centerId
            )
            """.trimIndent()
        } else {
            "settlement_kind!='CUTOFF_LEGACY_INVALID'"
        }
    }

    /**
     * Self-heal old cloud rows as well. Runtime balance correctness does not
     * depend on this update; effectiveFundTransferPredicate() blocks every
     * standalone non-center transfer even when its old kind is LEGACY/DAILY.
     * This update only makes the history classification explicit and syncable.
     */
    private fun normalizeLegacyCutoffTransfersForCurrentCenter() {
        val centerId = getSettlementCenter()?.id ?: return
        if (centerId <= 0L) return

        val now = System.currentTimeMillis()
        val db = writableDatabase

        // Standalone transfers that already follow the active center can be
        // normalized to the canonical CUTOFF_CENTER label. Do not rewrite
        // DAILY rows tied to a real daily settlement (settlement_id>0).
        db.execSQL(
            """
            UPDATE settlement_transfer
            SET settlement_kind='CUTOFF_CENTER',
                sync_status=2,
                updated_at=?
            WHERE deleted=0
              AND settlement_id=0
              AND settlement_kind IN ('CUTOFF','LEGACY','DAILY')
              AND (from_partner_id=? OR to_partner_id=?)
              AND (confirmed_at>0 OR settled_amount>0.005)
            """.trimIndent(),
            arrayOf<Any?>(now, centerId, centerId)
        )

        // Any settled standalone transfer that bypasses the active center is
        // an old accounting-model record. This deliberately includes LEGACY
        // and DAILY labels because old migrations used those labels for some
        // "结清截至今日" rows.
        db.execSQL(
            """
            UPDATE settlement_transfer
            SET settlement_kind='CUTOFF_LEGACY_INVALID',
                sync_status=2,
                updated_at=?
            WHERE deleted=0
              AND settlement_id=0
              AND settlement_kind!='CUTOFF_LEGACY_INVALID'
              AND from_partner_id<>?
              AND to_partner_id<>?
              AND (confirmed_at>0 OR settled_amount>0.005)
            """.trimIndent(),
            arrayOf<Any?>(now, centerId, centerId)
        )
    }

    private data class PartnerFundLedgerDay(
        val date: String,
        val partnerName: String,
        val purchasePaid: Double,
        val expensePaid: Double,
        val revenueReceived: Double,
        val profitShare: Double,
        val dayRawBalance: Double,
        val dailySettlementResidual: Double,
        val standaloneAdjustment: Double,
        val endBalance: Double,
        val settledTransferAmount: Double,
        val hadActivity: Boolean,
        val isClearCheckpoint: Boolean
    )

    /**
     * V1.4.7.26 资金余额统一账本算法。
     *
     * 当某天已经生成“当日结算”时，资金余额必须尊重当日结算自身的
     * partner.balance 与真实 settled_amount，而不能重新把更早已结清的
     * 原始采购/利润再次累计进来。完整结清的当日结算，其当天残余资金
     * 强制为 0；未结/部分结算只结转真实剩余金额。
     *
     * settlement_id=0 的“结清截至今日”属于跨日资金调整，单独作用在
     * 累计余额上。这里不修改“当日结算”的任何生成或确认逻辑。
     */
    private fun buildPartnerFundLedger(
        partnerId: Long,
        endDate: String
    ): List<PartnerFundLedgerDay> {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val transferPredicate = effectiveFundTransferPredicate()

        val dates =
            readableDatabase.rawQuery(
                """
                SELECT date FROM (
                    SELECT date FROM purchase_order
                    WHERE deleted=0 AND date<=?
                    UNION
                    SELECT date FROM store_daily_record
                    WHERE deleted=0 AND date<=?
                    UNION
                    SELECT date FROM profit_distribution
                    WHERE deleted=0 AND date<=?
                    UNION
                    SELECT date FROM daily_cash_settlement
                    WHERE deleted=0 AND date<=?
                    UNION
                    SELECT date FROM settlement_transfer
                    WHERE deleted=0
                      AND $transferPredicate
                      AND settled_amount>0.005
                      AND date<=?
                )
                ORDER BY date
                """.trimIndent(),
                arrayOf(endDate, endDate, endDate, endDate, endDate)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.str("date"))
                }
            }

        var cumulative = 0.0
        var knownName =
            getPartners()
                .firstOrNull { it.id == partnerId }
                ?.name
                .orEmpty()

        return dates.map { date ->
            val purchase =
                getPurchaseTotalsByPartner(date)
                    .firstOrNull { it.partnerId == partnerId }
            val expense =
                getExpenseTotalsByPartner(date)
                    .firstOrNull { it.partnerId == partnerId }
            val receipt =
                getReceiptsByPartner(date)
                    .firstOrNull { it.partnerId == partnerId }
            val profit =
                getEffectiveProfitShares(date)
                    .firstOrNull { it.partnerId == partnerId }

            val purchaseAmount = roundMoney(purchase?.amount ?: 0.0)
            val expenseAmount = roundMoney(expense?.amount ?: 0.0)
            val receiptAmount = roundMoney(receipt?.amount ?: 0.0)
            val profitAmount = roundMoney(profit?.amount ?: 0.0)
            val raw =
                roundMoney(
                    purchaseAmount +
                        expenseAmount +
                        profitAmount -
                        receiptAmount
                )

            val bundle = getCashSettlement(date)
            val settlementPartner =
                bundle?.partners
                    ?.firstOrNull { it.partnerId == partnerId }

            val relatedTransfers =
                getSettlementTransfersForPartnerOnDate(partnerId, date)
                    .filter { it.settledAmount > 0.005 }
            val dailyTransfers =
                relatedTransfers.filter { it.settlementId > 0L }
            val standaloneTransfers =
                relatedTransfers.filter { it.settlementId == 0L }

            val dailySent =
                dailyTransfers
                    .filter { it.fromPartnerId == partnerId }
                    .sumOf { it.settledAmount }
            val dailyReceived =
                dailyTransfers
                    .filter { it.toPartnerId == partnerId }
                    .sumOf { it.settledAmount }

            val dailyResidual =
                if (settlementPartner != null) {
                    if (bundle?.settlement?.status == 1) {
                        // APP 中已经明确“全部结清”，当天不允许再次结转。
                        0.0
                    } else {
                        roundMoney(
                            settlementPartner.balance +
                                dailySent -
                                dailyReceived
                        )
                    }
                } else {
                    // 没有有效当日结算单时，按原始经营数据计算当天资金差。
                    roundMoney(raw + dailySent - dailyReceived)
                }

            val standaloneSent =
                standaloneTransfers
                    .filter { it.fromPartnerId == partnerId }
                    .sumOf { it.settledAmount }
            val standaloneReceived =
                standaloneTransfers
                    .filter { it.toPartnerId == partnerId }
                    .sumOf { it.settledAmount }
            val standaloneAdjustment =
                roundMoney(standaloneSent - standaloneReceived)

            // 一个合伙人的“当日资金”已经通过真实转账结清时，
            // 该日就是资金余额的核对断点。历史版本中部分日期虽然
            // 转账已全部执行，但旧累计算法仍把更早原始数据继续带入，
            // 造成已结清金额在后续再次出现。这里仅用于资金余额视图，
            // 不修改当日结算本身。
            val dailyPartnerCleared =
                settlementPartner != null &&
                    kotlin.math.abs(settlementPartner.balance) > 0.005 &&
                    (
                        bundle?.settlement?.status == 1 ||
                            (
                                dailyTransfers.isNotEmpty() &&
                                    kotlin.math.abs(dailyResidual) <= 0.005
                                )
                        )

            // “结清截至今日”本身就是明确的累计归零动作。
            val cutoffCleared =
                standaloneTransfers.any { transfer ->
                    transfer.settledAmount > 0.005 &&
                        transfer.pendingAmount <= 0.005 &&
                        transfer.settlementKind in setOf("CUTOFF", "CUTOFF_CENTER") &&
                        (
                            transfer.focusPartnerId == partnerId ||
                                (
                                    transfer.focusPartnerId <= 0L &&
                                        (
                                            transfer.fromPartnerId == partnerId ||
                                                transfer.toPartnerId == partnerId
                                            )
                                    )
                            )
                }

            val clearCheckpoint = dailyPartnerCleared || cutoffCleared
            cumulative =
                if (clearCheckpoint) {
                    0.0
                } else {
                    roundMoney(
                        cumulative +
                            dailyResidual +
                            standaloneAdjustment
                    )
                }

            val name =
                settlementPartner?.partnerName
                    ?: profit?.partnerName
                    ?: purchase?.partnerName
                    ?: receipt?.partnerName
                    ?: expense?.partnerName
                    ?: knownName
            if (name.isNotBlank()) knownName = name

            PartnerFundLedgerDay(
                date = date,
                partnerName = knownName.ifBlank { "合伙人$partnerId" },
                purchasePaid = purchaseAmount,
                expensePaid = expenseAmount,
                revenueReceived = receiptAmount,
                profitShare = profitAmount,
                dayRawBalance = raw,
                dailySettlementResidual = roundMoney(dailyResidual),
                standaloneAdjustment = standaloneAdjustment,
                endBalance = cumulative,
                settledTransferAmount =
                    roundMoney(
                        relatedTransfers.sumOf { it.settledAmount }
                    ),
                hadActivity =
                    kotlin.math.abs(raw) > 0.005 ||
                        settlementPartner != null ||
                        relatedTransfers.isNotEmpty(),
                isClearCheckpoint = clearCheckpoint
            )
        }
    }

    fun getPartnerFundBalances(
        endDate: String? = null
    ): List<PartnerFundBalanceSummary> {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val actualEnd = endDate ?: LocalDate.now().toString()

        data class Acc(
            var name: String = "",
            var purchase: Double = 0.0,
            var expense: Double = 0.0,
            var receipt: Double = 0.0,
            var profit: Double = 0.0,
            var sent: Double = 0.0,
            var received: Double = 0.0
        )

        val partnerIds = linkedSetOf<Long>()
        getPartners().forEach { partnerIds += it.id }

        val dates =
            readableDatabase.rawQuery(
                """
                SELECT date FROM purchase_order WHERE deleted=0 AND date<=?
                UNION
                SELECT date FROM store_daily_record WHERE deleted=0 AND date<=?
                UNION
                SELECT date FROM profit_distribution WHERE deleted=0 AND date<=?
                ORDER BY date
                """.trimIndent(),
                arrayOf(actualEnd, actualEnd, actualEnd)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.str("date"))
                }
            }

        val map = linkedMapOf<Long, Acc>()
        fun acc(id: Long, name: String): Acc {
            val row = map.getOrPut(id) { Acc(name = name) }
            if (name.isNotBlank()) row.name = name
            partnerIds += id
            return row
        }

        dates.forEach { date ->
            getPurchaseTotalsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).purchase += it.amount
                }
            getExpenseTotalsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).expense += it.amount
                }
            getReceiptsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).receipt += it.amount
                }
            getEffectiveProfitShares(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).profit += it.amount
                }
        }

        val transferPredicate = effectiveFundTransferPredicate()
        readableDatabase.rawQuery(
            """
            SELECT
                from_partner_id,
                from_partner_name,
                to_partner_id,
                to_partner_name,
                COALESCE(settled_amount,0) AS settled_amount
            FROM settlement_transfer
            WHERE deleted=0
              AND settled_amount>0.005
              AND $transferPredicate
              AND date<=?
            """.trimIndent(),
            arrayOf(actualEnd)
        ).use { c ->
            while (c.moveToNext()) {
                val amount = c.dbl("settled_amount")
                acc(
                    c.long("from_partner_id"),
                    c.str("from_partner_name")
                ).sent += amount
                acc(
                    c.long("to_partner_id"),
                    c.str("to_partner_name")
                ).received += amount
            }
        }

        getPartners().forEach { acc(it.id, it.name) }

        val summaries =
            partnerIds.map { id ->
                val a = map.getOrPut(id) { Acc() }
                val ledger = buildPartnerFundLedger(id, actualEnd)
                val current = ledger.lastOrNull()?.endBalance ?: 0.0
                val latestName = ledger.lastOrNull()?.partnerName.orEmpty()

                PartnerFundBalanceSummary(
                    partnerId = id,
                    partnerName = latestName.ifBlank {
                        a.name.ifBlank { "合伙人$id" }
                    },
                    purchasePaid = roundMoney(a.purchase),
                    expensePaid = roundMoney(a.expense),
                    revenueReceived = roundMoney(a.receipt),
                    profitShare = roundMoney(a.profit),
                    settlementSent = roundMoney(a.sent),
                    settlementReceived = roundMoney(a.received),
                    currentBalance = roundMoney(current)
                )
            }.sortedBy { it.partnerId }

        val centerId = getSettlementCenter()?.id ?: return summaries
        val centerCurrent =
            FundBalancePolicy.centerBalance(
                summaries
                    .filter { it.partnerId != centerId }
                    .map { it.currentBalance }
            )

        return summaries.map { summary ->
            if (summary.partnerId == centerId) {
                summary.copy(currentBalance = centerCurrent)
            } else {
                summary
            }
        }
    }

    fun getFundPeriodSummary(
        startDate: String?,
        endDate: String
    ): FundPeriodSummary {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val transferPredicate = effectiveFundTransferPredicate()
        val whereStart =
            if (startDate != null) "AND date>=?" else ""
        val args =
            if (startDate != null) {
                arrayOf(startDate, endDate)
            } else {
                arrayOf(endDate)
            }
        val dates =
            readableDatabase.rawQuery(
                """
                SELECT DISTINCT date
                FROM store_daily_record
                WHERE deleted=0
                  $whereStart
                  AND date<=?
                ORDER BY date
                """.trimIndent(),
                args
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.str("date"))
                }
            }

        val summaries = dates.map { getDailySummary(it) }
        val settlementWhereStart =
            if (startDate != null) "AND date>=?" else ""
        val settlementArgs =
            if (startDate != null) {
                arrayOf(startDate, endDate)
            } else {
                arrayOf(endDate)
            }
        val settlementAmount =
            readableDatabase.rawQuery(
                """
                SELECT COALESCE(SUM(settled_amount),0) AS amount
                FROM settlement_transfer
                WHERE deleted=0
                  AND settled_amount>0.005
                  AND $transferPredicate
                  $settlementWhereStart
                  AND date<=?
                """.trimIndent(),
                settlementArgs
            ).use { c ->
                if (c.moveToFirst()) roundMoney(c.dbl("amount")) else 0.0
            }

        return FundPeriodSummary(
            startDate =
                startDate ?: dates.firstOrNull().orEmpty(),
            endDate = endDate,
            businessDayCount = dates.size,
            purchaseAmount =
                roundMoney(summaries.sumOf { it.purchaseCost }),
            revenueAmount =
                roundMoney(summaries.sumOf { it.revenue }),
            profitAmount =
                roundMoney(summaries.sumOf { it.profit }),
            settlementAmount = settlementAmount
        )
    }

    fun getPartnerFundPeriodSummaries(
        startDate: String?,
        endDate: String
    ): List<PartnerFundPeriodSummary> {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val transferPredicate = effectiveFundTransferPredicate()
        data class Acc(
            var name: String = "",
            var purchase: Double = 0.0,
            var expense: Double = 0.0,
            var receipt: Double = 0.0,
            var profit: Double = 0.0,
            var sent: Double = 0.0,
            var received: Double = 0.0
        )

        val whereStart =
            if (startDate != null) "AND date>=?" else ""
        val dateArgs =
            if (startDate != null) {
                arrayOf(startDate, endDate)
            } else {
                arrayOf(endDate)
            }
        val dates =
            readableDatabase.rawQuery(
                """
                SELECT DISTINCT date
                FROM store_daily_record
                WHERE deleted=0
                  $whereStart
                  AND date<=?
                ORDER BY date
                """.trimIndent(),
                dateArgs
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(c.str("date"))
                }
            }

        val map = linkedMapOf<Long, Acc>()
        fun acc(id: Long, name: String): Acc {
            val row = map.getOrPut(id) { Acc(name = name) }
            if (name.isNotBlank()) row.name = name
            return row
        }

        dates.forEach { date ->
            getPurchaseTotalsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).purchase += it.amount
                }
            getExpenseTotalsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).expense += it.amount
                }
            getReceiptsByPartner(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).receipt += it.amount
                }
            getEffectiveProfitShares(date)
                .filter { it.partnerId > 0 }
                .forEach {
                    acc(it.partnerId, it.partnerName).profit += it.amount
                }
        }

        val transferWhereStart =
            if (startDate != null) "AND date>=?" else ""
        val transferArgs =
            if (startDate != null) {
                arrayOf(startDate, endDate)
            } else {
                arrayOf(endDate)
            }
        readableDatabase.rawQuery(
            """
            SELECT
                from_partner_id,
                from_partner_name,
                to_partner_id,
                to_partner_name,
                COALESCE(settled_amount,0) AS settled_amount
            FROM settlement_transfer
            WHERE deleted=0
              AND settled_amount>0.005
              AND $transferPredicate
              $transferWhereStart
              AND date<=?
            """.trimIndent(),
            transferArgs
        ).use { c ->
            while (c.moveToNext()) {
                val amount = c.dbl("settled_amount")
                acc(
                    c.long("from_partner_id"),
                    c.str("from_partner_name")
                ).sent += amount
                acc(
                    c.long("to_partner_id"),
                    c.str("to_partner_name")
                ).received += amount
            }
        }

        getPartners().forEach {
            acc(it.id, it.name)
        }

        return map.map { (id, a) ->
            PartnerFundPeriodSummary(
                partnerId = id,
                partnerName = a.name.ifBlank { "合伙人$id" },
                purchasePaid = roundMoney(a.purchase),
                expensePaid = roundMoney(a.expense),
                revenueReceived = roundMoney(a.receipt),
                profitShare = roundMoney(a.profit),
                settlementSent = roundMoney(a.sent),
                settlementReceived = roundMoney(a.received)
            )
        }.sortedBy { it.partnerId }
    }

    private fun readSettlementTransfer(c: Cursor): SettlementTransferRecord =
        SettlementTransferRecord(
            c.long("id"),
            c.long("settlement_id"),
            c.str("date"),
            c.long("from_partner_id"),
            c.str("from_partner_name"),
            c.long("to_partner_id"),
            c.str("to_partner_name"),
            c.dbl("amount"),
            c.dbl("settled_amount"),
            c.str("settlement_kind"),
            c.str("batch_key"),
            c.str("range_start_date"),
            c.str("range_end_date"),
            c.int("business_day_count"),
            c.long("confirmed_at"),
            c.long("focus_partner_id"),
            c.str("focus_partner_name")
        )

    private fun getSettlementTransfersForPartnerOnDate(
        partnerId: Long,
        date: String
    ): List<SettlementTransferRecord> {
        val transferPredicate = effectiveFundTransferPredicate()
        return readableDatabase.rawQuery(
            """
            SELECT *
            FROM settlement_transfer
            WHERE deleted=0
              AND $transferPredicate
              AND date=?
              AND (from_partner_id=? OR to_partner_id=?)
            ORDER BY id
            """.trimIndent(),
            arrayOf(date, partnerId.toString(), partnerId.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(readSettlementTransfer(c))
                }
            }
        }
    }

    private fun countBusinessDays(
        startDate: String,
        endDate: String
    ): Int {
        if (startDate.isBlank() || endDate.isBlank()) return 0
        val count =
            readableDatabase.rawQuery(
                """
                SELECT COUNT(DISTINCT date) AS c
                FROM store_daily_record
                WHERE deleted=0
                  AND date>=?
                  AND date<=?
                """.trimIndent(),
                arrayOf(startDate, endDate)
            ).use { c ->
                if (c.moveToFirst()) c.int("c") else 0
            }
        return count
    }

    fun getPartnerOutstandingWindow(
        partnerId: Long,
        endDate: String = LocalDate.now().toString()
    ): PartnerOutstandingWindow? {
        val center = getSettlementCenter()
        if (center?.id == partnerId) {
            val counterpartWindows =
                getPartners()
                    .filter { it.id != partnerId }
                    .mapNotNull {
                        getPartnerOutstandingWindow(
                            it.id,
                            endDate
                        )
                    }
            val current =
                FundBalancePolicy.centerBalance(
                    counterpartWindows.map { it.currentBalance }
                )
            val openWindows =
                counterpartWindows.filter {
                    kotlin.math.abs(it.currentBalance) > 0.005
                }
            val rangeStart =
                openWindows
                    .map { it.rangeStartDate }
                    .filter { it.isNotBlank() }
                    .minOrNull()
                    .orEmpty()
            val lastClearedDate =
                when {
                    openWindows.isEmpty() -> endDate
                    openWindows.any { it.lastClearedDate.isBlank() } -> ""
                    else ->
                        openWindows
                            .map { it.lastClearedDate }
                            .minOrNull()
                            .orEmpty()
                }
            val businessDays =
                if (rangeStart.isBlank()) {
                    0
                } else {
                    countBusinessDays(rangeStart, endDate)
                }

            return PartnerOutstandingWindow(
                partnerId = partnerId,
                partnerName = center.name,
                endDate = endDate,
                currentBalance = roundMoney(current),
                rangeStartDate = rangeStart,
                rangeEndDate =
                    if (rangeStart.isBlank()) "" else endDate,
                businessDayCount = businessDays,
                lastClearedDate = lastClearedDate,
                settledTransferAmount =
                    roundMoney(
                        counterpartWindows.sumOf {
                            it.settledTransferAmount
                        }
                    )
            )
        }

        val ledger = buildPartnerFundLedger(partnerId, endDate)
        val partner = getPartners().firstOrNull { it.id == partnerId }
        if (ledger.isEmpty() && partner == null) return null

        val current = roundMoney(ledger.lastOrNull()?.endBalance ?: 0.0)
        var lastClearedDate = ""
        var lastClearedIndex = -1

        ledger.forEachIndexed { index, day ->
            if (
                day.hadActivity &&
                (day.isClearCheckpoint || kotlin.math.abs(day.endBalance) <= 0.005)
            ) {
                lastClearedDate = day.date
                lastClearedIndex = index
            }
        }

        val startIndex = (lastClearedIndex + 1).coerceAtLeast(0)
        val openDays = ledger.drop(startIndex)
        val rangeStart =
            if (kotlin.math.abs(current) <= 0.005) {
                ""
            } else {
                openDays.firstOrNull { day ->
                    day.hadActivity &&
                        (
                            kotlin.math.abs(day.dailySettlementResidual) > 0.005 ||
                                kotlin.math.abs(day.standaloneAdjustment) > 0.005
                            )
                }?.date
                    ?: openDays.firstOrNull { it.hadActivity }?.date.orEmpty()
            }

        val businessDays =
            if (rangeStart.isBlank()) {
                0
            } else {
                countBusinessDays(rangeStart, endDate).let { count ->
                    if (count > 0) count
                    else openDays.count { it.date >= rangeStart && it.date <= endDate }
                }
            }

        val settledSinceCutoff =
            openDays.sumOf { it.settledTransferAmount }

        return PartnerOutstandingWindow(
            partnerId = partnerId,
            partnerName =
                ledger.lastOrNull()?.partnerName
                    ?: partner?.name
                    ?: "合伙人$partnerId",
            endDate = endDate,
            currentBalance = current,
            rangeStartDate = rangeStart,
            rangeEndDate = if (rangeStart.isBlank()) "" else endDate,
            businessDayCount = businessDays,
            lastClearedDate = lastClearedDate,
            settledTransferAmount = roundMoney(settledSinceCutoff)
        )
    }

    fun settlePartnerThroughDate(
        partnerId: Long,
        endDate: String = LocalDate.now().toString()
    ): FundBalanceSettlementResult {
        val center =
            getSettlementCenter()
                ?: return FundBalanceSettlementResult(
                    false,
                    "请先到利润分配设置资金中心"
                )
        if (partnerId == center.id) {
            return FundBalanceSettlementResult(
                false,
                "${center.name} 是资金中心，不需要单独执行“结清截至今日”"
            )
        }

        val target =
            getPartnerFundBalances(endDate)
                .firstOrNull {
                    it.partnerId == partnerId &&
                        kotlin.math.abs(it.currentBalance) > 0.005
                }
                ?: return FundBalanceSettlementResult(
                    true,
                    "截至 $endDate 已经结清，无需再次处理"
                )

        val window =
            getPartnerOutstandingWindow(partnerId, endDate)
                ?: return FundBalanceSettlementResult(
                    false,
                    "没有找到该合伙人的资金记录"
                )

        val amount = roundMoney(kotlin.math.abs(target.currentBalance))
        if (amount <= 0.005) {
            return FundBalanceSettlementResult(
                true,
                "截至 $endDate 已经结清，无需再次处理"
            )
        }

        val fromId: Long
        val fromName: String
        val toId: Long
        val toName: String
        if (target.currentBalance > 0.005) {
            fromId = center.id
            fromName = center.name
            toId = target.partnerId
            toName = target.partnerName
        } else {
            fromId = target.partnerId
            fromName = target.partnerName
            toId = center.id
            toName = center.name
        }

        val db = writableDatabase
        val now = System.currentTimeMillis()
        val batchKey = UUID.randomUUID().toString()
        db.beginTransaction()
        return try {
            val inserted =
                db.insert(
                    "settlement_transfer",
                    null,
                    baseSyncValues().apply {
                        put("settlement_id", 0)
                        put("date", endDate)
                        put("from_partner_id", fromId)
                        put("from_partner_name", fromName)
                        put("to_partner_id", toId)
                        put("to_partner_name", toName)
                        put("amount", amount)
                        put("settled_amount", amount)
                        put("settlement_kind", "CUTOFF_CENTER")
                        put("batch_key", batchKey)
                        put(
                            "range_start_date",
                            window.rangeStartDate.ifBlank { endDate }
                        )
                        put("range_end_date", endDate)
                        put(
                            "business_day_count",
                            window.businessDayCount
                        )
                        put("confirmed_at", now)
                        put("focus_partner_id", target.partnerId)
                        put("focus_partner_name", target.partnerName)
                        put("deleted", 0)
                    }
                )
            if (inserted <= 0) {
                throw IllegalStateException("写入结清记录失败")
            }

            db.setTransactionSuccessful()
            FundBalanceSettlementResult(
                true,
                "${target.partnerName} 已结清截至 $endDate 的累计未结 ${moneyForMessage(amount)} 元：$fromName → $toName",
                amount,
                1
            )
        } catch (e: Exception) {
            FundBalanceSettlementResult(
                false,
                "结清失败：${e.message ?: "未知错误"}"
            )
        } finally {
            db.endTransaction()
        }
    }

    private fun moneyForMessage(value: Double): String =
        String.format(Locale.CHINA, "%.2f", roundMoney(value))

    fun getFundSettlementHistory(
        startDate: String? = null,
        endDate: String? = null,
        limit: Int = 120
    ): List<FundSettlementHistoryRecord> {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val records = mutableListOf<FundSettlementHistoryRecord>()

        getCashSettlementsBetween(startDate, endDate).forEach { bundle ->
            val settledTransfers =
                bundle.transfers.filter { it.settledAmount > 0.005 }
            if (settledTransfers.isNotEmpty()) {
                val total = roundMoney(bundle.transfers.sumOf { it.amount })
                val settled = roundMoney(settledTransfers.sumOf { it.settledAmount })
                val status =
                    when {
                        total <= 0.005 -> 1
                        settled + 0.005 >= total -> 1
                        settled > 0.005 -> 2
                        else -> 0
                    }
                val confirmed =
                    listOf(
                        bundle.settlement.confirmedAt,
                        settledTransfers.maxOfOrNull { it.confirmedAt } ?: 0L,
                        bundle.settlement.updatedAt
                    ).maxOrNull() ?: 0L
                records +=
                    FundSettlementHistoryRecord(
                        recordKey = "daily-${bundle.settlement.id}",
                        kind = "DAILY",
                        settlementDate = bundle.settlement.date,
                        periodStart = bundle.settlement.date,
                        periodEnd = bundle.settlement.date,
                        businessDayCount = 1,
                        focusPartnerId = 0L,
                        focusPartnerName = "",
                        totalAmount = total,
                        settledAmount = settled,
                        status = status,
                        confirmedAt = confirmed,
                        transfers = bundle.transfers
                    )
            }
        }

        val clauses =
            mutableListOf(
                "deleted=0",
                "settlement_id=0",
                "(settled_amount>0.005 OR (settlement_kind IN ('CUTOFF','CUTOFF_CENTER','CUTOFF_LEGACY_INVALID') AND confirmed_at>0))"
            )
        val args = mutableListOf<String>()
        if (startDate != null) {
            clauses += "date>=?"
            args += startDate
        }
        if (endDate != null) {
            clauses += "date<=?"
            args += endDate
        }
        val looseTransfers =
            readableDatabase.rawQuery(
                "SELECT * FROM settlement_transfer WHERE ${clauses.joinToString(" AND ")} ORDER BY date DESC,id DESC",
                args.toTypedArray()
            ).use { c ->
                buildList {
                    while (c.moveToNext()) add(readSettlementTransfer(c))
                }
            }

        looseTransfers
            .groupBy { transfer ->
                transfer.batchKey.ifBlank { "legacy-${transfer.id}" }
            }
            .forEach { (key, rows) ->
                val first = rows.first()
                val total = roundMoney(rows.sumOf { it.amount })
                val settled = roundMoney(rows.sumOf { it.settledAmount })
                records +=
                    FundSettlementHistoryRecord(
                        recordKey = key,
                        kind = first.settlementKind.ifBlank { "LEGACY" },
                        settlementDate = first.date,
                        periodStart = first.rangeStartDate.ifBlank { first.date },
                        periodEnd = first.rangeEndDate.ifBlank { first.date },
                        businessDayCount = first.businessDayCount.coerceAtLeast(0),
                        focusPartnerId = first.focusPartnerId,
                        focusPartnerName = first.focusPartnerName,
                        totalAmount = total,
                        settledAmount = settled,
                        status =
                            when {
                                first.settlementKind == "CUTOFF_LEGACY_INVALID" -> 4
                                first.settlementKind in
                                    setOf("CUTOFF", "CUTOFF_CENTER") &&
                                    settled <= 0.005 &&
                                    rows.any { it.confirmedAt > 0L } -> 3
                                settled + 0.005 >= total -> 1
                                settled > 0.005 -> 2
                                else -> 0
                            },
                        confirmedAt = rows.maxOfOrNull { it.confirmedAt } ?: 0L,
                        transfers = rows
                    )
            }

        return records
            .sortedWith(
                compareByDescending<FundSettlementHistoryRecord> { it.settlementDate }
                    .thenByDescending { it.confirmedAt }
            )
            .take(limit)
    }

    fun undoCutoffSettlement(batchKey: String): Boolean {
        if (batchKey.isBlank()) return false
        val exists =
            readableDatabase.rawQuery(
                """
                SELECT COUNT(*) AS c
                FROM settlement_transfer
                WHERE deleted=0
                  AND settlement_id=0
                  AND settlement_kind IN ('CUTOFF','CUTOFF_CENTER')
                  AND batch_key=?
                  AND confirmed_at>0
                """.trimIndent(),
                arrayOf(batchKey)
            ).use { c ->
                c.moveToFirst() && c.int("c") > 0
            }
        if (!exists) return false

        val now = System.currentTimeMillis()
        return writableDatabase.update(
            "settlement_transfer",
            ContentValues().apply {
                put("settled_amount", 0)
                // confirmed_at 保留原确认时间，用于在结算记录中显示“已撤销”
                put("sync_status", 2)
                put("updated_at", now)
            },
            "deleted=0 AND settlement_id=0 AND settlement_kind IN ('CUTOFF','CUTOFF_CENTER') AND batch_key=?",
            arrayOf(batchKey)
        ) > 0
    }

    /**
     * 资金明细性能优化：
     * 过去每一日期调用 getPartnerFundBalances(endDate=date)，而该方法会把
     * 此前所有经营日与所有合伙人重新核算，形成历史天数的平方级查询量。
     * 现在只计算一次完整累计流水，再把各个日期的结果映射到页面明细。
     *
     * 不能只按筛选起始日计算，否则会丢失此前亏损、部分结清及跨日清零。
     * 资金中心余额仍按其余合伙人的未结余额镜像，保持旧版正确口径。
     */
    fun getPartnerDailyFundBalances(
        partnerId: Long,
        startDate: String? = null,
        endDate: String? = null
    ): List<PartnerDailyFundBalanceRecord> {
        val actualEnd = endDate ?: LocalDate.now().toString()

        // Full history is calculated once regardless of the visible seven-day window.
        val ledger = buildPartnerFundLedger(partnerId, actualEnd)
        val ledgerByDate = ledger.associateBy { it.date }
        val centerId = getSettlementCenter()?.id
        val counterparts = if (centerId == partnerId) {
            // Match the official center calculation, including partners
            // who have since been disabled but remain in historical transfers.
            val ids = getPartnerFundBalances(endDate = actualEnd)
                .map { it.partnerId }
                .filter { it != partnerId }
            ids.map { otherId ->
                buildPartnerFundLedger(otherId, actualEnd)
                    .associate { it.date to it.endBalance }
            }
        } else {
            emptyList()
        }
        val balancesByDate = FundBalanceTimeline.indexedBalances(
            fullLedger = ledger.map { it.date to it.endBalance },
            isSettlementCenter = centerId == partnerId,
            counterparts = counterparts
        )

        // Match the original displayed business-day scope; hide empty days.
        // The underlying ledger also includes transfer-only dates so their
        // adjustments are correctly carried into following day balances.
        val dates = readableDatabase.rawQuery(
            """
            SELECT date FROM (
                SELECT date FROM purchase_order WHERE deleted=0
                UNION
                SELECT date FROM store_daily_record WHERE deleted=0
                UNION
                SELECT date FROM profit_distribution WHERE deleted=0
            )
            WHERE date<=?
            """.trimIndent(),
            arrayOf(actualEnd)
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val day = c.str("date")
                    if ((startDate == null || day >= startDate) && day <= actualEnd) {
                        add(day)
                    }
                }
            }.sortedDescending()
        }

        return dates.mapNotNull { date ->
            val day = ledgerByDate[date] ?: return@mapNotNull null
            val relatedTransfers = getSettlementTransfersForPartnerOnDate(partnerId, date)
            val hasActivity =
                kotlin.math.abs(day.dayRawBalance) > 0.005 ||
                    relatedTransfers.isNotEmpty()
            if (!hasActivity) return@mapNotNull null

            val settlement = getCashSettlement(date)
            PartnerDailyFundBalanceRecord(
                date = date,
                partnerId = partnerId,
                partnerName = day.partnerName,
                purchasePaid = day.purchasePaid,
                expensePaid = day.expensePaid,
                revenueReceived = day.revenueReceived,
                profitShare = day.profitShare,
                dayBalance = day.dayRawBalance,
                settledAmount = roundMoney(
                    relatedTransfers
                        .filter { it.settledAmount > 0.005 }
                        .sumOf { it.settledAmount }
                ),
                remainingBalance = roundMoney(balancesByDate[date] ?: 0.0),
                settlementId = settlement?.settlement?.id ?: 0L,
                transfers = relatedTransfers
            )
        }
    }

    fun getPartnerSettlementEvents(
        partnerId: Long,
        startDate: String? = null,
        endDate: String? = null
    ): List<SettlementTransferRecord> {
        normalizeLegacyCutoffTransfersForCurrentCenter()
        val transferPredicate = effectiveFundTransferPredicate()
        val clauses = mutableListOf(
            "deleted=0",
            "settled_amount>0.005",
            transferPredicate,
            "(from_partner_id=? OR to_partner_id=?)"
        )
        val args = mutableListOf(
            partnerId.toString(),
            partnerId.toString()
        )
        if (startDate != null) {
            clauses += "date>=?"
            args += startDate
        }
        if (endDate != null) {
            clauses += "date<=?"
            args += endDate
        }

        return readableDatabase.rawQuery(
            "SELECT * FROM settlement_transfer WHERE ${clauses.joinToString(" AND ")} ORDER BY date DESC, confirmed_at DESC, id DESC",
            args.toTypedArray()
        ).use { c ->
            buildList {
                while (c.moveToNext()) add(readSettlementTransfer(c))
            }
        }
    }

    fun settlePartnerForDate(
        date: String,
        partnerId: Long
    ): PartnerDateSettlementResult {
        var bundle = getCashSettlement(date)
        if (bundle == null) {
            val generated = generateCashSettlement(date)
            if (!generated.success) {
                return PartnerDateSettlementResult(false, generated.message)
            }
            bundle = generated.bundle ?: getCashSettlement(date)
        }

        val partner =
            bundle?.partners?.firstOrNull { it.partnerId == partnerId }
                ?: return PartnerDateSettlementResult(false, "当天没有该合伙人的资金结算数据")
        val amount = roundMoney(kotlin.math.abs(partner.balance))
        if (amount <= 0.005) {
            return PartnerDateSettlementResult(true, "当天无需转账")
        }
        val changed =
            setCashSettlementPartnerSettledAmount(
                bundle.settlement.id,
                partnerId,
                amount
            )
        return if (changed) {
            PartnerDateSettlementResult(true, "${partner.partnerName} · $date 已结清 ${roundMoney(amount)} 元")
        } else {
            PartnerDateSettlementResult(false, "结算失败，请检查当天资金轧差方案")
        }
    }

    fun markPartnerDateUnsettled(
        date: String,
        partnerId: Long
    ): PartnerDateSettlementResult {
        val bundle = getCashSettlement(date)
            ?: return PartnerDateSettlementResult(false, "当天还没有结算记录")
        val partner =
            bundle.partners.firstOrNull { it.partnerId == partnerId }
                ?: return PartnerDateSettlementResult(false, "当天没有该合伙人的资金结算数据")
        val changed =
            setCashSettlementPartnerSettledAmount(
                bundle.settlement.id,
                partnerId,
                0.0
            )
        return if (changed) {
            PartnerDateSettlementResult(true, "${partner.partnerName} · $date 已改为未结算；对应转账双方余额已同步恢复")
        } else {
            PartnerDateSettlementResult(false, "修改失败")
        }
    }

    fun settleCurrentFundBalances(
        partnerIds: Set<Long>,
        settlementDate: String = LocalDate.now().toString()
    ): FundBalanceSettlementResult {
        if (partnerIds.isEmpty()) {
            return FundBalanceSettlementResult(false, "请至少选择两位需要结算的合伙人")
        }

        val selected =
            getPartnerFundBalances()
                .filter {
                    it.partnerId in partnerIds &&
                        kotlin.math.abs(it.currentBalance) > 0.005
                }

        if (selected.size < 2) {
            return FundBalanceSettlementResult(false, "至少需要一位应补和一位应收的合伙人")
        }

        data class MutableFund(
            val id: Long,
            val name: String,
            var amount: Double
        )

        val payers =
            selected
                .filter { it.currentBalance < -0.005 }
                .map {
                    MutableFund(
                        it.partnerId,
                        it.partnerName,
                        roundMoney(-it.currentBalance)
                    )
                }
                .toMutableList()
        val receivers =
            selected
                .filter { it.currentBalance > 0.005 }
                .map {
                    MutableFund(
                        it.partnerId,
                        it.partnerName,
                        roundMoney(it.currentBalance)
                    )
                }
                .toMutableList()

        if (payers.isEmpty() || receivers.isEmpty()) {
            return FundBalanceSettlementResult(
                false,
                "所选合伙人没有可以互相轧差的应收和应补余额"
            )
        }

        data class Transfer(
            val fromId: Long,
            val fromName: String,
            val toId: Long,
            val toName: String,
            val amount: Double
        )

        val transfers = mutableListOf<Transfer>()
        var i = 0
        var j = 0
        while (i < payers.size && j < receivers.size) {
            val amount =
                roundMoney(
                    minOf(
                        payers[i].amount,
                        receivers[j].amount
                    )
                )
            if (amount > 0.005) {
                transfers +=
                    Transfer(
                        payers[i].id,
                        payers[i].name,
                        receivers[j].id,
                        receivers[j].name,
                        amount
                    )
            }
            payers[i].amount =
                roundMoney(payers[i].amount - amount)
            receivers[j].amount =
                roundMoney(receivers[j].amount - amount)
            if (payers[i].amount <= 0.005) i++
            if (receivers[j].amount <= 0.005) j++
        }

        if (transfers.isEmpty()) {
            return FundBalanceSettlementResult(false, "当前没有可执行的资金结算")
        }

        val db = writableDatabase
        db.beginTransaction()
        return try {
            transfers.forEach { t ->
                val id =
                    db.insert(
                        "settlement_transfer",
                        null,
                        baseSyncValues().apply {
                            // settlement_id=0 表示 FIX3 的累计资金余额统一结算，
                            // 不属于某一天的资金轧差方案。
                            put("settlement_id", 0)
                            put("date", settlementDate)
                            put("from_partner_id", t.fromId)
                            put("from_partner_name", t.fromName)
                            put("to_partner_id", t.toId)
                            put("to_partner_name", t.toName)
                            put("amount", t.amount)
                            put("settled_amount", t.amount)
                            put("settlement_kind", "LEGACY")
                            put("batch_key", "legacy-${UUID.randomUUID()}")
                            put("range_start_date", settlementDate)
                            put("range_end_date", settlementDate)
                            put("business_day_count", 0)
                            put("confirmed_at", System.currentTimeMillis())
                            put("focus_partner_id", 0)
                            put("focus_partner_name", "")
                            put("deleted", 0)
                        }
                    )
                if (id <= 0) {
                    throw IllegalStateException("写入统一资金结算失败")
                }
            }
            db.setTransactionSuccessful()
            val total = roundMoney(transfers.sumOf { it.amount })
            FundBalanceSettlementResult(
                true,
                "统一结算已完成 ${roundMoney(total)} 元，共 ${transfers.size} 笔",
                total,
                transfers.size
            )
        } catch (e: Exception) {
            FundBalanceSettlementResult(
                false,
                "统一结算失败：${e.message ?: "未知错误"}"
            )
        } finally {
            db.endTransaction()
        }
    }

    fun deleteCashSettlement(id: Long) {
        val now = System.currentTimeMillis()
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("daily_cash_settlement", ContentValues().apply {
                put("deleted", 1); put("sync_status", 2); put("updated_at", now)
            }, "id=?", arrayOf(id.toString()))
            db.update("settlement_partner", ContentValues().apply {
                put("deleted", 1); put("sync_status", 2); put("updated_at", now)
            }, "settlement_id=?", arrayOf(id.toString()))
            db.update("settlement_transfer", ContentValues().apply {
                put("deleted", 1); put("sync_status", 2); put("updated_at", now)
            }, "settlement_id=?", arrayOf(id.toString()))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getSettlementCenter(): PartnerOption? {
        val explicit =
            readableDatabase.rawQuery(
                """
                SELECT p.id,p.name
                FROM profit_rule r
                JOIN partner p ON p.id=r.partner_id
                WHERE r.deleted=0
                  AND p.deleted=0
                  AND p.enabled=1
                  AND COALESCE(r.is_settlement_center,0)=1
                ORDER BY r.id DESC
                LIMIT 1
                """.trimIndent(),
                null
            ).use { c ->
                if (c.moveToFirst()) {
                    PartnerOption(
                        c.long("id"),
                        c.str("name")
                    )
                } else {
                    null
                }
            }
        if (explicit != null) return explicit

        val fallbackRule =
            readableDatabase.rawQuery(
                """
                SELECT p.id,p.name
                FROM profit_rule r
                JOIN partner p ON p.id=r.partner_id
                WHERE r.deleted=0
                  AND p.deleted=0
                  AND p.enabled=1
                ORDER BY r.id
                LIMIT 1
                """.trimIndent(),
                null
            ).use { c ->
                if (c.moveToFirst()) {
                    PartnerOption(
                        c.long("id"),
                        c.str("name")
                    )
                } else {
                    null
                }
            }
        return fallbackRule ?: getPartners().firstOrNull()
    }

    fun setSettlementCenter(partnerId: Long): Boolean {
        val partner =
            getPartnerById(partnerId)
                ?: return false
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val now = System.currentTimeMillis()
            db.update(
                "profit_rule",
                ContentValues().apply {
                    put("is_settlement_center", 0)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "deleted=0",
                null
            )
            val changed =
                db.update(
                    "profit_rule",
                    ContentValues().apply {
                        put("is_settlement_center", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "partner_id=? AND deleted=0",
                    arrayOf(partner.id.toString())
                ) > 0
            db.setTransactionSuccessful()
            changed
        } finally {
            db.endTransaction()
        }
    }

    fun getProfitRules(): List<ProfitRuleRecord> = readableDatabase.rawQuery(
        """
        SELECT r.partner_id,p.name,r.percent
        FROM profit_rule r
        JOIN partner p ON p.id=r.partner_id
        WHERE r.deleted=0 AND p.deleted=0 AND p.enabled=1
        ORDER BY p.id
        """.trimIndent(), null
    ).use { c -> buildList {
        while (c.moveToNext()) add(ProfitRuleRecord(c.long("partner_id"), c.str("name"), c.dbl("percent")))
    } }

    fun saveProfitRules(
        rules: List<Pair<PartnerOption, Double>>,
        settlementCenterId: Long? = null
    ): Boolean {
        if (rules.isEmpty()) return false
        val total = rules.sumOf { it.second }
        if (kotlin.math.abs(total - 100.0) >= 0.01) return false

        val validIds = rules.map { it.first.id }.toSet()
        val chosenCenterId =
            settlementCenterId
                ?.takeIf { it in validIds }
                ?: getSettlementCenter()
                    ?.id
                    ?.takeIf { it in validIds }
                ?: rules.first().first.id

        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            db.update("profit_rule", ContentValues().apply {
                put("deleted", 1); put("sync_status", 2); put("updated_at", now)
            }, "deleted=0", null)
            rules.forEach { (partner, percent) ->
                val values = baseSyncValues().apply {
                    put("partner_id", partner.id)
                    put("percent", percent)
                    put(
                        "is_settlement_center",
                        if (partner.id == chosenCenterId) 1 else 0
                    )
                    put("deleted", 0)
                }
                // The calculation and whole-rule replacement are unchanged.
                // New identities use a disjoint namespace; failure rolls back.
                if (insertNewMasterRow(db, "profit_rule", values) < 0L) return false
            }
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    fun saveProfitDistribution(date: String, allocations: List<Pair<PartnerOption, Double>>): Boolean {
        if (isV64FinanceProtected(date)) return false // no local regenerated identities for corrected days
        if (allocations.isEmpty()) return false
        val totalPercent = allocations.sumOf { it.second }
        if (kotlin.math.abs(totalPercent - 100.0) >= 0.01) return false
        val profit = getDailySummary(date).profit
        if (kotlin.math.abs(profit) <= 0.005) return false

        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            db.update("profit_distribution", ContentValues().apply {
                put("deleted", 1); put("sync_status", 2); put("updated_at", now)
            }, "date=? AND deleted=0", arrayOf(date))

            var allocatedSoFar = 0.0
            allocations.forEachIndexed { index, (partner, percent) ->
                val amount = if (index == allocations.lastIndex) {
                    roundMoney(profit - allocatedSoFar)
                } else {
                    roundMoney(profit * percent / 100.0).also { allocatedSoFar += it }
                }
                db.insert("profit_distribution", null, baseSyncValues().apply {
                    put("date", date)
                    put("partner_id", partner.id)
                    put("partner_name", partner.name)
                    put("role", "CUSTOM_PERCENT")
                    put("ratio", percent / 100.0)
                    put("weight", 0)
                    put("source_profit", profit)
                    put("allocated_profit", amount)
                    put("deleted", 0)
                })
            }
            invalidateCashSettlementForDate(db, date)
            db.setTransactionSuccessful()
            return true
        } finally { db.endTransaction() }
    }

    fun deleteProfitDistribution(date: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            db.update("profit_distribution", ContentValues().apply {
                put("deleted", 1)
                put("sync_status", 2)
                put("updated_at", now)
            }, "date=? AND deleted=0", arrayOf(date))
            invalidateCashSettlementForDate(db, date)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /**
     * V1.4.7.22 legacy-sync guard.
     *
     * Before numeric-id sync conflicts were fully fixed, two devices could leave
     * multiple active profit_distribution rows for the same business key
     * (date + partner_id) but with different sync_id/local id values. Business
     * semantics allow only one active distribution row per partner per day.
     *
     * We do not destructively delete cloud rows here. Reads select the newest
     * active logical row by row_version, then updated_at, then local id. This
     * prevents duplicate Compose keys and, more importantly, prevents legacy
     * duplicates from double-counting profit in settlement calculations.
     */
    private fun latestProfitDistributionPredicate(alias: String = "pd"): String =
        """
        NOT EXISTS (
            SELECT 1
            FROM profit_distribution newer
            WHERE newer.deleted=0
              AND newer.date=$alias.date
              AND newer.partner_id=$alias.partner_id
              AND (
                    newer.row_version>$alias.row_version
                 OR (newer.row_version=$alias.row_version AND newer.updated_at>$alias.updated_at)
                 OR (newer.row_version=$alias.row_version AND newer.updated_at=$alias.updated_at AND newer.id>$alias.id)
              )
        )
        """.trimIndent()

    /**
     * 资金余额/经营统计专用的“实际个人利润”口径。
     *
     * 总利润始终来自 getDailySummary(date)，因此不会因为某天没有打开
     * “当日结算”而漏掉 profit_distribution。若该日已有完整历史利润分配，
     * 复用其比例；否则使用当前利润规则。该函数只读，不写回利润分配表，
     * 也不改变当日结算的冻结逻辑。
     */
    fun getEffectiveProfitShares(date: String): List<PartnerMoneySummary> {
        val actualProfit = roundMoney(getDailySummary(date).profit)
        if (kotlin.math.abs(actualProfit) <= 0.005) return emptyList()

        val existing = getProfitDistribution(date)
        val existingRatioTotal = existing.sumOf { it.ratio }

        data class ShareRule(
            val partnerId: Long,
            val partnerName: String,
            val ratio: Double
        )

        val rules: List<ShareRule> =
            if (existing.isNotEmpty() && kotlin.math.abs(existingRatioTotal - 1.0) < 0.01) {
                existing.map {
                    ShareRule(
                        partnerId = it.partnerId,
                        partnerName = it.partnerName,
                        ratio = it.ratio
                    )
                }
            } else {
                getProfitRules().map {
                    ShareRule(
                        partnerId = it.partnerId,
                        partnerName = it.partnerName,
                        ratio = it.percent / 100.0
                    )
                }
            }

        if (rules.isEmpty()) return emptyList()
        val totalRatio = rules.sumOf { it.ratio }
        if (totalRatio <= 0.000001) return emptyList()

        var allocated = 0.0
        return rules.mapIndexed { index, rule ->
            val amount =
                if (index == rules.lastIndex) {
                    roundMoney(actualProfit - allocated)
                } else {
                    roundMoney(actualProfit * rule.ratio / totalRatio).also {
                        allocated = roundMoney(allocated + it)
                    }
                }
            PartnerMoneySummary(
                partnerId = rule.partnerId,
                partnerName = rule.partnerName,
                amount = amount
            )
        }
    }

    fun getProfitDistribution(date: String): List<ProfitDistributionRecord> {
        val latest = latestProfitDistributionPredicate("pd")
        return readableDatabase.rawQuery(
            """
            SELECT pd.*
            FROM profit_distribution pd
            WHERE pd.date=?
              AND pd.deleted=0
              AND $latest
            ORDER BY pd.allocated_profit DESC,pd.id
            """.trimIndent(),
            arrayOf(date)
        ).use { c -> profitList(c) }
    }

    fun getRecentProfitDistributions(limit: Int = 80): List<ProfitDistributionRecord> {
        val latest = latestProfitDistributionPredicate("pd")
        return readableDatabase.rawQuery(
            """
            SELECT pd.*
            FROM profit_distribution pd
            WHERE pd.deleted=0
              AND $latest
            ORDER BY pd.date DESC,pd.id
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.toString())
        ).use { c -> profitList(c) }
    }

    fun getProfitDistributionsBetween(start: String?, end: String?): List<ProfitDistributionRecord> {
        val where =
            if (start != null && end != null) {
                "AND pd.date>=? AND pd.date<=?"
            } else {
                ""
            }
        val args =
            if (start != null && end != null) {
                arrayOf(start, end)
            } else {
                emptyArray()
            }
        val latest = latestProfitDistributionPredicate("pd")
        return readableDatabase.rawQuery(
            """
            SELECT pd.*
            FROM profit_distribution pd
            WHERE pd.deleted=0
              $where
              AND $latest
            ORDER BY pd.date DESC,pd.id
            """.trimIndent(),
            args
        ).use { c -> profitList(c) }
    }

    private fun profitList(c: Cursor): List<ProfitDistributionRecord> = buildList {
        while (c.moveToNext()) add(ProfitDistributionRecord(
            c.long("id"), c.str("date"), c.long("partner_id"), c.str("partner_name"), c.str("role"),
            c.dbl("ratio"), c.int("weight"), c.dbl("source_profit"), c.dbl("allocated_profit")
        ))
    }

    fun getProfitSettlementDaily(
        start: String?,
        end: String?
    ): List<DailyPartnerProfitSettlement> {
        val rangeWhere =
            if (start != null && end != null) "AND pd.date>=? AND pd.date<=?" else ""
        val args =
            if (start != null && end != null) arrayOf(start, end) else emptyArray()

        return readableDatabase.rawQuery(
            """
            SELECT
                pd.date AS profit_date,
                pd.partner_id AS partner_id,
                MAX(pd.partner_name) AS partner_name,
                COALESCE(SUM(pd.allocated_profit),0) AS earned_profit,
                COALESCE((
                    SELECT SUM(psi.profit_amount)
                    FROM profit_settlement_item psi
                    JOIN profit_settlement_batch psb0
                      ON psb0.id=psi.batch_id
                     AND psb0.deleted=0
                    WHERE psi.deleted=0
                      AND psi.profit_date=pd.date
                      AND psi.partner_id=pd.partner_id
                ),0) AS settled_profit,
                COALESCE((
                    SELECT MAX(psb.settlement_date)
                    FROM profit_settlement_item psi2
                    JOIN profit_settlement_batch psb ON psb.id=psi2.batch_id
                    WHERE psi2.deleted=0
                      AND psb.deleted=0
                      AND psi2.profit_date=pd.date
                      AND psi2.partner_id=pd.partner_id
                ),'') AS last_settlement_date
            FROM profit_distribution pd
            WHERE pd.deleted=0 $rangeWhere
              AND ${latestProfitDistributionPredicate("pd")}
            GROUP BY pd.date,pd.partner_id
            ORDER BY pd.date DESC,pd.partner_id
            """.trimIndent(),
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val earned = roundMoney(c.dbl("earned_profit"))
                    val settled = roundMoney(c.dbl("settled_profit"))
                    add(
                        DailyPartnerProfitSettlement(
                            date = c.str("profit_date"),
                            partnerId = c.long("partner_id"),
                            partnerName = c.str("partner_name"),
                            earnedProfit = earned,
                            settledProfit = settled,
                            pendingProfit = roundMoney(earned - settled),
                            lastSettlementDate = c.str("last_settlement_date")
                        )
                    )
                }
            }
        }
    }

    fun getPartnerProfitSettlementSummary(
        start: String?,
        end: String?
    ): List<PartnerProfitSettlementSummary> {
        val daily = getProfitSettlementDaily(start, end)
        if (daily.isEmpty()) return emptyList()

        data class Acc(
            var name: String = "",
            var earned: Double = 0.0,
            var settled: Double = 0.0
        )

        val map = linkedMapOf<Long, Acc>()
        daily.forEach { row ->
            val acc = map.getOrPut(row.partnerId) {
                Acc(name = row.partnerName)
            }
            if (row.partnerName.isNotBlank()) acc.name = row.partnerName
            acc.earned += row.earnedProfit
            acc.settled += row.settledProfit
        }

        return map.map { (partnerId, acc) ->
            val earned = roundMoney(acc.earned)
            val settled = roundMoney(acc.settled)
            PartnerProfitSettlementSummary(
                partnerId = partnerId,
                partnerName = acc.name.ifBlank { "合伙人$partnerId" },
                earnedProfit = earned,
                settledProfit = settled,
                pendingProfit = roundMoney(earned - settled)
            )
        }.sortedBy { it.partnerId }
    }

    fun createProfitSettlementBatch(
        start: String,
        end: String,
        partnerIds: Set<Long>,
        settlementDate: String = LocalDate.now().toString(),
        note: String = ""
    ): ProfitSettlementCreateResult {
        if (start > end) {
            return ProfitSettlementCreateResult(false, "开始日期不能晚于结束日期")
        }
        if (partnerIds.isEmpty()) {
            return ProfitSettlementCreateResult(false, "请至少选择一位合伙人")
        }

        val dailyRows =
            getProfitSettlementDaily(start, end)

        val selectedNet =
            dailyRows
                .filter { it.partnerId in partnerIds }
                .groupBy { it.partnerId }
                .mapValues { (_, rows) ->
                    roundMoney(rows.sumOf { it.pendingProfit })
                }

        val payablePartnerIds =
            selectedNet
                .filterValues { it > 0.005 }
                .keys

        val pendingRows =
            dailyRows.filter {
                it.partnerId in payablePartnerIds &&
                    kotlin.math.abs(it.pendingProfit) > 0.005
            }

        if (pendingRows.isEmpty()) {
            return ProfitSettlementCreateResult(
                false,
                "所选合伙人抵扣亏损后没有可发放的净利润"
            )
        }

        val total = roundMoney(pendingRows.sumOf { it.pendingProfit })
        val db = writableDatabase
        db.beginTransaction()
        try {
            val batchId =
                db.insert(
                    "profit_settlement_batch",
                    null,
                    baseSyncValues().apply {
                        put("settlement_date", settlementDate)
                        put("period_start", start)
                        put("period_end", end)
                        put("total_amount", total)
                        put("note", note)
                        put("deleted", 0)
                    }
                )

            if (batchId <= 0) {
                return ProfitSettlementCreateResult(false, "创建利润结算批次失败")
            }

            pendingRows.forEach { row ->
                val itemId =
                    db.insert(
                        "profit_settlement_item",
                        null,
                        baseSyncValues().apply {
                            put("batch_id", batchId)
                            put("profit_date", row.date)
                            put("partner_id", row.partnerId)
                            put("partner_name", row.partnerName)
                            put("profit_amount", row.pendingProfit)
                            put("deleted", 0)
                        }
                    )
                if (itemId <= 0) {
                    throw IllegalStateException("创建利润结算明细失败")
                }
            }

            db.setTransactionSuccessful()
            return ProfitSettlementCreateResult(
                success = true,
                message = "已确认利润净额 ${roundMoney(total)} 元（已自动抵扣同范围亏损）",
                batchId = batchId,
                totalAmount = total,
                itemCount = pendingRows.size
            )
        } catch (e: Exception) {
            return ProfitSettlementCreateResult(
                false,
                "利润结算失败：${e.message ?: "未知错误"}"
            )
        } finally {
            db.endTransaction()
        }
    }

    fun getProfitSettlementBatches(
        startSettlementDate: String? = null,
        endSettlementDate: String? = null,
        limit: Int = 100
    ): List<ProfitSettlementBatchRecord> {
        val where =
            if (startSettlementDate != null && endSettlementDate != null) {
                "AND settlement_date>=? AND settlement_date<=?"
            } else {
                ""
            }
        val args =
            if (startSettlementDate != null && endSettlementDate != null) {
                arrayOf(
                    startSettlementDate,
                    endSettlementDate,
                    limit.toString()
                )
            } else {
                arrayOf(limit.toString())
            }

        return readableDatabase.rawQuery(
            """
            SELECT *
            FROM profit_settlement_batch
            WHERE deleted=0 $where
            ORDER BY settlement_date DESC,id DESC
            LIMIT ?
            """.trimIndent(),
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ProfitSettlementBatchRecord(
                            id = c.long("id"),
                            settlementDate = c.str("settlement_date"),
                            periodStart = c.str("period_start"),
                            periodEnd = c.str("period_end"),
                            totalAmount = c.dbl("total_amount"),
                            note = c.str("note"),
                            createdAt = c.long("created_at")
                        )
                    )
                }
            }
        }
    }

    fun getProfitSettlementBatchesForProfitPeriod(
        startProfitDate: String?,
        endProfitDate: String?,
        limit: Int = 100
    ): List<ProfitSettlementBatchRecord> {
        val where =
            if (startProfitDate != null && endProfitDate != null) {
                "AND psi.profit_date>=? AND psi.profit_date<=?"
            } else {
                ""
            }
        val args =
            if (startProfitDate != null && endProfitDate != null) {
                arrayOf(
                    startProfitDate,
                    endProfitDate,
                    limit.toString()
                )
            } else {
                arrayOf(limit.toString())
            }

        return readableDatabase.rawQuery(
            """
            SELECT
                psb.id,
                psb.settlement_date,
                psb.period_start,
                psb.period_end,
                COALESCE(SUM(psi.profit_amount),0) AS total_amount,
                psb.note,
                psb.created_at
            FROM profit_settlement_batch psb
            JOIN profit_settlement_item psi
              ON psi.batch_id=psb.id
             AND psi.deleted=0
            WHERE psb.deleted=0 $where
            GROUP BY
                psb.id,
                psb.settlement_date,
                psb.period_start,
                psb.period_end,
                psb.note,
                psb.created_at
            ORDER BY psb.settlement_date DESC,psb.id DESC
            LIMIT ?
            """.trimIndent(),
            args
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ProfitSettlementBatchRecord(
                            id = c.long("id"),
                            settlementDate =
                                c.str("settlement_date"),
                            periodStart =
                                c.str("period_start"),
                            periodEnd =
                                c.str("period_end"),
                            totalAmount =
                                c.dbl("total_amount"),
                            note = c.str("note"),
                            createdAt =
                                c.long("created_at")
                        )
                    )
                }
            }
        }
    }

    fun getProfitSettlementItems(
        batchId: Long
    ): List<ProfitSettlementItemRecord> =
        readableDatabase.rawQuery(
            """
            SELECT *
            FROM profit_settlement_item
            WHERE batch_id=? AND deleted=0
            ORDER BY profit_date DESC,partner_id,id
            """.trimIndent(),
            arrayOf(batchId.toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        ProfitSettlementItemRecord(
                            id = c.long("id"),
                            batchId = c.long("batch_id"),
                            profitDate = c.str("profit_date"),
                            partnerId = c.long("partner_id"),
                            partnerName = c.str("partner_name"),
                            profitAmount = c.dbl("profit_amount"),
                            createdAt = c.long("created_at")
                        )
                    )
                }
            }
        }

    fun clearProfitSettlementsForPartner(partnerId: Long): Int {
        if (partnerId <= 0L) return 0
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val changed =
                db.update(
                    "profit_settlement_item",
                    ContentValues().apply {
                        put("deleted", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "partner_id=? AND deleted=0",
                    arrayOf(partnerId.toString())
                )

            // 没有任何有效明细的空批次一并软删除，避免报表继续把空批次当成有效结算。
            db.execSQL(
                """
                UPDATE profit_settlement_batch
                SET deleted=1,
                    sync_status=2,
                    updated_at=?
                WHERE deleted=0
                  AND NOT EXISTS (
                      SELECT 1
                      FROM profit_settlement_item psi
                      WHERE psi.batch_id=profit_settlement_batch.id
                        AND psi.deleted=0
                  )
                """.trimIndent(),
                arrayOf<Any?>(now)
            )

            db.setTransactionSuccessful()
            return changed
        } finally {
            db.endTransaction()
        }
    }

    fun deleteProfitSettlementBatch(batchId: Long): Boolean {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val batchChanged =
                db.update(
                    "profit_settlement_batch",
                    ContentValues().apply {
                        put("deleted", 1)
                        put("sync_status", 2)
                        put("updated_at", now)
                    },
                    "id=? AND deleted=0",
                    arrayOf(batchId.toString())
                )

            db.update(
                "profit_settlement_item",
                ContentValues().apply {
                    put("deleted", 1)
                    put("sync_status", 2)
                    put("updated_at", now)
                },
                "batch_id=? AND deleted=0",
                arrayOf(batchId.toString())
            )

            db.setTransactionSuccessful()
            return batchChanged > 0
        } finally {
            db.endTransaction()
        }
    }

    private fun saveHistoricalPurchaseCandidates(
        batchId: Long,
        fileName: String,
        candidates: List<ParsedPurchaseCandidate>
    ): Pair<Int, Int> {
        if (candidates.isEmpty()) return 0 to 0

        val db = writableDatabase
        val now = System.currentTimeMillis()
        var inserted = 0
        var duplicates = 0

        candidates.forEach { candidate ->
            val rowId =
                db.insertWithOnConflict(
                    "historical_purchase_candidate",
                    null,
                    ContentValues().apply {
                        put("platform", candidate.platform.name)
                        put("dedupe_key", candidate.dedupeKey)
                        put("transaction_ref", candidate.transactionRef)
                        put("trade_time", candidate.tradeTime)
                        put("business_date", candidate.businessDate)
                        put("amount", candidate.amount)
                        put("counterparty_key", candidate.counterpartyKey)
                        put("counterparty_name", candidate.counterpartyName)
                        put("identity_confidence", candidate.identityConfidence)
                        put("transaction_type", candidate.transactionType)
                        put("trade_status", candidate.tradeStatus)
                        put("status", "PENDING")
                        put("source_batch_id", batchId)
                        put("source_file", fileName)
                        put("created_at", now)
                        put("updated_at", now)
                    },
                    SQLiteDatabase.CONFLICT_IGNORE
                )
            if (rowId > 0L) inserted += 1 else duplicates += 1
        }

        return inserted to duplicates
    }

    fun importCustomerPaymentBill(
        fileName: String,
        fileHash: String,
        parsed: PaymentBillParseResult
    ): PaymentImportOutcome {
        val db = writableDatabase
        val (receiptStart, receiptEnd, receiptDays) =
            CustomerImportCoverageEngine.importRange(parsed.transactions)
        val receiptRows = parsed.transactions.count { it.amount > 0.005 }

        val existing =
            db.rawQuery(
                "SELECT * FROM payment_import_batch WHERE file_hash=? LIMIT 1",
                arrayOf(fileHash)
            ).use { c ->
                if (!c.moveToFirst()) {
                    null
                } else {
                    PaymentImportBatchRecord(
                        id = c.long("id"),
                        platform = c.str("platform"),
                        fileName = c.str("file_name"),
                        fileHash = c.str("file_hash"),
                        totalRows = c.int("total_rows"),
                        acceptedRows = c.int("accepted_rows"),
                        duplicateRows = c.int("duplicate_rows"),
                        ignoredRows = c.int("ignored_rows"),
                        refundRows = c.int("refund_rows"),
                        errorRows = c.int("error_rows"),
                        importedAt = c.long("imported_at")
                    )
                }
            }

        if (existing != null) {
            // Same file hash is not proof that an older parser recognized every
            // legitimate receipt. Reparse without deleting any original records:
            // only previously missed receipts and source links are inserted.
            if (existing.platform != parsed.platform.name) {
                throw IllegalArgumentException("同一账单文件的平台识别不一致，请检查文件")
            }
            db.beginTransaction()
            try {
                val batchId = existing.id
                val now = System.currentTimeMillis()
                var inserted = 0
                var duplicates = 0
                var unmatched = 0
                var orphanRefunds = 0
            // Insert payment rows before pure refund rows so a refund in the same
            // exported file can resolve its original QR/business receipt.
            parsed.transactions
                .sortedBy { receipt ->
                    if (receipt.amount > 0.005) 0 else 1
                }
                .forEach { receipt ->
                    val original =
                        if (
                            receipt.amount <= 0.005 &&
                            receipt.refundAmount > 0.005
                        ) {
                            findOriginalCustomerPayment(
                                db = db,
                                platform = receipt.platform.name,
                                transactionRef = receipt.transactionRef
                            )
                        } else {
                            null
                        }

                    // A standalone refund is customer data only when the original
                    // QR/business receipt is already known. Never infer an
                    // operating customer from an orphan refund.
                    if (
                        receipt.amount <= 0.005 &&
                        receipt.refundAmount > 0.005 &&
                        original == null
                    ) {
                        orphanRefunds += 1
                        return@forEach
                    }

                    val store =
                        if (original != null) {
                            original.store
                        } else {
                            resolveCustomerPaymentStore(
                                db = db,
                                tradeTime = receipt.tradeTime,
                                businessDate = receipt.businessDate
                            )
                        }

                    val customerKey =
                        original?.customerKey
                            ?: receipt.customerKey
                    val customerName =
                        original?.customerName
                            ?: receipt.customerName
                    val identityConfidence =
                        original?.identityConfidence
                            ?: receipt.identityConfidence

                    val rowId =
                        db.insertWithOnConflict(
                            "customer_payment_transaction",
                            null,
                            ContentValues().apply {
                                put("platform", receipt.platform.name)
                                put("dedupe_key", receipt.dedupeKey)
                                put("transaction_ref", receipt.transactionRef)
                                put("trade_time", receipt.tradeTime)
                                put("business_date", receipt.businessDate)
                                put("amount", receipt.amount)
                                put("refund_amount", receipt.refundAmount)
                                put("net_amount", receipt.netAmount)
                                put("customer_key", customerKey)
                                put("customer_name", customerName)
                                put("identity_confidence", identityConfidence)
                                put("transaction_type", receipt.transactionType)
                                put("trade_status", receipt.tradeStatus)
                                put("store_id", store?.id ?: 0L)
                                put("store_name", store?.name.orEmpty())
                                put("source_batch_id", batchId)
                                put("source_file", fileName)
                                put("created_at", now)
                            },
                            SQLiteDatabase.CONFLICT_IGNORE
                        )

                    // Record every export containing this trade, including deduplicated rows.
                    // This is analytics-only lineage, never an extra customer payment.
                    db.insertWithOnConflict(
                        "customer_payment_source_link", null, ContentValues().apply {
                            put("platform", receipt.platform.name)
                            put("dedupe_key", receipt.dedupeKey)
                            put("file_hash", fileHash)
                        }, SQLiteDatabase.CONFLICT_IGNORE
                    )

                    if (rowId > 0L) {
                        inserted += 1
                        if (store == null) {
                            unmatched += 1
                        }
                    } else {
                        duplicates += 1
                    }
                }


                val purchaseImport = saveHistoricalPurchaseCandidates(
                    batchId = batchId,
                    fileName = existing.fileName,
                    candidates = parsed.purchaseCandidates
                )
                db.update(
                    "payment_import_batch",
                    ContentValues().apply {
                        // Refresh parser-dependent counts and observed dates.
                        // Initial import identity/time remain unchanged.
                        put("accepted_rows", maxOf(existing.acceptedRows, parsed.acceptedRows))
                        put("ignored_rows", parsed.ignoredRows + orphanRefunds)
                        put("refund_rows", parsed.refundRows)
                        put("error_rows", parsed.errorRows)
                        if (receiptStart.isNotBlank()) {
                            put("observed_first_date", receiptStart)
                            put("observed_last_date", receiptEnd)
                            put("observed_receipt_days", receiptDays)
                            put("observed_receipt_rows", receiptRows)
                        }
                    },
                    "id=?", arrayOf(batchId.toString())
                )
                db.setTransactionSuccessful()
                return PaymentImportOutcome(
                    batchId = batchId,
                    platform = existing.platform,
                    fileName = existing.fileName,
                    totalRows = parsed.totalRows,
                    acceptedRows = parsed.acceptedRows,
                    insertedRows = inserted,
                    duplicateRows = duplicates,
                    ignoredRows = parsed.ignoredRows + orphanRefunds,
                    refundRows = parsed.refundRows,
                    errorRows = parsed.errorRows,
                    unmatchedStoreRows = unmatched,
                    duplicateFile = true,
                    purchaseCandidateRows = parsed.purchaseCandidates.size,
                    purchaseCandidateInsertedRows = purchaseImport.first,
                    purchaseCandidateDuplicateRows = purchaseImport.second,
                    firstReceiptDate = receiptStart,
                    lastReceiptDate = receiptEnd,
                    receiptDays = receiptDays
                )
            } finally {
                db.endTransaction()
            }
        }

        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            val batchId =
                db.insertOrThrow(
                    "payment_import_batch",
                    null,
                    ContentValues().apply {
                        put("platform", parsed.platform.name)
                        put("file_name", fileName)
                        put("file_hash", fileHash)
                        put("total_rows", parsed.totalRows)
                        put("accepted_rows", parsed.acceptedRows)
                        put("duplicate_rows", 0)
                        put("ignored_rows", parsed.ignoredRows)
                        put("refund_rows", parsed.refundRows)
                        put("error_rows", parsed.errorRows)
                        put("imported_at", now)
                        put("observed_first_date", receiptStart)
                        put("observed_last_date", receiptEnd)
                        put("observed_receipt_days", receiptDays)
                        put("observed_receipt_rows", receiptRows)
                    }
                )

            var inserted = 0
            var duplicates = 0
            var unmatched = 0
            var orphanRefunds = 0

            // Insert payment rows before pure refund rows so a refund in the same
            // exported file can resolve its original QR/business receipt.
            parsed.transactions
                .sortedBy { receipt ->
                    if (receipt.amount > 0.005) 0 else 1
                }
                .forEach { receipt ->
                    val original =
                        if (
                            receipt.amount <= 0.005 &&
                            receipt.refundAmount > 0.005
                        ) {
                            findOriginalCustomerPayment(
                                db = db,
                                platform = receipt.platform.name,
                                transactionRef = receipt.transactionRef
                            )
                        } else {
                            null
                        }

                    // A standalone refund is customer data only when the original
                    // QR/business receipt is already known. Never infer an
                    // operating customer from an orphan refund.
                    if (
                        receipt.amount <= 0.005 &&
                        receipt.refundAmount > 0.005 &&
                        original == null
                    ) {
                        orphanRefunds += 1
                        return@forEach
                    }

                    val store =
                        if (original != null) {
                            original.store
                        } else {
                            resolveCustomerPaymentStore(
                                db = db,
                                tradeTime = receipt.tradeTime,
                                businessDate = receipt.businessDate
                            )
                        }

                    val customerKey =
                        original?.customerKey
                            ?: receipt.customerKey
                    val customerName =
                        original?.customerName
                            ?: receipt.customerName
                    val identityConfidence =
                        original?.identityConfidence
                            ?: receipt.identityConfidence

                    val rowId =
                        db.insertWithOnConflict(
                            "customer_payment_transaction",
                            null,
                            ContentValues().apply {
                                put("platform", receipt.platform.name)
                                put("dedupe_key", receipt.dedupeKey)
                                put("transaction_ref", receipt.transactionRef)
                                put("trade_time", receipt.tradeTime)
                                put("business_date", receipt.businessDate)
                                put("amount", receipt.amount)
                                put("refund_amount", receipt.refundAmount)
                                put("net_amount", receipt.netAmount)
                                put("customer_key", customerKey)
                                put("customer_name", customerName)
                                put("identity_confidence", identityConfidence)
                                put("transaction_type", receipt.transactionType)
                                put("trade_status", receipt.tradeStatus)
                                put("store_id", store?.id ?: 0L)
                                put("store_name", store?.name.orEmpty())
                                put("source_batch_id", batchId)
                                put("source_file", fileName)
                                put("created_at", now)
                            },
                            SQLiteDatabase.CONFLICT_IGNORE
                        )

                    // Record every export containing this trade, including deduplicated rows.
                    // This is analytics-only lineage, never an extra customer payment.
                    db.insertWithOnConflict(
                        "customer_payment_source_link", null, ContentValues().apply {
                            put("platform", receipt.platform.name)
                            put("dedupe_key", receipt.dedupeKey)
                            put("file_hash", fileHash)
                        }, SQLiteDatabase.CONFLICT_IGNORE
                    )

                    if (rowId > 0L) {
                        inserted += 1
                        if (store == null) {
                            unmatched += 1
                        }
                    } else {
                        duplicates += 1
                    }
                }

            val purchaseImport =
                saveHistoricalPurchaseCandidates(
                    batchId = batchId,
                    fileName = fileName,
                    candidates = parsed.purchaseCandidates
                )

            val effectiveIgnored =
                parsed.ignoredRows +
                    orphanRefunds

            db.update(
                "payment_import_batch",
                ContentValues().apply {
                    put("duplicate_rows", duplicates)
                    put("ignored_rows", effectiveIgnored)
                },
                "id=?",
                arrayOf(batchId.toString())
            )

            db.setTransactionSuccessful()

            return PaymentImportOutcome(
                batchId = batchId,
                platform = parsed.platform.name,
                fileName = fileName,
                totalRows = parsed.totalRows,
                acceptedRows = parsed.acceptedRows,
                insertedRows = inserted,
                duplicateRows = duplicates,
                ignoredRows =
                    parsed.ignoredRows +
                        orphanRefunds,
                refundRows = parsed.refundRows,
                errorRows = parsed.errorRows,
                unmatchedStoreRows = unmatched,
                duplicateFile = false,
                purchaseCandidateRows = parsed.purchaseCandidates.size,
                purchaseCandidateInsertedRows = purchaseImport.first,
                purchaseCandidateDuplicateRows = purchaseImport.second,
                firstReceiptDate = receiptStart,
                lastReceiptDate = receiptEnd,
                receiptDays = receiptDays
            )
        } finally {
            db.endTransaction()
        }
    }

    private data class OriginalCustomerPayment(
        val customerKey: String,
        val customerName: String,
        val identityConfidence: String,
        val store: StoreOption?
    )

    private fun findOriginalCustomerPayment(
        db: SQLiteDatabase,
        platform: String,
        transactionRef: String
    ): OriginalCustomerPayment? {
        if (transactionRef.isBlank()) return null

        return db.rawQuery(
            """
            SELECT
                t.customer_key,
                t.customer_name,
                t.identity_confidence,
                t.store_id,
                t.store_name,
                s.address,
                s.latitude,
                s.longitude,
                s.sync_id,
                s.default_start_time,
                s.default_end_time
            FROM customer_payment_transaction t
            LEFT JOIN store s ON s.id=t.store_id
            WHERE
                t.platform=?
                AND t.transaction_ref=?
                AND t.amount>0.005
            ORDER BY t.trade_time ASC,t.id ASC
            LIMIT 1
            """.trimIndent(),
            arrayOf(
                platform,
                transactionRef
            )
        ).use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                val storeId = c.long("store_id")
                OriginalCustomerPayment(
                    customerKey = c.str("customer_key"),
                    customerName = c.str("customer_name"),
                    identityConfidence = c.str("identity_confidence"),
                    store =
                        if (storeId > 0L) {
                            StoreOption(
                                id = storeId,
                                name = c.str("store_name"),
                                address =
                                    if (c.getColumnIndex("address") >= 0) c.str("address") else "",
                                latitude =
                                    c.getColumnIndex("latitude")
                                        .takeIf { it >= 0 && !c.isNull(it) }
                                        ?.let { c.getDouble(it) },
                                longitude =
                                    c.getColumnIndex("longitude")
                                        .takeIf { it >= 0 && !c.isNull(it) }
                                        ?.let { c.getDouble(it) },
                                syncId =
                                    if (c.getColumnIndex("sync_id") >= 0) c.str("sync_id") else "",
                                defaultStartTime =
                                    if (c.getColumnIndex("default_start_time") >= 0) {
                                        c.str("default_start_time").ifBlank { "16:00" }
                                    } else {
                                        "16:00"
                                    },
                                defaultEndTime =
                                    if (c.getColumnIndex("default_end_time") >= 0) {
                                        c.str("default_end_time").ifBlank { "24:00" }
                                    } else {
                                        "24:00"
                                    }
                            )
                        } else {
                            null
                        }
                )
            }
        }
    }

    /**
     * A payment is assigned only when a saved, non-deleted business window
     * uniquely contains its actual timestamp. Looking at both calendar dates
     * allows a 00:30 sale to belong to yesterday's 16:00–02:00 shift.
     * A single store on a date is NOT sufficient evidence by itself.
     */
    private fun resolveCustomerPaymentStore(
        db: SQLiteDatabase,
        tradeTime: String,
        businessDate: String
    ): StoreOption? {
        val moment = runCatching {
            LocalDateTime.parse(tradeTime, CUSTOMER_PAYMENT_DATE_TIME)
        }.getOrNull() ?: return null
        val tradeDay = moment.toLocalDate()
        val candidates = db.rawQuery(
            """
            SELECT d.date,d.store_id,d.store_name,
                   COALESCE(NULLIF(d.actual_start_time,''),
                            NULLIF(s.default_start_time,''),'16:00') AS traffic_start,
                   COALESCE(NULLIF(d.actual_end_time,''),
                            NULLIF(s.default_end_time,''),'24:00') AS traffic_end,
                   s.address,s.latitude,s.longitude,s.sync_id,
                   s.default_start_time,s.default_end_time
            FROM store_daily_record d
            LEFT JOIN store s ON s.id=d.store_id
            WHERE d.deleted=0 AND d.store_id>0 AND d.date IN (?,?)
            ORDER BY d.date,d.id
            """.trimIndent(),
            arrayOf(tradeDay.toString(), tradeDay.minusDays(1).toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val store = StoreOption(
                        id = c.long("store_id"),
                        name = c.str("store_name"),
                        address = c.str("address"),
                        latitude = c.getColumnIndex("latitude")
                            .takeIf { it >= 0 && !c.isNull(it) }?.let { c.getDouble(it) },
                        longitude = c.getColumnIndex("longitude")
                            .takeIf { it >= 0 && !c.isNull(it) }?.let { c.getDouble(it) },
                        syncId = c.str("sync_id"),
                        defaultStartTime = c.str("default_start_time").ifBlank { "16:00" },
                        defaultEndTime = c.str("default_end_time").ifBlank { "24:00" }
                    )
                    add(store to CustomerTrafficSession(
                        date = c.str("date"),
                        storeId = store.id,
                        storeName = store.name,
                        startTime = c.str("traffic_start"),
                        endTime = c.str("traffic_end")
                    ))
                }
            }
        }
        val matched = CustomerTrafficDeepDive.matchSession(
            tradeTime, candidates.map { it.second }
        ) ?: return null
        return candidates.firstOrNull { it.second == matched }?.first
    }

    /** Read-only saved business sessions for reliable traffic comparison.
     *  Deleted business rows are never treated as observed selling days.
     */
    fun getCustomerTrafficSessions(): List<CustomerTrafficSession> =
        readableDatabase.rawQuery(
            """
            SELECT r.date,r.store_id,r.store_name,
                   COALESCE(NULLIF(r.actual_start_time,''),s.default_start_time,'16:00') AS traffic_start,
                   COALESCE(NULLIF(r.actual_end_time,''),s.default_end_time,'24:00') AS traffic_end
            FROM store_daily_record r
            LEFT JOIN store s ON s.id=r.store_id
            WHERE r.deleted=0 AND r.store_id>0
            ORDER BY r.date DESC,r.store_id
            """.trimIndent(),
            null
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(CustomerTrafficSession(
                        date = cursor.str("date"),
                        storeId = cursor.long("store_id"),
                        storeName = cursor.str("store_name"),
                        startTime = cursor.str("traffic_start").ifBlank { "16:00" },
                        endTime = cursor.str("traffic_end").ifBlank { "24:00" }
                    ))
                }
            }
        }

    /**
     * Single explicit ANALYTICS-ONLY location choice for otherwise unmatched
     * receipts on a business day. Empty stable ID represents a synced undo.
     * Neither receipts nor authoritative sales rows are modified.
     */
    fun getCustomerStoreDayAssignments(): Map<String, String> =
        readableDatabase.rawQuery(
            "SELECT business_date,store_sync_id FROM customer_store_day_assignment",
            null
        ).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.str("business_date"), c.str("store_sync_id"))
            }
        }

    fun setCustomerStoreDayAssignment(date: String, storeSyncId: String): Boolean {
        if (runCatching { LocalDate.parse(date) }.isFailure) return false
        if (storeSyncId.isNotBlank()) {
            val valid = readableDatabase.rawQuery(
                "SELECT 1 FROM store WHERE sync_id=? AND deleted=0 LIMIT 1",
                arrayOf(storeSyncId)
            ).use { it.moveToFirst() }
            if (!valid) return false
        }
        val values = ContentValues().apply {
            put("business_date", date)
            put("store_sync_id", storeSyncId)
            put("updated_at", System.currentTimeMillis())
        }
        return writableDatabase.insertWithOnConflict(
            "customer_store_day_assignment", null, values,
            SQLiteDatabase.CONFLICT_REPLACE
        ) != -1L
    }

    /** Server events refer to stable store IDs; accept temporarily missing stores. */
    fun applyCustomerStoreDayAssignmentFromCloud(date: String, storeSyncId: String): Boolean {
        if (runCatching { LocalDate.parse(date) }.isFailure || storeSyncId.length > 100) return false
        return writableDatabase.insertWithOnConflict(
            "customer_store_day_assignment", null, ContentValues().apply {
                put("business_date", date)
                put("store_sync_id", storeSyncId)
                put("updated_at", System.currentTimeMillis())
            }, SQLiteDatabase.CONFLICT_REPLACE
        ) != -1L
    }

    /** A bill export belongs to one RECEIVING account, never to the payer.
     * This explicit per-batch annotation never rewrites deduplicated receipt rows.
     * Empty partner_sync_id is a synced unassignment tombstone.
     */
    fun getCustomerBillCollectorAssignments(): Map<String, String> =
        readableDatabase.rawQuery(
            "SELECT platform,file_hash,partner_sync_id FROM customer_bill_collector_assignment",
            null
        ).use { c ->
            buildMap {
                while (c.moveToNext()) {
                    put(c.str("platform") + "|" + c.str("file_hash"), c.str("partner_sync_id"))
                }
            }
        }

    /**
     * Resolve collectors per deduplicated receipt rather than per first-import batch.
     * Conflicting non-empty collectors are explicit, never silently reassigned.
     */
    fun getCustomerCollectorByReceiptId(): Map<Long, String> {
        val candidates = linkedMapOf<Long, MutableSet<String>>()
        readableDatabase.rawQuery("""
            -- Only collector-assigned receipt/source links are needed.
            -- Joining ALL historical receipts (including unassigned files)
            -- on every customer page open made the UI snapshot expensive.
            SELECT p.id AS receipt_id, a.partner_sync_id AS partner_sync_id
            FROM customer_bill_collector_assignment a
            JOIN customer_payment_source_link l
              ON l.platform=a.platform AND l.file_hash=a.file_hash
            JOIN customer_payment_transaction p
              ON p.platform=l.platform AND p.dedupe_key=l.dedupe_key
            WHERE a.partner_sync_id<>''
            UNION ALL
            -- Legacy receipts without source links keep their original
            -- import-batch attribution; do not infer it for linked receipts.
            SELECT p.id AS receipt_id, a.partner_sync_id AS partner_sync_id
            FROM customer_payment_transaction p
            JOIN payment_import_batch b ON b.id=p.source_batch_id
            JOIN customer_bill_collector_assignment a
              ON a.platform=p.platform AND a.file_hash=b.file_hash
            WHERE a.partner_sync_id<>''
              AND NOT EXISTS (
                  SELECT 1 FROM customer_payment_source_link l
                  WHERE l.platform=p.platform AND l.dedupe_key=p.dedupe_key
              )
        """.trimIndent(), null).use { c ->
            while (c.moveToNext()) {
                val set = candidates.getOrPut(c.long("receipt_id")) { linkedSetOf() }
                c.str("partner_sync_id").takeIf { it.isNotBlank() }?.let(set::add)
            }
        }
        return candidates.mapValues { (_, ids) ->
            ReceiptCollectorPolicy.resolve(ids)
        }
    }

    fun getCustomerCollectorByBatchId(): Map<Long, String> =
        readableDatabase.rawQuery(
            """
            SELECT b.id, COALESCE(a.partner_sync_id,'') AS partner_sync_id
            FROM payment_import_batch b
            LEFT JOIN customer_bill_collector_assignment a
              ON a.platform=b.platform AND a.file_hash=b.file_hash
            """.trimIndent(), null
        ).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.long("id"), c.str("partner_sync_id"))
            }
        }

    fun getCollectorSyncOptions(): List<Pair<String, String>> =
        readableDatabase.rawQuery(
            "SELECT sync_id,name FROM partner WHERE enabled=1 AND deleted=0 ORDER BY id",
            null
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val id = c.str("sync_id")
                    if (id.isNotBlank()) add(id to c.str("name"))
                }
            }
        }

    /** Stable bill-account identity -> local partner ID; names are not suitable keys. */
    fun getCustomerCollectorPartnerIds(): Map<String, Long> =
        readableDatabase.rawQuery(
            "SELECT sync_id,id FROM partner WHERE deleted=0 AND enabled=1 AND sync_id<>''",
            null
        ).use { c ->
            buildMap {
                while (c.moveToNext()) put(c.str("sync_id"), c.long("id"))
            }
        }

    fun setCustomerBillCollector(platform: String, hash: String, partnerSyncId: String): Boolean {
        if (platform !in setOf("WECHAT","ALIPAY") || hash.length != 64 ||
            !hash.all { it in '0'..'9' || it in 'a'..'f' } ||
            partnerSyncId.length > 100) return false
        if (partnerSyncId.isNotBlank()) {
            val valid = readableDatabase.rawQuery(
                "SELECT 1 FROM partner WHERE sync_id=? AND enabled=1 AND deleted=0 LIMIT 1",
                arrayOf(partnerSyncId)
            ).use { it.moveToFirst() }
            if (!valid) return false
        }
        return upsertCustomerBillCollector(platform, hash, partnerSyncId)
    }

    private fun upsertCustomerBillCollector(
        platform: String, hash: String, partnerSyncId: String
    ): Boolean = writableDatabase.insertWithOnConflict(
        "customer_bill_collector_assignment", null, ContentValues().apply {
            put("platform", platform)
            put("file_hash", hash)
            put("partner_sync_id", partnerSyncId)
            put("updated_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_REPLACE
    ) != -1L

    fun setCustomerBillCollectorForBatch(batchId: Long, partnerSyncId: String): Boolean {
        val identity = readableDatabase.rawQuery(
            "SELECT platform,file_hash FROM payment_import_batch WHERE id=? LIMIT 1",
            arrayOf(batchId.toString())
        ).use { c ->
            if (c.moveToFirst()) c.str("platform") to c.str("file_hash") else null
        } ?: return false
        return setCustomerBillCollector(identity.first, identity.second, partnerSyncId)
    }

    fun applyCustomerBillCollectorFromCloud(
        platform: String, hash: String, partnerSyncId: String
    ): Boolean {
        if (platform !in setOf("WECHAT","ALIPAY") || hash.length != 64 ||
            !hash.all { it in '0'..'9' || it in 'a'..'f' } ||
            partnerSyncId.length > 100) return false
        // Partners may arrive after the customer incremental sync; retain the
        // stable id even when the local partner row has not synced yet.
        return upsertCustomerBillCollector(platform, hash, partnerSyncId)
    }

    fun getCustomerPayments(
        startDate: String? = null,
        endDate: String? = null
    ): List<CustomerPaymentRecord> {
        val clauses =
            mutableListOf<String>()
        val args =
            mutableListOf<String>()

        if (!startDate.isNullOrBlank()) {
            clauses += "business_date>=?"
            args += startDate
        }
        if (!endDate.isNullOrBlank()) {
            clauses += "business_date<=?"
            args += endDate
        }

        val where =
            if (clauses.isEmpty()) {
                ""
            } else {
                "WHERE " + clauses.joinToString(" AND ")
            }

        return readableDatabase.rawQuery(
            """
            SELECT *
            FROM customer_payment_transaction
            $where
            ORDER BY trade_time DESC,id DESC
            """.trimIndent(),
            args.toTypedArray()
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        CustomerPaymentRecord(
                            id = c.long("id"),
                            platform = c.str("platform"),
                            tradeTime = c.str("trade_time"),
                            businessDate = c.str("business_date"),
                            amount = c.dbl("amount"),
                            refundAmount = c.dbl("refund_amount"),
                            netAmount = c.dbl("net_amount"),
                            customerKey = c.str("customer_key"),
                            customerName = c.str("customer_name"),
                            identityConfidence = c.str("identity_confidence"),
                            transactionType = c.str("transaction_type"),
                            tradeStatus = c.str("trade_status"),
                            storeId = c.long("store_id"),
                            storeName = c.str("store_name"),
                            transactionRef = c.str("transaction_ref"),
                            analysisExcluded =
                                c.int("analysis_excluded") == 1,
                            analysisIncludedOverride =
                                c.int("analysis_included_override") == 1,
                            exclusionReason =
                                c.str("exclusion_reason"),
                            sourceBatchId = c.long("source_batch_id")
                        )
                    )
                }
            }
        }
    }

    fun getCustomerAnalysisSettings(): CustomerAnalysisSettings =
        readableDatabase.rawQuery(
            """
            SELECT exclude_large_payments,large_payment_threshold
            FROM customer_analysis_setting
            WHERE id=1
            LIMIT 1
            """.trimIndent(),
            null
        ).use { c ->
            if (c.moveToFirst()) {
                CustomerAnalysisSettings(
                    excludeLargePayments =
                        c.int("exclude_large_payments") == 1,
                    largePaymentThreshold =
                        c.dbl("large_payment_threshold")
                            .takeIf { it >= 1.0 }
                            ?: 2000.0
                )
            } else {
                CustomerAnalysisSettings()
            }
        }

    fun saveCustomerAnalysisSettings(
        settings: CustomerAnalysisSettings
    ): Boolean {
        val threshold =
            settings.largePaymentThreshold
                .coerceAtLeast(1.0)

        return writableDatabase.update(
            "customer_analysis_setting",
            ContentValues().apply {
                put(
                    "exclude_large_payments",
                    if (settings.excludeLargePayments) 1 else 0
                )
                put(
                    "large_payment_threshold",
                    threshold
                )
                put(
                    "updated_at",
                    System.currentTimeMillis()
                )
            },
            "id=1",
            null
        ) > 0
    }

    fun setCustomerPaymentAnalysisState(
        id: Long,
        state: String
    ): Boolean {
        if (state !in setOf("DEFAULT", "EXCLUDED", "INCLUDED")) return false

        return writableDatabase.update(
            "customer_payment_transaction",
            ContentValues().apply {
                put(
                    "analysis_excluded",
                    if (state == "EXCLUDED") 1 else 0
                )
                put(
                    "analysis_included_override",
                    if (state == "INCLUDED") 1 else 0
                )
                put(
                    "exclusion_reason",
                    when (state) {
                        "EXCLUDED" -> "手动排除"
                        "INCLUDED" -> "手动计入"
                        else -> ""
                    }
                )
            },
            "id=?",
            arrayOf(id.toString())
        ) > 0
    }

    fun getPaymentImportBatches(
        limit: Int = 20
    ): List<PaymentImportBatchRecord> =
        readableDatabase.rawQuery(
            """
            SELECT b.*,
                   COALESCE(NULLIF(b.observed_first_date,''),(
                       SELECT MIN(SUBSTR(p.trade_time,1,10))
                       FROM customer_payment_transaction p
                       WHERE p.source_batch_id=b.id AND p.amount>0.005
                   ),'') AS first_receipt_date,
                   COALESCE(NULLIF(b.observed_last_date,''),(
                       SELECT MAX(SUBSTR(p.trade_time,1,10))
                       FROM customer_payment_transaction p
                       WHERE p.source_batch_id=b.id AND p.amount>0.005
                   ),'') AS last_receipt_date,
                   CASE WHEN b.observed_first_date<>'' THEN b.observed_receipt_days
                        ELSE (
                            SELECT COUNT(DISTINCT SUBSTR(p.trade_time,1,10))
                            FROM customer_payment_transaction p
                            WHERE p.source_batch_id=b.id AND p.amount>0.005
                        ) END AS receipt_days,
                   CASE WHEN b.observed_first_date<>'' THEN b.observed_receipt_rows
                        ELSE (
                            SELECT COUNT(*)
                            FROM customer_payment_transaction p
                            WHERE p.source_batch_id=b.id AND p.amount>0.005
                        ) END AS receipt_count,
                   CASE WHEN b.observed_first_date<>'' THEN 'FILE'
                        WHEN EXISTS (
                            SELECT 1 FROM customer_payment_transaction p
                            WHERE p.source_batch_id=b.id AND p.amount>0.005
                        ) THEN 'INSERTED_ONLY'
                        ELSE 'NONE' END AS coverage_source
            FROM payment_import_batch b
            -- Fast path: modern imports have observed coverage already;
            -- the indexed per-batch fallbacks run only for legacy rows.
            ORDER BY b.imported_at DESC,b.id DESC
            LIMIT ?
            """.trimIndent(),
            arrayOf(limit.coerceAtLeast(1).toString())
        ).use { c ->
            buildList {
                while (c.moveToNext()) {
                    add(
                        PaymentImportBatchRecord(
                            id = c.long("id"),
                            platform = c.str("platform"),
                            fileName = c.str("file_name"),
                            fileHash = c.str("file_hash"),
                            totalRows = c.int("total_rows"),
                            acceptedRows = c.int("accepted_rows"),
                            duplicateRows = c.int("duplicate_rows"),
                            ignoredRows = c.int("ignored_rows"),
                            refundRows = c.int("refund_rows"),
                            errorRows = c.int("error_rows"),
                            importedAt = c.long("imported_at"),
                            firstReceiptDate = c.str("first_receipt_date"),
                            lastReceiptDate = c.str("last_receipt_date"),
                            receiptDays = c.int("receipt_days"),
                            receiptCount = c.int("receipt_count"),
                            coverageSource = c.str("coverage_source")
                        )
                    )
                }
            }
        }

    fun customerPaymentCount(): Int =
        readableDatabase.rawQuery(
            "SELECT COUNT(*) AS c FROM customer_payment_transaction",
            null
        ).use { c ->
            if (c.moveToFirst()) c.int("c") else 0
        }

    fun hasCustomerPaymentsForDate(
        date: String
    ): Boolean =
        readableDatabase.rawQuery(
            """
            SELECT 1
            FROM customer_payment_transaction
            WHERE business_date=?
            LIMIT 1
            """.trimIndent(),
            arrayOf(date)
        ).use { it.moveToFirst() }

    fun hasAssistBillData(
        date: String
    ): Boolean {
        if (hasCustomerPaymentsForDate(date)) {
            return true
        }
        return readableDatabase.rawQuery(
            """
            SELECT 1
            FROM historical_purchase_candidate
            WHERE business_date=?
            LIMIT 1
            """.trimIndent(),
            arrayOf(date)
        ).use { it.moveToFirst() }
    }

    fun getHistoricalPurchaseCandidates(
        date: String,
        includeIgnored: Boolean = false
    ): List<HistoricalPurchaseCandidateAnalysis> {
        val raw =
            readableDatabase.rawQuery(
                """
                SELECT *
                FROM historical_purchase_candidate
                WHERE business_date=?
                  ${if (includeIgnored) "" else "AND status<>'IGNORED'"}
                ORDER BY trade_time ASC,id ASC
                """.trimIndent(),
                arrayOf(date)
            ).use { c ->
                buildList {
                    while (c.moveToNext()) {
                        add(
                            HistoricalPurchaseCandidateRecord(
                                id = c.long("id"),
                                platform = c.str("platform"),
                                tradeTime = c.str("trade_time"),
                                businessDate = c.str("business_date"),
                                amount = c.dbl("amount"),
                                transactionRef = c.str("transaction_ref"),
                                counterpartyKey = c.str("counterparty_key"),
                                counterpartyName = c.str("counterparty_name"),
                                identityConfidence = c.str("identity_confidence"),
                                transactionType = c.str("transaction_type"),
                                tradeStatus = c.str("trade_status"),
                                status = c.str("status"),
                                sourceFile = c.str("source_file"),
                                createdAt = c.long("created_at"),
                                updatedAt = c.long("updated_at")
                            )
                        )
                    }
                }
            }

        if (raw.isEmpty()) return emptyList()

        val hasBusinessEvidence =
            hasBusinessEvidenceForHistoricalPurchase(date)

        val supplierKeys =
            readableDatabase.rawQuery(
                "SELECT counterparty_key FROM purchase_supplier_identity WHERE enabled=1",
                null
            ).use { c ->
                buildSet {
                    while (c.moveToNext()) add(c.getString(0))
                }
            }

        val occurrence =
            readableDatabase.rawQuery(
                """
                SELECT counterparty_key,COUNT(*) AS c
                FROM historical_purchase_candidate
                WHERE status<>'IGNORED'
                GROUP BY counterparty_key
                """.trimIndent(),
                null
            ).use { c ->
                buildMap {
                    while (c.moveToNext()) put(c.str("counterparty_key"), c.int("c"))
                }
            }

        val confirmed =
            readableDatabase.rawQuery(
                """
                SELECT counterparty_key,COUNT(*) AS c
                FROM historical_purchase_candidate
                WHERE status='CONFIRMED'
                GROUP BY counterparty_key
                """.trimIndent(),
                null
            ).use { c ->
                buildMap {
                    while (c.moveToNext()) put(c.str("counterparty_key"), c.int("c"))
                }
            }

        return raw
            .map { record ->
                HistoricalPurchaseScoring.score(
                    record = record,
                    hasBusinessEvidence = hasBusinessEvidence,
                    knownSupplier = record.counterpartyKey in supplierKeys,
                    confirmedHistoryCount = confirmed[record.counterpartyKey] ?: 0,
                    occurrenceCount = occurrence[record.counterpartyKey] ?: 0
                )
            }
            .sortedWith(
                compareBy<HistoricalPurchaseCandidateAnalysis> {
                    when (it.record.status) {
                        "PENDING" -> 0
                        "CONFIRMED" -> 1
                        else -> 2
                    }
                }
                    .thenByDescending { it.score }
                    .thenBy { it.record.tradeTime }
            )
    }

    private fun hasBusinessEvidenceForHistoricalPurchase(
        date: String
    ): Boolean {
        val manual =
            readableDatabase.rawQuery(
                "SELECT 1 FROM store_daily_record WHERE date=? AND deleted=0 LIMIT 1",
                arrayOf(date)
            ).use { it.moveToFirst() }
        if (manual) return true

        return readableDatabase.rawQuery(
            """
            SELECT 1
            FROM customer_payment_transaction
            WHERE business_date=? AND net_amount>0.005
            LIMIT 1
            """.trimIndent(),
            arrayOf(date)
        ).use { it.moveToFirst() }
    }

    fun getHistoricalPurchaseDaySummary(
        date: String
    ): HistoricalPurchaseDaySummary {
        val rows =
            getHistoricalPurchaseCandidates(
                date = date,
                includeIgnored = true
            )
        val pending =
            rows.filter { it.record.status == "PENDING" }
        val high =
            pending.filter { it.confidence == "HIGH" }
        val confirmed =
            rows.filter { it.record.status == "CONFIRMED" }

        return HistoricalPurchaseDaySummary(
            date = date,
            pendingCount = pending.size,
            pendingAmount = HistoricalPurchaseScoring.roundMoney(
                pending.sumOf { it.record.amount }
            ),
            highConfidenceCount = high.size,
            highConfidenceAmount = HistoricalPurchaseScoring.roundMoney(
                high.sumOf { it.record.amount }
            ),
            confirmedCount = confirmed.size,
            confirmedAmount = HistoricalPurchaseScoring.roundMoney(
                confirmed.sumOf { it.record.amount }
            ),
            ignoredCount =
                rows.count { it.record.status == "IGNORED" }
        )
    }

    fun setHistoricalPurchaseCandidateStatus(
        id: Long,
        status: String
    ): Boolean {
        if (status !in setOf("PENDING", "CONFIRMED", "IGNORED")) return false

        return writableDatabase.update(
            "historical_purchase_candidate",
            ContentValues().apply {
                put("status", status)
                put("updated_at", System.currentTimeMillis())
            },
            "id=?",
            arrayOf(id.toString())
        ) > 0
    }

    fun confirmHighConfidenceHistoricalPurchases(
        date: String
    ): Int {
        val ids =
            getHistoricalPurchaseCandidates(date)
                .filter {
                    it.record.status == "PENDING" &&
                        it.confidence == "HIGH"
                }
                .map { it.record.id }

        if (ids.isEmpty()) return 0

        val db = writableDatabase
        db.beginTransaction()
        try {
            val now = System.currentTimeMillis()
            var changed = 0
            ids.forEach { id ->
                changed +=
                    db.update(
                        "historical_purchase_candidate",
                        ContentValues().apply {
                            put("status", "CONFIRMED")
                            put("updated_at", now)
                        },
                        "id=? AND status='PENDING'",
                        arrayOf(id.toString())
                    )
            }
            db.setTransactionSuccessful()
            return changed
        } finally {
            db.endTransaction()
        }
    }

    fun markHistoricalPurchaseSupplier(
        candidateId: Long
    ): Boolean {
        val candidate =
            readableDatabase.rawQuery(
                """
                SELECT platform,counterparty_key,counterparty_name
                FROM historical_purchase_candidate
                WHERE id=?
                LIMIT 1
                """.trimIndent(),
                arrayOf(candidateId.toString())
            ).use { c ->
                if (!c.moveToFirst()) null
                else Triple(
                    c.str("platform"),
                    c.str("counterparty_key"),
                    c.str("counterparty_name")
                )
            } ?: return false

        val now = System.currentTimeMillis()
        val db = writableDatabase
        val updated =
            db.update(
                "purchase_supplier_identity",
                ContentValues().apply {
                    put("platform", candidate.first)
                    put("counterparty_name", candidate.third)
                    put("enabled", 1)
                    put("updated_at", now)
                },
                "counterparty_key=?",
                arrayOf(candidate.second)
            )

        if (updated > 0) return true

        return db.insert(
            "purchase_supplier_identity",
            null,
            ContentValues().apply {
                put("platform", candidate.first)
                put("counterparty_key", candidate.second)
                put("counterparty_name", candidate.third)
                put("enabled", 1)
                put("created_at", now)
                put("updated_at", now)
            }
        ) > 0L
    }

    fun getConfirmedHistoricalPurchaseTotal(
        date: String
    ): Double =
        readableDatabase.rawQuery(
            """
            SELECT COALESCE(SUM(amount),0) AS total
            FROM historical_purchase_candidate
            WHERE business_date=? AND status='CONFIRMED'
            """.trimIndent(),
            arrayOf(date)
        ).use { c ->
            if (c.moveToFirst()) {
                HistoricalPurchaseScoring.roundMoney(c.dbl("total"))
            } else {
                0.0
            }
        }

    fun exportJson(): String {
        val root = JSONObject()
        root.put("schemaVersion", DB_VERSION)
        root.put("exportedAt", System.currentTimeMillis())
        root.put("bookId", ledgerId)
        root.put("bookName", ledgerName)
        root.put("deviceId", deviceId)
        root.put(
            "pendingSyncChanges",
            getSyncFoundationStatus()
                .pendingChanges
        )
        listOf("fruit", "store", "partner", "purchase_plan", "purchase_plan_item", "purchase_order", "purchase_item", "purchase_activity", "purchase_collaboration", "store_daily_record", "profit_rule", "profit_distribution", "daily_cash_settlement", "settlement_partner", "settlement_transfer", "profit_settlement_batch", "profit_settlement_item", "inventory_snapshot", "product_cost_reference", "daily_retail_price", "business_weather_history", "daily_business_score", "fruit_season_catalog", "fruit_alias", "fruit_season_region", "fruit_profile", "payment_import_batch", "customer_payment_transaction", "customer_analysis_setting", "historical_purchase_candidate", "purchase_supplier_identity", "weather_snapshot").forEach { table ->
            root.put(table, tableAsJson(table))
        }
        return root.toString(2)
    }

    private fun tableAsJson(table: String): JSONArray {
        val array = JSONArray()
        readableDatabase.rawQuery("SELECT * FROM $table", null).use { c ->
            while (c.moveToNext()) {
                val obj = JSONObject()
                for (i in 0 until c.columnCount) {
                    val name = c.getColumnName(i)
                    when (c.getType(i)) {
                        Cursor.FIELD_TYPE_INTEGER -> obj.put(name, c.getLong(i))
                        Cursor.FIELD_TYPE_FLOAT -> obj.put(name, c.getDouble(i))
                        Cursor.FIELD_TYPE_STRING -> obj.put(name, c.getString(i))
                        Cursor.FIELD_TYPE_NULL -> obj.put(name, JSONObject.NULL)
                        else -> obj.put(name, c.getString(i))
                    }
                }
                array.put(obj)
            }
        }
        return array
    }

    private fun order(
        c: Cursor
    ) =
        PurchaseOrderRecord(
            id =
                c.long("id"),
            date =
                c.str("date"),
            buyerId =
                c.long("buyer_id"),
            buyerName =
                c.str("buyer_name"),
            storeId =
                c.long("store_id"),
            storeName =
                c.str("store_name"),
            totalCost =
                c.dbl("total_cost"),
            remark =
                c.str("remark"),
            createdAt =
                c.long("created_at")
        )

    private fun encodeReceiptSplits(
        splits: List<ReceiptSplitRecord>
    ): String {
        val array = JSONArray()
        splits
            .filter { it.amount > 0.005 }
            .forEach { split ->
                array.put(
                    JSONObject().apply {
                        put("partner_id", split.partnerId)
                        put("partner_name", split.partnerName)
                        put("amount", roundMoney(split.amount))
                        put("wechat_income", roundMoney(split.wechatIncome))
                        put("alipay_income", roundMoney(split.alipayIncome))
                        put("cash_income", roundMoney(split.cashIncome))
                    }
                )
            }
        return array.toString()
    }

    private fun decodeReceiptSplits(
        raw: String
    ): List<ReceiptSplitRecord> =
        runCatching {
            val array = JSONArray(raw.ifBlank { "[]" })
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optJSONObject(i) ?: continue
                    val wechat = roundMoney(item.optDouble("wechat_income", 0.0))
                    val alipay = roundMoney(item.optDouble("alipay_income", 0.0))
                    val cash = roundMoney(item.optDouble("cash_income", 0.0))
                    val channelTotal = roundMoney(wechat + alipay + cash)
                    val amount =
                        if (channelTotal > 0.005) {
                            channelTotal
                        } else {
                            roundMoney(item.optDouble("amount", 0.0))
                        }
                    if (amount <= 0.005) continue
                    add(
                        ReceiptSplitRecord(
                            partnerId = item.optLong("partner_id", 0L),
                            partnerName = item.optString("partner_name", "未指定").ifBlank { "未指定" },
                            amount = amount,
                            wechatIncome = wechat,
                            alipayIncome = alipay,
                            cashIncome = cash
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

    private fun receiptSplitsFromCursor(c: Cursor): List<ReceiptSplitRecord> {
        val stored =
            decodeReceiptSplits(
                if (c.getColumnIndex("receipt_splits_json") >= 0) {
                    c.str("receipt_splits_json")
                } else {
                    "[]"
                }
            )
        if (stored.isNotEmpty()) return stored

        // V1.4.6 及更早记录没有 receipt_splits_json。按原来的三个支付渠道
        // 回放收款归属，避免旧记录中不同渠道由不同人收款时被合并错人。
        // V1.4.7 初版如果另一台旧设备只拿到兼容字段，会看到“多人收款”。
        // “多人收款”不是实际合伙人，不能把整笔钱错误记到这个虚拟名称下。
        val legacyNames =
            listOf(
                c.str("wechat_collector_name"),
                c.str("alipay_collector_name"),
                c.str("cash_collector_name")
            )
        if (legacyNames.any { it == "多人收款" }) {
            val revenue =
                roundMoney(
                    c.dbl("wechat_income") +
                        c.dbl("alipay_income") +
                        c.dbl("cash_income")
                )
            return if (revenue > 0.005) {
                listOf(
                    ReceiptSplitRecord(
                        partnerId = 0L,
                        partnerName = "多人收款明细未同步",
                        amount = revenue,
                        wechatIncome = c.dbl("wechat_income"),
                        alipayIncome = c.dbl("alipay_income"),
                        cashIncome = c.dbl("cash_income")
                    )
                )
            } else {
                emptyList()
            }
        }

        return listOf(
            ReceiptSplitRecord(
                partnerId = c.long("wechat_collector_id"),
                partnerName = c.str("wechat_collector_name").ifBlank { "未指定" },
                amount = c.dbl("wechat_income"),
                wechatIncome = c.dbl("wechat_income")
            ),
            ReceiptSplitRecord(
                partnerId = c.long("alipay_collector_id"),
                partnerName = c.str("alipay_collector_name").ifBlank { "未指定" },
                amount = c.dbl("alipay_income"),
                alipayIncome = c.dbl("alipay_income")
            ),
            ReceiptSplitRecord(
                partnerId = c.long("cash_collector_id"),
                partnerName = c.str("cash_collector_name").ifBlank { "未指定" },
                amount = c.dbl("cash_income"),
                cashIncome = c.dbl("cash_income")
            )
        )
            .filter { it.amount > 0.005 }
            .groupBy { it.partnerId to it.partnerName }
            .map { (key, parts) ->
                ReceiptSplitRecord(
                    partnerId = key.first,
                    partnerName = key.second,
                    amount = roundMoney(parts.sumOf { it.amount }),
                    wechatIncome = roundMoney(parts.sumOf { it.wechatIncome }),
                    alipayIncome = roundMoney(parts.sumOf { it.alipayIncome }),
                    cashIncome = roundMoney(parts.sumOf { it.cashIncome })
                )
            }
    }

    private fun dailyRecord(c: Cursor) = StoreDailyRecord(
        c.long("id"), c.str("date"), c.long("store_id"), c.str("store_name"),
        c.dbl("wechat_income"), c.long("wechat_collector_id"), c.str("wechat_collector_name"),
        c.dbl("alipay_income"), c.long("alipay_collector_id"), c.str("alipay_collector_name"),
        c.dbl("cash_income"), c.long("cash_collector_id"), c.str("cash_collector_name"),
        receiptSplitsFromCursor(c),
        c.dbl("revenue"), c.dbl("expense"), c.long("expense_payer_id"), c.str("expense_payer_name"),
        c.dbl("opening_stock_value"), c.dbl("stock_left_value"),
        c.dbl("purchase_cost"), c.dbl("profit"), c.int("new_customer"), c.int("old_customer"),
        c.str("actual_start_time"), c.str("actual_end_time")
    )

    // Explicit new master IDs in every ledger, independent of SQLite's
    // AUTOINCREMENT sequence. Existing rows and seed identities stay intact.
    private fun insertNewMasterRow(
        db: SQLiteDatabase,
        table: String,
        values: ContentValues,
        conflictAlgorithm: Int = SQLiteDatabase.CONFLICT_NONE
    ): Long {
        require(table in MasterRecordIdentity.tables)
        fun insert(): Long =
            if (conflictAlgorithm == SQLiteDatabase.CONFLICT_NONE) db.insert(table, null, values)
            else db.insertWithOnConflict(table, null, values, conflictAlgorithm)

        db.beginTransaction()
        try {
            var chosen: Long? = null
            repeat(16) {
                if (chosen != null) return@repeat
                val uuid = UUID.randomUUID()
                val candidate = MasterRecordIdentity.androidId(uuid)
                val occupied = db.rawQuery(
                    "SELECT 1 FROM $table WHERE id=? OR sync_id=? LIMIT 1",
                    arrayOf(candidate.toString(), uuid.toString())
                ).use { it.moveToFirst() }
                if (!occupied) {
                    values.put("id", candidate)
                    values.put("sync_id", uuid.toString())
                    chosen = candidate
                }
            }
            if (chosen == null) return -1L
            val result = insert()
            if (result == chosen) db.setTransactionSuccessful()
            return if (result == chosen) result else -1L
        } finally {
            db.endTransaction()
        }
    }

    private fun baseSyncValues(): ContentValues {
        val now = System.currentTimeMillis()
        return ContentValues().apply {
            put("sync_id", UUID.randomUUID().toString())
            put("sync_status", 0)
            put("created_at", now)
            put("updated_at", now)
        }
    }

    private fun tableExists(db: SQLiteDatabase, table: String): Boolean = db.rawQuery(
        "SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(table)
    ).use { it.moveToFirst() }

    private fun tableColumns(
        db: SQLiteDatabase,
        table: String
    ): Set<String> =
        db.rawQuery(
            "PRAGMA table_info($table)",
            null
        ).use {
            c ->
            buildSet {
                while (
                    c.moveToNext()
                ) {
                    add(
                        c.str("name")
                    )
                }
            }
        }

    private fun columnExists(db: SQLiteDatabase, table: String, column: String): Boolean = db.rawQuery("PRAGMA table_info($table)", null).use { c ->
        var found = false
        while (c.moveToNext()) if (c.str("name") == column) { found = true; break }
        found
    }

    private fun Cursor.str(name: String): String = getString(getColumnIndexOrThrow(name)) ?: ""
    private fun Cursor.long(name: String): Long = getLong(getColumnIndexOrThrow(name))
    private fun Cursor.int(name: String): Int = getInt(getColumnIndexOrThrow(name))
    private fun Cursor.dbl(name: String): Double = getDouble(getColumnIndexOrThrow(name))

    companion object {
        const val DB_NAME = "tianxian_fruit.db"
        const val DB_VERSION = 45

        private val CUSTOMER_PAYMENT_DATE_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
    }
}

private fun roundMoney(v: Double): Double = round(v * 100.0) / 100.0

fun currentMonthRange(today: LocalDate = LocalDate.now()): Pair<String, String> =
    today.withDayOfMonth(1).toString() to today.withDayOfMonth(today.lengthOfMonth()).toString()
