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
                Text("本页支持查看与切换已有账本，不创建、删除账本或修改成员权限。")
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
    @State private var addingPartner = false
    @State private var partnerName = ""
    @State private var message = ""
    @State private var statusExpanded = false
    @State private var statusFilter = "全部"
    @State private var showCreateReason = false
    @State private var verifyingAccess = false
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
        kind != .partner && model.cachedV33Allows("basic_create") &&
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: createScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private var canCreatePartner: Bool {
        kind == .partner && model.cachedV33Allows("partner_create") && TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: partnerCreateScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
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
            guard kind != .partner, statusFilter != "全部" else { return true }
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
        if kind == .partner { partnerName = ""; addingPartner = true; return }
        let event = SyncEvent(tableName: kind.rawValue, syncId: UUID().uuidString.lowercased(),
            rowVersion: 0, operation: "UPSERT", payload: ["default_unit": .string("件"), "enabled": .number(1)])
        selected = TXBasicEditorSelection(event: event, scope: scope)
    }

    private var accessKey: String {
        [scope, String(model.currentCursor), String(model.isUsingCachedAuthorization), String(model.errorMessage != nil)].joined(separator: "|")
    }

    private var statusText: String {
        if model.isUsingCachedAuthorization || model.errorMessage != nil { return "同步恢复后可重新核验编辑权限。" }
        if kind == .partner {
            if canCreatePartner { return "可新增合伙人；原姓名及历史利润规则保持不变。" }
            return editable ? "当前可修改姓名；保留原合伙人编号。" : "已有业务历史或未获授权，合伙人姓名受保护。"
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
                    Text("仅可申请删除未引用资料；有关联历史时优先停用。").font(.caption2).foregroundColor(.secondary)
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
            if model.v33HasPending {
                Button("核对上次操作") {
                    Task { message = await model.v33Recover(); await verifyAccess() }
                }.disabled(model.isBusy || model.isLedgerV33Busy)
            }
            if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
        }
    }

    @ViewBuilder private func directoryRow(_ row: TXBasicDirectoryEntry) -> some View {
        if let event = model.snapshot.records[kind.rawValue + "|" + row.id] {
            TXBasicDirectoryRowView(kind: kind, entry: row, event: event,
                editable: editable && event.rowVersion > 0 && row.name != "总价") {
                selected = TXBasicEditorSelection(event: event, scope: scope)
            }
            .contextMenu {
                if editable && event.rowVersion > 0 && row.name != "总价" {
                    Button { selected = TXBasicEditorSelection(event: event, scope: scope) } label: {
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
                if canDelete && event.rowVersion > 0 && row.name != "总价" {
                    Button(role: .destructive) {
                        deleteSelection = TXBasicEditorSelection(event: event, scope: scope)
                    } label: { Label("删除", systemImage: "trash") }
                }
                if editable && event.rowVersion > 0 && row.name != "总价" {
                    Button {
                        selected = TXBasicEditorSelection(event: event, scope: scope)
                    } label: { Label("编辑", systemImage: "pencil") }.tint(TXTheme.primary)
                }
            }
        } else {
            Text(row.name)
        }
    }

    private var directoryList: some View {
        List {
            statusSection
            Section("共 \(rows.count) 条") {
                if rows.isEmpty { Text("没有匹配资料").foregroundColor(.secondary) }
                ForEach(rows) { row in directoryRow(row) }
            }
        }
    }

    private func save(_ edit: TXBasicEdit, selection: TXBasicEditorSelection) {
        selected = nil
        Task {
            let original = selection.scope
            let result = await model.v36SubmitBasic(edit, expectedScope: original)
            guard original == scope else { return }
            message = result
            await verifyAccess()
        }
    }

    private func delete(_ selection: TXBasicEditorSelection) {
        guard canDelete, selection.scope == scope else { return }
        let target = TXManagementDelete(table: selection.event.tableName,
            sync_id: selection.event.syncId, expected_row_version: selection.event.rowVersion)
        Task {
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
                selected = nil; deleteSelection = nil; addingPartner = false; message = ""; authorizedScope = ""; createScope = ""; deleteScope = ""; partnerCreateScope = ""
                statusFilter = "全部"; statusExpanded = false; showCreateReason = false; verifyingAccess = false
            }
            .alert("暂不能新增", isPresented: $showCreateReason) {
                Button("知道了", role: .cancel) {}
            } message: {
                Text(verifyingAccess ? "正在核验权限，请同步后重试。" :
                    (model.formalMasterCreationReason ?? statusText + " 新增还需服务端授权及相关安卓设备满足版本要求。"))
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
                        TextField("合伙人姓名", text: $partnerName)
                        Button("保存并同步") {
                            guard canCreatePartner else { return }
                            let value = TXManagementPartnerCreate(sync_id: UUID().uuidString.lowercased(),
                                name: partnerName.trimmingCharacters(in: .whitespacesAndNewlines))
                            guard value.valid else { return }
                            let original = scope
                            addingPartner = false
                            Task {
                                let result = await model.v42SubmitLifecycle(partner: value, expectedScope: original)
                                if original == scope { message = result; await verifyAccess() }
                            }
                        }.disabled(partnerName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || !canCreatePartner)
                    }.navigationTitle("新增合伙人")
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { addingPartner = false } } }
                }.navigationViewStyle(.stack)
            }
            .sheet(item: $selected) { item in
                TXBasicRecordEditor(selection: item, allowStoreStatus: model.cachedV33Allows("store_status_v62")) { edit in save(edit, selection: item) }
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
            } else if kind != .partner {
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
