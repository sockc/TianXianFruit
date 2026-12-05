import SwiftUI

struct TXDatedRulesV69View: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var source: TXDatedRulesV69.Source?
    @State private var pending: TXDatedRulesV69.Pending?
    @State private var percentages: [String: String] = [:]
    @State private var center = ""
    @State private var effective = ""
    @State private var queryDate = ""
    @State private var message = ""
    @State private var busy = false
    @State private var confirm = false
    @State private var storeBlocked = true
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private func name(_ p: TXDatedRulesV69.Person) -> String {
        if let row = model.snapshot.records["partner|" + p.sync_id],
           let id = AndroidNumericIdentity.exact(row.payload["id"]), String(id) == p.partner_id,
           let name = row.payload["name"]?.text { return name }
        return "编号 " + p.partner_id
    }
    private func name(_ id: String, _ source: TXDatedRulesV69.Source) -> String {
        source.people.first(where: { $0.partner_id == id }).map(name) ?? id
    }
    private func load() async {
        guard !busy else { return }
        busy = true; defer { busy = false }
        source = nil; pending = nil; storeBlocked = true; message = ""
        let original = scope
        do {
            let p = try model.v69RulePending(expectedScope: original)
            guard original == scope, !Task.isCancelled else { return }
            pending = p; storeBlocked = false
            let s = try await model.v69RuleSource(expectedScope: original)
            guard original == scope, !Task.isCancelled else { return }
            source = s
            queryDate = s.server_day
            effective = s.boundary.flatMap(TXDatedRulesV69.next) ?? ""
            center = s.latest?.center_partner_id ?? ""
            let amounts = s.latest?.amounts ?? [:]
            percentages = Dictionary(uniqueKeysWithValues: s.people.filter(\.enabled).map {
                ($0.partner_id, NSDecimalNumber(decimal: amounts[$0.partner_id] ?? 0).stringValue)
            })
        } catch { if scope == original { message = error.localizedDescription } }
    }
    private var total: Decimal? {
        let a = percentages.values.compactMap { TXDatedRulesV69.percent($0, input: true) }
        return a.count == percentages.count ? a.reduce(Decimal.zero,+) : nil
    }
    private var canSave: Bool {
        guard !busy, !storeBlocked, pending == nil, let s = source, s.write_enabled, let edge = s.boundary,
              TXDatedRulesV69.day(effective), effective > edge, total == 100 else { return false }
        return Set(percentages.keys) == Set(s.people.filter(\.enabled).map(\.partner_id))
            && s.people.contains(where: { $0.enabled && $0.partner_id == center })
            && (s.digest != nil || center == s.latest?.center_partner_id)
    }
    private func save() async {
        guard canSave, let s = source else { return }
        let original = scope, values = percentages, date = effective, c = center
        busy = true
        var outcome = "原请求已通过服务端回执核对"
        do { try await model.v69RuleSubmit(source: s, date: date, percentages: values, center: c, expectedScope: original) }
        catch { outcome = error.localizedDescription }
        busy = false
        guard original == scope, !Task.isCancelled else { return }
        await load()
        if original == scope { message = outcome + (message.isEmpty ? "" : "\n" + message) }
    }
    private func recover(_ resend: Bool) async {
        guard !busy else { return }
        busy = true
        let original = scope
        var outcome = "已核对原操作"
        do { try await model.v69RuleRecover(expectedScope: original, resend: resend) }
        catch { outcome = error.localizedDescription }
        busy = false
        guard original == scope, !Task.isCancelled else { return }
        await load()
        if original == scope { message = outcome + (message.isEmpty ? "" : "\n" + message) }
    }
    var body: some View {
        List {
            Section("专用 V69 测试账本") {
                Text(model.selectedBook?.name ?? "")
                Text("仅用于独立测试。启用后旧版采购、营业、结算写入会被服务端拒绝；实际日常业务入口及本机资金计算尚未接入。不要使用正式账本或正在营业的测试账本。")
                    .font(.caption).foregroundColor(.orange)
                Button("重新读取服务器规则") { Task { await load() } }.disabled(busy)
                if !message.isEmpty { Text(message).font(.caption) }
                if busy { ProgressView() }
            }
            if let p = pending {
                Section("原操作待核对") {
                    Text("生效日 " + p.request.effective_from)
                    Text(p.request.operation_id).font(.caption)
                    Button("查询原操作") { Task { await recover(false) } }.disabled(busy)
                    Button("按原请求重试（不创建新操作）") { Task { await recover(true) } }.disabled(busy)
                }
            }
            if let s = source {
                Section("按营业日期查看") {
                    TextField("YYYY-MM-DD", text: $queryDate).keyboardType(.numbersAndPunctuation)
                    if let g = s.group(on: queryDate) {
                        Text("资金中心：" + name(g.center_partner_id,s))
                        ForEach(g.ratios, id: \.partner_id) { r in
                            HStack { Text(name(r.partner_id,s)); Spacer(); Text(r.percent + "%") }
                        }
                    } else { Text("请输入有效营业日期").foregroundColor(.orange) }
                }
                Section("已保存规则版本") {
                    Text("原历史基线")
                    ForEach(s.schedule?.versions ?? [], id: \.effective_from) { g in
                        VStack(alignment: .leading) {
                            Text((g.effective_from ?? "") + " 起")
                            Text(g.ratios.map { name($0.partner_id,s) + " " + $0.percent + "%" }.joined(separator: "、"))
                                .font(.caption)
                            Text("资金中心：" + name(g.center_partner_id,s)).font(.caption)
                        }
                    }
                }
                if s.write_enabled && pending == nil && !storeBlocked {
                    Section(s.digest == nil ? "首次启用测试版本" : "追加新规则版本") {
                        Text("生效日必须晚于 " + (s.boundary ?? "待核对"))
                        TextField("生效日期 YYYY-MM-DD", text: $effective).keyboardType(.numbersAndPunctuation)
                        ForEach(s.people.filter(\.enabled)) { p in
                            HStack {
                                Text(name(p))
                                Spacer()
                                TXFastNumericField(text: Binding(get: { percentages[p.partner_id] ?? "" }, set: { percentages[p.partner_id] = $0 }),
                                    label: "利润比例").frame(width: 92, height: 34)
                                Text("%")
                                Button { if s.digest != nil { center = p.partner_id } } label: {
                                    Image(systemName: center == p.partner_id ? "checkmark.circle.fill" : "circle")
                                }.buttonStyle(.borderless).disabled(s.digest == nil)
                            }
                        }
                        Text("比例合计：" + (total.map { NSDecimalNumber(decimal: $0).stringValue + "%" } ?? "待核对"))
                        Button("保存测试规则版本") { confirm = true }.disabled(!canSave)
                    }
                }
            }
        }
        .navigationTitle("日期利润规则（测试）")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: scope) { await load() }
        .confirmationDialog("确认专用测试账本规则变更？", isPresented: $confirm, titleVisibility: .visible) {
            Button("确认保存") { Task { await save() } }
            Button("取消", role: .cancel) {}
        } message: {
            Text("历史比例保留；资金中心切换须由服务端核对零余额。启用后旧业务写入会被锁定，不适合日常使用。")
        }
    }
}
