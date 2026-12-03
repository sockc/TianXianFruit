import XCTest
@testable import TianXianFruit

final class TXDateGesture133Tests: XCTestCase {
    func testHorizontalSwipeDirectionAndDragThreshold() {
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: -80, vertical: 4), 1)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: 80, vertical: -4), -1)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: 54, vertical: 0), 0)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: -12, vertical: 2), 0)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: 90, vertical: 60), 0)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: 15, vertical: 120), 0)
        XCTAssertEqual(TXWorkDayPolicy.swipeDays(horizontal: 0, vertical: 0), 0)
    }

    func testDateSwipePreservesCalendarBoundariesAndFuturePolicy() throws {
        let now = try XCTUnwrap(BusinessDates.parse("2026-12-03"))
        let monthEnd = try XCTUnwrap(BusinessDates.parse("2026-11-30"))
        let yearEnd = try XCTUnwrap(BusinessDates.parse("2026-12-31"))
        XCTAssertEqual(BusinessDates.key(TXWorkDayPolicy.shifted(monthEnd, days: 1, allowFuture: false, now: now)), "2026-12-01")
        XCTAssertEqual(BusinessDates.key(TXWorkDayPolicy.shifted(now, days: 1, allowFuture: false, now: now)), "2026-12-03")
        XCTAssertEqual(BusinessDates.key(TXWorkDayPolicy.shifted(now, days: 1, allowFuture: true, now: now)), "2026-12-04")
        XCTAssertEqual(BusinessDates.key(TXWorkDayPolicy.shifted(yearEnd, days: 1, allowFuture: true, now: now)), "2027-01-01")
    }
}
