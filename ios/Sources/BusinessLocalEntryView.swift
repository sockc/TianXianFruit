import Foundation
import SwiftUI

/// Formal-book local draft only. This type must never be passed to /sync/push.
struct BusinessLocalDraft: Codable, Identifiable {
    var id: String
    var date: String
    var storeID: String
    var storeName: String
    var collectors: [BusinessCollectorDraftLine]
    var startTime: String
    var endTime: String
    var note: String
    var expense: String? = nil
    var openingStock: String? = nil
    var closingStock: String? = nil
    var updatedAt: Date
}

enum BusinessLocalDraftStoreError: LocalizedError {
    case unreadable, verificationFailed
    var errorDescription: String? {
        switch self {
        case .unreadable:
            return "本机营业草稿无法读取，已禁止覆盖原数据。请保留 App 数据进行恢复。"
        case .verificationFailed:
            return "本机营业草稿保存后未能校验，请勿删除或重新安装 App。"
        }
    }
}

enum BusinessLocalDraftStore {
    private static func key(account: String, bookID: String) -> String {
        "ios.formal.business.drafts.v1." + account.lowercased() + "." + bookID.lowercased()
    }

    /// Never silently overwrite a malformed or unreadable draft collection.
    static func loadChecked(account: String, bookID: String) throws -> [BusinessLocalDraft] {
        guard !account.isEmpty, !bookID.isEmpty else {
            throw TestWriteError.insufficientSchema("未选择账号或账本")
        }
        let storageKey = key(account: account, bookID: bookID)
        guard let value = UserDefaults.standard.object(forKey: storageKey) else { return [] }
        guard let data = value as? Data,
              let drafts = try? JSONDecoder().decode([BusinessLocalDraft].self, from: data),
              Set(drafts.map(\.id)).count == drafts.count else {
            throw BusinessLocalDraftStoreError.unreadable
        }
        return drafts
    }

    static func load(account: String, bookID: String) -> [BusinessLocalDraft] {
        (try? loadChecked(account: account, bookID: bookID)) ?? []
    }

    static func save(_ draft: BusinessLocalDraft, account: String, bookID: String) throws {
        guard !account.isEmpty, !bookID.isEmpty else {
            throw TestWriteError.insufficientSchema("未选择账号或账本")
        }
        var drafts = try loadChecked(account: account, bookID: bookID)
        let storageKey = key(account: account, bookID: bookID)
        // Keep one known-readable backup of preexisting drafts for recovery.
        if let old = UserDefaults.standard.data(forKey: storageKey) {
            UserDefaults.standard.set(old, forKey: storageKey + ".backup")
        }
        drafts.removeAll { ($0.date == draft.date && $0.storeID == draft.storeID) || $0.id == draft.id }
        drafts.append(draft)
        UserDefaults.standard.set(try JSONEncoder().encode(drafts), forKey: storageKey)
        let verified = try loadChecked(account: account, bookID: bookID)
        guard verified.count == drafts.count,
              verified.contains(where: {
                  $0.id == draft.id && $0.date == draft.date &&
                  $0.storeID == draft.storeID && $0.collectors == draft.collectors &&
                  $0.expense == draft.expense &&
                  $0.openingStock == draft.openingStock &&
                  $0.closingStock == draft.closingStock
              }) else {
            throw BusinessLocalDraftStoreError.verificationFailed
        }
    }
}

/// An isolated local editor; the existing TestWriteLab and cloud write API are untouched.
struct BusinessLocalEntryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Environment(\.dismiss) private var dismiss
    @State private var date: Date
    @State private var storeID = ""
    @State private var lines: [BusinessCollectorDraftLine] = [BusinessCollectorDraftLine()]
    @State private var startTime = ""
    @State private var endTime = ""
    @State private var note = ""
    @State private var expense = ""
    @State private var openingStock = ""
    @State private var closingStock = ""
    @State private var errorText: String?
    @State private var saved = false
    @State private var attempt: BusinessCommitAttempt?
    @State private var canResumeOriginal = false
    @State private var commitMessage: String?
    @State private var submitting = false
    @State private var showHours = false
    @State private var storageError: String?
    @State private var pendingDate: Date?
    @State private var pendingStoreID: String?
    @State private var showSwitchConfirmation = false
    @State private var showCloseConfirmation = false

    private let onClose: ((Date) -> Void)?
    private let expectedAccount: String?
    private let expectedBookID: String?

    init(date: Date, preferredStoreID: String? = nil,
         expectedAccount: String? = nil, expectedBookID: String? = nil,
         onClose: ((Date) -> Void)? = nil) {
        self.expectedAccount = expectedAccount
        self.expectedBookID = expectedBookID
        self.onClose = onClose
        _date = State(initialValue: date)
        _storeID = State(initialValue: preferredStoreID ?? "")
    }

    private var account: String { model.account?.username ?? "" }
    private var bookID: String { model.selectedBookID ?? "" }
    private var dateKey: String { BusinessDates.key(date) }
    private var scopeMatches: Bool {
        (expectedAccount == nil || expectedAccount?.lowercased() == account.lowercased()) &&
        (expectedBookID == nil || expectedBookID == bookID)
    }
    private var persistedDraft: BusinessLocalDraft? {
        BusinessLocalDraftStore.load(account: account, bookID: bookID)
            .first { $0.date == dateKey && $0.storeID == storeID }
    }

    private var cloudReady: Bool {
        BusinessDraftWorkflowPolicy.readyForCloud(
            lines: lines, expense: expense, opening: openingStock,
            closing: closingStock, startTime: startTime, endTime: endTime)
    }
    private var missingCloudFields: [String] {
        BusinessDraftWorkflowPolicy.missingCloudFields(
            lines: lines, expense: expense, opening: openingStock,
            closing: closingStock, startTime: startTime, endTime: endTime)
    }

    // Preserve unsaved inputs when switching date or business location.
    private var hasUnsavedInput: Bool {
        guard !formMatchesSavedDraft else { return false }
        if persistedDraft != nil { return true }
        return lines.count > 1 ||
            lines.contains { $0.wechat != "0" || $0.alipay != "0" ||
                             $0.cash != "0" } ||
            expense != "0" || openingStock != "0" ||
            closingStock != "0" || !note.isEmpty ||
            startTime != defaultHours.start || endTime != defaultHours.end
    }

    private var guardedDate: Binding<Date> {
        Binding(get: { date }, set: { next in
            guard scopeMatches, !submitting, BusinessDates.key(next) != dateKey else { return }
            if hasUnsavedInput {
                pendingDate = next
                pendingStoreID = nil
                showSwitchConfirmation = true
            } else {
                date = next
                loadDraft()
            }
        })
    }

    private var guardedStore: Binding<String> {
        Binding(get: { storeID }, set: { next in
            guard scopeMatches, !submitting, next != storeID else { return }
            if hasUnsavedInput {
                pendingStoreID = next
                pendingDate = nil
                showSwitchConfirmation = true
            } else {
                storeID = next
                loadDraft()
            }
        })
    }

    private func applySwitch() {
        if let pendingDate { date = pendingDate }
        if let pendingStoreID { storeID = pendingStoreID }
        pendingDate = nil
        pendingStoreID = nil
        loadDraft()
    }

    private func saveBeforeSwitch() {
        save()
        guard saved, formMatchesSavedDraft else { return }
        applySwitch()
    }

    private var formMatchesSavedDraft: Bool {
        BusinessDraftWorkflowPolicy.matchesSaved(
            draft: persistedDraft, date: dateKey, storeID: storeID,
            lines: lines, startTime: startTime, endTime: endTime,
            expense: expense, opening: openingStock,
            closing: closingStock, note: note)
    }

    private var preview: BusinessDraftWorkflowPolicy.Preview? {
        BusinessDraftWorkflowPolicy.preview(
            lines: lines, expense: expense,
            opening: openingStock, closing: closingStock)
    }

    private var remoteRecord: SyncEvent? {
        guard !storeID.isEmpty else { return nil }
        let selectedName = model.snapshot.testStores.first { $0.id == storeID }?.name
        return model.snapshot.records.values.first { row in
            row.tableName == "store_daily_record" && !row.isDeletion &&
            row.payload["date"]?.text == dateKey &&
            (row.payload["store_sync_id"]?.text == storeID ||
             (selectedName != nil && row.payload["store_name"]?.text == selectedName))
        }
    }

    private var editingAllowed: Bool {
        guard scopeMatches, let book = model.selectedBook, book.isAvailable, !account.isEmpty else { return false }
        return ["OWNER", "SUPERADMIN", "EDITOR"].contains(book.role.uppercased())
    }

    private var existingRemote: Bool { remoteRecord != nil }

    private var currentCloudState: BusinessDraftWorkflowPolicy.CloudState? {
        guard let draft = persistedDraft, let attempt else { return nil }
        return BusinessDraftWorkflowPolicy.status(
            draft: draft, events: Array(model.snapshot.records.values),
            attempt: attempt,
            cloudSnapshotReady: model.lastSyncAt != nil &&
                !model.isUsingCachedAuthorization)
    }

    private var defaultHours: (start: String, end: String) {
        TXBusinessEntryDefaults.hours(records: Array(model.snapshot.records.values), storeID: storeID)
    }

    private func loadDraft() {
        guard scopeMatches, !storeID.isEmpty else { return }
        let existing: BusinessLocalDraft?
        do {
            existing = try BusinessLocalDraftStore.loadChecked(
                account: account, bookID: bookID)
                .first { $0.date == dateKey && $0.storeID == storeID }
            storageError = nil
        } catch {
            storageError = error.localizedDescription
            saved = false
            commitMessage = storageError
            return
        }
        if let draft = existing {
            lines = draft.collectors
            startTime = draft.startTime
            endTime = draft.endTime
            note = draft.note
            expense = draft.expense ?? ""
            openingStock = draft.openingStock ?? ""
            closingStock = draft.closingStock ?? ""
        } else {
            lines = [BusinessCollectorDraftLine(
                partnerSyncID: model.snapshot.testPartners.count == 1
                    ? model.snapshot.testPartners[0].id : ""
            )]
            startTime = defaultHours.start
            endTime = defaultHours.end
            note = ""
            expense = "0"
            openingStock = "0"
            closingStock = "0"
        }
        saved = persistedDraft != nil
        // Keep the required hours visible; collapsing hid why sync was blocked.
        showHours = true
        canResumeOriginal = false
        commitMessage = nil
        errorText = nil
        loadAttempt()
    }

    private func loadAttempt() {
        let draft = persistedDraft
        guard let id = draft?.id else { attempt = nil; return }
        do {
            attempt = try BusinessCommitOutbox().load(
                id: id, account: account, bookID: bookID)
        } catch {
            attempt = nil // Fail closed instead of retaining a stale attempt.
            commitMessage = "上传保护记录不可读取，禁止写入：" + error.localizedDescription
        }
    }

    private func save() {
        guard storageError == nil, attempt == nil, !existingRemote,
              commitMessage?.hasPrefix("上传保护记录不可读取") != true else {
            errorText = existingRemote
                ? "云端已有该日该位置营业，请从营业历史查看或更正"
                : "已有不可重复的提交操作，请先核对结果"
            return
        }
        guard editingAllowed,
              let store = model.snapshot.testStores.first(where: { $0.id == storeID }) else {
            errorText = "请选择有效营业位置，并确认账本编辑权限"
            return
        }
        do {
            if let book = model.selectedBook {
                try TXBusinessV2Outbox.requireV1Free(book: book, account: account, date: dateKey, storeID: storeID)
            }
            // Local drafts are allowed before all amounts are complete.
            // Server upload still requires readyForCloud and the atomic policy.
            guard !lines.isEmpty, lines.count <= 12 else {
                throw BusinessAtomicError.invalidDraft
            }
            let previous = try BusinessLocalDraftStore.loadChecked(
                account: account, bookID: bookID)
                .first(where: { $0.date == dateKey && $0.storeID == storeID })
            let draft = BusinessLocalDraft(
                id: previous?.id ?? UUID().uuidString, date: dateKey,
                storeID: store.id, storeName: store.name, collectors: lines,
                startTime: startTime.trimmingCharacters(in: .whitespaces),
                endTime: endTime.trimmingCharacters(in: .whitespaces), note: note,
                expense: expense, openingStock: openingStock,
                closingStock: closingStock, updatedAt: Date())
            try BusinessLocalDraftStore.save(draft, account: account, bookID: bookID)
            saved = true
            errorText = nil
            loadAttempt()
        } catch {
            errorText = error.localizedDescription
            saved = false
        }
    }

    /// One primary action. Cloud commit is never attempted unless the local
    /// draft was successfully persisted and the server explicitly allows it.
    private var cloudWriteAvailable: Bool {
        editingAllowed && model.businessCloudBookAllowed
    }

    private func saveThenSync() async {
        guard cloudReady else {
            showHours = true
            errorText = "请补齐：" + missingCloudFields.joined(separator: "、") +
                        "；缺失金额不会被当作零。"
            return
        }
        if !saved || !formMatchesSavedDraft { save() }
        guard saved && formMatchesSavedDraft else { return }
        await commitDraft()
    }

    private func commitDraft() async {
        guard !submitting, attempt == nil, editingAllowed, cloudReady,
              model.businessCloudBookAllowed, saved, formMatchesSavedDraft,
              !existingRemote,
              commitMessage?.hasPrefix("上传保护记录不可读取") != true,
              let draft = persistedDraft else { return }
        submitting = true
        defer { submitting = false; loadAttempt() }
        do {
            let result = try await BusinessFormalSubmit.send(model, draft: draft)
            attempt = result
            commitMessage = result.label
        } catch {
            commitMessage = error.localizedDescription
        }
    }

    private func checkOriginalOperation() async {
        guard scopeMatches, !submitting, let saved = attempt else { return }
        submitting = true
        defer { submitting = false; loadAttempt() }
        do {
            let result = try await BusinessFormalSubmit.recover(model, attempt: saved)
            canResumeOriginal = false
            attempt = result
            commitMessage = result.label
        } catch BusinessAtomicError.missingResult {
            // A 404 is not success and does not authorize a fresh operation.
            // The user may explicitly resume the identical immutable request.
            canResumeOriginal = true
            commitMessage = "服务器没有原操作结果。可以继续同一操作编号；不会创建新提交编号。"
        } catch {
            canResumeOriginal = false
            commitMessage = error.localizedDescription
        }
    }

    private func resumeOriginal() async {
        guard scopeMatches, !submitting, canResumeOriginal, let stored = attempt,
              model.businessCloudBookAllowed else { return }
        submitting = true
        defer { submitting = false; loadAttempt() }
        do {
            let result = try await BusinessFormalSubmit.resumeOriginal(model, attempt: stored)
            canResumeOriginal = false
            attempt = result
            commitMessage = result.label
        } catch {
            // Keep the immutable outbox even after a timeout or server rejection.
            commitMessage = error.localizedDescription
        }
    }

    private var receiptPreview: String {
        guard let total = TXBusinessReceiptPolicy.summary(lines) else { return "待核对" }
        return (Double(total.combined) / 100.0).formatted(.number.precision(.fractionLength(2)))
    }

    private func closeEditor() {
        guard !submitting else { return }
        if let onClose { onClose(date) }
        else { dismiss() }
    }

    private func requestClose() {
        guard !submitting else { return }
        if hasUnsavedInput { showCloseConfirmation = true }
        else { closeEditor() }
    }

    private var locationPicker: some View {
        Picker("营业位置", selection: guardedStore) {
            Text("请选择位置").tag("")
            ForEach(model.snapshot.testStores) { store in
                Text(store.name).tag(store.id)
            }
        }
        .pickerStyle(MenuPickerStyle())
        .font(.subheadline)
        .lineLimit(1)
        .accessibilityLabel("营业位置")
    }

    private var timeFields: some View {
        HStack(spacing: 3) {
            TXBusinessClockInput(label: "实际开摊时间", value: $startTime, fallback: "16:00")
            Text("—").foregroundColor(.secondary)
            TXBusinessClockInput(label: "实际收摊时间", value: $endTime, fallback: "23:59")
        }.fixedSize(horizontal: true, vertical: false)
    }

    private var locationFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            TXDayBar(date: guardedDate, label: "营业日期", allowFuture: false)
            HStack(spacing: 5) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("营业位置").font(.caption2).foregroundColor(.secondary)
                    locationPicker
                }
                Spacer(minLength: 3)
                VStack(alignment: .leading, spacing: 3) {
                    Text("实际营业时间").font(.caption2).foregroundColor(.secondary)
                    timeFields
                }
            }
            if let remoteRecord {
                Label("云端已有该日该位置营业，不能重复新增。",
                      systemImage: "checkmark.shield")
                    .font(.caption).foregroundColor(.orange)
                if onClose == nil {
                    NavigationLink(destination: BusinessCloudDetailView(
                        recordSyncID: remoteRecord.syncId, bookID: bookID)) {
                        Label("查看这笔云端营业", systemImage: "doc.text.magnifyingglass")
                    }
                }
            }
        }
    }

    private var receiptFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            ForEach($lines) { $line in
                VStack(alignment: .leading, spacing: 5) {
                    HStack(alignment: .bottom, spacing: 4) {
                        if lines.count > 1 || model.snapshot.testPartners.count != 1 ||
                            model.snapshot.testPartners.first?.id != line.partnerSyncID {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("收款人").font(.caption2).foregroundColor(.secondary)
                                if model.snapshot.testPartners.count == 1,
                                   let person = model.snapshot.testPartners.first {
                                    Text(person.name).font(.caption.bold()).frame(minHeight: 32)
                                } else {
                                    Picker("收款人", selection: $line.partnerSyncID) {
                                        Text("请选择").tag("")
                                        ForEach(model.snapshot.testPartners.filter { person in
                                            person.id == line.partnerSyncID || !lines.contains { $0.id != line.id && $0.partnerSyncID == person.id }
                                        }) { person in
                                            Text(person.name).tag(person.id)
                                        }
                                    }.pickerStyle(.menu).lineLimit(1).frame(minHeight: 32)
                                }
                            }.frame(maxWidth: .infinity)
                        }
                        TXReceiptChannelInput(label: "微信", value: $line.wechat, compact: true)
                        TXReceiptChannelInput(label: "支付宝", value: $line.alipay, compact: true)
                        TXReceiptChannelInput(label: "现金", value: $line.cash, compact: true)
                    }
                    if lines.count > 1 {
                        HStack {
                            Spacer()
                            if let subtotal = TXBusinessReceiptPolicy.individual(line) {
                                Text("小计 " + (Double(subtotal) / 100.0).formatted(.number.precision(.fractionLength(2))))
                                    .font(.caption2).foregroundColor(.secondary)
                            }
                            Button(role: .destructive) {
                                lines.removeAll { $0.id == line.id }
                            } label: { Image(systemName: "minus.circle") }
                                .accessibilityLabel("移除收款人")
                        }
                    }
                    TXBusinessOvernightReferenceView(date: dateKey, partner: line.partnerSyncID)
                }
                .padding(.vertical, 2)
                if line.id != lines.last?.id { Divider() }
            }
            if lines.count < 12 {
                let unused = model.snapshot.testPartners.filter { p in !lines.contains { $0.partnerSyncID == p.id } }
                Button {
                    guard let next = unused.first else { return }
                    lines.append(BusinessCollectorDraftLine(partnerSyncID: next.id))
                } label: {
                    Label("增加收款人", systemImage: "person.badge.plus")
                }.disabled(unused.isEmpty)
            }
            if model.isCustomerBusy {
                Text("正在同步凌晨收款").font(.caption).foregroundColor(.secondary)
            } else if model.customerError != nil || !model.customerOvernightCovered {
                Button("重试凌晨同步") { Task { await model.refreshCustomer() } }
                    .font(.caption).disabled(submitting || !scopeMatches)
            }
            // One collector already sees all three channel amounts.
            // A second totals card only repeats those same figures.
            if lines.count > 1 {
                TXBusinessReceiptSummaryView(lines: lines)
            }
        }
    }

    private var costFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            amount("日常开销", value: $expense)
            HStack(spacing: 8) {
                VStack(alignment: .leading, spacing: 3) {
                    Text("开摊库存估值").font(.caption2).foregroundColor(.secondary)
                    TXFastNumericField(text: $openingStock, label: "开摊库存估值").frame(height: 36)
                }
                VStack(alignment: .leading, spacing: 3) {
                    Text("收摊库存估值").font(.caption2).foregroundColor(.secondary)
                    TXFastNumericField(text: $closingStock, label: "收摊库存估值").frame(height: 36)
                }
            }
            TXBusinessContributionView(date: dateKey, revenue: receiptPreview,
                contribution: preview.map { $0.profit } ?? "待补齐")
            if preview == nil {
                Text("同步前需补齐真实成本，缺失值不能当作零。")
                    .font(.caption2).foregroundColor(.secondary)
            }
        }
    }

    private var remarkFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            TextField("营业备注（仅本机，不参与结算）", text: $note)
            Text("营业时间可跨午夜，格式 HH:mm；不自动扣减凌晨收款。")
                .font(.caption2).foregroundColor(.secondary)
        }
    }

    private var submissionFields: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Button("关闭", action: requestClose).buttonStyle(.bordered)
                    .disabled(submitting)
                Spacer()
                Button {
                    Task { await saveThenSync() }
                } label: {
                    Label("保存营业", systemImage: "icloud.and.arrow.up")
                }
                .buttonStyle(.borderedProminent)
                .disabled(!editingAllowed || storeID.isEmpty || existingRemote ||
                          storageError != nil || attempt != nil || submitting ||
                          !cloudWriteAvailable || !cloudReady)
            }
            if saved && formMatchesSavedDraft {
                Label("本机草稿已保存（云端状态见下方）",
                      systemImage: "checkmark.circle")
                    .foregroundColor(.green)
            } else if saved && !formMatchesSavedDraft {
                Label("当前有未保存的修改，上传前请先保存",
                      systemImage: "exclamationmark.circle")
                    .font(.caption).foregroundColor(.orange)
            }
            if let storageError {
                Label(storageError, systemImage: "externaldrive.badge.exclamationmark")
                    .font(.caption).foregroundColor(.red)
            }
            if cloudWriteAvailable && !cloudReady {
                Label("待补齐：" + missingCloudFields.joined(separator: "、") +
                      "；可以先保存本机。",
                      systemImage: "info.circle")
                    .font(.caption).foregroundColor(.orange)
            }
            if let errorText {
                Text(errorText).font(.caption).foregroundColor(.orange)
            }
            if let attempt {
                if let state = currentCloudState,
                   state == .confirmedRemoteMissing ||
                   state == .confirmedRemoteChanged {
                    Label(state.label, systemImage: "exclamationmark.triangle")
                        .font(.caption).foregroundColor(.orange)
                    Button("刷新云端并复核原营业") {
                        Task { await model.refresh(forceFull: true) }
                    }
                    .disabled(submitting || model.isBusy)
                } else {
                    Text(attempt.label).font(.caption)
                        .foregroundColor(attempt.phase == .confirmed
                                         ? .green : .orange)
                }
                Button {
                    Task { await checkOriginalOperation() }
                } label: {
                    Label("查询原操作（不再次提交）", systemImage: "shield.lefthalf.filled")
                }
                .disabled(submitting)
                if canResumeOriginal &&
                   (attempt.phase == .unknown || attempt.phase == .prepared) {
                    Button {
                        Task { await resumeOriginal() }
                    } label: {
                        Label("继续原操作（同一编号，不另建账）",
                              systemImage: "arrow.clockwise.circle")
                    }
                    .disabled(submitting || !model.businessCloudBookAllowed)
                    Text("服务器需明确授权当前账本；只允许使用原操作编号恢复，不能另建重复记录。")
                        .font(.caption2).foregroundColor(.secondary)
                }
                if !model.businessCloudBookAllowed {
                    Button("刷新服务器写入权限") {
                        Task { await model.refreshBusinessCommitCapabilities() }
                    }
                    .disabled(submitting)
                }
            } else if saved && formMatchesSavedDraft &&
                      !cloudWriteAvailable {
                Button("检查同步权限") {
                    Task { await model.refreshBusinessCommitCapabilities() }
                }
                .disabled(submitting)
            }
            if submitting { ProgressView("正在核对营业事务…") }
            if let commitMessage {
                Text(commitMessage).font(.caption).foregroundColor(.orange)
            }
            if let warning = model.businessCommitError {
                Text(warning).font(.caption).foregroundColor(.secondary)
            }
            if !cloudWriteAvailable {
                Text("营业云端写入未授权，本机草稿不计入结算。")
                    .font(.caption2).foregroundColor(.orange)
            }
        }
    }

    private func inlineCard<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(title).font(.caption.bold()).foregroundColor(.secondary)
            content()
        }
        .padding(7)
        .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
    }

    private var inlineContent: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack {
                Text("营业录入").font(.headline)
                Spacer()
            }
            Group {
                inlineCard("营业位置与时间") { locationFields }
                inlineCard("营业收款") { receiptFields }
                inlineCard("日常开销与利润依据") { costFields }
                DisclosureGroup("备注与录入说明") { remarkFields }
                    .font(.caption)
            }.disabled(submitting || !scopeMatches)
            submissionFields
        }
    }

    @ViewBuilder private var presentation: some View {
        if onClose != nil {
            inlineContent
        } else {
            NavigationView {
                Form {
                    Section(header: Text("营业日期、位置与时间")) { locationFields }
                    Section(header: Text("收款人及金额（元）")) { receiptFields }
                    Section(header: Text("营业成本与利润依据（同步前必填）")) { costFields }
                    Section { remarkFields }
                    Section { submissionFields }
                }
                .navigationTitle("营业录入")
                .navigationBarTitleDisplayMode(.inline)

            }
        }
    }

    var body: some View {
        presentation
            .onAppear {
                Task { await model.refreshBusinessCommitCapabilities() }
                if storeID.isEmpty, model.snapshot.testStores.count == 1 {
                    storeID = model.snapshot.testStores[0].id
                }
                loadDraft()
            }
            .task {
                // Legacy final-amount editor still reads sources automatically;
                // do not apply V2 natural-day arithmetic to existing net amounts.
                if scopeMatches && attempt == nil && !model.isUsingCachedAuthorization &&
                    !model.isCustomerBusy && (!model.customerOvernightCovered || model.customerError != nil) {
                    await model.refreshCustomer()
                }
            }
            .interactiveDismissDisabled(hasUnsavedInput || submitting)
            .alert("退出前保存营业草稿？",
                   isPresented: $showCloseConfirmation) {
                Button("先保存本机，再关闭") {
                    save()
                    if saved && formMatchesSavedDraft { closeEditor() }
                }
                .disabled(submitting || !editingAllowed || storageError != nil)
                Button("放弃未保存内容并关闭", role: .destructive) { closeEditor() }
                Button("继续编辑", role: .cancel) {}
            } message: {
                Text("未保存的收款和成本不会保留。")
            }
            .confirmationDialog("当前营业录入尚未保存",
                                isPresented: $showSwitchConfirmation,
                                titleVisibility: .visible) {
                Button("先保存在本机，再切换") { saveBeforeSwitch() }
                    .disabled(submitting || !editingAllowed || storageError != nil)
                Button("放弃本次未保存的修改", role: .destructive) {
                    applySwitch()
                }
                Button("继续编辑", role: .cancel) {
                    pendingDate = nil
                    pendingStoreID = nil
                }
            } message: {
                Text("切换日期或位置会替换当前输入。保存只写入本机，不会自动创建云端营业。")
            }
    }

    private func amount(_ title: String, value: Binding<String>) -> some View {
        HStack {
            Text(title)
            Spacer()
            TXFastNumericField(text: value, label: title)
                .frame(width: 138, height: 36)
        }
    }
}
