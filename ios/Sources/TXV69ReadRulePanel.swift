import SwiftUI

// The rule effective on this date is not a saved historical profit allocation.
// Show them separately, without inventing allocation amounts or using a cached
// rule as authorization to create a settlement.
struct TXV69ReadRulePanel: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    let showSavedShares: Bool

    private func name(_ person: TXDatedRulesV69.Person) -> String {
        model.snapshot.records["partner|" + person.sync_id]?.payload["name"]?.text ?? person.partner_id
    }

    private var saved: [SyncEvent] {
        model.snapshot.records.values.filter {
            $0.tableName == "profit_distribution" && $0.payload["date"]?.text == date
        }.sorted { $0.syncId < $1.syncId }
    }
    private var savedValid: Bool {
        let ids = saved.compactMap { AndroidNumericIdentity.exact($0.payload["partner_id"]) }
        return ids.count == saved.count && Set(ids).count == ids.count && saved.allSatisfy {
            !($0.payload["partner_name"]?.text ?? "").isEmpty &&
                TXFundDataAdapter.number($0.payload["allocated_profit"]) != nil &&
                TXFundDataAdapter.number($0.payload["ratio"]) != nil
        }
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack {
                Text("营业日利润规则").font(.subheadline.bold())
                Spacer()
                Button("核对") { Task { await model.refreshV69ReadRules() } }.font(.caption)
                    .disabled(model.isUsingCachedAuthorization || model.sessionVerificationPending)
            }
            if let entry = model.v69ReadableEntry, let group = entry.source.group(on: date) {
                Text(date + " · " + (group.effective_from.map { $0 + " 起" } ?? "原历史基线"))
                    .font(.caption2).foregroundColor(.secondary)
                ForEach(group.ratios, id: \.partner_id) { ratio in
                    HStack {
                        Text(entry.source.people.first(where: { $0.partner_id == ratio.partner_id }).map(name) ?? ratio.partner_id)
                        if ratio.partner_id == group.center_partner_id {
                            Text("资金中心").font(.caption2).foregroundColor(.secondary)
                        }
                        Spacer()
                        Text(ratio.percent + "%").monospacedDigit()
                    }.font(.caption)
                }
                Text(model.v69ReadVerified ? "上次在线读取规则" : "本机缓存规则 · 可能已变化，仅供查看")
                    .font(.caption2).foregroundColor(model.v69ReadVerified ? .secondary : .orange)
                Text(entry.fetchedAt.formatted(date: .abbreviated, time: .shortened))
                    .font(.caption2).foregroundColor(.secondary)
            } else {
                Text("日期规则尚未核对，不使用当前旧比例替代。")
                    .font(.caption).foregroundColor(.orange)
            }
            if let error = model.v69ReadError {
                Text(error).font(.caption2).foregroundColor(.orange)
            }
            if showSavedShares && !saved.isEmpty {
                Divider()
                Text("当日已保存利润分配").font(.caption.bold())
                if savedValid {
                    ForEach(saved, id: \.syncId) { row in
                        HStack {
                            Text(row.payload["partner_name"]?.text ?? "")
                            Spacer()
                            if let ratio = TXFundDataAdapter.number(row.payload["ratio"]) {
                                Text((ratio * 100).formatted(.number.precision(.fractionLength(0...3))) + "%")
                                    .foregroundColor(.secondary)
                            }
                            if let amount = TXFundDataAdapter.number(row.payload["allocated_profit"]) {
                                Text(amount.formatted(.number.precision(.fractionLength(0...2)))).monospacedDigit()
                            }
                        }.font(.caption)
                    }
                } else {
                    Text("已保存份额重复或缺少字段，保留原记录待核对。")
                        .font(.caption2).foregroundColor(.orange)
                }
            }
        }.padding(9).background(Color.secondary.opacity(0.06), in: RoundedRectangle(cornerRadius: 9))
    }
}
