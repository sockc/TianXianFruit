import XCTest
@testable import TianXianFruit

final class TXV69DailyAmountsTests: XCTestCase {
    func result(transfer: TXV69DailyAmounts.Transfer = .init(from_partner_id: "2", to_partner_id: "1", amount: "60.00")) -> TXV69DailyAmounts {
        .init(revenue: "100.00", purchase: "0.00", expense: "0.00", profit: "100.00", inventory_delta: "0.00", rows: [
            .init(partner_id: "1", partner_name: "甲", purchase_paid: "0.00", expense_paid: "0.00", revenue_received: "0.00", profit_share: "60.00", should_keep: "60.00", balance: "60.00"),
            .init(partner_id: "2", partner_name: "乙", purchase_paid: "0.00", expense_paid: "0.00", revenue_received: "100.00", profit_share: "40.00", should_keep: "40.00", balance: "-60.00")
        ], transfers: [transfer])
    }
    func testExactPlanAndShare() {
        let v = result()
        XCTAssertTrue(v.valid(center: "1"))
        let share = v.shareText(date: "2026-12-05", center: "1")
        XCTAssertTrue(share.contains("乙 → 甲  60.00"))
        XCTAssertTrue(share.contains("不代表已登记转账"))
    }
    func testRejectWrongDirectionAmountAndFormat() {
        XCTAssertFalse(result(transfer: .init(from_partner_id: "1", to_partner_id: "2", amount: "60.00")).valid(center: "1"))
        XCTAssertFalse(result(transfer: .init(from_partner_id: "2", to_partner_id: "1", amount: "60.01")).valid(center: "1"))
        XCTAssertFalse(result(transfer: .init(from_partner_id: "2", to_partner_id: "1", amount: "60")).valid(center: "1"))
        XCTAssertFalse(result().valid(center: "3"))
    }
    func testPreviewAmountChangeInvalidatesConfirmation() {
        var original = TXV69DailyPreview(book_id: "11111111-2222-3333-4444-555555555555",
            date: "2026-12-05", schedule_digest: String(repeating: "a", count: 64),
            source_hash: String(repeating: "b", count: 64), expected_cursor: 3,
            allocations: [.init(partner_sync_id: "a", percent: "60"), .init(partner_sync_id: "b", percent: "40")],
            center_partner_id: "1", first_generation_only: true, test_only: true)
        original.amounts = result()
        var changed = original
        changed.amounts = result(transfer: .init(from_partner_id: "2", to_partner_id: "1", amount: "59.99"))
        XCTAssertTrue(original.sameConfirmation(original))
        XCTAssertFalse(original.sameConfirmation(changed))
        changed.amounts = nil
        XCTAssertFalse(original.sameConfirmation(changed))
    }
}
