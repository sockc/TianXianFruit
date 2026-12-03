import XCTest
@testable import TianXianFruit

final class TXHistoryEntry133Tests: XCTestCase {
    func testPurchaseHistoryRequestKeepsOriginalAccountAndBook() {
        let request = TXPurchaseHistoryRequest(entry: .delete, account: "owner", bookID: "book-a")
        XCTAssertTrue(request.matches(account: "owner", bookID: "book-a"))
        XCTAssertFalse(request.matches(account: "other", bookID: "book-a"))
        XCTAssertFalse(request.matches(account: "owner", bookID: "book-b"))
        XCTAssertFalse(request.matches(account: nil, bookID: "book-a"))
        XCTAssertFalse(request.matches(account: "owner", bookID: nil))
        XCTAssertNotEqual(request.entry, .edit)
    }
}
