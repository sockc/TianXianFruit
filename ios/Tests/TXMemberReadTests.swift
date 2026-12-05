import XCTest
@testable import TianXianFruit
final class TXMemberReadTests: XCTestCase {
    func testPermissionGroupsAndToggleDependencies() {
        typealias Policy = TXMemberManagementPolicy
        let grouped = Policy.groups.flatMap { $0.keys }
        XCTAssertEqual(Set(grouped), Policy.keys)
        XCTAssertEqual(grouped.count, Policy.keys.count)
        XCTAssertEqual(Policy.setting("purchase.create", enabled: true, in: []),
            ["purchase.view", "purchase.create", "purchase.edit"])
        XCTAssertEqual(Policy.setting("purchase.edit", enabled: false,
            in: ["purchase.view", "purchase.create", "purchase.edit"]), ["purchase.view"])
        XCTAssertEqual(Policy.setting("purchase.view", enabled: false,
            in: ["purchase.view", "purchase.create", "purchase.edit", "purchase.delete", "business.view"]),
            ["business.view"])
        XCTAssertEqual(Policy.setting("settlement.view", enabled: false,
            in: ["settlement.view", "settlement.edit"]), [])
        XCTAssertEqual(Policy.setting("member.manage", enabled: true, in: []), [])
    }

    func testV65MemberRouteIsExact() {
        let id = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        let p = "/api/v1/books/" + id + "/members"
        XCTAssertTrue(TXMemberManagementPolicy.route(method: "POST", path: p))
        XCTAssertTrue(TXMemberManagementPolicy.route(method: "PATCH", path: p + "/" + id + "/permissions"))
        XCTAssertTrue(TXMemberManagementPolicy.route(method: "DELETE", path: p + "/" + id))
        XCTAssertTrue(TXMemberManagementPolicy.route(method: "GET", path: p + "/management-capabilities"))
        XCTAssertFalse(TXMemberManagementPolicy.route(method: "PATCH", path: p + "/" + id + "/visibility"))
        XCTAssertFalse(TXMemberManagementPolicy.route(method: "POST", path: p + "/extra"))
        XCTAssertFalse(TXMemberManagementPolicy.route(method: "DELETE", path: p + "/not-a-uuid"))
    }

    func testV65CapabilityAndPermissionDependencies() {
        let id = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        XCTAssertTrue(TXMemberManagementCapability(version: 2, book_id: id, can_manage: true,
            requires_server_confirmation: true).allows(id))
        XCTAssertFalse(TXMemberManagementCapability(version: 2, book_id: id, can_manage: false,
            requires_server_confirmation: true).allows(id))
        XCTAssertFalse(TXMemberManagementCapability(version: 1, book_id: id, can_manage: true,
            requires_server_confirmation: true).allows(id))
        XCTAssertFalse(TXMemberManagementPolicy.keys.contains("member.manage"))
        XCTAssertFalse(TXMemberManagementPolicy.keys.contains("book.manage"))
        XCTAssertEqual(TXMemberManagementPolicy.normalized(["purchase.create", "business.edit"]),
            ["purchase.view", "purchase.create", "purchase.edit", "business.view", "business.edit"])
        XCTAssertEqual(TXMemberManagementPolicy.normalized(["business.view"]), ["business.view"])
        XCTAssertEqual(TXMemberManagementPolicy.normalized(["business.edit"]), ["business.view", "business.edit"])
        XCTAssertFalse(TXMemberManagementChange.invite("member", ["member.manage"]).valid)
    }

    func testDecodeActualMemberPermissions() throws {
        let json = """
        {"user_id":"a","username":"member","display_name":"采购员","role":"EDITOR","permission_template":"PURCHASER","permissions":["purchase.create","purchase.view"],"visible_user_ids":[]}
        """
        let member = try JSONDecoder().decode(TXBookMember.self, from: Data(json.utf8))
        XCTAssertEqual(member.id, "a")
        XCTAssertEqual(member.permissions.count, 2)
        XCTAssertFalse(member.permissions.contains("settlement.edit"))
        XCTAssertEqual(TXMemberReadPolicy.label("purchase.create"), "新增采购")
        XCTAssertEqual(TXMemberReadPolicy.label("unknown"), "unknown")
    }
}
