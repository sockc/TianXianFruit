import Foundation
import SwiftUI

/// An isolated V2 draft; account/book/date/store identity is unchanged from Build 79.
struct TXBusinessV2EditorScope: Identifiable, Equatable, Codable {
    let account: String
    let book: String
    let date: String
    let storeID: String
    let storeName: String
    var id: String { [account.lowercased(), book.lowercased(), date, storeID].joined(separator: "|") }

    // Local editor identity only. All network writes require fresh server capabilities.
    func permits(_ account: Account?, _ book: CloudBook?) -> Bool {
        guard let account, let book, book.isAvailable,
              ["OWNER", "EDITOR", "SUPERADMIN"].contains(book.role.uppercased()) else { return false }
        return account.username.lowercased() == self.account.lowercased() && book.id == self.book
    }
}

struct TXBusinessV2ChannelDraft: Codable, Equatable {
    var natural = "0"
    var deduct = true
    // Blank = not confirmed. Explicit zero is a confirmed amount.
    var morning = ""
}

struct TXBusinessV2CollectorInput: Codable, Equatable, Identifiable {
    var id = UUID().uuidString
    var partner = ""
    var wechat = TXBusinessV2ChannelDraft()
    var alipay = TXBusinessV2ChannelDraft()
    var cash = TXBusinessV2ChannelDraft()
    var replaceFollowing = false
    // Persist the last explicitly acknowledged source revisions with the draft.
    var boundPreviousRevision: Int64?
    var boundFollowingRevision: Int64?

    mutating func acknowledge(previous: Int64, following: Int64) {
        boundPreviousRevision = previous
        boundFollowingRevision = following
    }

    /// First online binding only. Never silently rebind a stale or edited source.
    @discardableResult mutating func bindInitialSources(previous: Int64, following: Int64) -> Bool {
        guard !partner.isEmpty, previous >= 0, following >= 0,
              boundPreviousRevision == nil, boundFollowingRevision == nil,
              !replaceFollowing, channels.allSatisfy({ $0.morning.isEmpty }) else { return false }
        acknowledge(previous: previous, following: following)
        return true
    }

    /// Rebind unmodified sources automatically. Never overwrite another
    /// device's newer following-morning amount with a local replacement.
    @discardableResult mutating func bindCurrentSources(previous: Int64, following: Int64) -> Bool {
        guard !partner.isEmpty, previous >= 0, following >= 0 else { return false }
        if replaceFollowing {
            guard boundFollowingRevision == following else { return false }
        } else {
            // Earlier drafts may retain inactive values after cancelling a
            // replacement. These values are not part of the submitted request.
            wechat.morning = ""; alipay.morning = ""; cash.morning = ""
        }
        acknowledge(previous: previous, following: following)
        return true
    }

    func matchesSources(previous: Int64, following: Int64) -> Bool {
        boundPreviousRevision == previous && boundFollowingRevision == following
    }

    var channels: [TXBusinessV2ChannelDraft] { [wechat, alipay, cash] }

    func request(previousRevision: Int64, followingRevision: Int64) throws -> TXBusinessV2Natural {
        guard matchesSources(previous: previousRevision, following: followingRevision) else {
            throw BusinessAtomicError.cloudConflict
        }
        let values = channels
        let replacement: TXBusinessV2Morning?
        if replaceFollowing {
            let confirmed = values.map { !$0.morning.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty }
            let money = try values.enumerated().map { index, item in
                BusinessCommitPolicy.money(try BusinessCollectorDraftPolicy.cents(
                    confirmed[index] ? item.morning : "0", label: "本次凌晨"))
            }
            replacement = TXBusinessV2Morning(wechat: money[0], alipay: money[1], cash: money[2],
                wechatRecorded: confirmed[0], alipayRecorded: confirmed[1], cashRecorded: confirmed[2])
        } else { replacement = nil }
        return TXBusinessV2Natural(partnerSyncID: partner, wechat: wechat.natural,
            alipay: alipay.natural, cash: cash.natural, deductWechat: wechat.deduct,
            deductAlipay: alipay.deduct, deductCash: cash.deduct,
            previousRevision: previousRevision, followingRevision: followingRevision, following: replacement)
    }
}

/// Defaults apply only to a new input, never to a previously reserved request.
enum TXBusinessEntryDefaults {
    static func hours(records: [SyncEvent], storeID: String) -> (start: String, end: String) {
        let stores = records.filter { $0.tableName == "store" && !$0.isDeletion && $0.syncId == storeID }
        let payload = stores.count == 1 ? stores.first?.payload : nil
        let configuredStart = payload?["default_start_time"]?.text ?? ""
        let configuredEnd = payload?["default_end_time"]?.text ?? ""
        var start = BusinessCollectorDraftPolicy.validClock(configuredStart) ? configuredStart : "16:00"
        let end = configuredEnd == "24:00" ? "00:00" :
            (BusinessCollectorDraftPolicy.validClock(configuredEnd) ? configuredEnd : "23:59")
        if start == end { start = end == "16:00" ? "00:00" : "16:00" }
        return (start, end)
    }
}

struct TXBusinessV2LocalDraft: Codable, Equatable {
    var operationID = UUID().uuidString.lowercased()
    var collectors = [TXBusinessV2CollectorInput()]
    var start = "16:00"
    var end = "23:59"
    var expense = "0"
    var payer = ""
    var opening = "0"
    var closing = "0"
}

/// Local-only and separate from BusinessLocalDraftStore. Never overwrite
/// malformed data or share account/book scope keys. Keep Build 79 key for recovery.
enum TXBusinessV2DraftStore {
    static func key(_ scope: TXBusinessV2EditorScope) -> String {
        "ios.test.business.v2.draft." + scope.id
    }
    static func load(_ scope: TXBusinessV2EditorScope, defaults: UserDefaults = .standard) throws -> TXBusinessV2LocalDraft? {
        guard let raw = defaults.object(forKey: key(scope)) else { return nil }
        guard let data = raw as? Data,
              let draft = try? JSONDecoder().decode(TXBusinessV2LocalDraft.self, from: data),
              UUID(uuidString: draft.operationID) != nil,
              (1...12).contains(draft.collectors.count),
              Set(draft.collectors.map(\.id)).count == draft.collectors.count else {
            throw BusinessLocalDraftStoreError.unreadable
        }
        return draft
    }
    static func save(_ draft: TXBusinessV2LocalDraft, scope: TXBusinessV2EditorScope,
                     defaults: UserDefaults = .standard) throws {
        _ = try load(scope, defaults: defaults)
        let storageKey = key(scope)
        if let old = defaults.data(forKey: storageKey) {
            defaults.set(old, forKey: storageKey + ".backup")
        }
        defaults.set(try JSONEncoder().encode(draft), forKey: storageKey)
        guard try load(scope, defaults: defaults) == draft else {
            throw BusinessLocalDraftStoreError.verificationFailed
        }
    }
}

enum TXBusinessV2InputConflict: LocalizedError {
    case existingNatural, invalidMorning, staleMorning
    var errorDescription: String? {
        switch self {
        case .existingNatural: return "该收款人当天已有自然日营业来源，请查看原营业记录，不能重复认领。"
        case .invalidMorning: return "凌晨来源记录异常或已删除，请在安卓核对该收款人对应自然日。"
        case .staleMorning: return "本次凌晨录入与云端新记录冲突，取消本次凌晨修改后重新录入。"
        }
    }
}

/// A saved local intent is visible immediately; never insert it into the
/// authoritative snapshot or use it in a financial calculation.
enum TXLocalBusinessDisplayPolicy {
    static func recordIdentity(_ intent: TXBusinessV2QueuedIntent) -> String {
        BusinessUploadPolicy.androidSyncID(date: intent.scope.date, storeSyncID: intent.scope.storeID)
    }

    static func includes(_ intent: TXBusinessV2QueuedIntent, knownVersions: [String: Int64]) -> Bool {
        knownVersions["store_daily_record|" + recordIdentity(intent)] == nil
    }

    static func previewRevenue(_ intent: TXBusinessV2QueuedIntent,
                               events: [CustomerChangeEvent], sourcesCovered: Bool) -> Double? {
        guard sourcesCovered else { return nil }
        var copy = intent.draft
        for index in copy.collectors.indices {
            guard let pair = try? TXBusinessV2DraftPolicy.sources(events, date: intent.scope.date,
                partner: copy.collectors[index].partner) else { return nil }
            _ = copy.collectors[index].bindInitialSources(previous: pair.0.revision, following: pair.1.revision)
        }
        guard let preview = TXBusinessV2DraftPolicy.preview(copy, date: intent.scope.date, events: events),
              let amount = Double(preview.revenue), amount.isFinite else { return nil }
        return amount
    }

    static func naturalAmount(_ intent: TXBusinessV2QueuedIntent) -> String? {
        var total: Int64 = 0
        for line in intent.draft.collectors {
            for channel in line.channels {
                guard let cents = try? BusinessCollectorDraftPolicy.cents(channel.natural, label: "收款") else { return nil }
                let (next, overflow) = total.addingReportingOverflow(cents)
                guard !overflow else { return nil }
                total = next
            }
        }
        return BusinessCommitPolicy.money(total)
    }
}

enum TXBusinessV2DraftPolicy {
    typealias Morning = TXBusinessOvernightReferencePolicy.Morning
    struct Source {
        let morning: Morning
        let revision: Int64
    }
    struct Prepared: Codable, Equatable {
        let proposal: BusinessCommitProposal
        let canonical: Data
        let hash: String
    }

    static func source(_ events: [CustomerChangeEvent], date: String, partner: String) throws -> Source {
        let morning = TXBusinessOvernightReferencePolicy.morning(events, date: date, partner: partner)
        let key = date + "|" + partner
        let candidates = events.filter {
            $0.kind == "OVERNIGHT" && ($0.key == key ||
                ($0.payload["date"] == .string(date) && $0.payload["partner_sync_id"] == .string(partner)))
        }
        guard morning != .invalid, candidates.count <= 1 else { throw BusinessAtomicError.cloudConflict }
        if let row = candidates.first {
            guard !row.isDeleted, row.key == key, row.revision > 0,
                  row.payload["date"] == .string(date),
                  row.payload["partner_sync_id"] == .string(partner) else {
                throw BusinessAtomicError.cloudConflict
            }
            return Source(morning: morning, revision: row.revision)
        }
        return Source(morning: morning, revision: 0)
    }

    static func sources(_ events: [CustomerChangeEvent], date: String, partner: String) throws -> (Source, Source) {
        guard let reference = TXBusinessOvernightReferencePolicy.reference(events, businessDate: date, partner: partner) else {
            throw BusinessAtomicError.invalidDraft
        }
        return (try source(events, date: date, partner: partner),
                try source(events, date: reference.followingDate, partner: partner))
    }

    static func adjustedCollectors(_ draft: TXBusinessV2LocalDraft, date: String,
                                   events: [CustomerChangeEvent]) throws -> (natural: [TXBusinessV2Natural], lines: [BusinessCollectorDraftLine]) {
        guard (1...12).contains(draft.collectors.count),
              Set(draft.collectors.map(\.partner)).count == draft.collectors.count else {
            throw BusinessAtomicError.invalidDraft
        }
        var natural: [TXBusinessV2Natural] = []
        var lines: [BusinessCollectorDraftLine] = []
        for input in draft.collectors {
            let key = date + "|" + input.partner
            guard !events.contains(where: { $0.kind == "NATURAL" &&
                ($0.key == key || ($0.payload["date"] == .string(date) &&
                 $0.payload["partner_sync_id"] == .string(input.partner))) }) else {
                throw TXBusinessV2InputConflict.existingNatural
            }
            let pair: (Source, Source)
            do { pair = try sources(events, date: date, partner: input.partner) }
            catch { throw TXBusinessV2InputConflict.invalidMorning }
            guard input.matchesSources(previous: pair.0.revision, following: pair.1.revision) else {
                throw TXBusinessV2InputConflict.staleMorning
            }
            let request = try input.request(previousRevision: pair.0.revision, followingRevision: pair.1.revision)
            let adjusted = try TXBusinessV2Preparation.adjusted(request,
                previous: pair.0.morning, following: pair.1.morning)
            natural.append(request)
            lines.append(BusinessCollectorDraftLine(id: input.id, partnerSyncID: input.partner,
                wechat: BusinessCommitPolicy.money(adjusted[0]), alipay: BusinessCommitPolicy.money(adjusted[1]),
                cash: BusinessCommitPolicy.money(adjusted[2])))
        }
        return (natural, lines)
    }

    static func preview(_ draft: TXBusinessV2LocalDraft, date: String,
                        events: [CustomerChangeEvent]) -> (revenue: String, profit: String?)? {
        guard let adjusted = try? adjustedCollectors(draft, date: date, events: events),
              let totals = try? BusinessCollectorDraftPolicy.totals(adjusted.lines) else { return nil }
        let revenue = BusinessCommitPolicy.money(totals.wechat + totals.alipay + totals.cash)
        let profit = BusinessDraftWorkflowPolicy.preview(lines: adjusted.lines, expense: draft.expense,
            opening: draft.opening, closing: draft.closing)?.profit
        return (revenue, profit)
    }

    static func prepare(_ draft: TXBusinessV2LocalDraft, scope: TXBusinessV2EditorScope,
                        account: Account, book: CloudBook, records: [SyncEvent],
                        events: [CustomerChangeEvent]) throws -> Prepared {
        guard scope.permits(account, book), (1...12).contains(draft.collectors.count),
              Set(draft.collectors.map(\.partner)).count == draft.collectors.count else {
            throw BusinessAtomicError.scope
        }
        let expense = try BusinessCollectorDraftPolicy.cents(draft.expense, label: "日常开销")
        guard expense == 0 || !draft.payer.isEmpty else { throw BusinessAtomicError.invalidDraft }
        if !draft.payer.isEmpty {
            guard records.filter({ $0.tableName == "partner" && !$0.isDeletion && $0.syncId == draft.payer }).count == 1 else {
                throw BusinessAtomicError.invalidDraft
            }
        }
        let (natural, lines) = try adjustedCollectors(draft, date: scope.date, events: events)
        // Reuse the stable arithmetic and validation, not V1 transport or storage.
        let base = BusinessLocalDraft(id: draft.operationID, date: scope.date, storeID: scope.storeID,
            storeName: scope.storeName, collectors: lines, startTime: draft.start, endTime: draft.end,
            note: "", expense: draft.expense, openingStock: draft.opening, closingStock: draft.closing, updatedAt: Date())
        let proposal = try BusinessCommitPolicy.prepare(base, book: book, account: account, records: records)
        let canonical = try TXBusinessV2Preparation.canonical(proposal,
            payer: draft.payer.isEmpty ? nil : draft.payer, natural: natural)
        return Prepared(proposal: proposal, canonical: canonical, hash: TXBusinessV2Preparation.hash(canonical))
    }
}

struct TXBusinessV2DraftEditor: View {
    @EnvironmentObject private var model: LedgerViewModel
    let scope: TXBusinessV2EditorScope
    let onClose: () -> Void
    var onSavedForCounts: ((String) -> Void)? = nil
    @State private var continueToCounts = false
    @State private var draft = TXBusinessV2LocalDraft()
    @State private var saved: TXBusinessV2LocalDraft?
    @State private var loaded = false
    @State private var storageError: String?
    @State private var message = ""
    @State private var prepared: TXBusinessV2DraftPolicy.Prepared?
    @State private var showClose = false
    @State private var reserved: TXBusinessV2Immutable?
    @State private var queuedIntent: TXBusinessV2QueuedIntent?
    private var serverAllowed: Bool { model.businessV2PresentationAllowed }
    @State private var working = false
    @State private var showSend = false
    @State private var attemptedAutomaticSourceRefresh = false
    @State private var billPlan: TXBillLocalPlan?
    @State private var discardBill = false
    private var billAllowed: Bool { model.billV3PresentationAllowed }
    @State private var billReserved: TXBillV3Prepared?
    @State private var billPrepared: TXBillV3Prepared?
    @State private var billVerified = false
    @State private var showBillSend = false

    private var permitted: Bool { scope.permits(model.account, model.selectedBook) }
    private var sourcesReady: Bool {
        permitted && model.customerOvernightCovered && model.customerAPIAvailable &&
        model.customerError == nil && !model.isCustomerBusy &&
        !model.isUsingCachedAuthorization && model.errorMessage == nil &&
        model.lastSyncAt != nil && model.customerSyncedAt != nil
    }
    private var events: [CustomerChangeEvent] { Array(model.customerSnapshot.events.values) }

    private func load() {
        guard !loaded, permitted else { return }
        loaded = true
        do {
            if let stored = try TXBusinessV2DraftStore.load(scope) {
                draft = stored
            } else {
                let hours = model.localEntryStoreHours(scope.storeID)
                draft.start = hours.start; draft.end = hours.end
                if model.localEntryPartners.count == 1, let p = model.localEntryPartners.first {
                    draft.collectors[0].partner = p.id
                }
            }
            let outbox = try TXBusinessV2Outbox()
            reserved = try outbox.load(scope)
            queuedIntent = try outbox.queued(scope)
            if let queuedIntent { draft = queuedIntent.draft }
            billPlan = try TXBillPlanStore.load(scope)
            billReserved = try TXBillV3Outbox().load(scope)
            // Existing protected requests and bill plans are immutable.
            if reserved == nil && queuedIntent == nil && billPlan == nil && billReserved == nil {
                let hours = model.localEntryStoreHours(scope.storeID)
                if draft.start.isEmpty { draft.start = hours.start }
                if draft.end.isEmpty { draft.end = hours.end }
                if draft.expense.isEmpty { draft.expense = "0" }
                if draft.opening.isEmpty { draft.opening = "0" }
                if draft.closing.isEmpty { draft.closing = "0" }
            }
            saved = draft
            bindInitialSources()
        } catch { storageError = error.localizedDescription }
    }
    private func bindInitialSources() {
        guard loaded, permitted, sourcesReady, storageError == nil,
              reserved == nil, queuedIntent == nil, billPlan == nil, billReserved == nil, !working else { return }
        var next = draft
        for index in next.collectors.indices {
            let partner = next.collectors[index].partner
            guard !partner.isEmpty,
                  let pair = try? TXBusinessV2DraftPolicy.sources(events, date: scope.date, partner: partner) else { continue }
            next.collectors[index].bindCurrentSources(previous: pair.0.revision, following: pair.1.revision)
        }
        if next != draft {
            // Automatic source binding is not a user edit when there were no unsaved inputs.
            if saved == draft { saved = next }
            draft = next
        }
    }

    private func save() {
        guard permitted, loaded, storageError == nil, reserved == nil, billReserved == nil, !working else { return }
        do {
            try TXBusinessV2DraftStore.save(draft, scope: scope)
            saved = draft
            message = "营业草稿已保存本机，未上传"
        } catch { message = error.localizedDescription }
    }
    private func prepare() {
        prepared = nil
        guard billPlan == nil, billReserved == nil else { message = TXBillPlanError.pending.localizedDescription; return }
        guard sourcesReady, reserved == nil, !working, let account = model.account, let book = model.selectedBook else {
            message = "请先完成在线营业及凌晨同步"; return
        }
        do {
            guard !((try BusinessLocalDraftStore.loadChecked(account: scope.account, bookID: scope.book))
                .contains { $0.date == scope.date && $0.storeID == scope.storeID }) else {
                message = "此日期位置已有 V1 草稿，禁止混用两套录入。请选择其他日期或位置。"; return
            }
            let result = try TXBusinessV2DraftPolicy.prepare(draft, scope: scope, account: account,
                book: book, records: Array(model.snapshot.records.values), events: events)
            prepared = result
            message = "请求预览已生成，未发送"
        } catch { message = error.localizedDescription }
    }

    private func autoRefreshSourcesIfNeeded() async {
        guard loaded, permitted, storageError == nil, !sourcesReady,
              !attemptedAutomaticSourceRefresh, reserved == nil, queuedIntent == nil, billPlan == nil,
              billReserved == nil, !model.isUsingCachedAuthorization,
              !model.isBusy, !model.isCustomerBusy, !working else { return }
        attemptedAutomaticSourceRefresh = true
        // Read-only synchronization; never request write capabilities here.
        if model.lastSyncAt == nil || model.errorMessage != nil { await model.refresh() }
        guard permitted, !Task.isCancelled else { return }
        await model.refreshCustomer()
        bindInitialSources()
    }

    private func refreshSources() async {
        guard !working, permitted else { return }
        await model.refresh()
        guard permitted else { return }
        await model.refreshCustomer()
        guard permitted else { return }
        await model.refreshAllTestWriteCapabilities()
        bindInitialSources()
    }

    private func stageBillPlan(_ plan: TXBillLocalPlan) throws {
        guard permitted, loaded, sourcesReady, !editorLocked, billPlan == nil,
              draft == plan.original, plan.customerCursor == model.customerCursor else { throw TXBillPlanError.scope }
        try plan.validate(scope: scope)
        let pair = try TXBusinessV2DraftPolicy.sources(events, date: scope.date, partner: plan.partner)
        guard pair.0.revision == plan.previousRevision, pair.1.revision == plan.followingRevision else { throw TXBillPlanError.source }
        // Save only the ORIGINAL normal draft. The proposed amounts are stored
        // under an independent key so even an older IPA cannot submit them.
        try TXBusinessV2DraftStore.save(draft, scope: scope)
        saved = draft
        try TXBillPlanStore.save(plan, scope: scope)
        billPlan = plan; prepared = nil
    }
    private func discardStagedBill() {
        guard permitted, !editorLocked, billReserved == nil, let billPlan else { return }
        do {
            try TXBillPlanStore.discard(billPlan, scope: scope)
            self.billPlan = nil
            message = "已放弃独立补录草稿，原营业输入未改动"
        } catch { message = error.localizedDescription }
    }
    private func prepareBillSend() {
        billPrepared = nil
        guard isTest, billAllowed, sourcesReady, !editorLocked, let plan = billPlan,
              draft == plan.original, let user = model.account, let book = model.selectedBook else { return }
        do {
            billPrepared = try TXBillV3Prepared.prepare(plan: plan, scope: scope, account: user, book: book,
                records: Array(model.snapshot.records.values), events: events, cursor: model.customerCursor)
            showBillSend = true
        } catch { message = error.localizedDescription }
    }
    private func sendBill() async {
        guard isTest, billAllowed, sourcesReady, !editorLocked, let plan = billPlan,
              draft == plan.original, let request = billPrepared else { return }
        working = true
        defer { working = false; billPrepared = nil }
        do {
            try await model.submitBillV3(request, plan: plan)
            billVerified = true
            message = "营业、凌晨及客户交易均已云端回读一致"
        } catch { message = error.localizedDescription }
        do { billReserved = try TXBillV3Outbox().load(scope) }
        catch { storageError = error.localizedDescription }
    }
    private func recoverBill() async {
        guard !working, permitted, isTest, let request = billReserved else { return }
        working = true
        defer { working = false }
        do {
            try await model.recoverBillV3(request)
            billVerified = true
            message = "已核对原操作：营业及客户数据一致"
        } catch { message = error.localizedDescription }
    }
    private var billActions: some View {
        VStack(alignment: .leading, spacing: 5) {
            if billReserved != nil {
                Text(billVerified ? "联合提交已确认" : "原联合请求已锁定，仅可查询核对")
                    .font(.caption).foregroundColor(billVerified ? .green : .orange)
                Button("查询原联合操作") { Task { await recoverBill() } }.disabled(working || !permitted || !isTest)
            } else {
                if isTest && billAllowed, billPlan?.wireBill != nil {
                    Button("联合保存营业与客户交易") { prepareBillSend() }
                        .buttonStyle(.borderedProminent)
                        .disabled(editorLocked || !sourcesReady || billPlan?.customerCursor != model.customerCursor || billPlan?.original != draft)
                } else {
                    Text("V3 暂未获得测试账本授权，不能联合上传。").font(.caption).foregroundColor(.orange)
                }
                Button("放弃补录草稿", role: .destructive) { discardBill = true }.disabled(editorLocked)
            }
        }
    }
    private var billCard: some View {
        card {
            if let billPlan, let original = billPlan.originalCollector, let proposed = billPlan.proposedCollector {
                Text(billVerified ? "账单补录 · 已回读确认" : (billReserved == nil ? "账单补录草稿 · 未提交" : "账单补录 · 原请求已锁定")).font(.subheadline.bold())
                HStack { Text("微信自然日"); Spacer(); Text(original.wechat.natural + " → " + proposed.wechat.natural) }
                    .font(.caption)
                HStack { Text("支付宝自然日"); Spacer(); Text(original.alipay.natural + " → " + proposed.alipay.natural) }
                    .font(.caption)
                HStack { Text("现金（原样保留）"); Spacer(); Text(original.cash.natural) }.font(.caption)
                let amount = billPlan.adjustedWechat + billPlan.adjustedAlipay + billPlan.adjustedCash
                HStack { Text("该收款人调整后预览"); Spacer(); Text(BusinessCommitPolicy.money(amount)).bold() }
                    .font(.caption)
                if billReserved == nil && (billPlan.customerCursor != model.customerCursor || billPlan.original != draft) {
                    Text("原输入或客户游标已变化，补录方案需要重新核对。").font(.caption).foregroundColor(.orange)
                }
                if let wire = billPlan.wireBill {
                    Text("已保留 \(wire.receipts.count) 笔完整交易证据，可用于 V3 请求核对。")
                        .font(.caption2).foregroundColor(.secondary)
                } else {
                    Text("仅预览：V3 首版要求完整单日文件、最多1000笔及明确经营凭据。")
                        .font(.caption2).foregroundColor(.orange)
                }
                billActions
            } else if billReserved != nil {
                billActions
            } else {
                TXBillPreviewEntry(scope: scope, draft: draft, onStage: stageBillPlan).disabled(editorLocked || !loaded)
            }
        }
        .alert("放弃独立补录草稿？", isPresented: $discardBill) {
            Button("放弃", role: .destructive, action: discardStagedBill)
            Button("取消", role: .cancel) {}
        } message: { Text("原营业草稿、现金和云端记录均不会被修改。") }
    }
    private func requestClose() {
        guard !working else { return }
        if reserved != nil || queuedIntent != nil || billReserved != nil { onClose(); return }
        if saved != draft && storageError == nil { showClose = true }
        else { onClose() }
    }

    private func saveLocalAndClose() {
        guard !editorLocked, billPlan == nil, billReserved == nil else { return }
        do {
            try model.enqueueLocalBusiness(draft, scope: scope)
            saved = draft
            onClose()
        } catch { message = error.localizedDescription }
    }

    private func send(_ request: TXBusinessV2Immutable) async {
        guard !working, permitted, serverAllowed, sourcesReady, billPlan == nil, billReserved == nil, reserved == nil, prepared == request.prepared else { return }
        working = true
        defer { working = false }
        do {
            try await model.submitBusinessV2(request, draft: draft)
            // This call returns only after both server streams verify.
            if permitted {
                if continueToCounts, let onSavedForCounts,
                   model.cachedV33Allows("business_counts_v57") {
                    let recordID = BusinessUploadPolicy.androidSyncID(date: scope.date, storeSyncID: scope.storeID)
                    onSavedForCounts(recordID)
                } else { onClose() }
                return
            }
        } catch { message = error.localizedDescription }
        do { reserved = try TXBusinessV2Outbox().load(scope) }
        catch { storageError = error.localizedDescription }
        prepared = nil
    }
    private func recover() async {
        guard !working, let reserved, permitted else { return }
        working = true
        defer { working = false }
        do {
            try await model.recoverBusinessV2(reserved)
            if permitted { onClose(); return }
        } catch { message = error.localizedDescription }
    }

    private var unusedCollectors: [String] {
        model.localEntryPartners.map(\.id).filter { id in !draft.collectors.contains(where: { $0.partner == id }) }
    }

    private var collectorFields: some View {
        ForEach($draft.collectors) { $line in
            TXBusinessV2CollectorEditor(line: $line, date: scope.date, events: events,
                sourcesReady: sourcesReady, showSubtotal: draft.collectors.count > 1,
                excludedPartnerIDs: Set(draft.collectors.filter { $0.id != line.id }.map(\.partner)),
                onRemove: draft.collectors.count > 1 ? {
                    draft.collectors.removeAll { $0.id == line.id }
                } : nil)
            if line.id != draft.collectors.last?.id { Divider() }
        }
    }

    private var costFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .bottom, spacing: 5) {
                TXReceiptChannelInput(label: "日常开销", value: $draft.expense, compact: true)
                VStack(alignment: .leading, spacing: 2) {
                    Text("费用付款人").font(.caption2).foregroundColor(.secondary)
                    Picker("费用付款人", selection: $draft.payer) {
                        Text("未指定").tag("")
                        ForEach(model.localEntryPartners) { Text($0.name).tag($0.id) }
                    }.pickerStyle(.menu).lineLimit(1).frame(minHeight: 32)
                }.frame(maxWidth: .infinity)
                VStack(alignment: .leading, spacing: 2) {
                    Text("添加收款人").font(.caption2).foregroundColor(.secondary)
                    Button {
                        guard let unused = unusedCollectors.first, draft.collectors.count < 12 else { return }
                        var line = TXBusinessV2CollectorInput(); line.partner = unused
                        draft.collectors.append(line)
                    } label: {
                        Label("添加", systemImage: "plus").font(.caption.bold()).frame(minHeight: 32)
                    }.buttonStyle(.bordered).disabled(draft.collectors.count >= 12 || unusedCollectors.isEmpty || billPlan != nil)
                }.frame(maxWidth: .infinity)
            }
            HStack(spacing: 5) {
                TXReceiptChannelInput(label: "开摊库存估值", value: $draft.opening, compact: true)
                TXReceiptChannelInput(label: "收摊库存估值", value: $draft.closing, compact: true)
            }
        }
    }

    private var editorLocked: Bool { !permitted || storageError != nil || reserved != nil || queuedIntent != nil || billReserved != nil || working }
    private var isTest: Bool { model.selectedBook?.name.hasPrefix("iOS_TEST_") == true }

    private func card<Content: View>(@ViewBuilder _ content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 5, content: content)
            .padding(7).frame(maxWidth: .infinity, alignment: .leading)
            .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
    }

    private var header: some View {
        card {
            HStack {
                Text(scope.date).font(.caption.monospacedDigit()).foregroundColor(.secondary)
                Spacer()
                if !serverAllowed { Text("当前账本暂不可保存").font(.caption2).foregroundColor(.orange) }
            }
            HStack(spacing: 5) {
                Text(scope.storeName).font(.subheadline.bold()).lineLimit(1)
                    .minimumScaleFactor(0.8)
                Spacer(minLength: 3)
                TXBusinessClockInput(label: "实际开摊时间", value: $draft.start, fallback: "16:00")
                Text("—").foregroundColor(.secondary)
                TXBusinessClockInput(label: "实际收摊时间", value: $draft.end, fallback: "23:59")
            }.disabled(editorLocked)
            if isTest { Text("测试账本").font(.caption2).foregroundColor(.orange) }
            if !sourcesReady {
                HStack {
                    Text(model.isBusy || model.isCustomerBusy ? "正在自动同步凌晨收款" : "凌晨数据暂未同步完成")
                        .font(.caption2).foregroundColor(.orange)
                    Spacer()
                    if model.customerError != nil || model.errorMessage != nil || attemptedAutomaticSourceRefresh {
                        Button("重试同步") { Task { await refreshSources() } }
                            .font(.caption).disabled(model.isBusy || model.isCustomerBusy || !permitted || working)
                    }
                }
            }
        }
    }

    private var submission: some View {
        card {
            if let reserved {
                HStack {
                    TXCompactMetric(title: "原提交营业额", value: reserved.prepared.proposal.totalRevenue, tint: .green)
                    TXCompactMetric(title: "原提交利润", value: reserved.prepared.proposal.profit, tint: .orange)
                }
            } else {
                let current = sourcesReady ? TXBusinessV2DraftPolicy.preview(draft, date: scope.date, events: events) : nil
                TXBusinessContributionView(date: scope.date, revenue: current.map { $0.revenue } ?? "待核对",
                    contribution: current?.profit.map { $0 } ?? "待补齐")
            }
            if let prepared {
                #if DEBUG
                DisclosureGroup("请求指纹") {
                    Text(prepared.hash).font(.caption2).textSelection(.enabled)
                }.font(.caption2)
                #endif
                if !working { Text("尚未发送，不能当作云端营业或结算结果。").font(.caption2).foregroundColor(.orange) }
            }
            if let queuedIntent {
                Text("营业已保存本机 · 等待同步或核对原操作")
                    .font(.caption).foregroundColor(.secondary)
                HStack {
                    Button("关闭", action: onClose).buttonStyle(.bordered)
                    Spacer()
                    Button("重试同步") { model.requestLocalWriteSync() }.disabled(model.localWriteSyncBusy)
                    if reserved == nil {
                        Button("取消未发送同步") {
                            do {
                                try model.cancelQueuedBusiness(queuedIntent)
                                self.queuedIntent = nil
                            } catch { message = error.localizedDescription }
                        }.disabled(model.localWriteSyncBusy)
                    }
                }.font(.caption)
            } else if reserved == nil {
                Button {
                    saveLocalAndClose()
                } label: {
                    Text("保存营业记录").font(.headline).frame(maxWidth: .infinity, minHeight: 42)
                }.buttonStyle(.borderedProminent)
                    .disabled(editorLocked || billPlan != nil)
                if onSavedForCounts != nil && model.cachedV33Allows("business_counts_v57") {
                    Button("保存营业后录入客户数") {
                        continueToCounts = true
                        prepare()
                        if prepared != nil && serverAllowed { confirmSend() }
                    }.buttonStyle(.bordered)
                        .disabled(editorLocked || !sourcesReady || !serverAllowed || billPlan != nil)
                    Text("先保存营业，成功后另行确认新客、老客；不是同一次提交。")
                        .font(.caption2).foregroundColor(.secondary)
                }
                Button("取消录入", action: requestClose).font(.caption).disabled(working)
            } else {
                Text("原操作已锁定，只能查询及回读；不会自动重发。").font(.caption).foregroundColor(.orange)
                HStack {
                    Button("关闭", action: requestClose).buttonStyle(.bordered).disabled(working)
                    Spacer()
                    Button("查询原操作并核对") { Task { await recover() } }.disabled(working || !permitted)
                }
            }
            if let storageError { Text(storageError).foregroundColor(.red).font(.caption) }
            if !message.isEmpty { Text(message).font(.caption) }
        }
    }

    private var receiptCard: some View {
        card {
            collectorFields
            // Add collector is in the expense/payer row, matching Android.
        }.disabled(editorLocked || billPlan != nil)
    }

    private var editorContent: some View {
        VStack(alignment: .leading, spacing: 7) {
            header
            receiptCard
            if billPlan != nil || billReserved != nil { billCard }
            card { costFields }.disabled(editorLocked)
            if billPlan == nil && billReserved == nil { billCard }
            submission
        }
    }

    private var observedContent: some View {
        editorContent
            .onAppear(perform: load)
            .task(id: loaded) { await autoRefreshSourcesIfNeeded() }
            .onChange(of: model.isBusy) { busy in
                if !busy { Task { await autoRefreshSourcesIfNeeded() } }
            }
            .onChange(of: model.isCustomerBusy) { busy in
                if !busy { Task { await autoRefreshSourcesIfNeeded() } }
            }
            .onChange(of: draft) { _ in prepared = nil; billPrepared = nil; message = "" }
            .onChange(of: draft.collectors.map(\.partner)) { _ in bindInitialSources() }
            .onChange(of: model.customerCursor) { _ in prepared = nil; billPrepared = nil; bindInitialSources() }
            .onChange(of: model.currentCursor) { _ in prepared = nil; billPrepared = nil }
            .onChange(of: model.localWriteSyncRevision) { _ in
                guard queuedIntent != nil, permitted else { return }
                do {
                    let outbox = try TXBusinessV2Outbox()
                    reserved = try outbox.load(scope)
                    queuedIntent = try outbox.queued(scope)
                    if queuedIntent == nil && reserved != nil { onClose() }
                } catch { storageError = error.localizedDescription }
            }
            .onChange(of: working) { busy in
                if !busy { bindInitialSources() }
            }
    }

    private var guardedContent: some View {
        observedContent
            .onChange(of: model.customerSyncedAt) { _ in prepared = nil }
            .onChange(of: model.lastSyncAt) { _ in prepared = nil }
            .onChange(of: sourcesReady) { ready in
                if ready { bindInitialSources() } else { prepared = nil }
            }
            .onChange(of: permitted) { allowed in if !allowed { prepared = nil; onClose() } }
    }

    private var confirmationTitle: String {
        isTest ? "确认保存到测试账本？" : "确认保存营业到正式账本？"
    }
    private var confirmationMessage: String {
        let amount = prepared?.proposal.totalRevenue ?? "待核对"
        return scope.storeName + " · " + scope.date + "\n营业额 " + amount
    }
    private func confirmSend() {
        guard let prepared else { return }
        let value = TXBusinessV2Immutable(scope: scope, prepared: prepared)
        Task { await send(value) }
    }

    private var confirmedContent: some View {
        guardedContent.alert(confirmationTitle, isPresented: $showSend) {
            Button("确认提交", action: confirmSend)
            Button("取消", role: .cancel) {}
        } message: {
            Text(confirmationMessage)
        }
    }

    private var billConfirmedContent: some View {
        confirmedContent.alert("确认联合保存到测试账本？", isPresented: $showBillSend) {
            Button("确认提交") { Task { await sendBill() } }
            Button("取消", role: .cancel) { billPrepared = nil }
        } message: {
            Text("营业额 " + (billPrepared?.base.prepared.proposal.totalRevenue ?? "待核对") + "，账单 " + String(billPrepared?.bill.receipts.count ?? 0) + " 笔。一次联合保存，失败后查询原操作。")
        }
    }
    var body: some View {
        billConfirmedContent.confirmationDialog("有未保存的营业草稿", isPresented: $showClose, titleVisibility: .visible) {
            Button("保存草稿并关闭") { save(); if saved == draft { onClose() } }
            Button("放弃未保存修改", role: .destructive) { onClose() }
            Button("继续编辑", role: .cancel) {}
        }
    }
}

private struct TXBusinessV2CollectorEditor: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Binding var line: TXBusinessV2CollectorInput
    let date: String
    let events: [CustomerChangeEvent]
    let sourcesReady: Bool
    let showSubtotal: Bool
    let excludedPartnerIDs: Set<String>
    let onRemove: (() -> Void)?

    private var reference: TXBusinessOvernightReferencePolicy.Reference? {
        guard sourcesReady, !line.partner.isEmpty else { return nil }
        return TXBusinessOvernightReferencePolicy.reference(events, businessDate: date, partner: line.partner)
    }
    private func amounts(_ morning: TXBusinessOvernightReferencePolicy.Morning?) -> [Int64?] {
        if case .recorded(let x)? = morning { return [x.wechat, x.alipay, x.cash] }
        return [nil, nil, nil]
    }
    private var sourcePair: (TXBusinessV2DraftPolicy.Source, TXBusinessV2DraftPolicy.Source)? {
        guard sourcesReady, !line.partner.isEmpty else { return nil }
        return try? TXBusinessV2DraftPolicy.sources(events, date: date, partner: line.partner)
    }

    private var sourceMatches: Bool {
        guard let pair = sourcePair else { return false }
        return line.matchesSources(previous: pair.0.revision, following: pair.1.revision)
    }

    private func changeFollowing(_ enabled: Bool) {
        if enabled {
            guard sourceMatches else { return }
            let values = amounts(reference?.following)
            line.wechat.morning = values[0].map(BusinessCommitPolicy.money) ?? ""
            line.alipay.morning = values[1].map(BusinessCommitPolicy.money) ?? ""
            line.cash.morning = values[2].map(BusinessCommitPolicy.money) ?? ""
        } else {
            // Discard only the unsaved replacement, then adopt the latest source.
            line.wechat.morning = ""; line.alipay.morning = ""; line.cash.morning = ""
            if let pair = sourcePair {
                line.replaceFollowing = false
                line.bindCurrentSources(previous: pair.0.revision, following: pair.1.revision)
            }
        }
        line.replaceFollowing = enabled
    }

    private var showsCollectorColumn: Bool {
        showSubtotal || model.localEntryPartners.count != 1 ||
            model.localEntryPartners.first?.id != line.partner
    }

    // Each cell has the same width as its receipt channel, with an optional
    // leading collector column. No amount is written when opening a row.
    private func morningCell(_ amount: Int64?, channel: String) -> some View {
        Button {
            if !line.replaceFollowing { changeFollowing(true) }
        } label: {
            Text(amount.map(BusinessCommitPolicy.money) ?? "录入")
                .font(.caption.monospacedDigit())
                .foregroundColor(sourceMatches ? TXTheme.primary : .secondary)
                .frame(maxWidth: .infinity, minHeight: 32)
                .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 5))
                .contentShape(Rectangle())
        }.buttonStyle(.plain).disabled(!sourceMatches)
            .accessibilityLabel(channel + "本次凌晨收款，点击录入")
    }

    private var adjustedPreview: String {
        guard let reference,
              let pair = try? TXBusinessV2DraftPolicy.sources(events, date: date, partner: line.partner),
              let request = try? line.request(previousRevision: pair.0.revision, followingRevision: pair.1.revision),
              let result = try? TXBusinessV2Preparation.adjusted(request, previous: reference.previous,
                following: reference.following) else { return "待核对" }
        return BusinessCommitPolicy.money(result.reduce(0,+))
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(alignment: .bottom, spacing: 4) {
                if showsCollectorColumn {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("收款人").font(.caption2).foregroundColor(.secondary)
                        Picker("收款人", selection: $line.partner) {
                            Text("请选择").tag("")
                            ForEach(model.localEntryPartners.filter { !excludedPartnerIDs.contains($0.id) || $0.id == line.partner }) { Text($0.name).tag($0.id) }
                        }.pickerStyle(.menu).lineLimit(1).frame(minHeight: 32)
                    }.frame(maxWidth: .infinity)
                }
                TXReceiptChannelInput(label: "微信", value: $line.wechat.natural, compact: true)
                TXReceiptChannelInput(label: "支付宝", value: $line.alipay.natural, compact: true)
                TXReceiptChannelInput(label: "现金", value: $line.cash.natural, compact: true)
            }
            if showSubtotal {
                HStack {
                    Spacer()
                    Text("小计 " + adjustedPreview).font(.caption2).foregroundColor(.secondary)
                    if let onRemove {
                        Button(role: .destructive, action: onRemove) { Image(systemName: "minus.circle") }
                            .accessibilityLabel("移除收款人")
                    }
                }
            }
            if let reference {
                let previous = amounts(reference.previous)
                if previous.contains(where: { $0 != nil && $0 != 0 }) {
                    HStack(spacing: 4) {
                        if showsCollectorColumn {
                            Text("昨日凌晨").font(.caption2).foregroundColor(.primary)
                                .frame(maxWidth: .infinity, alignment: .leading)
                        }
                        deduction(previous[0], flag: $line.wechat.deduct, channel: "微信")
                        deduction(previous[1], flag: $line.alipay.deduct, channel: "支付宝")
                        deduction(previous[2], flag: $line.cash.deduct, channel: "现金")
                    }
                    if !showsCollectorColumn {
                        Text("昨日凌晨 · 绿扣减 / 红不扣").font(.caption2).foregroundColor(.secondary)
                    }
                }
                if reference.previous == .invalid || reference.following == .invalid {
                    Text("凌晨来源异常，请在安卓核对").font(.caption).foregroundColor(.orange)
                } else {
                    let next = amounts(reference.following)
                    if sourcePair != nil, !sourceMatches {
                        Text(line.replaceFollowing ? "本次凌晨录入与云端新记录冲突，请取消本次修改后重新录入。" : "正在自动引用凌晨收款")
                            .font(.caption2).foregroundColor(.orange)
                    }
                    if !line.replaceFollowing {
                        if !showsCollectorColumn {
                            Text("凌晨收款").font(.caption2).foregroundColor(.secondary)
                        }
                        HStack(spacing: 4) {
                            if showsCollectorColumn {
                                Text("凌晨收款").font(.caption2).foregroundColor(.secondary)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            morningCell(next[0], channel: "微信")
                            morningCell(next[1], channel: "支付宝")
                            morningCell(next[2], channel: "现金")
                        }
                    } else {
                        HStack(spacing: 4) {
                            if showsCollectorColumn {
                                Text("凌晨收款").font(.caption2).foregroundColor(.secondary)
                                    .frame(maxWidth: .infinity, alignment: .leading)
                            }
                            TXReceiptChannelInput(label: "微信", value: $line.wechat.morning, compact: true)
                            TXReceiptChannelInput(label: "支付宝", value: $line.alipay.morning, compact: true)
                            TXReceiptChannelInput(label: "现金", value: $line.cash.morning, compact: true)
                        }
                        Button { changeFollowing(!line.replaceFollowing) } label: {
                            Text("取消本次凌晨修改").font(.caption)
                        }
                        Text("留空=未登记，输入0=登记零；保存时自动计入营业额。").font(.caption2).foregroundColor(.secondary)
                    }
                }
            } else {
                Text(line.partner.isEmpty ? "选择收款人后录入凌晨收款" : "凌晨收款 · 正在核对来源，暂不能录入")
                    .font(.caption2).foregroundColor(.secondary)
            }
        }
        .onChange(of: line.partner) { _ in
            // Never copy one collector's morning replacement to another.
            line.replaceFollowing = false
            line.boundPreviousRevision = nil; line.boundFollowingRevision = nil
            line.wechat.morning = ""; line.alipay.morning = ""; line.cash.morning = ""
            line.wechat.deduct = true; line.alipay.deduct = true; line.cash.deduct = true
            if let pair = sourcePair {
                line.bindInitialSources(previous: pair.0.revision, following: pair.1.revision)
            }
        }
    }

    private func deduction(_ amount: Int64?, flag: Binding<Bool>, channel: String) -> some View {
        Button {
            if let amount, amount > 0 { flag.wrappedValue.toggle() }
        } label: {
            Text(amount.map(BusinessCommitPolicy.money) ?? "—")
                .font(.caption.bold()).foregroundColor(amount == nil || amount == 0 ? .secondary : (flag.wrappedValue ? .green : .red))
                .lineLimit(1).minimumScaleFactor(0.7)
                .frame(maxWidth: .infinity, minHeight: 24)
        }.buttonStyle(.plain).disabled(amount == nil || amount == 0)
        .accessibilityLabel(channel + "昨日凌晨")
        .accessibilityValue((amount.map(BusinessCommitPolicy.money) ?? "未确认") + (flag.wrappedValue ? "，扣减" : "，不扣减"))
    }
}
