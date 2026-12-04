import Foundation
import SwiftUI

struct TXBookMember: Decodable, Identifiable, Equatable {
    let user_id: String
    let username: String
    let display_name: String
    let role: String
    let permission_template: String
    let permissions: [String]
    let member_revision: String?
    var id: String { user_id }
}

enum TXMemberReadPolicy {
    static func label(_ permission: String) -> String {
        let labels: [String: String] = [
            "home.business.view": "首页经营查看", "purchase.view": "采购查看",
            "purchase.create": "新增采购", "purchase.edit": "采购修改", "purchase.delete": "采购删除",
            "purchase_activity.view": "采购活动查看", "purchase_plan.edit": "采购计划编辑",
            "business.view": "营业查看", "business.edit": "营业编辑",
            "history.view": "历史查看", "stats.view": "经营统计",
            "profit.view": "利润查看", "profit.edit": "利润编辑",
            "settlement.view": "结算查看", "settlement.edit": "结算编辑",
            "report.view": "报表查看", "basic.edit": "基础资料编辑",
            "member.manage": "成员管理", "book.manage": "账本管理"
        ]
        return labels[permission] ?? permission
    }
}

struct TXMemberManagementCapability: Decodable {
    let version: Int
    let book_id: String
    let can_manage: Bool
    let requires_server_confirmation: Bool
    func allows(_ book: String) -> Bool {
        version == 2 && UUID(uuidString: book_id) != nil &&
        book_id.lowercased() == book.lowercased() && can_manage && requires_server_confirmation
    }
}

struct TXMemberManagementPayload: Encodable {
    let username: String?
    let permission_template: String
    let permissions: [String]
    let expected_revision: String?
}

struct TXMemberRemovalPayload: Encodable {
    let expected_revision: String
}

enum TXMemberManagementPolicy {
    static let keys: Set<String> = [
        "home.business.view", "purchase.view", "purchase.create", "purchase.edit", "purchase.delete",
        "purchase_activity.view", "purchase_plan.edit", "business.view", "business.edit",
        "history.view", "stats.view", "profit.view", "profit.edit", "settlement.view",
        "settlement.edit", "report.view", "basic.edit"
    ]
    static let readonly: Set<String> = [
        "home.business.view", "purchase.view", "purchase_activity.view", "business.view",
        "history.view", "stats.view", "profit.view", "settlement.view", "report.view"
    ]
    static func normalized(_ values: Set<String>) -> Set<String> {
        var result = values
        if result.contains("purchase.create") || result.contains("purchase.edit") {
            result.formUnion(["purchase.view", "purchase.create", "purchase.edit"])
        }
        if result.contains("purchase.delete") { result.insert("purchase.view") }
        if result.contains("business.edit") { result.insert("business.view") }
        if result.contains("profit.edit") { result.insert("profit.view") }
        if result.contains("settlement.edit") { result.insert("settlement.view") }
        return result
    }
    static func route(method: String, path: String) -> Bool {
        let p = path.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        guard p.count >= 6, Array(p.prefix(4)) == ["", "api", "v1", "books"],
              UUID(uuidString: p[4]) != nil, p[5] == "members" else { return false }
        if p.count == 6 { return method == "POST" }
        if p.count == 7 {
            return (method == "GET" && p[6] == "management-capabilities") ||
                   (method == "DELETE" && UUID(uuidString: p[6]) != nil)
        }
        return p.count == 8 && method == "PATCH" && UUID(uuidString: p[6]) != nil && p[7] == "permissions"
    }
    static func editable(_ member: TXBookMember) -> Bool {
        UUID(uuidString: member.id) != nil && member.member_revision?.count == 64 && ["EDITOR", "VIEWER"].contains(member.role) &&
        Set(member.permissions).isSubset(of: keys)
    }
}

enum TXMemberManagementChange {
    case invite(String, Set<String>)
    case update(TXBookMember, Set<String>)
    case remove(TXBookMember)

    var valid: Bool {
        switch self {
        case .invite(let name, let permissions):
            return !name.isEmpty && name == name.trimmingCharacters(in: .whitespacesAndNewlines) &&
                permissions.isSubset(of: TXMemberManagementPolicy.keys)
        case .update(let member, let permissions):
            return TXMemberManagementPolicy.editable(member) && permissions.isSubset(of: TXMemberManagementPolicy.keys)
        case .remove(let member):
            return TXMemberManagementPolicy.editable(member)
        }
    }
    func matchesBefore(_ rows: [TXBookMember]) -> Bool {
        switch self {
        case .invite(let name, _): return !rows.contains { $0.username.lowercased() == name.lowercased() }
        case .update(let member, _), .remove(let member):
            return rows.filter { $0.id == member.id }.count == 1 &&
                rows.contains { $0 == member }
        }
    }
    func matchesAfter(_ rows: [TXBookMember]) -> Bool {
        switch self {
        case .invite(let name, let permissions):
            let found = rows.filter { $0.username.lowercased() == name.lowercased() }
            return found.count == 1 && Set(found[0].permissions) == TXMemberManagementPolicy.normalized(permissions)
        case .update(let member, let permissions):
            let found = rows.filter { $0.id == member.id }
            return found.count == 1 && Set(found[0].permissions) == TXMemberManagementPolicy.normalized(permissions)
        case .remove(let member): return !rows.contains { $0.id == member.id }
        }
    }
}

struct TXBookMemberDirectoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var members: [TXBookMember] = []
    @State private var loadedScope = ""
    @State private var loading = false
    @State private var message = ""
    @State private var requestID = UUID()
    @State private var manageScope = ""
    @State private var writing = false
    @State private var editing = false
    @State private var target: TXBookMember?
    @State private var username = ""
    @State private var permissions = TXMemberManagementPolicy.readonly
    @State private var confirmRemove = false
    @State private var removal: TXBookMember?
    private var canManage: Bool {
        manageScope == scope && loadedScope == scope && !loading && !writing &&
        model.selectedBook?.role == "OWNER" && model.account?.systemRole == "USER" &&
        !model.isUsingCachedAuthorization
    }
    private func startEdit(_ member: TXBookMember? = nil) {
        guard canManage, member.map(TXMemberManagementPolicy.editable) ?? true else { return }
        target = member
        username = member?.username ?? ""
        permissions = member.map { Set($0.permissions) } ?? TXMemberManagementPolicy.readonly
        editing = true
    }
    private func submit(_ change: TXMemberManagementChange) async {
        guard canManage, change.valid else { return }
        let original = scope
        writing = true
        var result = "成员权限已更新并核对。"
        do {
            try await model.manageBookMemberV65(change, expectedScope: original)
        } catch {
            result = "操作未确认：请核对刷新后的成员列表，不要直接重复提交。 " + error.localizedDescription
        }
        if scope == original {
            await reload()
            if scope == original { message = result + (loadedScope == original ? "" : " 成员列表读取失败。") }
        }
        writing = false
    }
    private var scope: String { (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") }
    private var accessKey: String { scope + "|" + String(model.isUsingCachedAuthorization) }

    private func reload() async {
        let original = scope
        let id = UUID()
        requestID = id
        loading = true; members = []; loadedScope = ""; manageScope = ""; message = ""
        defer { if requestID == id { loading = false } }
        do {
            let rows = try await model.readBookMembers(expectedScope: original)
            guard original == scope, requestID == id, !Task.isCancelled else { return }
            members = rows; loadedScope = original
            let allowed = await model.canManageBookMembersV65(expectedScope: original)
            guard original == scope, requestID == id, !Task.isCancelled else { return }
            if allowed { manageScope = original }
        } catch {
            guard original == scope, requestID == id, !Task.isCancelled else { return }
            message = error.localizedDescription
        }
    }

    var body: some View {
        List {
            Section {
                Text(model.selectedBook?.name ?? "未选择账本")
                Text("仅展示服务器允许当前账号查看的成员和权限；不代表全部成员。")
                    .font(.caption).foregroundColor(.secondary)
                if loading { ProgressView("读取成员") }
                if writing { ProgressView("服务器确认成员权限") }
                if canManage {
                    Button("邀请账本成员") { startEdit() }
                }
                if !message.isEmpty { Text(message).font(.caption).foregroundColor(.orange) }
            }
            if loadedScope == scope && !model.isUsingCachedAuthorization {
                Section("可见成员 \(members.count) 人") {
                    ForEach(members) { member in
                        NavigationLink(destination: TXBookMemberPermissionView(member: member, expectedScope: scope)) {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(member.display_name.isEmpty ? member.username : member.display_name).font(.subheadline.bold())
                                Text(member.username + " · " + TXBasicDirectoryPolicy.roleLabel(member.role))
                                    .font(.caption).foregroundColor(.secondary)
                            }
                        }
                        if canManage && TXMemberManagementPolicy.editable(member) {
                            HStack {
                                Button("修改权限") { startEdit(member) }.buttonStyle(.borderless)
                                Spacer()
                                Button("移除", role: .destructive) { removal = member; confirmRemove = true }
                                    .buttonStyle(.borderless)
                            }
                        }
                    }
                }
            }
            if canManage {
                Text("成员权限涉及实时授权，需要服务器确认；不会自动重复提交。")
                    .font(.caption).foregroundColor(.secondary)
            }
        }
        .sheet(isPresented: $editing) {
            NavigationView {
                Form {
                    if target == nil {
                        TextField("已注册的账号", text: $username)
                            .textInputAutocapitalization(.never).autocorrectionDisabled()
                    } else {
                        Text(target?.username ?? "")
                    }
                    Section("权限") {
                        Button("全部普通成员权限") { permissions = TXMemberManagementPolicy.keys }
                        Button("仅查看") { permissions = TXMemberManagementPolicy.readonly }
                        ForEach(TXMemberManagementPolicy.keys.sorted(), id: \.self) { key in
                            Toggle(TXMemberReadPolicy.label(key), isOn: Binding(
                                get: { permissions.contains(key) },
                                set: { value in if value { permissions.insert(key) } else { permissions.remove(key) } }
                            ))
                        }
                    }
                    Text("部分编辑权限自动包含对应查看权限；采购新增和修改成组授权。")
                        .font(.caption).foregroundColor(.secondary)
                    Button("确认提交") {
                        let values = TXMemberManagementPolicy.normalized(permissions)
                        let change = target.map { TXMemberManagementChange.update($0, values) } ??
                            .invite(username.trimmingCharacters(in: .whitespacesAndNewlines).lowercased(), values)
                        guard canManage, change.valid else { return }
                        editing = false
                        Task { await submit(change) }
                    }.disabled(!canManage || (target == nil && username.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty))
                }
                .navigationTitle(target == nil ? "邀请成员" : "修改成员权限")
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { editing = false } } }
            }.navigationViewStyle(.stack)
        }
        .confirmationDialog("确认移除账本成员？", isPresented: $confirmRemove, titleVisibility: .visible) {
            Button("确认移除", role: .destructive) {
                if let member = removal { Task { await submit(.remove(member)) } }
                removal = nil
            }
            Button("取消", role: .cancel) { removal = nil }
        } message: { Text("移除后该账号不再拥有本账本的成员权限，不删除历史账目。") }
        .onChange(of: accessKey) { _ in editing = false; confirmRemove = false; removal = nil; manageScope = "" }
        .navigationTitle("账本成员")
        .navigationBarTitleDisplayMode(.inline)
        .task(id: accessKey) { await reload() }
        .refreshable { await reload() }
    }
}

private struct TXBookMemberPermissionView: View {
    @EnvironmentObject private var model: LedgerViewModel
    let member: TXBookMember
    let expectedScope: String
    private var scoped: Bool {
        expectedScope == (model.account?.username ?? "") + "|" + (model.selectedBookID ?? "") &&
        !model.isUsingCachedAuthorization
    }
    var body: some View {
        List {
            if scoped {
                Section("账本角色") {
                    Text(TXBasicDirectoryPolicy.roleLabel(member.role))
                    Text("权限模板：" + member.permission_template).font(.caption)
                }
                Section("当前服务器授权") {
                    ForEach(Array(Set(member.permissions)).sorted(), id: \.self) { key in
                        Label(TXMemberReadPolicy.label(key), systemImage: "checkmark.circle")
                    }
                }
                Text("以上为读取时的权限快照，iOS 云端写入仍须通过独立准入校验。")
                    .font(.caption).foregroundColor(.secondary)
            } else {
                Text("账本或账号已变化，请重新读取成员。").foregroundColor(.orange)
            }
        }
        .navigationTitle("成员权限")
        .navigationBarTitleDisplayMode(.inline)
    }
}
