import XCTest
@testable import TianXianFruit

final class TXBusinessEntry133Tests: XCTestCase {
    func testPreferredCountEntryRequiresAvailablePermission() {
        typealias Mode = TXFormalBusinessWorkspaceMode
        XCTAssertEqual(Mode.initial([.unified, .counts], billReservation: false, preferred: .counts), .counts)
        XCTAssertEqual(Mode.initial([.unified], billReservation: false, preferred: .counts), .unified)
        XCTAssertNil(Mode.initial([], billReservation: false, preferred: .counts))
    }

    func testReservedBillRecoveryAlwaysWins() {
        typealias Mode = TXFormalBusinessWorkspaceMode
        XCTAssertEqual(Mode.initial([.unified, .counts, .bill], billReservation: true, preferred: .counts), .bill)
        XCTAssertNil(Mode.initial([.unified, .counts], billReservation: true, preferred: .counts))
        XCTAssertEqual(Mode.initial([.unified, .counts], billReservation: false), .unified)
    }
}
