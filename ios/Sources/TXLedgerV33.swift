import Foundation
import SwiftUI

struct TXLedgerV33Capabilities: Decodable {
    let version: Int
    let scope: String
    let atomic: Bool
    let idempotency: Bool
    let operation_lookup: Bool
    let inventory: Bool
    let basic: Bool?
    let basic_create: Bool?
    let basic_partner: Bool?
    var basic_delete: Bool? = nil
    var profit_rules: Bool? = nil
    var formal_profit_rules_v56: Bool? = nil
    var partner_create: Bool? = nil
    var rule_set: Bool? = nil
    var formal_rule_set_v63: Bool? = nil
    var formal_rule_center_confirm_v68: Bool? = nil
    var formal_partner_exit_v63: Bool? = nil
    var purchase_finance_v64_features: [String]? = nil
    func allowsPurchaseFinanceV64(_ feature: String, book: CloudBook?) -> Bool {
        version == 1 && scope == "formal" && book?.role == "OWNER" &&
        TXFormalLedgerAccess.scopeMatches(scope, book: book) && atomic && idempotency && operation_lookup &&
        TXPurchaseFinanceV64Proof.features.contains(feature) &&
        purchase_finance_v64_features?.contains(feature) == true && allows(feature, book: book)
    }
    var purchase_history: Bool? = nil
    var formal_operations_v62: Bool? = nil
    var formal_purchase_pending_v63: Bool? = nil
    var formal_purchase_pending_delete_v63: Bool? = nil
    var formal_master_creation_reason_v63: String? = nil
    var formal_purchase_history_v62: Bool? = nil
    var formal_purchase_delete_v62: Bool? = nil
    var formal_purchase_plan_edit_v62: Bool? = nil
    var formal_purchase_plan_delete_v62: Bool? = nil
    var formal_basic_v62: Bool? = nil
    var formal_basic_create_v62: Bool? = nil
    var formal_partner_create_v62: Bool? = nil
    var formal_basic_partner_v62: Bool? = nil
    var formal_basic_delete_v62: Bool? = nil
    var formal_basic_delete_unused_v62: Bool? = nil
    var formal_store_status_v62: Bool? = nil
    var formal_profit_rules_v62: Bool? = nil
    var formal_profit_rules_history_v62: Bool? = nil
    var business_history: Bool? = nil
    var business_restore: Bool? = nil
    var purchase_plan_delete: Bool? = nil
    var purchase_plan_edit: Bool? = nil
    var purchase_items: Bool? = nil
    var purchase_inventory_items: Bool? = nil
    var formal_purchase_items_v62: Bool? = nil
    var business_metadata: Bool? = nil
    var business_counts_v57: Bool? = nil
    var business_details_v58: Bool? = nil
    var business_unified_v59: Bool? = nil
    var business_unified_v60_scoped: Bool? = nil
    var business_linked_edit_v61: Bool? = nil
    var business_linked_delete: Bool? = nil
    var business_linked_reentry: Bool? = nil
    var formal_business_linked_delete_v62: Bool? = nil
    var formal_business_linked_reentry_v62: Bool? = nil
    let inventory_autosave: Bool?
    let daily_generate: Bool
    let profit_save: Bool?
    let authoritative_balance: Bool?
    let cutoff: Bool?
    private func formalBusinessRoleAllowed(_ book: CloudBook?) -> Bool {
        book?.role == "OWNER" || (book?.role == "EDITOR" && formal_operations_v62 == true)
    }
    func allows(_ feature: String, book: CloudBook? = nil) -> Bool {
        if feature == "partner_exit_v63" {
            return scope == "formal" && book?.role == "OWNER" &&
                formal_partner_exit_v63 == true && allows("rule_set", book: book)
        }
        if feature == "purchase_pending_delete_v63" {
            return allows("purchase_pending_v63", book: book) && formal_purchase_pending_delete_v63 == true
        }
        if feature == "purchase_pending_v63" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && formal_purchase_pending_v63 == true &&
                (book?.role == "OWNER" || book?.role == "EDITOR")
        }
        if feature == "basic_delete_unused_v62" || feature == "store_status_v62" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) && atomic && idempotency && operation_lookup &&
                (feature == "basic_delete_unused_v62" ? (book?.role == "OWNER" && formal_basic_delete_unused_v62 == true) :
                    ((book?.role == "OWNER" || book?.role == "EDITOR") && formal_basic_v62 == true && basic == true && formal_store_status_v62 == true))
        }
        if ["basic_create", "partner_create"].contains(feature), scope == "formal" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup &&
                (feature == "basic_create"
                 ? ((book?.role == "OWNER" || book?.role == "EDITOR") && formal_basic_create_v62 == true)
                 : (book?.role == "OWNER" && formal_partner_create_v62 == true))
        }
        if ["basic_partner", "basic_delete"].contains(feature), scope == "formal" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && book?.role == "OWNER" &&
                (feature == "basic_partner" ? formal_basic_partner_v62 == true : formal_basic_delete_v62 == true)
        }
        if feature == "basic", scope == "formal", formal_basic_v62 == true {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup &&
                (book?.role == "OWNER" || book?.role == "EDITOR") && basic == true
        }
        if ["purchase_plan_edit", "purchase_plan_delete"].contains(feature), scope == "formal" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup &&
                (book?.role == "OWNER" || book?.role == "EDITOR") &&
                (feature == "purchase_plan_edit"
                 ? (formal_purchase_plan_edit_v62 == true && purchase_plan_edit == true)
                 : (formal_purchase_plan_delete_v62 == true && purchase_plan_delete == true))
        }
        if ["purchase_history", "purchase_history_delete"].contains(feature), scope == "formal" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup &&
                (book?.role == "OWNER" || book?.role == "EDITOR") &&
                formal_purchase_history_v62 == true && purchase_history == true &&
                (feature != "purchase_history_delete" || formal_purchase_delete_v62 == true)
        }
        if feature == "purchase_history_delete" { return allows("purchase_history", book: book) }
        if feature == "business_linked_edit_v61" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && formalBusinessRoleAllowed(book) && business_linked_edit_v61 == true
        }
        if feature == "business_unified_v59" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && formalBusinessRoleAllowed(book) && business_unified_v59 == true
        }
        if feature == "business_details_v58" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && formalBusinessRoleAllowed(book) && business_details_v58 == true
        }
        if feature == "business_counts_v57" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && formalBusinessRoleAllowed(book) && business_counts_v57 == true
        }
        if feature == "profit_rules_history_v62" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && book?.role == "OWNER" && formal_profit_rules_history_v62 == true
        }
        if feature == "profit_rules", scope == "formal" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && book?.role == "OWNER" &&
                (formal_profit_rules_v56 == true || formal_profit_rules_v62 == true || formal_profit_rules_history_v62 == true)
        }
        if feature == "business_metadata" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                business_metadata == true
        }
        if feature == "purchase_items_v62" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && (book?.role == "OWNER" || book?.role == "EDITOR") &&
                formal_purchase_items_v62 == true
        }
        if feature == "purchase_inventory_items" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                purchase_inventory_items == true
        }
        if feature == "purchase_items" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                purchase_items == true
        }
        if feature == "purchase_plan_edit" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                purchase_plan_edit == true
        }
        if ["business_linked_delete_v62", "business_linked_reentry_v62"].contains(feature) {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && book?.role == "OWNER" &&
                (feature == "business_linked_delete_v62" ? formal_business_linked_delete_v62 == true : formal_business_linked_reentry_v62 == true)
        }
        if feature == "business_linked_reentry" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                business_linked_reentry == true
        }
        if feature == "business_linked_delete" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                business_linked_delete == true
        }
        if feature == "purchase_plan_delete" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                purchase_plan_delete == true
        }
        if feature == "business_restore" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                business_restore == true
        }
        if feature == "business_history" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                business_history == true
        }
        if feature == "purchase_history" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                purchase_history == true
        }
        // The confirmation capability admits only an exact, unchanged
        // group via the original rule_set wire contract. It must not expose
        // the full editor while historical safeguards block normal writes.
        if feature == "rule_center_confirm_v68" {
            return version == 1 && scope == "formal" && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && book?.role == "OWNER" &&
                formal_rule_center_confirm_v68 == true
        }
        if feature == "rule_set_full" {
            if scope == "formal" {
                return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                    atomic && idempotency && operation_lookup && book?.role == "OWNER" && formal_rule_set_v63 == true
            }
            return allows("rule_set", book: book)
        }
        if feature == "rule_set", scope == "formal" {
            return allows("rule_set_full", book: book) || allows("rule_center_confirm_v68", book: book)
        }
        if feature == "partner_create" || feature == "rule_set" {
            return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) &&
                atomic && idempotency && operation_lookup && scope == "iOS_TEST_" &&
                book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER" &&
                (feature == "partner_create" ? partner_create == true : rule_set == true)
        }
        return version == 1 && TXFormalLedgerAccess.scopeMatches(scope, book: book) && atomic && idempotency && operation_lookup &&
        (["basic_delete": basic_delete == true && scope == "iOS_TEST_" && book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER", "profit_rules": profit_rules == true && scope == "iOS_TEST_" && book?.name.hasPrefix("iOS_TEST_") == true && book?.role.uppercased() == "OWNER", "basic_partner": basic_partner == true && scope == "iOS_TEST_" && book?.name.hasPrefix("iOS_TEST_") == true, "basic_create": basic_create == true && scope == "iOS_TEST_" && book?.name.hasPrefix("iOS_TEST_") == true, "basic": basic == true, "inventory": inventory, "inventory_auto": inventory && inventory_autosave == true, "daily": daily_generate, "profit": profit_save == true, "balance": authoritative_balance == true, "cutoff": cutoff == true, "undo": cutoff == true][feature] == true)
    }
}

struct TXLedgerV33Line: Codable {
    let kind: String
    let fruit_sync_id: String
    let fruit_row_version: Int64
    let unit: String
    let expected_sync_id: String?
    let expected_row_version: Int64
    let amount: String
    let loss: String?
}

struct TXLedgerV33Allocation: Codable {
    let partner_sync_id: String
    let percent: String
}

struct TXManagementDelete: Codable, Equatable {
    let table: String
    let sync_id: String
    let expected_row_version: Int64
    var valid: Bool {
        ["fruit", "store", "partner"].contains(table) && !sync_id.isEmpty && expected_row_version > 0 && expected_row_version < Int64.max
    }
}
struct TXManagementRule: Codable, Equatable, Identifiable {
    let sync_id: String
    let expected_row_version: Int64
    var percent: String
    var center: Bool
    var id: String { sync_id }
    var value: Decimal? {
        guard percent.range(of: #"^[0-9]{1,3}(\.[0-9]{1,3})?$"#, options: .regularExpression) != nil,
              let amount = Decimal(string: percent, locale: Locale(identifier: "en_US_POSIX")),
              amount >= 0, amount <= 100 else { return nil }
        return amount
    }
    static func valid(_ rules: [Self]) -> Bool {
        let values = rules.compactMap(\.value)
        return !rules.isEmpty && rules.count <= 100 && values.count == rules.count &&
            rules.allSatisfy { !$0.sync_id.isEmpty && $0.expected_row_version > 0 && $0.expected_row_version < Int64.max } &&
            Set(rules.map(\.sync_id)).count == rules.count && values.reduce(Decimal.zero,+) == 100 &&
            rules.filter(\.center).count == 1
    }
}

struct TXManagementPartnerCreate: Codable, Equatable {
    let sync_id: String
    let name: String
    var valid: Bool {
        UUID(uuidString: sync_id)?.uuidString.lowercased() == sync_id &&
            !name.isEmpty && name.count <= 80 && name == name.trimmingCharacters(in: .whitespacesAndNewlines)
    }
}

struct TXManagementRuleChange: Codable, Equatable, Identifiable {
    let sync_id: String
    let expected_row_version: Int64
    let partner_sync_id: String
    var percent: String
    var center: Bool
    var remove: Bool
    var id: String { sync_id }
    var value: Decimal? {
        TXManagementRule(sync_id: sync_id, expected_row_version: expected_row_version,
                         percent: percent, center: center).value
    }
    static func valid(_ rows: [Self]) -> Bool {
        guard !rows.isEmpty, rows.count <= 200, Set(rows.map(\.id)).count == rows.count,
              rows.allSatisfy({ !$0.id.isEmpty && !$0.partner_sync_id.isEmpty &&
                  $0.expected_row_version >= 0 && $0.expected_row_version < Int64.max &&
                  ($0.expected_row_version > 0 || (!$0.remove && UUID(uuidString: $0.id)?.uuidString.lowercased() == $0.id)) &&
                  $0.value != nil }) else { return false }
        let kept = rows.filter { !$0.remove }
        return !kept.isEmpty && Set(kept.map(\.partner_sync_id)).count == kept.count &&
            kept.compactMap(\.value).reduce(Decimal.zero,+) == 100 && kept.filter(\.center).count == 1
    }
}

struct TXPurchaseHistoryLine: Codable, Equatable, Identifiable {
    let sync_id: String
    let expected_row_version: Int64
    var quantity: String
    var unit_price: String
    var unit_weight_jin: String
    var unit: String
    var id: String { sync_id }
    static func decimal(_ text: String, places: Int) -> Decimal? {
        guard text.range(of: "^[0-9]{1,7}([.][0-9]{1," + String(places) + "})?$", options: .regularExpression) != nil,
              let value = Decimal(string: text, locale: Locale(identifier: "en_US_POSIX")),
              value >= 0, value <= 1000000 else { return nil }
        return value
    }
    var subtotal: Decimal? {
        guard let q = Self.decimal(quantity, places: 3), q > 0,
              let p = Self.decimal(unit_price, places: 2),
              Self.decimal(unit_weight_jin, places: 3) != nil else { return nil }
        var raw = q*p, rounded = Decimal.zero
        NSDecimalRound(&rounded, &raw, 2, .plain)
        return rounded
    }
    var valid: Bool {
        !sync_id.isEmpty && expected_row_version > 0 && expected_row_version < Int64.max &&
        !unit.isEmpty && unit.count <= 20 && unit == unit.trimmingCharacters(in: .whitespacesAndNewlines) && subtotal != nil
    }
}
struct TXPurchaseHistoryTarget: Codable, Equatable {
    let order_sync_id: String
    let expected_row_version: Int64
    let activity_sync_id: String
    let activity_row_version: Int64
    var action: String
    var buyer_sync_id: String
    var remark: String
    var lines: [TXPurchaseHistoryLine]
    var total: Decimal { lines.compactMap(\.subtotal).reduce(Decimal.zero,+) }
    var valid: Bool {
        ["edit","delete"].contains(action) && !order_sync_id.isEmpty && !activity_sync_id.isEmpty &&
        expected_row_version > 0 && expected_row_version < Int64.max &&
        activity_row_version > 0 && activity_row_version < Int64.max &&
        !buyer_sync_id.isEmpty && remark.count <= 1000 && !lines.isEmpty && lines.count <= 30 &&
        Set(lines.map(\.id)).count == lines.count && lines.allSatisfy(\.valid) && total <= 1000000
    }
}

struct TXBusinessHistoryCollector: Codable, Equatable, Identifiable {
    let partner_sync_id: String
    var wechat: String
    var alipay: String
    var cash: String
    var id: String { partner_sync_id }
    var amounts: [Decimal]? {
        let values = [wechat, alipay, cash].compactMap { TXPurchaseHistoryLine.decimal($0, places: 2) }
        return values.count == 3 && values.reduce(Decimal.zero,+) > 0 ? values : nil
    }
}
struct TXBusinessHistoryTarget: Codable, Equatable {
    let record_sync_id: String
    let expected_row_version: Int64
    var action: String
    var collectors: [TXBusinessHistoryCollector]
    var expense: String
    var opening: String
    var closing: String
    var start: String
    var end: String
    var totals: [Decimal] {
        collectors.compactMap(\.amounts).reduce([Decimal.zero,0,0]) { a,b in zip(a,b).map { $0.0 + $0.1 } }
    }
    var revenue: Decimal { totals.reduce(Decimal.zero,+) }
    var profit: Decimal? {
        guard let e = TXPurchaseHistoryLine.decimal(expense, places: 2),
              let o = TXPurchaseHistoryLine.decimal(opening, places: 2),
              let c = TXPurchaseHistoryLine.decimal(closing, places: 2) else { return nil }
        return revenue+c-o-e
    }
    var valid: Bool {
        ["edit","delete"].contains(action) && !record_sync_id.isEmpty &&
        expected_row_version > 0 && expected_row_version < Int64.max &&
        !collectors.isEmpty && collectors.count <= 12 && Set(collectors.map(\.id)).count == collectors.count &&
        collectors.allSatisfy { !$0.id.isEmpty && $0.amounts != nil } &&
        revenue <= 1000000 && profit.map { abs($0) <= 1000000 } == true &&
        (try? BusinessCollectorDraftPolicy.validateTimes(["actual_start_time":start,"actual_end_time":end])) != nil
    }
}

struct TXBusinessRestoreTarget: Codable, Equatable {
    let record_sync_id: String
    let expected_row_version: Int64
    let deletion_operation_id: String
    var valid: Bool {
        !record_sync_id.isEmpty && record_sync_id.count <= 80 &&
        expected_row_version > 0 && expected_row_version < Int64.max &&
        UUID(uuidString: deletion_operation_id) != nil
    }
}
struct TXBusinessRestoreCandidate: Decodable, Identifiable {
    let record_sync_id: String
    let expected_row_version: Int64
    let deletion_operation_id: String
    let store_name: String
    let revenue: String
    let profit: String
    var id: String { record_sync_id }
    var target: TXBusinessRestoreTarget {
        .init(record_sync_id: record_sync_id, expected_row_version: expected_row_version,
              deletion_operation_id: deletion_operation_id)
    }
}

struct TXPurchasePlanDeleteTarget: Codable, Equatable {
    struct Version: Codable, Equatable, Identifiable {
        let table_name: String
        let sync_id: String
        let row_version: Int64
        var id: String { table_name + "|" + sync_id }
        var deleting: Bool { ["purchase_order","purchase_item","purchase_activity"].contains(table_name) }
        var valid: Bool {
            ["purchase_order","purchase_item","purchase_activity","purchase_plan","purchase_plan_item","purchase_collaboration"].contains(table_name) &&
                !sync_id.isEmpty && sync_id.count <= 80 && row_version > 0 && row_version < Int64.max
        }
    }
    let order_sync_id: String
    let versions: [Version]
    var valid: Bool {
        let orders = versions.filter { $0.table_name == "purchase_order" }
        let items = versions.filter { $0.table_name == "purchase_item" }.count
        return !order_sync_id.isEmpty && order_sync_id.count <= 80 &&
            versions.count >= 6 && versions.count <= 200 && versions.allSatisfy(\.valid) &&
            Set(versions.map(\.id)).count == versions.count &&
            orders.count == 1 && orders.first?.sync_id == order_sync_id &&
            versions.filter { $0.table_name == "purchase_activity" }.count == 1 &&
            items > 0 && items <= 30 &&
            versions.filter { $0.table_name == "purchase_plan_item" }.count == items &&
            versions.filter { $0.table_name == "purchase_collaboration" }.count == items &&
            versions.contains { $0.table_name == "purchase_plan" }
    }
    func matches(_ snapshot: ReadOnlySnapshot) -> Bool {
        valid && versions.allSatisfy { snapshot.records[$0.id]?.rowVersion == $0.row_version }
    }
}

struct TXBusinessLinkedDeleteTarget: Codable, Equatable {
    struct Source: Codable, Equatable, Identifiable {
        let partner_sync_id: String
        let natural_revision: Int64
        let previous_revision: Int64
        let following_revision: Int64
        var id: String { partner_sync_id }
        var valid: Bool {
            UUID(uuidString: id)?.uuidString.lowercased() == id &&
                natural_revision > 0 && natural_revision < Int64(Int32.max) &&
                previous_revision >= 0 && previous_revision < Int64(Int32.max) &&
                following_revision >= 0 && following_revision < Int64(Int32.max)
        }
    }
    let record_sync_id: String
    let expected_row_version: Int64
    let store_sync_id: String
    let expected_customer_cursor: Int64
    let sources: [Source]
    var valid: Bool {
        !record_sync_id.isEmpty && record_sync_id.count <= 80 &&
        expected_row_version > 0 && expected_row_version < Int64.max &&
        UUID(uuidString: store_sync_id)?.uuidString.lowercased() == store_sync_id &&
        expected_customer_cursor >= 0 && (1...12).contains(sources.count) &&
        sources.allSatisfy(\.valid) && Set(sources.map(\.id)).count == sources.count
    }
    func matches(ledger: ReadOnlySnapshot, customer: CustomerReadSnapshot, cursor: Int64, date: String) -> Bool {
        guard valid, cursor == expected_customer_cursor,
              let row = ledger.records["store_daily_record|" + record_sync_id],
              row.rowVersion == expected_row_version, row.payload["date"]?.text == date,
              row.payload["store_sync_id"]?.text == store_sync_id else { return false }
        return sourceMatches(customer, date: date, cleared: false)
    }
    func sourceMatches(_ customer: CustomerReadSnapshot, date: String, cleared: Bool) -> Bool {
        guard valid, let day = BusinessDates.parse(date),
              BusinessDates.key(day) == date,
              let following = BusinessDates.calendar.date(byAdding: .day, value: 1, to: day) else { return false }
        let next = BusinessDates.key(following)
        func morningMatches(_ date: String, _ partner: String, _ revision: Int64) -> Bool {
            let row = customer.events["OVERNIGHT|" + date + "|" + partner]
            if revision == 0 { return row == nil }
            return row?.revision == revision && row?.isDeleted == false &&
                row?.payload["date"]?.text == date && row?.payload["partner_sync_id"]?.text == partner
        }
        return sources.allSatisfy { source in
            guard let row = customer.events["NATURAL|" + date + "|" + source.id],
                  row.revision == source.natural_revision + (cleared ? 1 : 0), !row.isDeleted,
                  row.payload["date"]?.text == date, row.payload["partner_sync_id"]?.text == source.id,
                  row.payload["store_sync_id"]?.text == store_sync_id,
                  morningMatches(date,source.id,source.previous_revision),
                  morningMatches(next,source.id,source.following_revision) else { return false }
            if !cleared { return true }
            return ["wechat","alipay","cash"].allSatisfy { channel in
                TXFundDataAdapter.number(row.payload[channel]) == 0 &&
                row.payload["saved_" + channel] == .null &&
                row.payload["deduct_" + channel] == .bool(true)
            }
        }
    }
}

struct TXBusinessCountsV57Target: Codable {
    let record_sync_id: String
    let expected_row_version: Int64
    let new_customer: Int64
    let old_customer: Int64
    var valid: Bool {
        !record_sync_id.isEmpty && expected_row_version > 0 && expected_row_version < Int64.max &&
        TXBusinessManualCountPolicy.total(new_customer, old_customer) != nil
    }
}

struct TXBusinessDetailsV58Target: Codable {
    let record_sync_id: String
    let expected_row_version: Int64
    let start: String
    let end: String
    let expense: String
    let payer_sync_id: String
    let payer_row_version: Int64
    var valid: Bool {
        guard !record_sync_id.isEmpty, expected_row_version > 0, expected_row_version < Int64.max,
              BusinessCollectorDraftPolicy.validClock(start), BusinessCollectorDraftPolicy.validClock(end),
              start != end, let e = TXPurchaseHistoryLine.decimal(expense, places: 2),
              e >= 0, e <= 1000000 else { return false }
        return payer_sync_id.isEmpty ? payer_row_version == 0 && e == 0 :
            payer_row_version > 0 && payer_row_version < Int64.max
    }
    func readback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard let row = snapshot.records["store_daily_record|" + record_sync_id],
              row.payload["date"]?.text == date, row.rowVersion == expected_row_version + 1,
              row.payload["actual_start_time"]?.text == start, row.payload["actual_end_time"]?.text == end,
              let e = TXPurchaseHistoryLine.decimal(expense, places: 2),
              let actual = TXFundDataAdapter.number(row.payload["expense"]),
              let revenue = TXFundDataAdapter.number(row.payload["revenue"]),
              let opening = TXFundDataAdapter.number(row.payload["opening_stock_value"]),
              let closing = TXFundDataAdapter.number(row.payload["stock_left_value"]),
              let profit = TXFundDataAdapter.number(row.payload["profit"]),
              abs(actual - NSDecimalNumber(decimal: e).doubleValue) < 0.000001,
              abs(profit - (revenue + closing - opening - actual)) < 0.000001
        else { return false }
        if payer_sync_id.isEmpty {
            return TXBusinessManualCountPolicy.count(row.payload["expense_payer_id"]) == 0 &&
                row.payload["expense_payer_name"]?.text == "未指定"
        }
        guard let payer = snapshot.records["partner|" + payer_sync_id],
              payer.rowVersion == payer_row_version,
              AndroidNumericIdentity.same(row.payload["expense_payer_id"], payer.payload["id"]),
              let name = payer.payload["name"]?.text else { return false }
        return row.payload["expense_payer_name"]?.text == name
    }
}

struct TXBusinessUnifiedEligibilityV60: Decodable {
    let record_sync_id: String
    let row_version: Int64
    let receipt_editable: Bool
}

struct TXBusinessUnifiedV59Target: Codable {
    let record_sync_id: String
    let expected_row_version: Int64
    let start: String
    let end: String
    let expense: String
    let payer_sync_id: String
    let payer_row_version: Int64
    let collectors: [TXBusinessHistoryCollector]
    let new_customer: Int64
    let old_customer: Int64

    private var details: TXBusinessDetailsV58Target {
        .init(record_sync_id: record_sync_id, expected_row_version: expected_row_version,
              start: start, end: end, expense: expense, payer_sync_id: payer_sync_id,
              payer_row_version: payer_row_version)
    }
    var totals: [Decimal] {
        collectors.compactMap(\.amounts).reduce([Decimal.zero,0,0]) { a,b in zip(a,b).map { $0.0 + $0.1 } }
    }
    var valid: Bool {
        details.valid && TXBusinessManualCountPolicy.total(new_customer, old_customer) != nil &&
            !collectors.isEmpty && collectors.count <= 12 && Set(collectors.map(\.id)).count == collectors.count &&
            collectors.allSatisfy { !$0.id.isEmpty && $0.amounts != nil } && totals.reduce(Decimal.zero,+) <= 1000000
    }
    func readback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, details.readback(snapshot, date: date),
              let row = snapshot.records["store_daily_record|" + record_sync_id],
              TXBusinessManualCountPolicy.count(row.payload["new_customer"]) == new_customer,
              TXBusinessManualCountPolicy.count(row.payload["old_customer"]) == old_customer else { return false }
        func match(_ key: String, _ value: Decimal) -> Bool {
            guard let actual = TXFundDataAdapter.number(row.payload[key]) else { return false }
            return abs(actual - NSDecimalNumber(decimal: value).doubleValue) < 0.000001
        }
        guard match("revenue",totals.reduce(Decimal.zero,+)),
              zip(["wechat_income","alipay_income","cash_income"],totals).allSatisfy({match($0.0,$0.1)}) else { return false }
        let splits = TestBusinessSplitInput.from(row)
        guard splits.count == collectors.count else { return false }
        return collectors.allSatisfy { c in
            guard let person = snapshot.records["partner|" + c.id],
                  let pid = AndroidNumericIdentity.exact(person.payload["id"]),
                  let split = splits.first(where: { $0.partnerID == pid }),
                  split.partnerName == person.payload["name"]?.text,
                  let amounts = c.amounts else { return false }
            let actual = [split.wechat,split.alipay,split.cash].compactMap { TXPurchaseHistoryLine.decimal($0, places: 2) }
            return actual == amounts
        }
    }
}

struct TXBusinessLinkedEditV61Preview: Decodable {
    let source: TXBusinessLinkedDeleteTarget
    let natural: [TXBusinessV2Natural]
}

struct TXBusinessLinkedEditV61Target: Codable {
    let source: TXBusinessLinkedDeleteTarget
    let natural: [TXBusinessV2Natural]
    let collectors: [TXBusinessHistoryCollector]

    var valid: Bool {
        source.valid && natural.count == source.sources.count && collectors.count == natural.count &&
        Set(natural.map(\.partnerSyncID)) == Set(source.sources.map(\.id)) &&
        Set(collectors.map(\.id)) == Set(source.sources.map(\.id)) &&
        collectors.allSatisfy { $0.amounts != nil } &&
        natural.allSatisfy { n in
            guard let s = source.sources.first(where: { $0.id == n.partnerSyncID }),
                  n.previousRevision == s.previous_revision, n.followingRevision == s.following_revision,
                  [n.wechat,n.alipay,n.cash].allSatisfy({ (try? BusinessCollectorDraftPolicy.cents($0, label: "收款")) != nil }) else { return false }
            return n.following == nil || (try? n.following?.values()) != nil
        }
    }
    func ledgerReadback(_ snapshot: ReadOnlySnapshot, date: String) -> Bool {
        guard valid, let row = snapshot.records["store_daily_record|" + source.record_sync_id],
              row.rowVersion == source.expected_row_version + 1, row.payload["date"]?.text == date,
              row.payload["store_sync_id"]?.text == source.store_sync_id else { return false }
        let totals = collectors.compactMap(\.amounts).reduce([Decimal.zero,0,0]) { a,b in zip(a,b).map { $0.0 + $0.1 } }
        func match(_ key: String, _ wanted: Decimal) -> Bool {
            guard let actual = TXFundDataAdapter.number(row.payload[key]) else { return false }
            return abs(actual - NSDecimalNumber(decimal: wanted).doubleValue) < 0.000001
        }
        let revenue = totals.reduce(Decimal.zero,+)
        guard match("revenue",revenue), zip(["wechat_income","alipay_income","cash_income"],totals).allSatisfy({match($0.0,$0.1)}),
              let opening = TXFundDataAdapter.number(row.payload["opening_stock_value"]),
              let closing = TXFundDataAdapter.number(row.payload["stock_left_value"]),
              let expense = TXFundDataAdapter.number(row.payload["expense"]),
              let profit = TXFundDataAdapter.number(row.payload["profit"]),
              abs(profit - (NSDecimalNumber(decimal: revenue).doubleValue + closing - opening - expense)) < 0.000001 else { return false }
        let splits = TestBusinessSplitInput.from(row)
        return splits.count == collectors.count && collectors.allSatisfy { c in
            guard let person = snapshot.records["partner|" + c.id], let pid = AndroidNumericIdentity.exact(person.payload["id"]),
                  let split = splits.first(where: { $0.partnerID == pid }), split.partnerName == person.payload["name"]?.text,
                  let wanted = c.amounts else { return false }
            return [split.wechat,split.alipay,split.cash].compactMap { TXPurchaseHistoryLine.decimal($0, places: 2) } == wanted
        }
    }
    func receiptChangesValid(_ changes: [TXLedgerV33Receipt.CustomerChange], date: String) -> Bool {
        guard let day = BusinessDates.parse(date), let next = BusinessDates.calendar.date(byAdding: .day, value: 1, to: day),
              !changes.isEmpty, Set(changes.map { $0.kind + "|" + $0.key }).count == changes.count else { return false }
        return changes.allSatisfy { c in
            source.sources.contains { s in
                (c.kind == "NATURAL" && c.key == date + "|" + s.id && c.revision == s.natural_revision + 1) ||
                (c.kind == "OVERNIGHT" && c.key == BusinessDates.key(next) + "|" + s.id &&
                 c.revision == s.following_revision + 1 && natural.first(where: { $0.partnerSyncID == s.id })?.following != nil)
            }
        }
    }
    func customerReadback(_ snapshot: CustomerReadSnapshot, changes: [TXLedgerV33Receipt.CustomerChange], date: String) -> Bool {
        guard receiptChangesValid(changes, date: date), let day = BusinessDates.parse(date),
              let nextDate = BusinessDates.calendar.date(byAdding: .day, value: 1, to: day) else { return false }
        let next = BusinessDates.key(nextDate)
        func money(_ raw: JSONValue?, _ expected: String) -> Bool {
            guard let value = TXFundDataAdapter.number(raw),
                  let cents = try? BusinessCollectorDraftPolicy.cents(expected, label: "核对") else { return false }
            return abs(value * 100 - Double(cents)) < 0.00001
        }
        func revision(_ kind: String, _ key: String, _ old: Int64) -> Bool {
            let wanted = changes.first(where: { $0.kind == kind && $0.key == key })?.revision ?? old
            let event = snapshot.events[kind + "|" + key]
            return wanted == 0 ? event == nil : event?.revision == wanted && event?.isDeleted == false
        }
        return natural.allSatisfy { n in
            guard let s = source.sources.first(where: { $0.id == n.partnerSyncID }),
                  let c = collectors.first(where: { $0.id == n.partnerSyncID }) else { return false }
            let key = date + "|" + s.id, followingKey = next + "|" + s.id
            guard revision("NATURAL",key,s.natural_revision), revision("OVERNIGHT",key,s.previous_revision),
                  revision("OVERNIGHT",followingKey,s.following_revision),
                  let row = snapshot.events["NATURAL|" + key],
                  row.payload["date"]?.text == date, row.payload["partner_sync_id"]?.text == s.id,
                  row.payload["store_sync_id"]?.text == source.store_sync_id else { return false }
            let values = [("wechat",n.wechat,n.deductWechat,c.wechat),("alipay",n.alipay,n.deductAlipay,c.alipay),("cash",n.cash,n.deductCash,c.cash)]
            guard values.allSatisfy({ money(row.payload[$0.0],$0.1) && row.payload["deduct_" + $0.0] == .bool($0.2) && money(row.payload["saved_" + $0.0],$0.3) }) else { return false }
            if let m = n.following {
                guard let event = snapshot.events["OVERNIGHT|" + followingKey], event.payload["date"]?.text == next,
                      event.payload["partner_sync_id"]?.text == s.id, event.payload["store_sync_id"]?.text == source.store_sync_id else { return false }
                return [("wechat",m.wechat,m.wechatRecorded),("alipay",m.alipay,m.alipayRecorded),("cash",m.cash,m.cashRecorded)].allSatisfy {
                    money(event.payload[$0.0],$0.1) && event.payload[$0.0 + "_recorded"] == .bool($0.2)
                }
            }
            return true
        }
    }
}

struct TXPendingPlanLineV63: Codable {
    var action: String
    var item_sync_id: String? = nil
    var item_version: Int64 = 0
    var collaboration_sync_id: String? = nil
    var collaboration_version: Int64 = 0
    var fruit_sync_id: String? = nil
    var fruit_version: Int64 = 0
    var buyer_sync_id: String? = nil
    var buyer_version: Int64 = 0
    var quantity = "0"
    var unit = "件"
    var unit_weight_jin = "0"
    var estimated_amount = "0"
    var remark = ""

    var valid: Bool {
        guard ["create", "edit", "delete"].contains(action) else { return false }
        if action == "create" {
            guard item_sync_id == nil, collaboration_sync_id == nil, item_version == 0, collaboration_version == 0 else { return false }
        } else {
            guard let item_sync_id, !item_sync_id.isEmpty, let collaboration_sync_id,
                  !collaboration_sync_id.isEmpty, item_version > 0, collaboration_version > 0 else { return false }
        }
        if action == "delete" { return true }
        guard let fruit_sync_id, !fruit_sync_id.isEmpty, fruit_version > 0,
              let q = try? PurchaseDraftPolicy.quantity(quantity), q > 0,
              (try? PurchaseDraftPolicy.unitPrice(estimated_amount)) != nil,
              (try? PurchaseDraftPolicy.unitWeight(unit_weight_jin)) != nil,
              !unit.isEmpty, unit.count <= 20, remark.count <= 1000 else { return false }
        return buyer_sync_id == nil ? buyer_version == 0 : buyer_version > 0
    }

    func itemID(_ operation: String, index: Int) -> String {
        item_sync_id ?? "ios-plan-item-" + operation.lowercased() + "-" + String(index)
    }
    func collaborationID(_ operation: String, index: Int) -> String {
        collaboration_sync_id ?? "ios-plan-collab-" + operation.lowercased() + "-" + String(index)
    }
}

struct TXLedgerV33Body: Codable {
    let protocol_version: Int
    let book_id: String
    let account: String
    let operation_id: String
    let device_id: String
    let date: String
    let expected_cursor: Int64
    let lines: [TXLedgerV33Line]?
    let allocations: [TXLedgerV33Allocation]?
    var partner_sync_id: String? = nil
    var partner_version: Int64? = nil
    var expected_balance: String? = nil
    var batch_key: String? = nil
    var basic_edit: TXBasicEdit? = nil
    var basic_delete: TXManagementDelete? = nil
    var profit_rules: [TXManagementRule]? = nil
    var partner_create: TXManagementPartnerCreate? = nil
    var rule_set: [TXManagementRuleChange]? = nil
    var purchase_history: TXPurchaseHistoryTarget? = nil
    var business_history: TXBusinessHistoryTarget? = nil
    var business_restore: TXBusinessRestoreTarget? = nil
    var purchase_plan_delete: TXPurchasePlanDeleteTarget? = nil
    var purchase_plan_edit: TXPurchasePlanEditTarget? = nil
    var purchase_items: TXPurchaseItemsTarget? = nil
    var business_linked_delete: TXBusinessLinkedDeleteTarget? = nil
    var business_metadata: TXBusinessMetadataTarget? = nil
    var business_counts_v57: TXBusinessCountsV57Target? = nil
    var business_details_v58: TXBusinessDetailsV58Target? = nil
    var business_unified_v59: TXBusinessUnifiedV59Target? = nil
    var business_linked_edit_v61: TXBusinessLinkedEditV61Target? = nil
    var business_linked_reentry: TXBusinessLinkedReentryTarget? = nil
    var plan_sync_id: String? = nil
    var plan_version: Int64? = nil
    var pending_lines: [TXPendingPlanLineV63]? = nil
    var finance_proof: TXPurchaseFinanceV64Proof? = nil
}

struct TXLedgerV33Proposal: Codable {
    let feature: String
    let body: TXLedgerV33Body
    let stockDrafts: [TXInventory094Draft]
    let priceDrafts: [TXInventory095PriceDraft]
    // Durable local expectation; never encoded in the HTTP body.
    var financeInvalidates: Bool? = nil
    // Local-only dispatch state. Never serialized into the HTTP body.
    var localDispatchState: String? = nil
    var localRejectionReason: String? = nil
    var canArchiveRejectedHistory: Bool {
        localDispatchState == "rejected" && localHistoryEligible && !localMasterEligible && matchesFeature
    }
    static let localHistoryFeatures: Set<String> = [
        "purchase_pending_v63", "purchase_history", "purchase_plan_edit",
        "purchase_plan_delete", "purchase_items", "purchase_items_v62", "purchase_inventory_items",
        "business_history", "business_counts_v57", "business_details_v58", "business_unified_v59",
        "business_linked_edit_v61", "basic", "basic_create", "partner_create"
    ]
    static let localSavedMessage = "已保存本机，等待后台同步"
    // Only ordinary directory edits and guarded creations may share the durable
    // queue. Partner rename/exit, rules and deletions retain online confirmation.
    var localMasterEligible: Bool {
        if feature == "partner_create" { return body.partner_create?.valid == true }
        guard ["basic", "basic_create"].contains(feature), let edit = body.basic_edit,
              edit.valid, ["fruit", "store"].contains(edit.table),
              edit.isCreation == (feature == "basic_create") else { return false }
        return edit.table != "store" || edit.enabled == nil
    }
    // Draft-only projection. Never insert a synthetic row into the cloud
    // snapshot, allocate an Android numeric ID, or revive a tombstoned UUID.
    func pendingCreationLookup(table: String, snapshot: ReadOnlySnapshot,
                               account: String, book: String) -> TestLookup? {
        guard body.account == account, body.book_id == book, matchesFeature,
              localMasterEligible, ["ready", "sending"].contains(localDispatchState ?? "") else { return nil }
        let identity: String
        let name: String
        if feature == "partner_create", table == "partner", let person = body.partner_create {
            identity = person.sync_id; name = person.name
        } else if feature == "basic_create", let edit = body.basic_edit, edit.table == table {
            identity = edit.sync_id; name = edit.name
        } else { return nil }
        guard UUID(uuidString: identity) != nil, snapshot.versions[table + "|" + identity] == nil else { return nil }
        return TestLookup(id: identity, name: name, localID: "")
    }

    var localHistoryEligible: Bool {
        guard Self.localHistoryFeatures.contains(feature), body.finance_proof == nil,
              financeInvalidates == nil, stockDrafts.isEmpty, priceDrafts.isEmpty else { return false }
        if feature == "purchase_pending_v63" {
            return body.pending_lines?.allSatisfy { ["edit", "delete"].contains($0.action) } == true
        }
        if ["basic", "basic_create", "partner_create"].contains(feature) { return localMasterEligible }
        if feature == "business_linked_edit_v61" { return body.business_linked_edit_v61?.valid == true }
        return true
    }
    var localDispatchValid: Bool {
        guard let state = localDispatchState else { return true }
        return localHistoryEligible && ["ready", "sending", "rejected"].contains(state)
    }
    var scope: String { [body.account, body.book_id, body.date].joined(separator: "|") }
    var matchesFeature: Bool {
        guard localDispatchValid, (body.finance_proof == nil) == (financeInvalidates == nil) else { return false }
        if let proof = body.finance_proof {
            guard proof.valid, TXPurchaseFinanceV64Proof.features.contains(feature),
                  body.partner_version == nil, stockDrafts.isEmpty, priceDrafts.isEmpty,
                  (feature != "purchase_plan_delete" && body.purchase_history?.action != "delete") || financeInvalidates == true
            else { return false }
        }
        if let version = body.partner_version {
            guard feature == "rule_set", version > 0, version < Int64.max,
                  let sid = body.partner_sync_id, !sid.isEmpty,
                  let rows = body.rule_set, TXManagementRuleChange.valid(rows), rows.count >= 2,
                  rows.allSatisfy({ $0.expected_row_version > 0 }),
                  rows.filter(\.remove).count == 1,
                  rows.first(where: { $0.remove })?.partner_sync_id == sid,
                  rows.first(where: { $0.remove })?.center == false,
                  body.basic_edit == nil, body.basic_delete == nil, body.profit_rules == nil,
                  body.partner_create == nil, body.purchase_history == nil, body.business_history == nil,
                  body.business_restore == nil, body.purchase_plan_delete == nil, body.purchase_plan_edit == nil,
                  body.purchase_items == nil, body.business_linked_delete == nil, body.business_metadata == nil,
                  body.business_counts_v57 == nil, body.business_details_v58 == nil, body.business_unified_v59 == nil,
                  body.business_linked_edit_v61 == nil, body.business_linked_reentry == nil,
                  body.pending_lines == nil, body.plan_sync_id == nil, body.plan_version == nil,
                  body.lines == nil, body.allocations == nil, body.expected_balance == nil, body.batch_key == nil,
                  stockDrafts.isEmpty, priceDrafts.isEmpty else { return false }
            return Set(rows.map(\.partner_sync_id)).count == rows.count
        }
        if feature == "purchase_pending_v63" {
            guard let rows = body.pending_lines, !rows.isEmpty, rows.count <= 30, rows.allSatisfy(\.valid),
                  let version = body.plan_version, version >= 0,
                  (body.plan_sync_id == nil) == (version == 0),
                  body.plan_sync_id != nil || rows.allSatisfy({ $0.action == "create" }),
                  body.business_linked_edit_v61 == nil, body.business_unified_v59 == nil,
                  body.business_details_v58 == nil, body.business_counts_v57 == nil, body.business_metadata == nil,
                  body.purchase_items == nil, body.purchase_plan_edit == nil, body.purchase_plan_delete == nil,
                  body.business_linked_reentry == nil, body.business_linked_delete == nil, body.business_restore == nil,
                  body.business_history == nil, body.purchase_history == nil, body.basic_edit == nil,
                  body.basic_delete == nil, body.profit_rules == nil, body.partner_create == nil, body.rule_set == nil,
                  body.lines == nil, body.allocations == nil, body.partner_sync_id == nil,
                  body.expected_balance == nil, body.batch_key == nil, stockDrafts.isEmpty, priceDrafts.isEmpty else { return false }
            let ids = rows.compactMap(\.item_sync_id)
            return Set(ids).count == ids.count
        }
        guard body.plan_sync_id == nil, body.plan_version == nil, body.pending_lines == nil else { return false }
        if feature == "business_linked_edit_v61" {
            return body.business_linked_edit_v61?.valid == true && body.business_unified_v59 == nil && body.business_details_v58 == nil && body.business_counts_v57 == nil && body.business_metadata == nil &&
                body.purchase_items == nil && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil &&
                stockDrafts.isEmpty && priceDrafts.isEmpty
        }
        guard body.business_linked_edit_v61 == nil else { return false }
        if feature == "business_unified_v59" {
            return body.business_unified_v59?.valid == true && body.business_details_v58 == nil && body.business_counts_v57 == nil && body.business_metadata == nil &&
                body.purchase_items == nil && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil &&
                stockDrafts.isEmpty && priceDrafts.isEmpty
        }
        guard body.business_unified_v59 == nil else { return false }
        if feature == "business_details_v58" {
            return body.business_details_v58?.valid == true && body.business_counts_v57 == nil && body.business_metadata == nil &&
                body.purchase_items == nil && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil &&
                stockDrafts.isEmpty && priceDrafts.isEmpty
        }
        guard body.business_details_v58 == nil else { return false }
        if feature == "business_counts_v57" {
            return body.business_counts_v57?.valid == true && body.business_metadata == nil &&
                body.purchase_items == nil && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil &&
                stockDrafts.isEmpty && priceDrafts.isEmpty
        }
        guard body.business_counts_v57 == nil else { return false }
        if feature == "business_metadata" {
            return body.business_metadata?.valid == true && body.purchase_items == nil && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.business_metadata == nil else { return false }
        if ["purchase_items","purchase_inventory_items","purchase_items_v62"].contains(feature) {
            return body.purchase_items?.valid == true && body.purchase_plan_edit == nil &&
                body.purchase_plan_delete == nil && body.business_linked_reentry == nil &&
                body.business_linked_delete == nil && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.purchase_items == nil else { return false }
        if feature == "purchase_plan_edit" {
            return body.purchase_plan_edit?.valid == true && body.purchase_plan_delete == nil &&
                body.business_linked_reentry == nil && body.business_linked_delete == nil &&
                body.business_restore == nil && body.business_history == nil && body.purchase_history == nil &&
                body.basic_edit == nil && body.basic_delete == nil && body.profit_rules == nil &&
                body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.purchase_plan_edit == nil else { return false }
        if ["business_linked_reentry", "business_linked_reentry_v62"].contains(feature) {
            return body.business_linked_reentry?.valid == true && body.business_linked_delete == nil &&
                body.purchase_plan_delete == nil && body.business_restore == nil && body.business_history == nil &&
                body.purchase_history == nil && body.basic_edit == nil && body.basic_delete == nil &&
                body.profit_rules == nil && body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.business_linked_reentry == nil else { return false }
        if ["business_linked_delete", "business_linked_delete_v62"].contains(feature) {
            return body.business_linked_delete?.valid == true && body.purchase_plan_delete == nil &&
                body.business_restore == nil && body.business_history == nil && body.purchase_history == nil &&
                body.basic_edit == nil && body.basic_delete == nil && body.profit_rules == nil &&
                body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.business_linked_delete == nil else { return false }
        if feature == "purchase_plan_delete" {
            return body.purchase_plan_delete?.valid == true && body.business_restore == nil &&
                body.business_history == nil && body.purchase_history == nil && body.basic_edit == nil &&
                body.basic_delete == nil && body.profit_rules == nil && body.partner_create == nil &&
                body.rule_set == nil && body.lines == nil && body.allocations == nil &&
                body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.purchase_plan_delete == nil else { return false }
        if feature == "business_restore" {
            return body.business_restore?.valid == true && body.business_history == nil && body.purchase_history == nil &&
                body.basic_edit == nil && body.basic_delete == nil && body.profit_rules == nil &&
                body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.business_restore == nil else { return false }
        if feature == "business_history" {
            return body.business_history?.valid == true && body.purchase_history == nil &&
                body.basic_edit == nil && body.basic_delete == nil && body.profit_rules == nil &&
                body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.business_history == nil else { return false }
        if feature == "purchase_history" {
            return body.purchase_history?.valid == true && body.basic_edit == nil && body.basic_delete == nil &&
                body.profit_rules == nil && body.partner_create == nil && body.rule_set == nil && body.lines == nil &&
                body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil
        }
        guard body.purchase_history == nil else { return false }
        if feature == "partner_create" || feature == "rule_set" {
            guard body.basic_edit == nil, body.basic_delete == nil, body.profit_rules == nil,
                  body.lines == nil, body.allocations == nil, body.partner_sync_id == nil,
                  body.expected_balance == nil, body.batch_key == nil else { return false }
            if feature == "partner_create" { return body.partner_create?.valid == true && body.rule_set == nil }
            return body.partner_create == nil && TXManagementRuleChange.valid(body.rule_set ?? [])
        }
        guard body.partner_create == nil, body.rule_set == nil else { return false }
        if feature == "basic_delete" || feature == "profit_rules" {
            guard body.basic_edit == nil, body.lines == nil, body.allocations == nil,
                  body.partner_sync_id == nil, body.expected_balance == nil, body.batch_key == nil else { return false }
            if feature == "basic_delete" { return body.basic_delete?.valid == true && body.profit_rules == nil }
            return body.basic_delete == nil && TXManagementRule.valid(body.profit_rules ?? [])
        }
        guard body.basic_delete == nil, body.profit_rules == nil else { return false }
        if ["basic", "basic_create", "basic_partner"].contains(feature) { return body.basic_edit?.valid == true && (body.basic_edit?.table == "partner") == (feature == "basic_partner") && body.basic_edit?.isCreation == (feature == "basic_create") && body.lines == nil && body.allocations == nil && body.partner_sync_id == nil && body.expected_balance == nil && body.batch_key == nil }
        guard body.basic_edit == nil else { return false }
        return (feature == "inventory" && body.lines?.isEmpty == false && body.allocations == nil) ||
        ((feature == "daily" || feature == "profit") && body.lines == nil && body.allocations != nil) ||
        (feature == "cutoff" && body.lines == nil && body.allocations == nil && body.partner_sync_id?.isEmpty == false && body.expected_balance != nil) ||
        (feature == "undo" && body.lines == nil && body.allocations == nil && body.batch_key?.isEmpty == false)
    }
}

struct TXLedgerV33Receipt: Codable {
    struct Change: Codable {
        let table_name: String
        let sync_id: String
        let row_version: Int64
        let operation: String
        var key: String { table_name + "|" + sync_id }
    }
    let status: String
    var feature: String
    let book_id: String
    let operation_id: String
    let date: String
    let sync_cursor: Int64
    let changes: [Change]
    let request_hash: String
    struct CustomerChange: Codable, Equatable {
        let kind: String
        let key: String
        let revision: Int64
    }
    var customer_cursor: Int64? = nil
    var customer_changes: [CustomerChange]? = nil
    var deletion_operation_id: String? = nil
    struct PartnerExit: Codable {
        let sync_id: String
        let id: Int64
    }
    var partner_exit_v63: PartnerExit? = nil
    var purchase_finance_v64: Bool? = nil
    func matches(_ p: TXLedgerV33Proposal) -> Bool {
        if let proof = p.body.finance_proof, let invalidate = p.financeInvalidates {
            guard purchase_finance_v64 == true, p.matchesFeature,
                  customer_cursor == nil, customer_changes == nil, deletion_operation_id == nil,
                  partner_exit_v63 == nil, Set(self.changes.map(\.key)).count == self.changes.count,
                  proof.receiptMatches(self.changes, invalidate: invalidate) else { return false }
        } else if purchase_finance_v64 != nil || p.body.finance_proof != nil || p.financeInvalidates != nil {
            return false
        }
        // Existing exact purchase target checks apply to purchase events only.
        // Financial changes are checked separately above and again at readback.
        let changes = p.body.finance_proof == nil ? self.changes :
            self.changes.filter { !TXPurchaseFinanceV64Proof.tables.contains($0.table_name) }
        if feature == "purchase_pending_v63" {
            guard p.matchesFeature, p.feature == feature,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  let rows = p.body.pending_lines, let version = p.body.plan_version,
                  changes.count == 1 + 2 * rows.count, Set(changes.map(\.key)).count == changes.count else { return false }
            let parent = p.body.plan_sync_id ?? "ios-plan-" + operation_id.lowercased()
            func match(_ table: String, _ sid: String, _ version: Int64, _ operation: String) -> Bool {
                changes.contains { $0.table_name == table && $0.sync_id == sid && $0.row_version == version && $0.operation == operation }
            }
            guard match("purchase_plan", parent, version + 1, "UPSERT") else { return false }
            return rows.enumerated().allSatisfy { index, row in
                let operation = row.action == "delete" ? "DELETE" : "UPSERT"
                return match("purchase_plan_item", row.itemID(operation_id, index: index), row.item_version + 1, operation) &&
                    match("purchase_collaboration", row.collaborationID(operation_id, index: index), row.collaboration_version + 1, operation)
            }
        }
        if feature == "business_linked_edit_v61" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_linked_edit_v61,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.source.record_sync_id,
                  c.row_version == target.source.expected_row_version + 1, c.operation == "UPSERT",
                  let cursor = customer_cursor, cursor > target.source.expected_customer_cursor,
                  let events = customer_changes else { return false }
            return target.receiptChangesValid(events, date: date)
        }
        if feature == "business_unified_v59" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_unified_v59,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.record_sync_id,
                  c.row_version == target.expected_row_version + 1, c.operation == "UPSERT",
                  customer_cursor == nil, customer_changes == nil else { return false }
            return true
        }
        if feature == "business_details_v58" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_details_v58,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.record_sync_id,
                  c.row_version == target.expected_row_version + 1, c.operation == "UPSERT",
                  customer_cursor == nil, customer_changes == nil else { return false }
            return true
        }
        if feature == "business_counts_v57" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_counts_v57,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.record_sync_id,
                  c.row_version == target.expected_row_version + 1, c.operation == "UPSERT",
                  customer_cursor == nil, customer_changes == nil else { return false }
            return true
        }
        if feature == "business_metadata" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_metadata,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.source.record_sync_id,
                  c.row_version == target.source.expected_row_version + 1, c.operation == "UPSERT",
                  customer_cursor == target.source.expected_customer_cursor,
                  customer_changes?.isEmpty == true else { return false }
            return true
        }
        if ["purchase_items","purchase_inventory_items","purchase_items_v62"].contains(feature) {
            guard p.matchesFeature, p.feature == feature, let t = p.body.purchase_items,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == t.expectedChanges.count, Set(changes.map(\.key)).count == changes.count else { return false }
            return t.expectedChanges.allSatisfy { wanted in
                changes.contains { $0.key == wanted.key && $0.row_version == wanted.version && $0.operation == wanted.operation }
            }
        }
        if feature == "purchase_plan_edit" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.purchase_plan_edit,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == target.changedVersions.count, Set(changes.map(\.key)).count == changes.count else { return false }
            return target.changedVersions.allSatisfy { version in
                changes.contains { $0.key == version.id && $0.row_version == version.row_version + 1 && $0.operation == "UPSERT" }
            }
        }
        if ["business_linked_reentry", "business_linked_reentry_v62"].contains(feature) {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_linked_reentry,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  deletion_operation_id?.lowercased() == target.deletion_operation_id.lowercased(),
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.record_sync_id,
                  c.row_version == target.expected_row_version + 1, c.operation == "UPSERT",
                  let cursor = customer_cursor, cursor > target.expected_customer_cursor,
                  let events = customer_changes, events.count == target.sources.count,
                  Set(events.map(\.key)).count == events.count else { return false }
            return target.sources.allSatisfy { source in
                events.contains { $0.kind == "NATURAL" && $0.key == date + "|" + source.id &&
                    $0.revision == source.natural_revision + 1 }
            }
        }
        if ["business_linked_delete", "business_linked_delete_v62"].contains(feature) {
            guard p.matchesFeature, p.feature == feature, let target = p.body.business_linked_delete,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first,
                  c.table_name == "store_daily_record", c.sync_id == target.record_sync_id,
                  c.row_version == target.expected_row_version + 1, c.operation == "DELETE",
                  let cursor = customer_cursor, cursor > target.expected_customer_cursor,
                  let events = customer_changes, events.count == target.sources.count,
                  Set(events.map(\.key)).count == events.count else { return false }
            return target.sources.allSatisfy { source in
                events.contains { $0.kind == "NATURAL" && $0.key == date + "|" + source.id &&
                    $0.revision == source.natural_revision + 1 }
            }
        }
        if feature == "purchase_plan_delete" {
            guard p.matchesFeature, p.feature == feature, let target = p.body.purchase_plan_delete,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == target.versions.count, Set(changes.map(\.key)).count == changes.count else { return false }
            return target.versions.allSatisfy { version in
                changes.contains { $0.key == version.id && $0.row_version == version.row_version + 1 &&
                    $0.operation == (version.deleting ? "DELETE" : "UPSERT") }
            }
        }
        if feature == "business_restore" {
            guard p.matchesFeature, p.feature == feature, let x = p.body.business_restore,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first else { return false }
            return c.table_name == "store_daily_record" && c.sync_id == x.record_sync_id &&
                c.row_version == x.expected_row_version + 1 && c.operation == "UPSERT"
        }
        if feature == "business_history" {
            guard p.matchesFeature, p.feature == feature, let x = p.body.business_history,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  changes.count == 1, let c = changes.first else { return false }
            return c.table_name == "store_daily_record" && c.sync_id == x.record_sync_id &&
                c.row_version == x.expected_row_version + 1 && c.operation == (x.action == "delete" ? "DELETE" : "UPSERT")
        }
        if feature == "purchase_history" {
            guard p.matchesFeature, p.feature == feature, let x = p.body.purchase_history,
                  ["committed","already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  Set(changes.map(\.key)).count == changes.count else { return false }
            let deleting = x.action == "delete"
            let expected = [("purchase_order", x.order_sync_id, x.expected_row_version)] +
                x.lines.map { ("purchase_item", $0.id, $0.expected_row_version) } +
                (deleting ? [("purchase_activity", x.activity_sync_id, x.activity_row_version)] : [])
            return changes.count == expected.count && expected.allSatisfy { target in
                changes.contains { $0.table_name == target.0 && $0.sync_id == target.1 &&
                    $0.row_version == target.2 + 1 && $0.operation == (deleting ? "DELETE" : "UPSERT") }
            }
        }
        if feature == "partner_create" || feature == "rule_set" {
            guard p.matchesFeature, feature == p.feature, ["committed", "already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  Set(changes.map(\.key)).count == changes.count else { return false }
            if let person = p.body.partner_create {
                return changes.count == 1 && changes.first?.table_name == "partner" &&
                    changes.first?.sync_id == person.sync_id && changes.first?.row_version == 1 &&
                    changes.first?.operation == "UPSERT"
            }
            guard let rows = p.body.rule_set else { return false }
            if let version = p.body.partner_version {
                guard let sid = p.body.partner_sync_id, let retired = partner_exit_v63,
                      retired.sync_id == sid, retired.id > 0, changes.count == rows.count + 1,
                      changes.contains(where: { $0.table_name == "partner" && $0.sync_id == sid &&
                          $0.row_version == version + 1 && $0.operation == "UPSERT" }) else { return false }
            } else {
                guard partner_exit_v63 == nil, changes.count == rows.count else { return false }
            }
            return rows.allSatisfy { rule in changes.contains {
                $0.table_name == "profit_rule" && $0.sync_id == rule.sync_id &&
                $0.row_version == rule.expected_row_version + 1 && $0.operation == (rule.remove ? "DELETE" : "UPSERT")
            } }
        }
        if feature == "basic_delete" || feature == "profit_rules" {
            guard p.matchesFeature, feature == p.feature, ["committed", "already_committed"].contains(status),
                  book_id.lowercased() == p.body.book_id.lowercased(),
                  operation_id.lowercased() == p.body.operation_id.lowercased(), date == p.body.date,
                  sync_cursor > p.body.expected_cursor, request_hash.count == 64,
                  Set(changes.map(\.key)).count == changes.count else { return false }
            if let target = p.body.basic_delete {
                guard changes.count == 1, let c = changes.first else { return false }
                return c.table_name == target.table && c.sync_id == target.sync_id &&
                    c.row_version == target.expected_row_version + 1 && c.operation == "DELETE"
            }
            guard let rules = p.body.profit_rules, changes.count == rules.count else { return false }
            return rules.allSatisfy { rule in changes.contains {
                $0.table_name == "profit_rule" && $0.sync_id == rule.sync_id &&
                $0.row_version == rule.expected_row_version + 1 && $0.operation == "UPSERT"
            } }
        }
        if ["basic", "basic_create", "basic_partner"].contains(feature) {
            guard p.feature == feature, let edit = p.body.basic_edit, edit.valid, (edit.table == "partner") == (feature == "basic_partner"), edit.isCreation == (feature == "basic_create"), changes.count == 1, let c = changes.first else { return false }
            return ["committed", "already_committed"].contains(status) && book_id.lowercased() == p.body.book_id.lowercased() &&
                operation_id.lowercased() == p.body.operation_id.lowercased() && date == p.body.date && sync_cursor > p.body.expected_cursor &&
                request_hash.count == 64 && c.table_name == edit.table && c.sync_id == edit.sync_id && c.operation == "UPSERT" &&
                edit.expected_row_version < Int64.max && c.row_version == edit.expected_row_version + 1
        }
        let tables: Set<String> = feature == "inventory" ?
            ["inventory_snapshot", "product_cost_reference", "daily_retail_price"] :
            ["profit_distribution", "daily_cash_settlement", "settlement_partner", "settlement_transfer"]
        return ["committed", "already_committed"].contains(status) &&
            feature == p.feature && book_id.lowercased() == p.body.book_id.lowercased() &&
            operation_id.lowercased() == p.body.operation_id.lowercased() && date == p.body.date &&
            sync_cursor > p.body.expected_cursor && request_hash.count == 64 &&
            !changes.isEmpty && Set(changes.map(\.key)).count == changes.count &&
            changes.allSatisfy { tables.contains($0.table_name) && !$0.sync_id.isEmpty &&
                $0.row_version > 0 && ["UPSERT", "DELETE"].contains($0.operation) } &&
            (feature != "inventory" || (changes.count == p.body.lines?.count &&
                changes.allSatisfy { $0.operation == "UPSERT" }))
    }
    func linkedCustomerReadback(_ p: TXLedgerV33Proposal, snapshot: CustomerReadSnapshot, cursor: Int64) -> Bool {
        if feature == "business_linked_edit_v61" {
            guard matches(p), let target = p.body.business_linked_edit_v61, let wanted = customer_cursor,
                  cursor >= wanted, let events = customer_changes else { return false }
            return target.customerReadback(snapshot, changes: events, date: date)
        }
        if feature == "business_metadata" {
            guard matches(p), let target = p.body.business_metadata,
                  let wanted = customer_cursor, cursor >= wanted else { return false }
            return target.source.sourceMatches(snapshot, date: date, cleared: false)
        }
        if ["business_linked_reentry", "business_linked_reentry_v62"].contains(feature) {
            guard matches(p), let target = p.body.business_linked_reentry,
                  let wanted = customer_cursor, cursor >= wanted else { return false }
            return target.sourceMatches(snapshot, date: date, restored: true)
        }
        guard ["business_linked_delete", "business_linked_delete_v62"].contains(feature), matches(p),
              let target = p.body.business_linked_delete, let wanted = customer_cursor, cursor >= wanted else { return false }
        return target.sourceMatches(snapshot, date: date, cleared: true)
    }
    func readback(_ p: TXLedgerV33Proposal, snapshot: ReadOnlySnapshot, cursor: Int64) -> Bool {
        guard matches(p), cursor >= sync_cursor,
              changes.allSatisfy({ change in
                  snapshot.versions[change.key] == change.row_version &&
                  (change.operation == "DELETE" ? snapshot.records[change.key] == nil :
                   snapshot.records[change.key]?.rowVersion == change.row_version)
              }) else { return false }
        if let proof = p.body.finance_proof, let invalidate = p.financeInvalidates {
            guard proof.readback(snapshot, invalidate: invalidate) else { return false }
        }
        if feature == "purchase_pending_v63" {
            let parent = p.body.plan_sync_id ?? "ios-plan-" + operation_id.lowercased()
            guard let plan = snapshot.records["purchase_plan|" + parent], plan.payload["plan_date"]?.text == date,
                  let pid = AndroidNumericIdentity.exact(plan.payload["id"]), let rows = p.body.pending_lines else { return false }
            func amountMatches(_ raw: JSONValue?, _ text: String) -> Bool {
                guard let actual = TXFundDataAdapter.number(raw), let wanted = Double(text) else { return false }
                return abs(actual - wanted) < 0.000001
            }
            return rows.enumerated().allSatisfy { index, row in
                if row.action == "delete" { return true } // exact tombstones already checked
                let itemID = row.itemID(operation_id, index: index)
                let collabID = row.collaborationID(operation_id, index: index)
                guard let item = snapshot.records["purchase_plan_item|" + itemID],
                      let collab = snapshot.records["purchase_collaboration|" + collabID],
                      let fruit = snapshot.records["fruit|" + (row.fruit_sync_id ?? "")],
                      let fid = AndroidNumericIdentity.exact(fruit.payload["id"]),
                      AndroidNumericIdentity.exact(item.payload["plan_id"]) == pid,
                      AndroidNumericIdentity.exact(item.payload["fruit_id"]) == fid,
                      item.payload["fruit_name"]?.text == fruit.payload["name"]?.text,
                      item.payload["unit"]?.text == row.unit,
                      item.payload["remark"]?.text == row.remark.trimmingCharacters(in: .whitespacesAndNewlines),
                      TXFundDataAdapter.number(item.payload["status"]) == 0,
                      amountMatches(item.payload["quantity"], row.quantity),
                      amountMatches(item.payload["unit_weight_jin"], row.unit_weight_jin),
                      collab.payload["plan_item_sync_id"]?.text == itemID,
                      collab.payload["purchase_order_sync_id"]?.text == "",
                      amountMatches(collab.payload["estimated_amount"], row.estimated_amount),
                      amountMatches(collab.payload["actual_amount"], "0"),
                      amountMatches(collab.payload["actual_quantity"], "0"),
                      amountMatches(collab.payload["completed_at"], "0") else { return false }
                if let sid = row.buyer_sync_id {
                    guard let buyer = snapshot.records["partner|" + sid],
                          let bid = AndroidNumericIdentity.exact(buyer.payload["id"]) else { return false }
                    return AndroidNumericIdentity.exact(collab.payload["buyer_id"]) == bid &&
                        collab.payload["buyer_name"]?.text == buyer.payload["name"]?.text
                }
                return TXFundDataAdapter.number(collab.payload["buyer_id"]) == 0 && collab.payload["buyer_name"]?.text == ""
            }
        }
        if feature == "business_linked_edit_v61" {
            guard let target = p.body.business_linked_edit_v61 else { return false }
            return target.ledgerReadback(snapshot, date: date)
        }
        if feature == "business_unified_v59" {
            guard let target = p.body.business_unified_v59 else { return false }
            return target.readback(snapshot, date: date)
        }
        if feature == "business_details_v58" {
            guard let target = p.body.business_details_v58 else { return false }
            return target.readback(snapshot, date: date)
        }
        if feature == "business_counts_v57" {
            guard let target = p.body.business_counts_v57,
                  let row = snapshot.records["store_daily_record|" + target.record_sync_id],
                  row.payload["date"]?.text == p.body.date else { return false }
            return TXBusinessManualCountPolicy.count(row.payload["new_customer"]) == target.new_customer &&
                TXBusinessManualCountPolicy.count(row.payload["old_customer"]) == target.old_customer
        }
        if feature == "business_metadata" {
            guard let target = p.body.business_metadata else { return false }
            return target.readback(snapshot, date: date)
        }
        if ["purchase_items","purchase_inventory_items","purchase_items_v62"].contains(feature) {
            guard let target = p.body.purchase_items else { return false }
            return target.readback(snapshot, date: date)
        }
        if feature == "purchase_plan_edit" {
            guard let target = p.body.purchase_plan_edit else { return false }
            return target.readback(snapshot, date: date)
        }
        if ["business_linked_reentry", "business_linked_reentry_v62"].contains(feature) {
            guard let target = p.body.business_linked_reentry else { return false }
            return target.ledgerReadback(snapshot, date: date)
        }
        if ["business_linked_delete", "business_linked_delete_v62"].contains(feature) { return true } // exact ledger tombstone; customer readback is separately mandatory
        if feature == "purchase_plan_delete" {
            guard let target = p.body.purchase_plan_delete else { return false }
            return target.versions.allSatisfy { version in
                if version.deleting { return snapshot.records[version.id] == nil }
                guard let row = snapshot.records[version.id] else { return false }
                if version.table_name != "purchase_collaboration" {
                    return TXFundDataAdapter.number(row.payload["status"]) == 0
                }
                return ["actual_quantity","actual_amount","completed_at"].allSatisfy {
                    TXFundDataAdapter.number(row.payload[$0]) == 0
                } && ["completed_by_username","completed_by_display_name","purchase_order_sync_id"].allSatisfy {
                    row.payload[$0]?.text == ""
                }
            }
        }
        if feature == "business_restore" {
            guard let x = p.body.business_restore,
                  let row = snapshot.records["store_daily_record|" + x.record_sync_id],
                  row.payload["date"]?.text == p.body.date,
                  let store = row.payload["store_sync_id"]?.text,
                  x.record_sync_id == BusinessUploadPolicy.androidSyncID(date: p.body.date, storeSyncID: store) else { return false }
            return true
        }
        if feature == "business_history" {
            guard let x = p.body.business_history else { return false }
            if x.action == "delete" { return true }
            guard let row = snapshot.records["store_daily_record|" + x.record_sync_id],
                  row.payload["date"]?.text == p.body.date, let profit = x.profit,
                  row.payload["actual_start_time"]?.text == x.start, row.payload["actual_end_time"]?.text == x.end else { return false }
            func match(_ key: String, _ wanted: Decimal) -> Bool {
                guard let actual = TXFundDataAdapter.number(row.payload[key]) else { return false }
                return abs(actual - NSDecimalNumber(decimal: wanted).doubleValue) < 0.000001
            }
            guard match("revenue",x.revenue), match("profit",profit),
                  zip(["wechat_income","alipay_income","cash_income"],x.totals).allSatisfy({ match($0.0,$0.1) }),
                  [("expense",x.expense),("opening_stock_value",x.opening),("stock_left_value",x.closing)].allSatisfy({
                      guard let value = TXPurchaseHistoryLine.decimal($0.1, places: 2) else { return false }
                      return match($0.0,value)
                  }) else { return false }
            let splits = TestBusinessSplitInput.from(row)
            guard splits.count == x.collectors.count else { return false }
            return x.collectors.allSatisfy { c in
                guard let person = snapshot.records["partner|" + c.id],
                      let pid = AndroidNumericIdentity.exact(person.payload["id"]),
                      let wanted = c.amounts else { return false }
                let matches = splits.filter { $0.partnerID == pid }
                guard matches.count == 1, let actual = matches.first else { return false }
                return [actual.wechat,actual.alipay,actual.cash].compactMap { TXPurchaseHistoryLine.decimal($0, places: 2) } == wanted
            }
        }
        if feature == "purchase_history" {
            guard let x = p.body.purchase_history else { return false }
            if x.action == "delete" { return true } // exact tombstones checked above
            guard let order = snapshot.records["purchase_order|" + x.order_sync_id],
                  let person = snapshot.records["partner|" + x.buyer_sync_id],
                  let buyer = AndroidNumericIdentity.exact(person.payload["id"]),
                  AndroidNumericIdentity.exact(order.payload["buyer_id"]) == buyer,
                  order.payload["buyer_name"]?.text == person.payload["name"]?.text,
                  order.payload["remark"]?.text == x.remark.trimmingCharacters(in: .whitespacesAndNewlines),
                  let total = TXFundDataAdapter.number(order.payload["total_cost"]),
                  abs(total - NSDecimalNumber(decimal: x.total).doubleValue) < 0.000001,
                  snapshot.records["purchase_activity|" + x.activity_sync_id]?.rowVersion == x.activity_row_version else { return false }
            return x.lines.allSatisfy { line in
                guard let row = snapshot.records["purchase_item|" + line.id], let subtotal = line.subtotal,
                      let orderID = AndroidNumericIdentity.exact(order.payload["id"]),
                      AndroidNumericIdentity.exact(row.payload["order_id"]) == orderID,
                      row.payload["unit"]?.text == line.unit,
                      let cost = TXFundDataAdapter.number(row.payload["total_cost"]),
                      abs(cost - NSDecimalNumber(decimal: subtotal).doubleValue) < 0.000001 else { return false }
                return [("quantity",line.quantity),("unit_price",line.unit_price),("unit_weight_jin",line.unit_weight_jin)].allSatisfy {
                    guard let actual = TXFundDataAdapter.number(row.payload[$0.0]), let wanted = Double($0.1) else { return false }
                    return abs(actual-wanted) < 0.000001
                }
            }
        }
        if feature == "partner_create" {
            guard let person = p.body.partner_create, let row = snapshot.records["partner|" + person.sync_id],
                  let id = AndroidNumericIdentity.exact(row.payload["id"]), id >= (Int64(1) << 50), id < (Int64(1) << 51) else { return false }
            return row.payload["name"]?.text == person.name && TXFundDataAdapter.number(row.payload["enabled"]) == 1
        }
        if feature == "rule_set" {
            guard let rules = p.body.rule_set else { return false }
            if p.body.partner_version != nil {
                guard let retired = partner_exit_v63,
                      let person = snapshot.records["partner|" + retired.sync_id],
                      AndroidNumericIdentity.exact(person.payload["id"]) == retired.id,
                      TXFundDataAdapter.number(person.payload["enabled"]) == 0 else { return false }
            }
            return rules.allSatisfy { rule in
                if rule.remove { return snapshot.records["profit_rule|" + rule.id] == nil }
                guard let row = snapshot.records["profit_rule|" + rule.id],
                      let person = snapshot.records["partner|" + rule.partner_sync_id],
                      let pid = AndroidNumericIdentity.exact(person.payload["id"]),
                      AndroidNumericIdentity.exact(row.payload["partner_id"]) == pid,
                      let amount = Double(rule.percent), let actual = TXFundDataAdapter.number(row.payload["percent"]) else { return false }
                return abs(actual - amount) < 0.000001 &&
                    TXFundDataAdapter.number(row.payload["is_settlement_center"]) == (rule.center ? 1 : 0)
            }
        }
        if feature == "basic_delete" { return true } // exact tombstone version already checked above
        if feature == "profit_rules" {
            guard let rules = p.body.profit_rules else { return false }
            return rules.allSatisfy { rule in
                guard let row = snapshot.records["profit_rule|" + rule.sync_id],
                      let percent = Double(rule.percent),
                      let actual = TXFundDataAdapter.number(row.payload["percent"]) else { return false }
                return abs(percent - actual) < 0.000001 &&
                    TXFundDataAdapter.number(row.payload["is_settlement_center"]) == (rule.center ? 1 : 0)
            }
        }
        if ["basic", "basic_create", "basic_partner"].contains(feature) {
            guard let edit = p.body.basic_edit, let row = snapshot.records[edit.table + "|" + edit.sync_id] else { return false }
            if feature == "basic_create" {
                guard let id = AndroidNumericIdentity.exact(row.payload["id"]), id >= (Int64(1) << 50), id < (Int64(1) << 51) else { return false }
            }
            return edit.matches(row)
        }
        if feature == "cutoff" || feature == "undo" {
            let rows = changes.compactMap { snapshot.records[$0.key] }
            guard rows.count == changes.count, rows.allSatisfy({
                $0.tableName == "settlement_transfer" && $0.payload["date"]?.text == p.body.date &&
                TXFundDataAdapter.number($0.payload["settlement_id"]) == 0 &&
                ["CUTOFF", "CUTOFF_CENTER"].contains($0.payload["settlement_kind"]?.text ?? "")
            }) else { return false }
            if feature == "undo" {
                return rows.allSatisfy { $0.payload["batch_key"]?.text == p.body.batch_key &&
                    TXFundDataAdapter.number($0.payload["settled_amount"]) == 0 }
            }
            guard rows.count == 1, let row = rows.first, let sid = p.body.partner_sync_id,
                  let partner = snapshot.records["partner|" + sid],
                  let pid = AndroidNumericIdentity.exact(partner.payload["id"]),
                  let balance = p.body.expected_balance.flatMap({ Double($0) }),
                  TXFundDataAdapter.number(row.payload["amount"]) == abs(balance),
                  TXFundDataAdapter.number(row.payload["settled_amount"]) == abs(balance),
                  AndroidNumericIdentity.exact(row.payload["focus_partner_id"]) == pid,
                  row.payload["batch_key"]?.text == p.body.operation_id else { return false }
            return true
        }
        guard feature == "inventory" else { return true }
        guard let lines = p.body.lines else { return false }
        return lines.allSatisfy { line in
            guard let product = snapshot.records["fruit|" + line.fruit_sync_id],
                  let fid = AndroidNumericIdentity.exact(product.payload["id"]) else { return false }
            let table = line.kind == "stock" ? "inventory_snapshot" :
                line.kind == "cost" ? "product_cost_reference" : "daily_retail_price"
            let matches = changes.compactMap { snapshot.records[$0.key] }.filter { event in
                let payload = event.payload
                return event.tableName == table &&
                    AndroidNumericIdentity.exact(payload["fruit_id"]) == fid &&
                    (line.kind == "retail" ? payload["price_unit"]?.text == line.unit :
                        payload["unit"]?.text == line.unit) &&
                    (line.kind == "cost" || payload["date"]?.text == p.body.date) &&
                    (line.expected_sync_id == nil || event.syncId == line.expected_sync_id)
            }
            guard matches.count == 1, let payload = matches.first?.payload,
                  let amount = Double(line.amount) else { return false }
            let field = line.kind == "stock" ? "remaining_quantity" :
                line.kind == "cost" ? "manual_unit_cost" : "price_per_jin"
            guard let actual = TXFundDataAdapter.number(payload[field]),
                  abs(actual - amount) < 0.000001 else { return false }
            if line.kind == "stock" {
                guard let loss = line.loss.flatMap { Double($0) },
                      let actualLoss = TXFundDataAdapter.number(payload["loss_quantity"]),
                      abs(loss - actualLoss) < 0.000001 else { return false }
            }
            return true
        }
    }
}

enum TXLedgerV33Policy {
    static func inventory(snapshot: ReadOnlySnapshot, date: String,
                          stocks: [TXInventory094Draft], prices: [TXInventory095PriceDraft]) throws -> [TXLedgerV33Line] {
        let report = TXInventory094Policy.evaluate(snapshot, date: date)
        guard !report.hasGlobalIssues else { throw TXSettlementAtomicError.stale }
        var lines: [TXLedgerV33Line] = []
        for draft in stocks {
            guard !report.quarantines(draft),
                  let row = report.rows.first(where: { $0.key == draft.key }),
                  row.basis == draft.basis,
                  TXInventory094DraftStore.valid(draft.remaining),
                  TXInventory094DraftStore.valid(draft.loss),
                  let remaining = Double(draft.remaining), let loss = Double(draft.loss),
                  remaining + loss <= row.available + 0.000001,
                  let product = snapshot.records["fruit|" + row.key.product], product.rowVersion > 0
            else { throw TXSettlementAtomicError.stale }
            lines.append(.init(kind: "stock", fruit_sync_id: row.key.product,
                fruit_row_version: product.rowVersion, unit: row.key.unit,
                expected_sync_id: row.savedID, expected_row_version: row.savedVersion ?? 0,
                amount: draft.remaining, loss: draft.loss))
        }
        for draft in prices {
            guard !report.quarantines(draft),
                  draft.date == date, TXInventory095PriceDraft.valid(draft.value),
                  let row = report.rows.first(where: { $0.key.product == draft.product &&
                      (draft.kind == .retail || $0.key.unit == draft.unit) }),
                  draft.basis == (draft.kind == .cost ? row.manualBasis : row.retailBasis),
                  let product = snapshot.records["fruit|" + draft.product], product.rowVersion > 0,
                  let fid = AndroidNumericIdentity.exact(product.payload["id"])
            else { throw TXSettlementAtomicError.stale }
            let table = draft.kind == .cost ? "product_cost_reference" : "daily_retail_price"
            let matches = snapshot.records.values.filter { event in
                event.tableName == table &&
                AndroidNumericIdentity.exact(event.payload["fruit_id"]) == fid &&
                (draft.kind == .cost ? event.payload["unit"]?.text == draft.unit :
                    event.payload["date"]?.text == date)
            }
            guard TXInventory095PriceDraft.basis(Array(matches)) == draft.basis else {
                throw TXSettlementAtomicError.stale
            }
            let prior = matches.first
            lines.append(.init(kind: draft.kind == .cost ? "cost" : "retail",
                fruit_sync_id: draft.product, fruit_row_version: product.rowVersion,
                unit: draft.unit, expected_sync_id: prior?.syncId,
                expected_row_version: prior?.rowVersion ?? 0, amount: draft.value, loss: nil))
        }
        guard !lines.isEmpty && lines.count <= 100 else { throw TXSettlementAtomicError.stale }
        return lines
    }
}

/// Local-only FIFO. Creation intents have no network authority until promoted
/// to the original single-operation lock. Never queue financial edits here.
enum TXMasterCreationQueue {
    static func key(_ p: TXLedgerV33Proposal) -> String? {
        guard p.localDispatchState == "ready", p.matchesFeature, p.localMasterEligible,
              UUID(uuidString: p.body.operation_id) != nil else { return nil }
        if p.feature == "basic_create", let edit = p.body.basic_edit, edit.isCreation {
            return edit.table + "|" + edit.sync_id
        }
        if p.feature == "partner_create", let person = p.body.partner_create {
            return "partner|" + person.sync_id
        }
        return nil
    }

    static func sameCreation(_ intent: TXLedgerV33Proposal, _ active: TXLedgerV33Proposal) -> Bool {
        key(intent) != nil && intent.feature == active.feature && active.matchesFeature &&
        intent.body.account == active.body.account && intent.body.book_id == active.body.book_id &&
        intent.body.operation_id == active.body.operation_id && intent.body.date == active.body.date &&
        intent.body.basic_edit == active.body.basic_edit && intent.body.partner_create == active.body.partner_create
    }

    private static func url(_ account: String, _ book: String) throws -> URL {
        try TXInventory094DraftStore.url(scope: "master-create-v65|" + account.lowercased() + "|" + book.lowercased())
    }

    static func load(_ account: String, _ book: String, file: URL? = nil) throws -> [TXLedgerV33Proposal] {
        let path = try file ?? url(account, book)
        guard FileManager.default.fileExists(atPath: path.path) else { return [] }
        let rows = try JSONDecoder().decode([TXLedgerV33Proposal].self, from: Data(contentsOf: path))
        let keys = rows.compactMap(key)
        guard rows.count <= 200, keys.count == rows.count, Set(keys).count == rows.count,
              Set(rows.map { $0.body.operation_id }).count == rows.count,
              rows.allSatisfy({ $0.body.account == account && $0.body.book_id == book }) else {
            throw TXSettlementAtomicError.storage
        }
        return rows
    }

    private static func write(_ rows: [TXLedgerV33Proposal], _ account: String, _ book: String, file: URL?) throws {
        let path = try file ?? url(account, book)
        try JSONEncoder().encode(rows).write(to: path, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }

    static func append(_ p: TXLedgerV33Proposal, file: URL? = nil) throws {
        let account = p.body.account, book = p.body.book_id
        guard let identity = key(p) else { throw TXSettlementAtomicError.scope }
        var rows = try load(account, book, file: file)
        guard rows.count < 200, !rows.contains(where: {
            key($0) == identity || $0.body.operation_id == p.body.operation_id
        }) else { throw TXSettlementAtomicError.locked }
        rows.append(p)
        try write(rows, account, book, file: file)
    }

    static func cancelWaiting(_ p: TXLedgerV33Proposal, file: URL? = nil) throws {
        let account = p.body.account, book = p.body.book_id
        var rows = try load(account, book, file: file)
        guard let index = rows.firstIndex(where: { $0.body.operation_id == p.body.operation_id }),
              sameCreation(rows[index], p) else { throw TXSettlementAtomicError.locked }
        rows.remove(at: index)
        try write(rows, account, book, file: file)
    }

    // Called only after the exact active request is durably installed.
    // If termination interrupted promotion, remove the matching FIFO head
    // before any POST or recovery. Never rebuild an already promoted request.
    static func acknowledgePromotion(_ active: TXLedgerV33Proposal, file: URL? = nil) throws {
        let account = active.body.account, book = active.body.book_id
        var rows = try load(account, book, file: file)
        guard let index = rows.firstIndex(where: { $0.body.operation_id == active.body.operation_id }) else { return }
        guard index == 0, sameCreation(rows[index], active) else { throw TXSettlementAtomicError.storage }
        rows.removeFirst()
        try write(rows, account, book, file: file)
    }
}

// Preserve definitively rejected history requests before releasing the active lock.
// Uncertain submissions and master-data dependencies remain in their original queue.
enum TXRejectedHistoryArchive {
    struct Entry: Codable {
        let proposal: TXLedgerV33Proposal
        var acknowledged: Bool
    }
    private static func url(_ account: String, _ book: String) throws -> URL {
        try TXInventory094DraftStore.url(scope: "ledger-rejected-history|" + account.lowercased() + "|" + book.lowercased())
    }
    static func load(_ account: String, _ book: String, file: URL? = nil) throws -> [Entry] {
        let target = try file ?? url(account, book)
        guard FileManager.default.fileExists(atPath: target.path) else { return [] }
        let entries = try JSONDecoder().decode([Entry].self, from: Data(contentsOf: target))
        guard Set(entries.map { $0.proposal.body.operation_id }).count == entries.count,
              entries.allSatisfy({ entry in
                  entry.proposal.canArchiveRejectedHistory &&
                  entry.proposal.body.account.lowercased() == account.lowercased() &&
                  entry.proposal.body.book_id.lowercased() == book.lowercased()
              }) else { throw TXSettlementAtomicError.storage }
        return entries
    }
    private static func write(_ rows: [Entry], _ account: String, _ book: String, file: URL?) throws {
        let target = try file ?? url(account, book)
        try JSONEncoder().encode(rows).write(to: target,
            options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
    static func append(_ proposal: TXLedgerV33Proposal, file: URL? = nil) throws {
        guard proposal.canArchiveRejectedHistory else { throw TXSettlementAtomicError.locked }
        let account = proposal.body.account, book = proposal.body.book_id
        var rows = try load(account, book, file: file)
        if let prior = rows.first(where: { $0.proposal.body.operation_id == proposal.body.operation_id }) {
            guard try TXLedgerV33Store.sameRequest(prior.proposal, proposal) else { throw TXSettlementAtomicError.locked }
            return
        }
        rows.append(Entry(proposal: proposal, acknowledged: false))
        try write(rows, account, book, file: file)
        guard let saved = try load(account, book, file: file).last,
              try TXLedgerV33Store.sameRequest(saved.proposal, proposal) else { throw TXSettlementAtomicError.storage }
    }
    static func acknowledge(_ account: String, _ book: String, file: URL? = nil) throws {
        var rows = try load(account, book, file: file)
        for i in rows.indices { rows[i].acknowledged = true }
        try write(rows, account, book, file: file)
    }
}

enum TXLedgerV33Store {
    private static func url(_ account: String, _ book: String) throws -> URL {
        try TXInventory094DraftStore.url(scope: "ledger-v33|" + account.lowercased() + "|" + book.lowercased())
    }
    static func load(_ account: String, _ book: String) throws -> TXLedgerV33Proposal? {
        let file = try url(account, book)
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        let p = try JSONDecoder().decode(TXLedgerV33Proposal.self, from: Data(contentsOf: file))
        guard p.body.account.lowercased() == account.lowercased(),
              p.body.book_id.lowercased() == book.lowercased(),
              UUID(uuidString: p.body.operation_id) != nil, p.matchesFeature else {
            throw TXSettlementAtomicError.storage
        }
        return p
    }
    static func save(_ p: TXLedgerV33Proposal) throws {
        try JSONEncoder().encode(p).write(to: url(p.body.account, p.body.book_id),
            options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication])
    }
    static func clear(_ p: TXLedgerV33Proposal) throws {
        let file = try url(p.body.account, p.body.book_id)
        if FileManager.default.fileExists(atPath: file.path) {
            guard let stored = try load(p.body.account, p.body.book_id),
                  stored.body.operation_id == p.body.operation_id else { throw TXSettlementAtomicError.locked }
            try FileManager.default.removeItem(at: file)
        }
    }
    static func sameRequest(_ a: TXLedgerV33Proposal, _ b: TXLedgerV33Proposal) throws -> Bool {
        var a = a, b = b
        a.localDispatchState = nil; b.localDispatchState = nil
        a.localRejectionReason = nil; b.localRejectionReason = nil
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        return try encoder.encode(a) == encoder.encode(b)
    }
}

/// An explicit draft-sync entry in the development candidate. Auto-save to
/// cloud is deferred until Android logical-key compatibility is verified.
struct TXLedgerV33InventoryActions: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    let count: Int
    let onReload: () -> Void
    @State private var message = ""
    @State private var enabled = false
    @State private var pending = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private func refresh() async {
        enabled = await model.v33Capability("inventory")
        pending = model.v33HasPending
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if enabled && count > 0 {
                Button("同步待提交记录（\(count)项）") {
                    Task {
                        message = await model.v33SubmitInventory(date: date)
                        pending = model.v33HasPending
                        onReload()
                    }
                }.buttonStyle(.borderedProminent)
                .disabled(count == 0 || pending || model.v33HasPending || model.isLedgerV33Busy || model.isBusy)
            }
            if pending || model.v33HasPending {
                Button("核对上次库存／结算操作") {
                    Task {
                        message = await model.v33Recover()
                        pending = model.v33HasPending
                        onReload()
                    }
                }.disabled(model.isLedgerV33Busy || model.isBusy)
            }
            if !message.isEmpty { Text(message).font(.caption2).foregroundColor(.secondary) }
        }.task(id: scope) { message = ""; await refresh() }
    }
}

struct TXLedgerV33DailyActions: View {
    @EnvironmentObject private var model: LedgerViewModel
    let date: String
    @State private var enabled = false
    @State private var pending = false
    @State private var message = ""
    @State private var showEditor = false
    @State private var custom = false
    @State private var profitEnabled = false
    @State private var percents: [String: String] = [:]
    @State private var editorKey = ""
    @State private var datedPreview: TXV69DailyPreview?
    @State private var loadingDated = false
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") + "|" + date }
    private var key: String { scope + "|" + String(model.currentCursor) }
    private var partners: [SyncEvent] {
        model.snapshot.records.values.filter { $0.tableName == "partner" &&
            TXFundDataAdapter.number($0.payload["enabled"]) == 1 &&
            AndroidNumericIdentity.exact($0.payload["id"]) != nil }
            .sorted { (AndroidNumericIdentity.exact($0.payload["id"]) ?? 0) <
                      (AndroidNumericIdentity.exact($1.payload["id"]) ?? 0) }
    }
    private var valid: Bool {
        if !custom { return true }
        let values = partners.compactMap { item -> Double? in
            guard let raw = percents[item.syncId], TXInventory095PriceDraft.valid(raw),
                  let value = Double(raw), value <= 100 else { return nil }
            return value
        }
        return !values.isEmpty && values.count == partners.count &&
            abs(values.reduce(0,+) - 100) < 0.01
    }
    private func refresh() async {
        enabled = await model.v33Capability("daily")
        profitEnabled = await model.v33Capability("profit")
        pending = model.v33HasPending
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 4) {
            if enabled {
                Button(model.v69DedicatedTestBook ? "预览并生成当日结算" : "生成并保存当日结算") {
                    if model.v69DedicatedTestBook {
                        let originalKey = key
                        datedPreview = nil; loadingDated = true; message = ""
                        Task {
                            defer { loadingDated = false }
                            do {
                                let preview = try await model.v69PrepareDailyPreview(date: date)
                                guard key == originalKey else { throw TXDatedRulesError.scope }
                                editorKey = originalKey
                                datedPreview = preview
                                showEditor = true
                            } catch { if key == originalKey { message = error.localizedDescription } }
                        }
                        return
                    }
                    datedPreview = nil
                    editorKey = key
                    custom = false; percents = [:]
                    for partner in partners {
                        let id = AndroidNumericIdentity.exact(partner.payload["id"])
                        let rules = model.snapshot.records.values.filter {
                            $0.tableName == "profit_rule" && AndroidNumericIdentity.exact($0.payload["partner_id"]) == id
                        }
                        if rules.count == 1, let percent = TXFundDataAdapter.number(rules.first?.payload["percent"]) {
                            percents[partner.syncId] = String(format: "%.3f", percent)
                        }
                    }
                    showEditor = true
                }.buttonStyle(.borderedProminent)
                 .disabled(pending || model.isLedgerV33Busy || model.isBusy || loadingDated)
            }
            if loadingDated { Text("核对营业日期规则…").font(.caption2).foregroundColor(.secondary) }
            if pending || model.v33HasPending {
                Button("核对上次库存／结算操作") {
                    Task { message = await model.v33Recover(); pending = model.v33HasPending }
                }.disabled(model.isLedgerV33Busy || model.isBusy)
            }
            if !message.isEmpty { Text(message).font(.caption2).foregroundColor(.secondary) }
        }
        .task(id: scope) { message = ""; await refresh() }
        .sheet(isPresented: $showEditor) {
            NavigationView {
                Form {
                    if let preview = datedPreview {
                        Section(header: Text("营业日 " + preview.date)) {
                            ForEach(preview.allocations, id: \.partner_sync_id) { allocation in
                                let person = partners.first(where: { $0.syncId == allocation.partner_sync_id })
                                let id = AndroidNumericIdentity.exact(person?.payload["id"])
                                HStack {
                                    Text(person?.payload["name"]?.text ?? "未知")
                                    if id.map({ String($0) }) == preview.center_partner_id {
                                        Text("资金中心").font(.caption2).foregroundColor(.secondary)
                                    }
                                    Spacer()
                                    Text(allocation.percent + "%").monospacedDigit()
                                }
                            }
                            Text("按此营业日已生效的规则首次生成日结；比例及资金中心不可临时修改。来源或规则版本变化时，必须重新确认。")
                                .font(.caption).foregroundColor(.secondary)
                        }
                        if let amounts = preview.amounts, editorKey == key, model.v69DedicatedTestBook {
                            TXV69DailyAmountsPanel(date: preview.date, center: preview.center_partner_id, amounts: amounts,
                                mayShare: editorKey == key && model.v69DedicatedTestBook && !model.isBusy && !model.isUsingCachedAuthorization)
                        } else {
                            Text("金额预览缺失或已失效，请重新核对。").foregroundColor(.orange)
                        }
                        Button("确认生成并保存") {
                            guard editorKey == key, model.v69DedicatedTestBook, preview.amounts != nil else {
                                message = "账本或源数据已变化，请重新打开"; showEditor = false; return
                            }
                            showEditor = false
                            Task {
                                message = await model.v33SubmitDaily(date: date, allocations: preview.allocations,
                                    datedConsent: preview)
                                pending = model.v33HasPending
                            }
                        }.disabled(editorKey != key || !model.v69DedicatedTestBook || preview.amounts == nil ||
                            model.isBusy || model.isUsingCachedAuthorization)
                    } else if model.v69DedicatedTestBook {
                        Text("日期规则预览已失效，请关闭并重新核对。")
                    } else {
                    Section(header: Text("营业日 " + date)) {
                        Toggle("重新指定利润分配比例", isOn: $custom)
                        if custom {
                            ForEach(partners, id: \.syncId) { partner in
                                HStack {
                                    Text(partner.payload["name"]?.text ?? "未知")
                                    Spacer()
                                    TextField("百分比", text: Binding(
                                        get: { percents[partner.syncId] ?? "" },
                                        set: { percents[partner.syncId] = $0 }))
                                        .keyboardType(.decimalPad).multilineTextAlignment(.trailing)
                                    Text("%")
                                }
                            }
                        } else {
                            Text("沿用当天已保存的利润／亏损分配。")
                        }
                        Text("按已同步的营业、采购及利润分配生成；已有实际转账时拒绝重建。正式账本需要设备身份验证。")
                            .font(.caption).foregroundColor(.secondary)
                    }
                    Button("确认生成并保存") {
                        let allocations: [TXLedgerV33Allocation] = custom ? partners.map {
                            .init(partner_sync_id: $0.syncId, percent: percents[$0.syncId] ?? "")
                        } : []
                        guard editorKey == key else { message = "账本或源数据已变化，请重新打开"; showEditor = false; return }
                        showEditor = false
                        Task {
                            message = await model.v33SubmitDaily(date: date, allocations: allocations)
                            pending = model.v33HasPending
                        }
                    }.disabled(!valid || editorKey != key)
                    if profitEnabled && custom {
                        Button("只保存利润／亏损分配") {
                            guard editorKey == key else { showEditor = false; return }
                            let values: [TXLedgerV33Allocation] = partners.map {
                                .init(partner_sync_id: $0.syncId, percent: percents[$0.syncId] ?? "")
                            }
                            showEditor = false
                            Task {
                                message = await model.v33SubmitDaily(date: date, allocations: values, profitOnly: true)
                                pending = model.v33HasPending
                            }
                        }.disabled(!valid || editorKey != key)
                    }
                    }
                }.navigationTitle("生成日结")
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { showEditor = false } } }
            }.navigationViewStyle(.stack)
        }
    }
}


enum TXLedgerV33AutosavePolicy {
    static func quantityText(_ n: Double) -> String {
        let raw = String(format: "%.3f", locale: Locale(identifier: "en_US_POSIX"), n)
        let result = raw.replacingOccurrences(of: #"\.?0+$"#, with: "", options: .regularExpression)
        return result.isEmpty || result == "-0" ? "0" : result
    }
    static func canSubmit(enabled: Bool, fresh: Bool,
                          originalScope: String, currentScope: String,
                          originalRevision: String, currentRevision: String,
                          editable: Bool, busy: Bool, pending: Bool) -> Bool {
        enabled && fresh && !originalScope.isEmpty && originalScope == currentScope &&
        originalRevision == currentRevision && editable && !busy && !pending
    }
}
