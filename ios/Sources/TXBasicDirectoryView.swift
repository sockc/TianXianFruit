import Foundation
import SwiftUI

enum TXBasicDirectoryKind: String {
    case fruit, store, partner
    var title: String {
        switch self {
        case .fruit: return "商品管理"
        case .store: return "位置管理"
        case .partner: return "合伙人管理"
        }
    }
}

struct TXBasicDirectoryEntry: Identifiable, Equatable {
    let id: String
    let name: String
}

enum TXBasicDirectoryPolicy {
    static func entries(_ snapshot: ReadOnlySnapshot, kind: TXBasicDirectoryKind,
                        query: String = "") -> [TXBasicDirectoryEntry] {
        snapshot.records.values.compactMap { event -> TXBasicDirectoryEntry? in
            guard event.tableName == kind.rawValue, !event.isDeletion else { return nil }
            let name = (event.payload["name"]?.text ?? "").trimmingCharacters(in: .whitespacesAndNewlines)
            let display = name.isEmpty ? "未命名记录" : name
            guard query.isEmpty || display.localizedCaseInsensitiveContains(query) else { return nil }
            return TXBasicDirectoryEntry(id: event.syncId, name: display)
        }.sorted { a, b in
            a.name == b.name ? a.id < b.id : a.name.localizedStandardCompare(b.name) == .orderedAscending
        }
    }

    // A cached or failed sync must not leave a previously authorized edit button active.
    static func canEdit(scope: String, authorizedScope: String, localCandidate: Bool,
                        synced: Bool, cached: Bool, syncFailed: Bool,
                        busy: Bool, pending: Bool) -> Bool {
        !scope.isEmpty && scope != "|" && scope == authorizedScope && localCandidate &&
        synced && !cached && !syncFailed && !busy && !pending
    }

    static func roleLabel(_ role: String) -> String {
        switch role {
        case "OWNER": return "所有者"
        case "EDITOR": return "编辑成员"
        case "VIEWER": return "只读成员"
        case "SUPERADMIN": return "系统管理员"
        default: return "未识别权限"
        }
    }
}

struct TXBookDirectoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    private var switchingBlocked: Bool {
        model.isBusy || model.isBusinessCommitBusy || model.isPurchaseCommitBusy ||
        model.isSettlementCommitBusy || model.isLedgerV33Busy
    }

    var body: some View {
        List {
            Section("可用账本") {
                ForEach(model.books.filter(\.isAvailable)) { book in
                    Button {
                        guard !switchingBlocked else { return }
                        model.selectBook(book.id)
                    } label: {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(book.name).foregroundColor(.primary)
                                Text(TXBasicDirectoryPolicy.roleLabel(book.role))
                                    .font(.caption).foregroundColor(.secondary)
                            }
                            Spacer()
                            if model.selectedBookID == book.id {
                                Image(systemName: "checkmark.circle.fill").foregroundColor(TXTheme.primary)
                            }
                        }
                    }.disabled(switchingBlocked || model.selectedBookID == book.id)
                }
            }
            Section("当前账本") {
                if let book = model.selectedBook {
                    Text(book.name)
                    HStack {
                        Text("营业云端录入")
                        Spacer()
                        Text(model.businessCloudBookAllowed ? "已授权" : "未授权").foregroundColor(.secondary)
                    }
                    HStack {
                        Text("采购云端录入")
                        Spacer()
                        Text(model.purchaseCommitCapabilities?.eligible(book: book) == true && model.v34LocalCandidate ? "已授权" : "未授权").foregroundColor(.secondary)
                    }
                }
                if model.isUsingCachedAuthorization {
                    Text("离线缓存：无法确认实时授权").font(.caption).foregroundColor(.orange)
                }
                if model.selectedBook != nil {
                    NavigationLink(destination: TXBookMemberDirectoryView()) {
                        Label("账本成员与权限", systemImage: "person.2")
                    }
                }
                Button("刷新当前账本及权限") {
                    Task { await model.refresh(); await model.refreshAllTestWriteCapabilities() }
                }.disabled(switchingBlocked)
                Text("本页支持查看与切换已有账本；获得服务器授权的所有者可进入成员管理。不创建或删除账本。")
                    .font(.caption).foregroundColor(.secondary)
            }
        }
        .navigationTitle("账本管理")
        .navigationBarTitleDisplayMode(.inline)
    }
}

struct TXBasicDirectoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    let kind: TXBasicDirectoryKind
    @State private var query = ""
    @State private var selected: TXBasicEditorSelection?
    @State private var authorizedScope = ""
    @State private var createScope = ""
    @State private var deleteScope = ""
    @State private var deleteSelection: TXBasicEditorSelection?
    @State private var partnerCreateScope = ""
    @State private var exitSource: TXPartnerExitSourceV63?
    private var canExit: Bool {
        kind == .partner && model.cachedV33Allows("partner_exit_v63") &&
            model.selectedBook?.role == "OWNER" && model.lastSyncAt != nil &&
            !model.isUsingCachedAuthorization && model.errorMessage == nil &&
            !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending
    }

    private func openExit(_ event: SyncEvent) {
        guard canExit else { return }
        guard let source = TXPartnerExitSourceV63.make(event.syncId, model: model) else {
            message = "无法核对启用合伙人、默认规则或原资金中心；暂不能停用。"
            return
        }
        exitSource = source
    }
    @State private var addingPartner = false
    @State private var partnerName = ""
    @State private var message = ""
    @State private var statusExpanded = false
    @State private var statusFilter = "全部"
    @State private var showCreateReason = false
    @State private var verifyingAccess = false
    @State private var savingBasic = false
    @State private var basicSaveError = ""
    @State private var partnerSaveError = ""
    @State private var masterCancelTarget: TXLedgerV33Proposal?
    private var pendingMasters: [TXLedgerV33Proposal] {
        model.pendingMasterDirectoryProposals.filter { p in
            kind == .partner ? p.feature == "partner_create" : p.body.basic_edit?.table == kind.rawValue
        }
    }
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var editable: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: authorizedScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private func verifyAccess() async {
        let original = scope
        verifyingAccess = true
        defer { if scope == original { verifyingAccess = false } }
        authorizedScope = ""; createScope = ""; deleteScope = ""; partnerCreateScope = ""
        let pristineDeletion = await model.v33Capability("basic_delete")
        let deletion = pristineDeletion || (kind != .partner && model.cachedV33Allows("basic_delete_unused_v62"))
        guard scope == original && !Task.isCancelled else { return }
        deleteScope = deletion ? original : ""
        if kind == .partner {
            let allowed = await model.v33Capability("basic_partner")
            let create = await model.v33Capability("partner_create")
            if scope == original && !Task.isCancelled { authorizedScope = allowed ? original : ""; partnerCreateScope = create ? original : "" }
            return
        }
        let allowed = await model.v33Capability("basic")
        let create = await model.v33Capability("basic_create")
        if scope == original && !Task.isCancelled { authorizedScope = allowed ? original : ""; createScope = create ? original : "" }
    }
    private var canCreateMaster: Bool {
        kind != .partner && !savingBasic && model.canQueueMasterCreation("basic_create")
    }
    private var canCreatePartner: Bool {
        kind == .partner && !savingBasic && model.canQueueMasterCreation("partner_create")
    }
    private var canDelete: Bool {
        (model.cachedV33Allows("basic_delete") || (kind != .partner && model.cachedV33Allows("basic_delete_unused_v62"))) &&
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: deleteScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private var rows: [TXBasicDirectoryEntry] {
        TXBasicDirectoryPolicy.entries(model.snapshot, kind: kind, query: query).filter { row in
            guard statusFilter != "全部" else { return true }
            let state = TXFundDataAdapter.number(model.snapshot.records[kind.rawValue + "|" + row.id]?.payload["enabled"])
            return statusFilter == "启用" ? state == 1 : statusFilter == "停用" ? state == 0 : state != 0 && state != 1
        }
    }

    private var createTitle: String {
        switch kind {
        case .fruit: return "新增商品"
        case .store: return "新增位置"
        case .partner: return "新增合伙人"
        }
    }

    private func createRecord() {
        guard canCreateMaster || canCreatePartner else { showCreateReason = true; return }
        if kind == .partner { partnerName = ""; partnerSaveError = ""; addingPartner = true; return }
        let event = SyncEvent(tableName: kind.rawValue, syncId: UUID().uuidString.lowercased(),
            rowVersion: 0, operation: "UPSERT", payload: ["default_unit": .string("件"), "enabled": .number(1)])
        basicSaveError = ""
        selected = TXBasicEditorSelection(event: event, scope: scope)
    }

    private func openExisting(_ event: SyncEvent) {
        guard editable, !savingBasic, event.rowVersion > 0,
              event.payload["name"]?.text != "总价",
              model.snapshot.records[event.logicalKey]?.rowVersion == event.rowVersion,
              kind != .partner || TXFundDataAdapter.number(event.payload["enabled"]) == 1 else { return }
        basicSaveError = ""
        selected = TXBasicEditorSelection(event: event, scope: scope)
    }

    private var accessKey: String {
        [scope, String(model.currentCursor), String(model.isUsingCachedAuthorization), String(model.errorMessage != nil)].joined(separator: "|")
    }

    private var statusText: String {
        if model.isUsingCachedAuthorization || model.errorMessage != nil { return "同步恢复后可重新核验编辑权限。" }
        if kind == .partner {
            if canCreatePartner { return "可新增合伙人；原姓名及历史利润规则保持不变。" }
            return editable ? "可申请修改姓名；保留原编号和历史归属，由服务器核对。" : "当前没有改名授权，或历史身份尚未满足保护条件。"
        }
        if canCreateMaster { return "可新增资料，编号由服务端分配；已有记录保持不变。" }
        if editable { return canDelete ? "支持修改现有资料；未引用资料可申请删除。" : "支持修改现有资料；有关联资料优先停用。" }
        return "当前仅查看，服务端基础资料写入未授权。"
    }

    @ViewBuilder private var statusSection: some View {
        Section {
            HStack {
                Text(model.selectedBook?.name ?? "未选择账本").font(.caption)
                Spacer()
                if verifyingAccess { ProgressView().controlSize(.small) }
                else {
                    Text(model.isUsingCachedAuthorization || model.errorMessage != nil ? "缓存资料" :
                         (canCreateMaster || canCreatePartner || editable || canDelete ? "可管理" : "只读"))
                        .font(.caption).foregroundColor(editable ? TXTheme.primary : .secondary)
                }
            }
            HStack(spacing: 12) {
                Label("新增", systemImage: (canCreateMaster || canCreatePartner) ? "checkmark.circle" : "lock")
                Label("修改", systemImage: editable ? "checkmark.circle" : "lock")
                Label("删除", systemImage: canDelete ? "checkmark.circle" : "lock")
            }.font(.caption2).foregroundColor(.secondary)
            DisclosureGroup("权限与操作说明", isExpanded: $statusExpanded) {
                Text(statusText).font(.caption).foregroundColor(.secondary)
                if canDelete {
                    Text("仅可申请删除无历史引用的资料；服务器将核对原编号、历史记录及客户数据。有引用或无法核对时请停用。").font(.caption2).foregroundColor(.secondary)
                }
            }.font(.caption)
            if kind != .partner {
                Picker("状态", selection: $statusFilter) {
                    ForEach(["全部", "启用", "停用", "未知"], id: \.self) { Text($0).tag($0) }
                }.pickerStyle(.segmented)
            } else {
                NavigationLink(destination: TXProfitRuleDirectoryView()) {
                    Label("利润分配", systemImage: "chart.pie")
                }
            }
            ForEach(pendingMasters, id: \.body.operation_id) { pending in
                VStack(alignment: .leading, spacing: 4) {
                    Text((pending.body.basic_edit?.name ?? pending.body.partner_create?.name ?? "") +
                         (pending.feature == "basic" ? " · 修改" : " · 新增")).font(.subheadline.bold())
                    Text(pending.localDispatchState == "rejected" ? "同步未通过，原请求已保留" :
                        "已保存本机，等待后台同步").font(.caption).foregroundColor(.orange)
                    Text("新增资料可先用于本机采购和营业；服务器确认正式编号后才同步依赖业务，不提前计入云端账目。")
                        .font(.caption2).foregroundColor(.secondary)
                }
                if model.canCancelMasterCreation(pending) {
                    Button("取消待同步资料", role: .destructive) { masterCancelTarget = pending }
                }
            }
            if model.v33HasPending {
                Button("核对上次操作") {
                    Task { message = await model.v33Recover(); await verifyAccess() }
                }.disabled(model.isBusy || model.isLedgerV33Busy)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
    }

    @ViewBuilder private func directoryRow(_ row: TXBasicDirectoryEntry, editable: Bool,
                                            canDelete: Bool, canExit: Bool) -> some View {
        if let event = model.snapshot.records[kind.rawValue + "|" + row.id] {
            TXBasicDirectoryRowView(kind: kind, entry: row, event: event,
                editable: editable && event.rowVersion > 0 && row.name != "总价" &&
                    (kind != .partner || TXFundDataAdapter.number(event.payload["enabled"]) == 1)) {
                openExisting(event)
            }
            .contextMenu {
                if canExit && TXFundDataAdapter.number(event.payload["enabled"]) == 1 {
                    Button(role: .destructive) { openExit(event) } label: {
                        Label("停用退出", systemImage: "person.crop.circle.badge.minus")
                    }
                }
                if editable && event.rowVersion > 0 && row.name != "总价" &&
                    (kind != .partner || TXFundDataAdapter.number(event.payload["enabled"]) == 1) {
                    Button { openExisting(event) } label: {
                        Label("修改", systemImage: "pencil")
                    }
                }
                if canDelete && event.rowVersion > 0 && row.name != "总价" {
                    Button(role: .destructive) { deleteSelection = TXBasicEditorSelection(event: event, scope: scope) } label: {
                        Label("删除", systemImage: "trash")
                    }
                }
                if row.name == "总价" { Text("系统总价商品受保护") }
            }
            .swipeActions(edge: .trailing, allowsFullSwipe: false) {
                if canExit && TXFundDataAdapter.number(event.payload["enabled"]) == 1 {
                    Button { openExit(event) } label: { Label("停用", systemImage: "person.crop.circle.badge.minus") }.tint(.orange)
                }
                if canDelete && event.rowVersion > 0 && row.name != "总价" {
                    Button(role: .destructive) {
                        deleteSelection = TXBasicEditorSelection(event: event, scope: scope)
                    } label: { Label("删除", systemImage: "trash") }
                }
                if editable && event.rowVersion > 0 && row.name != "总价" &&
                    (kind != .partner || TXFundDataAdapter.number(event.payload["enabled"]) == 1) {
                    Button {
                        openExisting(event)
                    } label: { Label("编辑", systemImage: "pencil") }.tint(TXTheme.primary)
                }
            }
        } else {
            Text(row.name)
        }
    }

    private var directoryList: some View {
        let visible = rows
        let editingAllowed = editable && !savingBasic
        let deletionAllowed = canDelete && !savingBasic
        let exitAllowed = canExit && !savingBasic
        return List {
            statusSection
            Section("共 \(visible.count) 条") {
                if visible.isEmpty { Text("没有匹配资料").foregroundColor(.secondary) }
                ForEach(visible) { row in
                    directoryRow(row, editable: editingAllowed, canDelete: deletionAllowed, canExit: exitAllowed)
                }
            }
        }
    }

    private func save(_ edit: TXBasicEdit, selection: TXBasicEditorSelection) {
        guard !savingBasic, selection.scope == scope else { return }
        savingBasic = true
        basicSaveError = ""
        Task {
            defer { savingBasic = false }
            let original = selection.scope
            let result = await model.v36SubmitBasic(edit, expectedScope: original)
            guard original == scope else { return }
            message = result
            if TXHistorySaveOutcome.canClose(result) {
                selected = nil
            } else {
                // If the exact request has been persisted, do not leave an
                // editable duplicate form open for an uncertain operation.
                if !edit.isCreation && model.v33HasPending { selected = nil }
                else { basicSaveError = result }
            }
            await verifyAccess()
        }
    }

    private func delete(_ selection: TXBasicEditorSelection) {
        guard canDelete, !savingBasic, selection.scope == scope,
              model.snapshot.records[selection.event.logicalKey]?.rowVersion == selection.event.rowVersion else { return }
        savingBasic = true
        let target = TXManagementDelete(table: selection.event.tableName,
            sync_id: selection.event.syncId, expected_row_version: selection.event.rowVersion)
        Task {
            defer { savingBasic = false }
            let result = await model.v42SubmitManagement(delete: target, expectedScope: selection.scope)
            guard selection.scope == scope else { return }
            message = result
            await verifyAccess()
        }
    }

    var body: some View {
        directoryList
            .searchable(text: $query, prompt: "搜索名称")
            .navigationTitle(kind.title)
            .navigationBarTitleDisplayMode(.inline)
            .task(id: accessKey + "|" + String(model.permissionRevision)) { await verifyAccess() }
            .onChange(of: scope) { _ in
                selected = nil; deleteSelection = nil; addingPartner = false; message = ""; basicSaveError = ""; partnerSaveError = ""; authorizedScope = ""; createScope = ""; deleteScope = ""; partnerCreateScope = ""
                statusFilter = "全部"; statusExpanded = false; showCreateReason = false; verifyingAccess = false
                exitSource = nil; masterCancelTarget = nil
            }
            .alert("暂不能新增", isPresented: $showCreateReason) {
                Button("知道了", role: .cancel) {}
            } message: {
                Text(verifyingAccess ? "正在核验权限，请同步后重试。" :
                    (model.formalMasterCreationReason ?? statusText + " 新增还需服务端授权及相关安卓设备满足版本要求。"))
            }
            .alert("取消待同步资料？", isPresented: Binding(get: { masterCancelTarget != nil },
                set: { if !$0 { masterCancelTarget = nil } }), presenting: masterCancelTarget) { item in
                Button("确认取消", role: .destructive) { masterCancelTarget = nil; model.cancelMasterCreation(item) }
                Button("返回", role: .cancel) { masterCancelTarget = nil }
            } message: { _ in
                Text("仅取消尚未提交或已明确拒绝的资料请求。已保存的依赖采购、营业仍保留，需重新核对资料，不会自动关联到其他编号。")
            }
            .alert("删除资料？", isPresented: Binding(get: { deleteSelection != nil },
                set: { if !$0 { deleteSelection = nil } }), presenting: deleteSelection) { item in
                Button("确认删除", role: .destructive) { deleteSelection = nil; delete(item) }
                Button("取消", role: .cancel) { deleteSelection = nil }
            } message: { item in
                Text((item.event.payload["name"]?.text ?? "") + " · 仅允许无关联资料；删除不可直接撤回。")
            }
            .sheet(isPresented: $addingPartner) {
                NavigationView {
                    Form {
                        TextField("合伙人姓名", text: $partnerName).disabled(savingBasic)
                        if !partnerSaveError.isEmpty { Text(partnerSaveError).font(.caption).foregroundColor(.orange) }
                        Button("保存") {
                            guard canCreatePartner, !savingBasic else { return }
                            let value = TXManagementPartnerCreate(sync_id: UUID().uuidString.lowercased(),
                                name: partnerName.trimmingCharacters(in: .whitespacesAndNewlines))
                            guard value.valid else { return }
                            let original = scope
                            savingBasic = true
                            partnerSaveError = ""
                            Task {
                                defer { savingBasic = false }
                                let result = await model.v42SubmitLifecycle(partner: value, expectedScope: original)
                                guard original == scope else { return }
                                message = result
                                if TXHistorySaveOutcome.canClose(result) { addingPartner = false }
                                else { partnerSaveError = result }
                                await verifyAccess()
                            }
                        }.disabled(partnerName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !canCreatePartner || savingBasic)
                    }.navigationTitle("新增合伙人")
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { addingPartner = false }.disabled(savingBasic) } }
                }.navigationViewStyle(.stack).interactiveDismissDisabled(savingBasic)
            }
            .sheet(item: $exitSource) { source in
                TXPartnerExitEditorV63(source: source).environmentObject(model)
            }
            .sheet(item: $selected) { item in
                TXBasicRecordEditor(selection: item, allowStoreStatus: model.cachedV33Allows("store_status_v62"),
                    saving: savingBasic, saveError: basicSaveError) { edit in save(edit, selection: item) }
            }
            .toolbar {
                ToolbarItemGroup(placement: .navigationBarTrailing) {
                    Button(action: createRecord) {
                        Label(createTitle, systemImage: (canCreateMaster || canCreatePartner) ? "plus" : "lock")
                            .labelStyle(.iconOnly)
                    }.accessibilityLabel(createTitle)
                    Button {
                        Task { await model.refresh(); await model.refreshAllTestWriteCapabilities(); await verifyAccess() }
                    } label: { Image(systemName: "arrow.clockwise") }
                    .disabled(model.isBusy)
                }
            }
    }
}

private struct TXBasicDirectoryRowView: View {
    let kind: TXBasicDirectoryKind
    let entry: TXBasicDirectoryEntry
    let event: SyncEvent
    let editable: Bool
    let onEdit: () -> Void

    private var subtitle: String {
        switch kind {
        case .fruit: return "默认单位 " + (event.payload["default_unit"]?.text ?? "未知")
        case .store:
            let address = event.payload["address"]?.text ?? ""
            let start = event.payload["default_start_time"]?.text ?? ""
            let end = event.payload["default_end_time"]?.text ?? ""
            let hours = start.isEmpty || end.isEmpty ? "" : start + "–" + end
            return [address, hours].filter { !$0.isEmpty }.joined(separator: " · ")
        case .partner: return ""
        }
    }

    private var content: some View {
        HStack {
            VStack(alignment: .leading, spacing: 4) {
                Text(entry.name).font(.body.weight(.medium)).foregroundColor(.primary)
                if !subtitle.isEmpty { Text(subtitle).font(.caption).foregroundColor(.secondary) }
            }
            Spacer(minLength: 4)
            if entry.name == "总价" {
                Text("系统商品").font(.caption2).foregroundColor(.secondary)
            } else {
                let state = TXFundDataAdapter.number(event.payload["enabled"])
                Text(state == 0 ? "已停用" : state == 1 ? "已启用" : "未知")
                    .font(.caption).foregroundColor(state == 1 ? TXTheme.primary : .secondary)
            }
            if editable { Image(systemName: "chevron.right").font(.caption).foregroundColor(.secondary) }
        }.frame(minHeight: 38).contentShape(Rectangle())
    }

    var body: some View {
        if editable { Button(action: onEdit) { content }.buttonStyle(.plain) }
        else { content }
    }
}


/// A frozen view of all current rules. Exit never creates a rule, changes
/// a rule's owner, or moves the original settlement center.
struct TXPartnerExitSourceV63: Identifiable {
    let id: String
    let name: String
    let version: Int64
    let scope: String
    let cursor: Int64
    let rules: [TXManagementRuleChange]
    let names: [String: String]

    // The existing rule validator permits at most three fractional digits.
    // Reject unsupported precision instead of rounding a historical rule.
    static func percentText(_ percent: Double) -> String? {
        guard percent.isFinite, percent >= 0, percent <= 100 else { return nil }
        let text = String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), percent == 0 ? 0.0 : percent)
        return Double(text) == percent ? text : nil
    }

    @MainActor static func make(_ sid: String, model: LedgerViewModel) -> Self? {
        guard let account = model.account?.username, let book = model.selectedBookID,
              let target = model.snapshot.records["partner|" + sid], target.rowVersion > 0,
              TXFundDataAdapter.number(target.payload["enabled"]) == 1 else { return nil }
        let people = model.snapshot.records.values.filter {
            $0.tableName == "partner" && TXFundDataAdapter.number($0.payload["enabled"]) == 1
        }
        let allRules = model.snapshot.records.values.filter { $0.tableName == "profit_rule" }
        var names: [String: String] = [:]
        var rows: [TXManagementRuleChange] = []
        for rule in allRules {
            guard let pid = AndroidNumericIdentity.exact(rule.payload["partner_id"]),
                  let percent = TXFundDataAdapter.number(rule.payload["percent"]),
                  let percentText = Self.percentText(percent),
                  let flag = TXFundDataAdapter.number(rule.payload["is_settlement_center"]),
                  flag == 0 || flag == 1, rule.rowVersion > 0 else { return nil }
            let matches = people.filter { AndroidNumericIdentity.exact($0.payload["id"]) == pid }
            guard matches.count == 1, let person = matches.first, names[person.syncId] == nil,
                  let name = person.payload["name"]?.text, !name.isEmpty else { return nil }
            names[person.syncId] = name
            rows.append(.init(sync_id: rule.syncId, expected_row_version: rule.rowVersion,
                partner_sync_id: person.syncId,
                percent: percentText,
                center: flag == 1, remove: person.syncId == sid))
        }
        guard Set(names.keys) == Set(people.map(\.syncId)), rows.count >= 2,
              rows.allSatisfy({ $0.value != nil }), rows.filter(\.center).count == 1,
              let removed = rows.first(where: { $0.remove }), !removed.center,
              let name = names[sid] else { return nil }
        return .init(id: sid, name: name, version: target.rowVersion, scope: account + "|" + book,
                     cursor: model.currentCursor, rules: rows.sorted { $0.id < $1.id }, names: names)
    }

    func valid(_ changed: [TXManagementRuleChange]) -> Bool {
        guard changed.count == rules.count, TXManagementRuleChange.valid(changed) else { return false }
        return rules.allSatisfy { original in
            changed.contains { row in
                row.id == original.id && row.expected_row_version == original.expected_row_version &&
                row.partner_sync_id == original.partner_sync_id && row.center == original.center &&
                row.remove == original.remove && (!row.remove || row.percent == original.percent)
            }
        }
    }
}

private struct TXPartnerExitEditorV63: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Environment(\.dismiss) private var dismiss
    let source: TXPartnerExitSourceV63
    @State private var rules: [TXManagementRuleChange]
    @State private var busy = false
    @State private var confirm = false
    @State private var message = ""

    init(source: TXPartnerExitSourceV63) {
        self.source = source
        _rules = State(initialValue: source.rules)
    }
    private var total: Decimal {
        rules.filter { !$0.remove }.compactMap(\.value).reduce(.zero,+)
    }
    private var allowed: Bool {
        !busy && !model.isBusy && !model.isLedgerV33Busy && !model.v33HasPending &&
        model.cachedV33Allows("partner_exit_v63") && model.currentCursor == source.cursor &&
        source.scope == (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") &&
        source.valid(rules)
    }
    private func submit() {
        guard allowed else { return }
        busy = true
        let submitted = rules
        Task {
            let result = await model.v63RetirePartner(source, rules: submitted)
            busy = false
            if result == "服务端提交成功，已同步核对全部变更记录" { dismiss() }
            else { message = result }
        }
    }
    var body: some View {
        NavigationView {
            Form {
                Section("停用 " + source.name) {
                    Text("保留历史采购、利润和资金余额，不删除人员。原资金中心不变。")
                        .font(.caption)
                    Text("服务端将核对待采购、账单归属、凌晨收款及历史资金；不符合条件会拒绝整个操作。")
                        .font(.caption).foregroundColor(.secondary)
                }
                Section("调整剩余合伙人利润比例") {
                    ForEach($rules) { $rule in
                        HStack {
                            Text(source.names[rule.partner_sync_id] ?? "未知")
                            Spacer()
                            if rule.remove { Text("退出").foregroundColor(.secondary) }
                            else {
                                if rule.center { Text("资金中心").font(.caption) }
                                TXFastNumericField(text: $rule.percent, label: "利润比例").frame(width: 85, height: 34)
                                Text("%")
                            }
                        }
                    }
                    HStack {
                        Text("剩余比例合计")
                        Spacer()
                        Text(NSDecimalNumber(decimal: total).stringValue + "%").foregroundColor(total == 100 ? TXTheme.primary : .orange)
                    }
                }.disabled(busy)
                Section {
                    Button("确认停用并同步", role: .destructive) { confirm = true }.disabled(!allowed)
                    if busy { ProgressView("正在核对历史资金") }
                    if !message.isEmpty { Text(message).font(.caption).foregroundColor(.orange) }
                }
            }.navigationTitle("合伙人退出").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() }.disabled(busy) } }
            .alert("确认停用该合伙人？", isPresented: $confirm) {
                Button("取消", role: .cancel) {}
                Button("停用", role: .destructive, action: submit)
            } message: { Text("同时保存剩余合伙人利润比例，历史资金不变。当前不提供普通同步恢复。") }
        }.navigationViewStyle(.stack).interactiveDismissDisabled(busy)
    }
}
