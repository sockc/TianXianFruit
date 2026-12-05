import Foundation
import SwiftUI

struct TXProfitRuleReadout {
    struct Row: Identifiable, Equatable {
        let id: String
        let partner: String
        let percent: Double
        let centerFlag: Bool
    }
    let rows: [Row]
    let warnings: [String]
    /// Android falls back to the enabled rule with the smallest numeric ID.
    /// This is a read-only display, never a new persisted center marker.
    let effectiveCenterID: String?
    let centerIsExplicit: Bool
    var total: Double { rows.reduce(0) { $0 + $1.percent } }

    /// Build a proposal for confirming the existing fallback center only.
    /// All original active rule identities, versions and ratios must match.
    /// The server revalidates the complete source under its book lock.
    static func confirmationRows(_ snapshot: ReadOnlySnapshot) -> [TXManagementRuleChange]? {
        let report = inspect(snapshot)
        guard report.warnings.isEmpty, !report.centerIsExplicit,
              let center = report.effectiveCenterID else { return nil }
        let persons = snapshot.records.values.filter { $0.tableName == "partner" }
        let rules = snapshot.records.values.filter { $0.tableName == "profit_rule" }
        var enabled = Set<String>()
        var identities = Set<Int64>()
        for p in persons {
            guard let id = AndroidNumericIdentity.exact(p.payload["id"]),
                  identities.insert(id).inserted,
                  let flag = TXFundDataAdapter.number(p.payload["enabled"]),
                  flag == 0 || flag == 1 else { return nil }
            if flag == 1 { enabled.insert(p.syncId) }
        }
        var result: [TXManagementRuleChange] = []
        for r in rules {
            guard let pid = AndroidNumericIdentity.exact(r.payload["partner_id"]),
                  let p = persons.first(where: { AndroidNumericIdentity.exact($0.payload["id"]) == pid }),
                  enabled.contains(p.syncId), r.rowVersion > 0,
                  TXFundDataAdapter.settlementCenterMarker(r.payload["is_settlement_center"]) == 0,
                  let percent = TXFundDataAdapter.number(r.payload["percent"]) else { return nil }
            let value = String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), percent)
            guard Double(value) == percent else { return nil }
            result.append(.init(sync_id: r.syncId, expected_row_version: r.rowVersion,
                partner_sync_id: p.syncId, percent: value, center: r.syncId == center, remove: false))
        }
        guard Set(result.map(\.partner_sync_id)) == enabled,
              TXManagementRuleChange.valid(result) else { return nil }
        return result.sorted { $0.id < $1.id }
    }

    static func inspect(_ snapshot: ReadOnlySnapshot) -> Self {
        let people = snapshot.records.values.filter { $0.tableName == "partner" }
        var rows: [Row] = []
        var warnings: [String] = []
        var seen = Set<Int64>()
        var numericRules: [(id: String, order: Int64, explicit: Bool)] = []
        var numericIDs = Set<Int64>()
        for rule in snapshot.records.values.filter({ $0.tableName == "profit_rule" }).sorted(by: { $0.syncId < $1.syncId }) {
            let p = rule.payload
            guard let pid = AndroidNumericIdentity.exact(p["partner_id"]),
                  let percent = TXFundDataAdapter.number(p["percent"]), percent.isFinite, percent >= 0, percent <= 100 else {
                warnings.append("存在无法识别的利润规则"); continue
            }
            let matches = people.filter { AndroidNumericIdentity.exact($0.payload["id"]) == pid }
            guard matches.count == 1, let partner = matches.first, let name = partner.payload["name"]?.text,
                  !name.isEmpty else { warnings.append("利润规则对应合伙人身份不明确"); continue }
            if TXFundDataAdapter.number(partner.payload["enabled"]) != 1 {
                warnings.append("存在停用或状态未知合伙人的规则：" + name); continue
            }
            guard seen.insert(pid).inserted else { warnings.append("合伙人存在多条规则：" + name); continue }
            guard let flag = TXFundDataAdapter.settlementCenterMarker(p["is_settlement_center"]) else {
                warnings.append("资金中心标记不明确：" + name); continue
            }
            rows.append(.init(id: rule.syncId, partner: name, percent: percent, centerFlag: flag == 1))
            if let order = AndroidNumericIdentity.exact(p["id"]), numericIDs.insert(order).inserted {
                numericRules.append((rule.syncId, order, flag == 1))
            }
        }
        let ordered = rows.sorted { $0.partner == $1.partner ? $0.id < $1.id : $0.partner < $1.partner }
        if rows.filter(\.centerFlag).count > 1 { warnings.append("存在多个资金中心标记，请在安卓核对") }
        if !rows.isEmpty && abs(rows.reduce(0) { $0 + $1.percent } - 100) > 0.000001 {
            warnings.append("可识别比例合计不是100%，请在安卓核对")
        }
        let explicit = numericRules.filter { $0.explicit }
        let validOrder = numericRules.count == rows.count && warnings.isEmpty
        let effective = validOrder ? (explicit.max { $0.order < $1.order } ?? numericRules.min { $0.order < $1.order }) : nil
        return .init(rows: ordered, warnings: Array(Set(warnings)).sorted(),
                     effectiveCenterID: effective?.id, centerIsExplicit: effective?.explicit == true)
    }
}

struct TXProfitRuleDirectoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var authorizedScope = ""
    @State private var editing = false
    @State private var rules: [TXManagementRule] = []
    @State private var editorScope = ""
    @State private var message = ""
    @State private var lifecycleScope = ""
    @State private var lifecycleEditing = false
    @State private var centerScope = ""
    @State private var confirmCenter = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var accessKey: String { scope + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) }
    private var historicalRatiosOnly: Bool { model.cachedV33Allows("profit_rules_history_v62") }
    private var canEdit: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: authorizedScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
        && report.warnings.isEmpty && !report.rows.isEmpty
    }
    private var canManageRules: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: lifecycleScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
    }
    private var canConfirmCenter: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: centerScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
            && TXProfitRuleReadout.confirmationRows(model.snapshot) != nil
    }
    private func verify() async {
        let original = scope
        authorizedScope = ""; lifecycleScope = ""; centerScope = ""
        let allowed = await model.v33Capability("profit_rules")
        let lifecycle = await model.v33Capability("rule_set_full")
        let center = await model.v33Capability("rule_center_confirm_v68")
        if scope == original && !Task.isCancelled {
            authorizedScope = allowed ? original : ""; lifecycleScope = lifecycle ? original : ""
            centerScope = center ? original : ""
        }
    }
    private func saveCenterConfirmation() {
        guard canConfirmCenter,
              let values = TXProfitRuleReadout.confirmationRows(model.snapshot) else { return }
        let original = scope
        Task {
            let result = await model.v42SubmitLifecycle(ruleSet: values, expectedScope: original)
            if original == scope { message = result; await verify() }
        }
    }
    private func openEditor() {
        guard canEdit else { return }
        let initial = report.rows.compactMap { row -> TXManagementRule? in
            guard let source = model.snapshot.records["profit_rule|" + row.id] else { return nil }
            return TXManagementRule(sync_id: row.id, expected_row_version: source.rowVersion,
                percent: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), row.percent), center: row.centerFlag)
        }
        guard initial.count == report.rows.count else { return }
        editorScope = scope
        rules = initial
        editing = true
    }
    private var report: TXProfitRuleReadout { TXProfitRuleReadout.inspect(model.snapshot) }
    private var editedTotal: Decimal? {
        let parsed = rules.compactMap { Decimal(string: $0.percent, locale: Locale(identifier: "en_US_POSIX")) }
        return parsed.count == rules.count ? parsed.reduce(.zero, +) : nil
    }
    private func saveInlineRules() {
        guard editorScope == scope, canEdit, TXManagementRule.valid(rules) else { return }
        let original = editorScope, values = rules
        editing = false
        Task {
            let result = await model.v42SubmitManagement(rules: values, expectedScope: original)
            if original == scope { message = result; await verify() }
        }
    }
    @ViewBuilder private var inlineRules: some View {
        Section("修改默认比例") {
            ForEach($rules) { $rule in
                HStack {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(report.rows.first { $0.id == rule.sync_id }?.partner ?? "合伙人")
                        if rule.center { Text("资金中心").font(.caption2).foregroundColor(TXTheme.primary) }
                    }
                    Spacer()
                    TXFastNumericField(text: $rule.percent, label: "利润比例").frame(width: 92, height: 34)
                    Text("%")
                    if !historicalRatiosOnly {
                        Button {
                            guard !historicalRatiosOnly else { return }
                            let id = rule.sync_id
                            for i in rules.indices { rules[i].center = rules[i].sync_id == id }
                        } label: { Image(systemName: rule.center ? "checkmark.circle.fill" : "circle") }
                        .buttonStyle(.borderless).disabled(historicalRatiosOnly).accessibilityLabel("选择资金中心")
                    }
                }
            }
            HStack {
                Text("比例合计")
                Spacer()
                Text(editedTotal.map { NSDecimalNumber(decimal: $0).stringValue + "%" } ?? "待核对")
                    .font(.headline).foregroundColor(editedTotal == Decimal(100) ? TXTheme.primary : .orange)
            }
            if historicalRatiosOnly {
                Text("只修改默认比例，原资金中心和历史已分配利润不变。").font(.caption2).foregroundColor(.secondary)
            }
            Button("保存并同步", action: saveInlineRules)
                .disabled(!TXManagementRule.valid(rules) || editorScope != scope || !canEdit)
            Button("取消修改", role: .cancel) { editing = false; rules = [] }
        }
    }
    var body: some View {
        if model.v69DedicatedTestBook {
            TXDatedRulesV69View().id(scope)
        } else {
            legacyBody
        }
    }
    private var legacyBody: some View {
        List {
            Section {
                Text(model.selectedBook?.name ?? "未选择账本")
                Text(canEdit ? (historicalRatiosOnly ? "历史日期须有完整已保存利润分配。仅修改默认比例，保留原资金中心；新未分配日期使用新比例。" : "整组修改默认比例，合计100%，只选择一个资金中心。") : (canManageRules ? "可通过整组规则管理调整比例、增删规则；历史分配及原资金中心受保护。" : "当前默认比例只读；未获得授权或历史分配尚不完整。"))
                    .font(.caption).foregroundColor(.secondary)
                HStack {
                    Text("当前资金中心")
                    Spacer()
                    if let id = report.effectiveCenterID,
                       let row = report.rows.first(where: { $0.id == id }) {
                        Text(row.partner + (report.centerIsExplicit ? "" : "（默认）"))
                            .foregroundColor(TXTheme.primary)
                    } else {
                        Text("待核对").foregroundColor(.orange)
                    }
                }
                if canManageRules && !editing {
                    Button("编辑利润分配规则") { lifecycleEditing = true }
                } else if canEdit && !editing {
                    Button("编辑利润分配规则", action: openEditor)
                } else if !canEdit && !canManageRules {
                    Text("暂不能修改比例或更换资金中心：请检查账本权限、设备版本及历史资金记录。").font(.caption2).foregroundColor(.orange)
                }
                if canConfirmCenter && !editing {
                    Button("确认当前默认资金中心") { confirmCenter = true }
                    Text("仅将目前已生效的默认资金中心明确保存；不更换资金中心、不调整比例或历史账目。")
                        .font(.caption2).foregroundColor(.secondary)
                }
                if model.v33HasPending {
                    Button("核对上次操作") { Task { message = await model.v33Recover(); await verify() } }
                        .disabled(model.isBusy || model.isLedgerV33Busy)
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
                if model.isUsingCachedAuthorization || model.errorMessage != nil {
                    Text("当前显示缓存资料").font(.caption).foregroundColor(.orange)
                }
            }
            if editing {
                inlineRules
            } else if model.lastSyncAt == nil || report.rows.isEmpty {
                Text("暂无可识别规则；可能尚未同步或账号缺少查看权限。").font(.caption)
            } else {
                Section("当前已识别比例") {
                    ForEach(report.rows) { row in
                        HStack {
                            VStack(alignment: .leading) {
                                Text(row.partner)
                                if report.effectiveCenterID == row.id {
                                    Text(report.centerIsExplicit ? "资金中心" : "资金中心（安卓默认）").font(.caption).foregroundColor(TXTheme.primary)
                                } else if row.centerFlag {
                                    Text("资金中心标记待核对").font(.caption).foregroundColor(.orange)
                                }
                            }
                            Spacer()
                            Text(row.percent.formatted(.number.precision(.fractionLength(0...4))) + "%")
                        }
                    }
                    HStack {
                        Text("可识别合计")
                        Spacer()
                        Text(report.total.formatted(.number.precision(.fractionLength(0...4))) + "%").bold()
                    }
                }
            }
            if !report.warnings.isEmpty {
                Section("需要核对") {
                    ForEach(report.warnings, id: \.self) { Text($0).font(.caption).foregroundColor(.orange) }
                }
            }
        }
        .navigationTitle("利润分配规则")
        .navigationBarTitleDisplayMode(.inline)
        .refreshable { await model.refresh(); await model.refreshAllTestWriteCapabilities(); await verify() }
        .task(id: accessKey + "|" + String(model.permissionRevision)) { await verify() }
        .onChange(of: scope) { _ in
            editing = false; lifecycleEditing = false; confirmCenter = false
            authorizedScope = ""; lifecycleScope = ""; centerScope = ""; message = ""
        }
        .confirmationDialog("确认保存现有默认资金中心？", isPresented: $confirmCenter, titleVisibility: .visible) {
            Button("确认保存", action: saveCenterConfirmation)
            Button("取消", role: .cancel) {}
        } message: {
            Text("当前比例、有效资金中心及历史资金归属均保持不变。")
        }
        .sheet(isPresented: $lifecycleEditing) {
            TXProfitRuleLifecycleEditor(scope: scope, snapshot: model.snapshot,
                formal: model.selectedBook?.name.hasPrefix("iOS_TEST_") == false) { values, original in
                lifecycleEditing = false
                guard original == scope, canManageRules else { return }
                Task {
                    let result = await model.v42SubmitLifecycle(ruleSet: values, expectedScope: original)
                    if original == scope { message = result; await verify() }
                }
            }
        }

    }
}

private struct TXProfitRuleLifecycleEditor: View {
    @Environment(\.dismiss) private var dismiss
    let scope: String
    let people: [SyncEvent]
    let formal: Bool
    let originalCenter: String?
    let onSave: ([TXManagementRuleChange], String) -> Void
    @State private var rows: [TXManagementRuleChange]
    @State private var selectedPartner = ""
    @State private var confirm = false
    let complete: Bool

    init(scope: String, snapshot: ReadOnlySnapshot, formal: Bool = false,
         onSave: @escaping ([TXManagementRuleChange], String) -> Void) {
        self.scope = scope; self.onSave = onSave; self.formal = formal
        let persons = snapshot.records.values.filter { $0.tableName == "partner" &&
            (formal || TXFundDataAdapter.number($0.payload["enabled"]) == 1) }
        people = persons.sorted { ($0.payload["name"]?.text ?? "") < ($1.payload["name"]?.text ?? "") }
        let existing = snapshot.records.values.filter { $0.tableName == "profit_rule" }
        let inputs = existing.compactMap { event -> TXManagementRuleChange? in
            guard let pid = AndroidNumericIdentity.exact(event.payload["partner_id"]),
                  let percent = TXFundDataAdapter.number(event.payload["percent"]), percent.isFinite,
                  let person = persons.first(where: { AndroidNumericIdentity.exact($0.payload["id"]) == pid }),
                  persons.filter({ AndroidNumericIdentity.exact($0.payload["id"]) == pid }).count == 1,
                  let flag = TXFundDataAdapter.settlementCenterMarker(event.payload["is_settlement_center"]),
                  event.rowVersion > 0 else { return nil }
            return TXManagementRuleChange(sync_id: event.syncId, expected_row_version: event.rowVersion,
                partner_sync_id: person.syncId, percent: String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), percent),
                center: flag == 1, remove: false)
        }
        let centers = inputs.filter(\.center)
        let readout = TXProfitRuleReadout.inspect(snapshot)
        let effective = centers.count == 1 ? centers.first?.id : (centers.isEmpty ? readout.effectiveCenterID : nil)
        originalCenter = effective
        complete = inputs.count == existing.count && (!formal || effective != nil)
        // A missing marker may represent the existing Android default.
        // Mark that same center in an authorized proposal; do not select a
        // different center or change history while the server guard is active.
        var initial = inputs
        if formal && centers.isEmpty, let effective {
            for i in initial.indices { initial[i].center = initial[i].id == effective }
        }
        _rows = State(initialValue: initial.sorted { $0.id < $1.id })
    }
    private var candidates: [SyncEvent] {
        people.filter { person in
            TXFundDataAdapter.number(person.payload["enabled"]) == 1 &&
                !rows.contains { $0.partner_sync_id == person.syncId && !$0.remove }
        }
    }
    private var total: Decimal { rows.filter { !$0.remove }.compactMap(\.value).reduce(Decimal.zero,+) }
    private var validGroup: Bool {
        guard complete, TXManagementRuleChange.valid(rows) else { return false }
        if !formal { return true }
        let enabled = Set(people.filter { TXFundDataAdapter.number($0.payload["enabled"]) == 1 }.map(\.syncId))
        let kept = rows.filter { !$0.remove }
        return Set(kept.map(\.partner_sync_id)) == enabled &&
            kept.first(where: { $0.center })?.id == originalCenter
    }
    private func add() {
        guard complete, candidates.contains(where: { $0.syncId == selectedPartner }), rows.count < 200 else { return }
        rows.append(.init(sync_id: UUID().uuidString.lowercased(), expected_row_version: 0,
                          partner_sync_id: selectedPartner, percent: "0", center: false, remove: false))
        selectedPartner = ""
    }
    private func toggleRemove(_ id: String) {
        guard let index = rows.firstIndex(where: { $0.id == id }), !formal || id != originalCenter else { return }
        if rows[index].expected_row_version == 0 { rows.remove(at: index) }
        else { rows[index].remove.toggle() }
    }
    private func chooseCenter(_ id: String) {
        guard !formal, rows.contains(where: { $0.id == id && !$0.remove }) else { return }
        for index in rows.indices { rows[index].center = rows[index].id == id }
    }
    var body: some View {
        NavigationView {
            Form {
                if !complete { Text("源规则无法完整核对，禁止保存。").foregroundColor(.orange) }
                ForEach($rows) { $row in
                    VStack(alignment: .leading, spacing: 4) {
                        HStack {
                            Text(people.first { $0.syncId == row.partner_sync_id }?.payload["name"]?.text ?? "未知")
                            Spacer()
                            Button(row.remove ? "撤销删除" : "删除") { toggleRemove(row.id) }
                                .buttonStyle(.borderless).foregroundColor(.red)
                                .disabled(formal && row.id == originalCenter)
                        }
                        if row.remove {
                            Text("保存后删除").font(.caption).foregroundColor(.red)
                        } else {
                            HStack {
                                TXFastNumericField(text: $row.percent, label: "利润比例")
                                    .frame(height: 32)
                                Text("%")
                                Button { chooseCenter(row.id) } label: {
                                    Label("资金中心", systemImage: row.center ? "checkmark.circle.fill" : "circle")
                                }.buttonStyle(.borderless).disabled(formal)
                            }
                        }
                    }
                }
                if !candidates.isEmpty {
                    Picker("新增合伙人规则", selection: $selectedPartner) {
                        Text("请选择").tag("")
                        ForEach(candidates, id: \.syncId) { Text($0.payload["name"]?.text ?? "").tag($0.syncId) }
                    }
                    Button("添加规则", action: add).disabled(selectedPartner.isEmpty || !complete)
                }
                Text("合计 " + NSDecimalNumber(decimal: total).stringValue + "% · 须为100%，保留一个资金中心")
                    .font(.caption)
                if formal {
                    Text("保留原资金中心，启用合伙人必须全部具有规则；历史利润分配不变。").font(.caption2).foregroundColor(.secondary)
                }
                Button("保存全部规则") { confirm = true }
                    .disabled(!validGroup)
            }
            .navigationTitle("利润规则管理")
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } } }
            .confirmationDialog("确认保存全部规则及删除项？", isPresented: $confirm, titleVisibility: .visible) {
                Button("确认保存") { if validGroup { onSave(rows, scope) } }
                Button("取消", role: .cancel) {}
            }
        }.navigationViewStyle(.stack)
    }
}
