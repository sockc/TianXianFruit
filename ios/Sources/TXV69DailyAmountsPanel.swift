import SwiftUI

struct TXV69DailyAmountsPanel: View {
    let date: String
    let center: String
    let amounts: TXV69DailyAmounts
    let mayShare: Bool
    @State private var sharePayload: TXDailyPreviewShare?
    @State private var shareError = ""

    private func line(_ label: String, _ amount: String) -> some View {
        HStack {
            Text(label).foregroundColor(.secondary)
            Spacer()
            Text(amount).monospacedDigit()
        }.font(.caption)
    }

    var body: some View {
        Section(header: Text("营业与利润")) {
            line("营业额", amounts.revenue)
            line("采购金额", amounts.purchase)
            line("费用", amounts.expense)
            line("库存估值差", amounts.inventory_delta)
            line("当日利润", amounts.profit)
        }
        Section(header: Text("合伙人资金轧差")) {
            ForEach(amounts.rows) { row in
                VStack(alignment: .leading, spacing: 5) {
                    HStack {
                        Text(row.partner_name).font(.subheadline.bold())
                        if row.partner_id == center { Text("资金中心").font(.caption2).foregroundColor(.secondary) }
                        Spacer()
                        Text(row.balance).font(.subheadline.bold()).monospacedDigit()
                            .foregroundColor(row.balance.hasPrefix("-") ? .red : TXTheme.primary)
                    }
                    line("收款", row.revenue_received)
                    line("采购垫付", row.purchase_paid)
                    line("费用垫付", row.expense_paid)
                    line("利润份额", row.profit_share)
                    line("应留存", row.should_keep)
                }
            }
        }
        Section(header: Text("最少转账方案 · \(amounts.transfers.count) 笔")) {
            if amounts.transfers.isEmpty { Text("无转账需求").font(.caption) }
            ForEach(Array(amounts.transfers.enumerated()), id: \.offset) { _, transfer in
                HStack {
                    Text(amounts.name(transfer.from_partner_id) + " → " + amounts.name(transfer.to_partner_id))
                        .font(.subheadline)
                    Spacer()
                    Text(transfer.amount).font(.subheadline.bold()).monospacedDigit()
                }
            }
            Text("仅为本次在线核对的预览，不代表已转账。")
                .font(.caption2).foregroundColor(.secondary)
            HStack {
                Button("分享图片") {
                    guard mayShare else { return }
                    let text = amounts.shareText(date: date, center: center)
                    if let image = TXDailyPreviewShare.render(text) {
                        shareError = ""; sharePayload = .init(items: [image])
                    } else { shareError = "内容过长，请分享文本。" }
                }.buttonStyle(.bordered)
                Button("分享文本") {
                    guard mayShare else { return }
                    shareError = ""
                    sharePayload = .init(items: [amounts.shareText(date: date, center: center)])
                }.buttonStyle(.bordered)
            }.disabled(!mayShare)
            if !shareError.isEmpty { Text(shareError).font(.caption2).foregroundColor(.orange) }
        }
        .sheet(item: $sharePayload) { payload in
            TXDailyPreviewActivity(items: payload.items)
        }
    }
}
