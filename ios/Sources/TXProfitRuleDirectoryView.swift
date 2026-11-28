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
    var total: Double { rows.reduce(0) { $0 + $1.percent } }

    static func inspect(_ snapshot: ReadOnlySnapshot) -> Self {
        let people = snapshot.records.values.filter { $0.tableName == "partner" }
        var rows: [Row] = []
        var warnings: [String] = []
        var seen = Set<Int64>()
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
            let flag = TXFundDataAdapter.number(p["is_settlement_center"]) ?? 0
            guard flag == 0 || flag == 1 else { warnings.append("资金中心标记不明确：" + name); continue }
            rows.append(.init(id: rule.syncId, partner: name, percent: percent, centerFlag: flag == 1))
        }
        let ordered = rows.sorted { $0.partner == $1.partner ? $0.id < $1.id : $0.partner < $1.partner }
        if rows.filter(\.centerFlag).count > 1 { warnings.append("存在多个资金中心标记，请在安卓核对") }
        if !rows.isEmpty && abs(rows.reduce(0) { $0 + $1.percent } - 100) > 0.000001 {
            warnings.append("可识别比例合计不是100%，请在安卓核对")
        }
        return .init(rows: ordered, warnings: Array(Set(warnings)).sorted())
    }
}

struct TXProfitRuleDirectoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var authorizedScope = ""
    @State private var editing = false
    @State private var rules: [TXManagementRule] = []
    @State private var editorScope = ""
    @State private var message = ""
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var accessKey: String { scope + "|" + String(model.currentCursor) + "|" + String(model.isUsingCachedAuthorization) }
    private var canEdit: Bool {
        TXBasicDirectoryPolicy.canEdit(scope: scope, authorizedScope: authorizedScope,
            localCandidate: model.v34LocalCandidate, synced: model.lastSyncAt != nil,
            cached: model.isUsingCachedAuthorization, syncFailed: model.errorMessage != nil,
            busy: model.isBusy || model.isLedgerV33Busy, pending: model.v33HasPending)
        && report.warnings.isEmpty && !report.rows.isEmpty
    }
    private func verify() async {
        let original = scope
        authorizedScope = ""
        let allowed = await model.v33Capability("profit_rules")
        if scope == original && !Task.isCancelled { authorizedScope = allowed ? original : "" }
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
    var body: some View {
        List {
            Section {
                Text(model.selectedBook?.name ?? "未选择账本")
                Text(canEdit ? "测试账本：整组修改默认比例，合计100%，只选择一个资金中心。" : "当前默认比例只读；不修改历史利润分配。")
                    .font(.caption).foregroundColor(.secondary)
                if canEdit { Button("编辑利润分配规则", action: openEditor) }
                if model.v33HasPending {
                    Button("核对上次操作") { Task { message = await model.v33Recover(); await verify() } }
                        .disabled(model.isBusy || model.isLedgerV33Busy)
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.secondary) }
                if model.isUsingCachedAuthorization || model.errorMessage != nil {
                    Text("当前显示缓存资料").font(.caption).foregroundColor(.orange)
                }
            }
            if model.lastSyncAt == nil || report.rows.isEmpty {
                Text("暂无可识别规则；可能尚未同步或账号缺少查看权限。").font(.caption)
            } else {
                Section("当前已识别比例") {
                    ForEach(report.rows) { row in
                        HStack {
                            VStack(alignment: .leading) {
                                Text(row.partner)
                                if row.centerFlag { Text("资金中心标记").font(.caption).foregroundColor(.secondary) }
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
        .refreshable { await model.refresh(); await verify() }
        .task(id: accessKey) { await verify() }
        .onChange(of: scope) { _ in editing = false; authorizedScope = ""; message = "" }
        .sheet(isPresented: $editing) {
            NavigationView {
                Form {
                    ForEach($rules) { $rule in
                        HStack {
                            Text(report.rows.first { $0.id == rule.sync_id }?.partner ?? "合伙人")
                            Spacer()
                            TextField("比例", text: $rule.percent).keyboardType(.decimalPad)
                                .multilineTextAlignment(.trailing)
                            Text("%")
                            Button {
                                let id = rule.sync_id
                                for i in rules.indices { rules[i].center = rules[i].sync_id == id }
                            } label: {
                                Image(systemName: rule.center ? "checkmark.circle.fill" : "circle")
                            }.buttonStyle(.plain).accessibilityLabel("选择资金中心")
                        }
                    }
                    Text("比例合计须为100%，只允许一个资金中心。").font(.caption)
                    Button("保存并同步") {
                        guard editorScope == scope, canEdit, TXManagementRule.valid(rules) else { return }
                        let original = editorScope, values = rules
                        editing = false
                        Task {
                            let result = await model.v42SubmitManagement(rules: values, expectedScope: original)
                            if original == scope { message = result; await verify() }
                        }
                    }.disabled(!TXManagementRule.valid(rules) || editorScope != scope || !canEdit)
                }
                .navigationTitle("编辑默认利润规则")
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { editing = false } } }
            }.navigationViewStyle(.stack)
        }
    }
}
