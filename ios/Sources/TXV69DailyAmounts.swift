import Foundation

/// Exact server-calculated display amounts, not an independent local allocator.
/// Keep cents as strings through sharing and confirmation; use Decimal only
/// for validating the server's transfer graph and row identities.
struct TXV69DailyAmounts: Codable, Equatable {
    struct Row: Codable, Equatable, Identifiable {
        let partner_id: String
        let partner_name: String
        let purchase_paid: String
        let expense_paid: String
        let revenue_received: String
        let profit_share: String
        let should_keep: String
        let balance: String
        var id: String { partner_id }
    }
    struct Transfer: Codable, Equatable {
        let from_partner_id: String
        let to_partner_id: String
        let amount: String
    }
    let revenue: String
    let purchase: String
    let expense: String
    let profit: String
    let inventory_delta: String
    let rows: [Row]
    let transfers: [Transfer]

    private static func money(_ raw: String) -> Decimal? {
        guard raw.range(of: #"^-?(0|[1-9][0-9]{0,15})\.[0-9]{2}$"#, options: .regularExpression) != nil,
              let amount = Decimal(string: raw, locale: Locale(identifier: "en_US_POSIX")) else { return nil }
        return amount
    }
    func valid(center: String) -> Bool {
        guard TXDatedRulesV69.id(center) != nil, (1...200).contains(rows.count),
              transfers.count < rows.count, let rev = Self.money(revenue), rev > 0,
              let cost = Self.money(purchase), cost >= 0,
              let exp = Self.money(expense), exp >= 0,
              Self.money(profit) != nil, Self.money(inventory_delta) != nil else { return false }
        var balances: [String: Decimal] = [:]
        for row in rows {
            guard TXDatedRulesV69.id(row.partner_id) != nil, !row.partner_name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty,
                  balances[row.partner_id] == nil, let b = Self.money(row.balance),
                  let buy = Self.money(row.purchase_paid), buy >= 0,
                  let fee = Self.money(row.expense_paid), fee >= 0,
                  let receipt = Self.money(row.revenue_received), receipt >= 0,
                  Self.money(row.profit_share) != nil, Self.money(row.should_keep) != nil else { return false }
            balances[row.partner_id] = b
        }
        guard balances[center] != nil else { return false }
        // Every non-center nonzero cent balance must have exactly the
        // direction and amount that the original server generator will save.
        var seen = Set<String>()
        for transfer in transfers {
            let from = transfer.from_partner_id, to = transfer.to_partner_id
            guard from != to, (from == center) != (to == center),
                  let amount = Self.money(transfer.amount), amount > 0 else { return false }
            let other = from == center ? to : from
            guard let balance = balances[other], seen.insert(other).inserted,
                  (from == center ? balance == amount : balance == -amount) else { return false }
        }
        return Set(balances.compactMap { key, value in key != center && value != 0 ? key : nil }) == seen
    }

    func matchesPeople(_ people: [TXDatedRulesV69.Person], snapshot: ReadOnlySnapshot) -> Bool {
        guard TXDatedRulesV69.validPeople(people) else { return false }
        return rows.allSatisfy { row in
            guard let person = people.first(where: { $0.partner_id == row.partner_id }),
                  let original = snapshot.records["partner|" + person.sync_id],
                  let id = AndroidNumericIdentity.exact(original.payload["id"]) else { return false }
            return String(id) == row.partner_id && original.payload["name"]?.text == row.partner_name
        }
    }

    func name(_ id: String) -> String { rows.first(where: { $0.partner_id == id })?.partner_name ?? id }

    func shareText(date: String, center: String) -> String {
        var lines = ["天鲜账本 · 当日结算预览", date, "资金中心：" + name(center),
            "营业额 " + revenue + "  采购 " + purchase + "  费用 " + expense,
            "利润 " + profit + "  库存估值差 " + inventory_delta,
            "", "利润分配 / 资金轧差"]
        for row in rows {
            lines.append(row.partner_name + "  利润 " + row.profit_share + "  差额 " + row.balance)
        }
        lines.append("")
        lines.append("最少转账方案")
        if transfers.isEmpty { lines.append("无转账需求") }
        for transfer in transfers {
            lines.append(name(transfer.from_partner_id) + " → " + name(transfer.to_partner_id) + "  " + transfer.amount)
        }
        lines.append("仅为在线核对时的预览，不代表已登记转账或已结清。")
        return lines.joined(separator: "\n")
    }
}
