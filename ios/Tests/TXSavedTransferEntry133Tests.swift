import XCTest
@testable import TianXianFruit

final class TXSavedTransferEntry133Tests: XCTestCase {
    func testDirectTransferScopeCannotSwitchAccountBookOrDate() {
        let entry = TXSavedTransferEntryScope(account: "owner", bookID: "book-a", date: "2026-12-03", transferID: "t1")
        XCTAssertTrue(entry.matches(account: "owner", bookID: "book-a", date: "2026-12-03"))
        XCTAssertFalse(entry.matches(account: "other", bookID: "book-a", date: "2026-12-03"))
        XCTAssertFalse(entry.matches(account: "owner", bookID: "book-b", date: "2026-12-03"))
        XCTAssertFalse(entry.matches(account: "owner", bookID: "book-a", date: "2026-12-02"))
        XCTAssertFalse(entry.matches(account: nil, bookID: nil, date: "2026-12-03"))
        XCTAssertEqual(entry.transferID, "t1")
    }
}
