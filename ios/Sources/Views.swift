import SwiftUI
import UIKit

struct RootView: View {
    @EnvironmentObject private var model: LedgerViewModel

    var body: some View {
        Group {
            if model.account == nil && model.startupLoading {
                VStack(spacing: 12) {
                    Text("天鲜账本").font(.title2.bold())
                    ProgressView()
                    Text("正在恢复账本").font(.caption).foregroundColor(.secondary)
                }.frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if model.account == nil {
                LoginView()
            } else {
                DashboardView()
            }
        }
        .tint(TXTheme.primary)
    }
}

private struct LoginView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var username = ""
    @State private var password = ""

    var body: some View {
        NavigationView {
            Form {
                Section {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("天鲜账本").font(.largeTitle.bold())
                        Text("天鲜果业 · 经营管理").foregroundColor(.secondary)
                    }.padding(.vertical, 10)
                }
                Section("云端账号") {
                    TextField("账号", text: $username)
                        .textContentType(.username)
                        .textInputAutocapitalization(.never)
                        .autocorrectionDisabled()
                    SecureField("密码", text: $password)
                        .textContentType(.password)
                    Text("sync.830888.xyz")
                        .font(.caption).foregroundColor(.secondary)
                }
                Section {
                    Button {
                        Task {
                            await model.signIn(username: username, password: password)
                            password = ""
                        }
                    } label: {
                        HStack {
                            Spacer()
                            if model.isBusy { ProgressView().padding(.trailing, 6) }
                            Text("登录并读取账本")
                            Spacer()
                        }
                    }
                    .disabled(model.isBusy || username.isEmpty || password.isEmpty)
                }
                if let error = model.errorMessage {
                    Section {
                        Text(error).font(.footnote).foregroundColor(.red)
                    }
                }
            }
            .navigationTitle("登录")
        }
        .navigationViewStyle(StackNavigationViewStyle())
    }
}

private struct DashboardView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var selectedTab: TXMainTab = .home
    @State private var keyboardVisible = false
    @State private var cancelHistoryConfirm = false

    var body: some View {
        NavigationView {
            VStack(spacing: 0) {
                Group {
                    switch selectedTab {
                    case .home: HomePage(selectedTab: $selectedTab)
                    case .inventory: TXInventory094Page()
                    case .purchase: PurchaseWorkspaceView()
                    case .business: BusinessPage()
                    case .settlement: SettlementTableView()
                    case .more: MorePage()
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                if !keyboardVisible {
                    if model.rejectedHistoryNotice != nil || model.localWriteSyncIssue != nil {
                        HStack(spacing: 6) {
                            if let issue = model.rejectedHistoryNotice ?? model.localWriteSyncIssue {
                                Label(issue, systemImage: "exclamationmark.icloud")
                                    .font(.caption2).foregroundColor(.orange).lineLimit(3)
                            }
                            Spacer(minLength: 4)
                            if model.rejectedHistoryNotice != nil {
                                Button("知道了") { model.acknowledgeRejectedHistoryNotice() }.font(.caption.bold())
                            } else {
                                Button("重试") { model.requestLocalWriteSync() }
                                    .font(.caption.bold()).disabled(model.localWriteSyncBusy)
                            }
                            if model.canCancelLocalHistory {
                                Button("取消修改") { cancelHistoryConfirm = true }
                                    .font(.caption).foregroundColor(.secondary)
                            }
                        }.padding(.horizontal, 9).padding(.vertical, 5)
                    }
                    TXMainNavigationBar(selected: $selectedTab)
                        .disabled(model.inlineLedgerEditing)
                }
            }
            // The dashboard owns its own compact header. Do not reserve
            // a second iOS navigation bar / white safe-area region above it.
            .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
            .navigationBarHidden(true)
            .alert("取消本机待同步历史修改？", isPresented: $cancelHistoryConfirm) {
                Button("取消修改", role: .destructive) { model.cancelLocalHistory() }
                Button("保留", role: .cancel) {}
            } message: { Text("仅删除尚未发送或已被服务器明确拒绝的本机修改，不删除云端原记录。") }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillShowNotification)) { _ in
                keyboardVisible = true
            }
            .onReceive(NotificationCenter.default.publisher(for: UIResponder.keyboardWillHideNotification)) { _ in
                keyboardVisible = false
            }
            .onChange(of: model.isBusy) { busy in
                if !busy { model.requestLocalWriteSync() }
            }
            .onChange(of: model.isCustomerBusy) { busy in
                if !busy { model.requestLocalWriteSync() }
            }
            .onChange(of: selectedTab) { tab in
                if tab != .purchase && tab != .more {
                    model.workDate = TXWorkDayPolicy.clamped(model.workDate, allowFuture: false)
                }
            }
        }
        .navigationViewStyle(StackNavigationViewStyle())
        .background(Color(UIColor.systemGroupedBackground).ignoresSafeArea())
    }

}

private struct HomePage: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Binding var selectedTab: TXMainTab
    @State private var preferences = TXHomePreferences()
    @State private var loadedPreferencesKey = ""
    @State private var settingsRequest: SettingsRequest?
    @State private var profitReport: TXInventory096Analysis.Report?
    @State private var readout: TXHomeReadout?
    @State private var profitReportKey = ""
    private struct SettingsRequest: Identifiable {
        let id: String
        let draft: TXHomePreferences
    }

    private var preferenceKey: String {
        guard let account = model.account?.username, let book = model.selectedBookID else { return "" }
        return TXHomePreferences.key(account: account, book: book)
    }
    private var display: TXHomePreferences {
        loadedPreferencesKey == preferenceKey ? preferences : TXHomePreferences()
    }
    private var today: String { BusinessDates.key(model.workDate) }
    private var reportKey: String { [model.account?.username ?? "", model.selectedBookID ?? "", today, String(model.currentCursor), String(model.lastSyncAt?.timeIntervalSince1970 ?? 0)].joined(separator: "|") }
    private var report: TXInventory096Analysis.Report? { profitReportKey == reportKey ? profitReport : nil }
    private var currentReadout: TXHomeReadout? { profitReportKey == reportKey ? readout : nil }
    private var estimate: String {
        guard let r = report else { return "—" }
        if !r.issues.isEmpty { return "待核对" }
        if !r.hasAvailable { return "—" }
        if r.missingAvailable > 0 { return "缺资料\(r.missingAvailable)种" }
        return r.knownAvailable.formatted(.number.precision(.fractionLength(0)))
    }
    private func money(_ n: Double) -> String { n.formatted(.number.precision(.fractionLength(0...2))) }

    private func showSettings() {
        guard !preferenceKey.isEmpty, !model.inlineLedgerEditing else { return }
        settingsRequest = SettingsRequest(id: preferenceKey, draft: display)
    }

    private var brandHeader: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                Menu {
                    ForEach(model.books.filter(\.isAvailable)) { book in
                        Button { model.selectBook(book.id) } label: {
                            if model.selectedBookID == book.id {
                                Label(book.name, systemImage: "checkmark")
                            } else { Text(book.name) }
                        }
                    }
                } label: {
                    Label(model.selectedBook?.name ?? "无可用账本", systemImage: "book.closed")
                        .font(.caption.bold()).lineLimit(1)
                    Image(systemName: "chevron.down").font(.caption2)
                }
                .disabled(model.inlineLedgerEditing || model.isBusy || model.isCustomerBusy)
                if model.selectedBook?.name.hasPrefix("iOS_TEST_") == true {
                    Text("测试账本").font(.caption2.bold()).foregroundColor(.yellow)
                }
                Spacer(minLength: 4)
                Button(action: showSettings) { Image(systemName: "gearshape").font(.title3).padding(4) }
                    .accessibilityLabel("首页设置").disabled(preferenceKey.isEmpty)
            }
            Text(display.title).font(.system(size: 24, weight: .bold)).lineLimit(1).minimumScaleFactor(0.65)
            if !display.subtitle.isEmpty {
                Text(display.subtitle).font(.caption).lineLimit(2)
            }
            HStack {
                Spacer()
                if display.fruitIcons { Text("🍇🍊🍓").font(.subheadline) }
                if !display.tagline.isEmpty { Text(display.tagline).font(.caption2).lineLimit(1) }
            }
        }
        .foregroundColor(.white).tint(.white)
        .padding(.horizontal, 14).padding(.vertical, 9)
        .frame(maxWidth: .infinity, minHeight: 112, alignment: .leading)
        .background {
            GeometryReader { geometry in
                ZStack {
                    LinearGradient(colors: [Color(red: 0.04, green: 0.43, blue: 0.23),
                        Color(red: 0.08, green: 0.56, blue: 0.32)], startPoint: .topLeading, endPoint: .bottomTrailing)
                    if let bytes = display.background, let image = UIImage(data: bytes) {
                        Image(uiImage: image).resizable().scaledToFill()
                            .frame(width: geometry.size.width, height: geometry.size.height).clipped()
                        Color.black.opacity(0.32)
                    }
                }
            }
        }.clipped()
    }

    private func customerCounts(_ summary: TXHomeReadout) -> some View {
        let totalText: String
        if let fresh = summary.newCustomers, let returning = summary.oldCustomers {
            let total: Int64 = fresh + returning
            totalText = String(total) + "人"
        } else {
            totalText = "—"
        }
        let freshText = summary.newCustomers.map { String($0) } ?? "—"
        let returningText = summary.oldCustomers.map { String($0) } ?? "—"
        let splitText = "新 " + freshText + " · 老 " + returningText
        return HStack(spacing: 6) {
            Label("客户", systemImage: "person.2").font(.caption.bold())
            Text(totalText).font(.subheadline.bold()).foregroundColor(TXTheme.primary)
            Spacer(minLength: 3)
            Text(splitText)
                .font(.caption).foregroundColor(.secondary).lineLimit(1).minimumScaleFactor(0.75)
        }.padding(9).background(Color.secondary.opacity(0.06), in: RoundedRectangle(cornerRadius: 8))
        .accessibilityHint("营业记录已保存的手工人数，缺失不视为零")
    }

    private func dailyCard(_ summary: TXHomeReadout) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(summary.daily.isEmpty ? "当日未记录位置" : Array(Set(summary.daily.map(\.storeName))).sorted().joined(separator: " · "),
                  systemImage: "mappin").font(.caption).foregroundColor(.secondary).lineLimit(2)
            HStack(spacing: 8) {
                TXHomeMetric(title: "营业额", value: summary.daily.isEmpty ? "—" : money(summary.daily.reduce(0) { $0 + $1.revenue }), tint: .orange, symbol: "wallet.pass")
                TXHomeMetric(title: "采购金额", value: money(summary.purchases), tint: .blue, symbol: "cart")
            }
            HStack(spacing: 8) {
                TXHomeMetric(title: "实际利润", value: report?.recordedProfit.map { money($0) } ?? "—", tint: .green, symbol: "checkmark.circle")
                NavigationLink(destination: TXInventory096Detail(initialDate: model.workDate)) {
                    TXHomeMetric(title: "预估利润 ›", value: estimate, tint: .purple, symbol: "plus.forwardslash.minus")
                }.buttonStyle(.plain)
            }
            if report?.hasLocal == true {
                Text("预估含本地草稿 · 未同步").font(.caption2).foregroundColor(.orange)
            }
            customerCounts(summary)
        }
    }

    private var shortcuts: some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack {
                Text("快捷操作").font(.headline)
                Spacer()
                Button("编辑", action: showSettings).font(.caption).disabled(preferenceKey.isEmpty)
            }
            if display.shortcuts.isEmpty {
                Text("暂未设置首页快捷操作").font(.caption).foregroundColor(.secondary)
            } else {
                LazyVGrid(columns: Array(repeating: GridItem(.flexible(), spacing: 7), count: 4), spacing: 7) {
                    ForEach(Array(display.shortcuts.enumerated()), id: \.element) { index, item in
                        NavigationLink(destination: item.destination(date: model.workDate)) {
                            VStack(spacing: 5) {
                                Image(systemName: item.symbol).font(.system(size: 19, weight: .medium))
                                    .foregroundColor([Color.green, .orange, .blue, .purple][index % 4])
                                Text(item.title).font(.caption2.bold()).foregroundColor(.primary)
                                    .lineLimit(1).minimumScaleFactor(0.65)
                            }.frame(maxWidth: .infinity, minHeight: 52)
                            .background([Color.green, .orange, .blue, .purple][index % 4].opacity(0.10), in: RoundedRectangle(cornerRadius: 9))
                        }.buttonStyle(.plain)
                    }
                }
            }
        }
    }

    private var homeCustomerSummary: some View {
        let receipts = model.customerSnapshot.selected(dateStart: today, dateEnd: today)
        let summary = model.customerSnapshot.summary(receipts)
        let observed = model.customerSyncedAt != nil && !receipts.isEmpty
        return VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text("客户收款").font(.headline)
                Spacer()
                NavigationLink(destination: CustomerInsightsView(initialDate: today)) { Text("客户分析 ›").font(.caption) }
            }
            HStack(spacing: 5) {
                TXCompactMetric(title: "付款笔数", value: observed ? String(summary.paymentCount) : "—", tint: .blue)
                TXCompactMetric(title: "电子收款", value: observed ? money(summary.amount) : "—", tint: .green)
                TXCompactMetric(title: "笔均收款", value: observed ? money(summary.average) : "—", tint: .orange)
            }
            if !observed {
                Text("尚无本日有效已导入账单").font(.caption2).foregroundColor(.secondary)
            } else if model.customerError != nil || !model.customerAPIAvailable || model.isUsingCachedAuthorization {
                Text("显示上次同步账单").font(.caption2).foregroundColor(.orange)
            }
        }.padding(9).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
    }


    private func trends(_ summary: TXHomeReadout) -> some View {
        VStack(alignment: .leading, spacing: 7) {
            HStack {
                Text("最近7天营业额趋势").font(.subheadline.bold())
                Spacer()
                NavigationLink(destination: BusinessStatsView(initialDate: model.workDate)) { Text("详情 ›").font(.caption) }
            }
            TXHomeWeekLine(days: summary.days, values: summary.trend)
        }.padding(10).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
    }

    private func rankings(_ summary: TXHomeReadout) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("\(BusinessDates.calendar.component(.month, from: model.workDate))月营业额前三").font(.subheadline.bold())
                Spacer()
                NavigationLink(destination: BusinessStatsView(initialDate: model.workDate)) { Text("详情 ›").font(.caption) }
            }
            ForEach(Array(summary.rankings.enumerated()), id: \.element.id) { index, rank in
                HStack {
                    Text(String(index + 1) + ".").font(.caption.bold()).foregroundColor(.secondary)
                    Text(rank.name).font(.subheadline).lineLimit(1)
                    Spacer()
                    Text(money(rank.amount)).font(.subheadline.bold()).monospacedDigit()
                }
            }
        }.padding(10).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 8) {
                brandHeader
                WeatherHomeSummary().padding(.horizontal, 9)
                VStack(alignment: .leading, spacing: 8) {
                    TXDayBar(date: $model.workDate, label: "经营日期", allowFuture: false)
                    HStack {
                        Text(today == BusinessDates.key(Date()) ? "今日经营" : "当日经营").font(.headline)
                        Spacer()
                        TXCoreSyncControl()
                    }
                    if model.lastSyncAt == nil {
                        EmptyStateView(title: "尚未读取云端账本", icon: "icloud.and.arrow.down",
                                       detail: "点击同步状态刷新；首次成功后可离线查看")
                    } else if let summary = currentReadout {
                        dailyCard(summary)
                    } else {
                        ProgressView("正在读取经营摘要").font(.caption)
                    }
                }.padding(10).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 12))
                    .padding(.horizontal, 9)
                if model.lastSyncAt != nil {
                    if model.v69DedicatedTestBook {
                        TXV69ReadRulePanel(date: today, showSavedShares: true).padding(.horizontal, 9)
                    }
                    homeCustomerSummary.padding(.horizontal, 9)
                    shortcuts.padding(.horizontal, 9)
                    if let summary = currentReadout {
                        trends(summary).padding(.horizontal, 9)
                        if !summary.rankings.isEmpty { rankings(summary).padding(.horizontal, 9) }
                    }
                    DisclosureGroup("库存与利润明细") {
                        TXInventory096Overview(date: today, compact: true)
                    }.font(.caption).padding(.horizontal, 12)
                }
            }.padding(.bottom, 10)
        }
        .background(Color(UIColor.systemGroupedBackground))
        .task(id: preferenceKey) {
            let key = preferenceKey
            preferences = TXHomePreferences.load(key: key)
            loadedPreferencesKey = key
        }
        .onChange(of: preferenceKey) { _ in settingsRequest = nil }
        .sheet(item: $settingsRequest) { request in
            TXHomeSettingsView(draft: request.draft) { value in
                guard request.id == preferenceKey else { return }
                value.save(key: request.id)
                preferences = value
                loadedPreferencesKey = request.id
            }
        }
        .task(id: reportKey) {
            let key = reportKey
            guard model.lastSyncAt != nil else {
                readout = nil; profitReport = nil; profitReportKey = ""; return
            }
            let summary = TXHomeReadout(snapshot: model.snapshot, date: model.workDate)
            let profit = TXInventory096Readout.report(model, date: today)
            guard key == reportKey, !Task.isCancelled else { return }
            readout = summary
            profitReport = profit
            profitReportKey = key
        }
    }
}

private struct TXHomeMetric: View {
    let title: String
    let value: String
    let tint: Color
    let symbol: String
    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            Label(title, systemImage: symbol).font(.caption).foregroundColor(.secondary)
                .lineLimit(1).minimumScaleFactor(0.75)
            Text(value).font(.title2.bold()).foregroundColor(tint).monospacedDigit()
                .lineLimit(1).minimumScaleFactor(0.55)
        }.frame(maxWidth: .infinity, minHeight: 57, alignment: .leading)
            .padding(9).background(tint.opacity(0.10), in: RoundedRectangle(cornerRadius: 10))
            .accessibilityElement(children: .combine)
    }
}

private struct TXHomeWeekLine: View {
    let days: [String]
    let values: [Double?]
    @Environment(\.sizeCategory) private var sizeCategory
    var body: some View {
        if sizeCategory.isAccessibilityCategory {
            VStack(alignment: .leading, spacing: 4) {
                ForEach(days.indices, id: \.self) { i in
                    HStack {
                        Text(String(days[i].dropFirst(5)))
                        Spacer()
                        Text(values[i].map { $0.formatted(.number.precision(.fractionLength(0...2))) } ?? "—")
                    }.font(.caption)
                }
            }
        } else {
            VStack(spacing: 3) {
                GeometryReader { geometry in
                    let width = geometry.size.width
                    let height = geometry.size.height
                    let highest = max(1, values.compactMap { $0 }.max() ?? 0)
                    let lowest = min(0, values.compactMap { $0 }.min() ?? 0)
                    let step = width / CGFloat(max(1, days.count))
                    let points: [CGPoint?] = values.enumerated().map { i, amount in
                        amount.map { CGPoint(x: (CGFloat(i) + 0.5) * step,
                            y: 20 + CGFloat((highest - $0) / (highest - lowest)) * max(1, height - 28)) }
                    }
                    ZStack {
                        Path { path in
                            for ratio in [0.0, 0.5, 1.0] {
                                let y = 20 + CGFloat(ratio) * max(1, height - 28)
                                path.move(to: CGPoint(x: 0, y: y))
                                path.addLine(to: CGPoint(x: width, y: y))
                            }
                        }.stroke(Color.secondary.opacity(0.15), lineWidth: 1)
                        Path { path in
                            var connected = false
                            for point in points {
                                guard let point else { connected = false; continue }
                                if connected { path.addLine(to: point) } else { path.move(to: point) }
                                connected = true
                            }
                        }.stroke(TXTheme.primary, style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
                        ForEach(days.indices, id: \.self) { i in
                            if let point = points[i], let amount = values[i] {
                                Circle().fill(TXTheme.primary).frame(width: 6, height: 6).position(point)
                                Text(amount.formatted(.number.precision(.fractionLength(0))))
                                    .font(.system(size: 9, weight: .semibold)).lineLimit(1).minimumScaleFactor(0.5)
                                    .frame(width: step).position(x: point.x, y: max(7, point.y - 12))
                            }
                        }
                    }
                }.frame(height: 112)
                HStack(spacing: 0) {
                    ForEach(days.indices, id: \.self) { i in
                        Text(String(days[i].dropFirst(5))).font(.caption2)
                            .lineLimit(1).minimumScaleFactor(0.65).frame(maxWidth: .infinity)
                            .accessibilityLabel(days[i] + " 营业额 " + (values[i].map { String($0) } ?? "无记录"))
                    }
                }
            }
        }
    }
}

private struct BusinessDraftDisplayRow: Identifiable {
    let draft: BusinessLocalDraft
    let status: BusinessDraftWorkflowPolicy.CloudState
    var id: String { draft.id }
}

private struct BusinessPage: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var period = "单日"
    private var selectedDate: Date { get { model.workDate } nonmutating set { model.workDate = newValue } }
    @State private var position = ""
    @State private var searchText = ""
    @State private var visibleDays = 14
    @State private var showFilters = false
    @State private var showBusinessInventory = false
    @State private var showBusinessRecovery = false
    @State private var showLocalEntry = false
    @State private var preferredStoreID: String?
    @State private var entryAccount = ""
    @State private var entryBookID = ""
    @State private var entryRevision = 0
    @State private var v2EditorScope: TXBusinessV2EditorScope?
    @State private var existingRecordID: String?
    @State private var existingDeleteMode = false
    @State private var preferredFormalMode: TXFormalBusinessWorkspaceMode?
    @State private var checkingBusinessEntry = false
    @State private var businessEntryMessage = ""
    private var v2Ready: Bool { model.businessV2LocalEntryAllowed }

    private var selectedKey: String { BusinessDates.key(selectedDate) }
    private var startingKey: String {
        switch period {
        case "近7天": return BusinessDates.daysAgo(6, from: selectedDate)
        case "近30天": return BusinessDates.daysAgo(29, from: selectedDate)
        case "全部": return "0000-00-00"
        default: return selectedKey
        }
    }

    private var rows: [StoreDailyRow] {
        let start = startingKey, end = selectedKey
        return model.snapshot.business.filter { row in
            (period == "全部" || (row.date >= start && row.date <= end)) &&
            (position.isEmpty || row.storeName == position) &&
            (searchText.isEmpty || row.storeName.localizedCaseInsensitiveContains(searchText) ||
             row.date.contains(searchText))
        }
    }

    private var localDrafts: [BusinessLocalDraft] {
        guard let account = model.account?.username, let book = model.selectedBookID else { return [] }
        return BusinessLocalDraftStore.load(account: account, bookID: book)
            .filter { $0.date == selectedKey }
    }

    private var draftStatusRows: [BusinessDraftDisplayRow] {
        let drafts = localDrafts
        guard !drafts.isEmpty else { return [] }
        let outbox: BusinessCommitOutbox
        do { outbox = try BusinessCommitOutbox() }
        catch {
            return drafts.map {
                BusinessDraftDisplayRow(draft: $0, status: .unsafeToRead)
            }
        }
        return drafts.map { draft in
            let state: BusinessDraftWorkflowPolicy.CloudState
            do {
                let attempt = try outbox.load(
                    id: draft.id, account: model.account?.username ?? "",
                    bookID: model.selectedBookID ?? "")
                state = BusinessDraftWorkflowPolicy.status(
                    draft: draft, events: Array(model.snapshot.records.values),
                    attempt: attempt,
                    cloudSnapshotReady: model.lastSyncAt != nil &&
                        !model.isUsingCachedAuthorization)
            } catch {
                state = .unsafeToRead
            }
            return BusinessDraftDisplayRow(draft: draft, status: state)
        }
    }

    private var grouped: [DayRows<StoreDailyRow>] {
        DayRows<StoreDailyRow>.grouping(rows, date: { $0.date })
    }

    // Respect the selected location filter when entering a new business
    // record, but only if the cloud location has an unambiguous identity.
    private var filteredStoreID: String? {
        guard !position.isEmpty else { return nil }
        let found = model.localEntryStores.filter { $0.name == position }
        return found.count == 1 ? found[0].id : nil
    }

    private var filteredDayAlreadyRecorded: Bool {
        !position.isEmpty && model.snapshot.business.contains {
            $0.date == selectedKey && $0.storeName == position
        }
    }

    // Existing positions stay read-only; a day with other unrecorded positions
    // must still be able to accept new business through the original paths.
    private var allKnownStoresRecorded: Bool {
        let stores = model.localEntryStores
        let day = selectedKey
        let recorded = Set(model.snapshot.business.filter { $0.date == day }.map(\.storeName))
        let savedLocal = Set(model.localQueuedBusiness.filter { $0.scope.date == day }.map(\.scope.storeID))
        return !stores.isEmpty && stores.allSatisfy { recorded.contains($0.name) || savedLocal.contains($0.id) }
    }

    private var canEnterBusiness: Bool {
        guard let book = model.selectedBook, book.isAvailable, model.account != nil else { return false }
        return ["OWNER", "SUPERADMIN", "EDITOR"].contains(book.role.uppercased())
    }

    private func openBusinessEditor(storeID: String?) {
        guard canEnterBusiness, !model.inlineLedgerEditing,
              let account = model.account?.username, let bookID = model.selectedBookID else { return }
        preferredStoreID = storeID
        entryAccount = account
        entryBookID = bookID
        model.inlineBusinessEditing = true
        showLocalEntry = true
    }

    private func openNewBusinessEditor() async {
        guard canEnterBusiness, !model.inlineLedgerEditing, !checkingBusinessEntry else { return }
        let originalBook = model.selectedBookID, originalAccount = model.account?.username
        let originalDate = selectedKey, originalPosition = position
        checkingBusinessEntry = true
        businessEntryMessage = ""
        defer { checkingBusinessEntry = false }
        do {
            let allowed = try await model.refreshBusinessV2ForEntry()
            guard originalBook == model.selectedBookID, originalAccount == model.account?.username,
                  originalDate == selectedKey, originalPosition == position,
                  !model.inlineLedgerEditing else { return }
            if allowed {
                let available = Set(v2NewStores)
                let stores = model.localEntryStores.filter { available.contains($0.id) }
                if stores.count == 1, let store = stores.first {
                    openV2(storeID: store.id, name: store.name)
                } else if stores.isEmpty {
                    businessEntryMessage = "没有可新增的位置，请检查当天记录或恢复原草稿。"
                } else {
                    businessEntryMessage = "凌晨收款已启用，请选择营业位置。"
                }
            } else {
                businessEntryMessage = "当前账号未获凌晨收款授权；仅可录入普通营业。"
                // The legacy V1 editor must never be handed an unconfirmed location.
                let confirmedStoreID = filteredStoreID.flatMap { id in
                    model.snapshot.testStores.contains(where: { $0.id == id }) ? id : nil
                }
                openBusinessEditor(storeID: filteredDayAlreadyRecorded ? nil : confirmedStoreID)
            }
        } catch {
            businessEntryMessage = "无法确认凌晨收款权限，请同步后重试。"
        }
    }

    private func closeBusinessEditor(_ day: Date) {
        if model.account?.username == entryAccount && model.selectedBookID == entryBookID {
            selectedDate = day
        }
        showLocalEntry = false
        model.inlineBusinessEditing = false
        entryRevision += 1
    }

    private func openExistingRecord(_ row: StoreDailyRow) {
        guard !model.inlineLedgerEditing, let day = BusinessDates.parse(row.date),
              model.selectedBookID != nil, model.account != nil else { return }
        selectedDate = day
        period = "单日"
        position = ""
        searchText = ""
        existingDeleteMode = false
        preferredFormalMode = nil
        existingRecordID = row.id
        model.inlineBusinessEditing = true
    }

    private func requestDeleteRecord(_ row: StoreDailyRow) {
        guard !model.inlineLedgerEditing,
              !model.isUsingCachedAuthorization,
              model.cachedV33Allows("business_linked_delete_v62") ||
              (model.cachedV33Allows("business_history") && BusinessCorrectionEntryPolicy.allowed(book: model.selectedBook,
                record: model.snapshot.records["store_daily_record|" + row.id], events: Array(model.snapshot.records.values),
                cachedAuthorization: model.isUsingCachedAuthorization)) else { return }
        openExistingRecord(row)
        if existingRecordID == row.id { existingDeleteMode = true }
    }

    private func closeExistingRecord() {
        preferredFormalMode = nil
        existingDeleteMode = false
        existingRecordID = nil
        model.inlineBusinessEditing = false
        entryRevision += 1
    }

    private func openV2(storeID: String, name: String) {
        guard canEnterBusiness, !model.inlineLedgerEditing, let account = model.account?.username,
              let book = model.selectedBookID else { return }
        model.inlineBusinessEditing = true
        v2EditorScope = TXBusinessV2EditorScope(account: account, book: book,
            date: selectedKey, storeID: storeID, storeName: name)
    }
    // Transition only to the exact saved, read-back record in this scope.
    // The existing V57 editor remains responsible for authorization,
    // revision checks, explicit confirmation and its own readback.
    private func enterCountsAfterV2(_ recordID: String, scope: TXBusinessV2EditorScope) {
        guard v2EditorScope == scope, scope.permits(model.account, model.selectedBook) else { return }
        guard recordID == BusinessUploadPolicy.androidSyncID(date: scope.date, storeSyncID: scope.storeID),
              let row = model.snapshot.business.first(where: { $0.id == recordID && $0.date == scope.date }),
              model.cachedV33Allows("business_counts_v57") else { closeV2(); return }
        closeV2()
        openExistingRecord(row)
        if existingRecordID == recordID { preferredFormalMode = .counts }
    }

    private func closeV2() {
        v2EditorScope = nil
        model.inlineBusinessEditing = false
        entryRevision += 1
    }
    private var v2LocalStores: [String] {
        guard let account = model.account?.username, let book = model.selectedBookID,
              let outbox = try? TXBusinessV2Outbox() else { return [] }
        return model.localBusinessRecoveryStores(date: selectedKey).compactMap { store in
            let scope = TXBusinessV2EditorScope(account: account, book: book, date: selectedKey, storeID: store.id, storeName: store.name)
            do {
                if try outbox.load(scope) != nil { return store.id }
                if try TXBusinessV2DraftStore.load(scope) != nil { return store.id }
                return nil
            } catch { return store.id } // Recovery must remain accessible even for unreadable local data.
        }
    }
    private var v2NewStores: [String] {
        let local = Set(v2LocalStores)
        let day = selectedKey
        let recorded = Set(model.snapshot.business.filter { $0.date == day }.map(\.storeName))
        let drafts = Set(localDrafts.map(\.storeID))
        let filter = filteredStoreID
        return model.localEntryStores.filter { store in
            (filter == nil || filter == store.id) &&
            !recorded.contains(store.name) && !drafts.contains(store.id) && !local.contains(store.id)
        }.map(\.id)
    }
    private var v2EntryMenu: some View {
        let available = Set(v2NewStores)
        let stores = model.localEntryStores.filter { available.contains($0.id) }
        return Group {
            if stores.count == 1, let store = stores.first {
                Button {
                    openV2(storeID: store.id, name: store.name)
                } label: {
                    Label("新增营业记录", systemImage: "plus").font(.subheadline.bold()).lineLimit(1)
                        .frame(maxWidth: .infinity, minHeight: 42)
                }
            } else {
                Menu {
                    ForEach(stores) { store in
                        Button(store.name) { openV2(storeID: store.id, name: store.name) }
                    }
                } label: {
                    Label("新增营业记录", systemImage: "plus").font(.subheadline.bold()).lineLimit(1)
                        .frame(maxWidth: .infinity, minHeight: 42)
                }
            }
        }
        .buttonStyle(.bordered)
        .disabled(available.isEmpty || !canEnterBusiness)
    }

    private func moveDay(_ offset: Int) {
        selectedDate = BusinessDates.calendar.date(byAdding: .day, value: offset, to: selectedDate)
            ?? selectedDate
        visibleDays = 14
    }

    private var businessSummary: some View {
        let pending = queuedBusinessRows
        let estimated = pending.compactMap { pendingRevenue($0) }
        let total = sum(rows, \.revenue) + estimated.reduce(0, +)
        return VStack(alignment: .leading, spacing: 3) {
            HStack(spacing: 6) {
                TXCompactMetric(title: pending.isEmpty ? (period == "单日" ? "当天营业额" : "营业额") : "营业额（含本机预估）",
                    value: total.formatted(.number.precision(.fractionLength(2))), tint: .green)
                TXCompactMetric(title: "已存利润",
                    value: sum(rows, \.profit).formatted(.number.precision(.fractionLength(2))), tint: .orange)
            }
            if estimated.count < pending.count {
                Text("部分本机营业的凌晨收款或记录归属待核对，未计入上方金额。")
                    .font(.caption2).foregroundColor(.secondary)
            }
        }
    }

    @ViewBuilder private var businessPositionBar: some View {
        Group {
            if model.localEntryStores.isEmpty {
                Text("没有启用的营业位置").font(.caption).foregroundColor(.secondary)
            } else if allKnownStoresRecorded {
                Label("当天已全部录入", systemImage: "checkmark.circle.fill")
                    .font(.caption).foregroundColor(.green)
            } else if v2Ready {
                if !v2NewStores.isEmpty { v2EntryMenu }
            } else {
                Button {
                    Task { await openNewBusinessEditor() }
                } label: {
                    Label(checkingBusinessEntry ? "正在确认营业权限" : "新增营业记录", systemImage: "plus")
                        .font(.subheadline.bold())
                        .frame(maxWidth: .infinity, minHeight: 42)
                }
                .buttonStyle(.bordered)
                .disabled(!canEnterBusiness || checkingBusinessEntry)
            }
        }
        .frame(maxWidth: .infinity)
        if !businessEntryMessage.isEmpty {
            Text(businessEntryMessage).font(.caption2).foregroundColor(.secondary)
        }
    }

    @ViewBuilder private var businessRecoverySection: some View {
        let recoverable = Set(v2LocalStores)
        if canEnterBusiness && !recoverable.isEmpty {
            DisclosureGroup(isExpanded: $showBusinessRecovery) {
                VStack(alignment: .leading, spacing: 7) {
                    Text("仅用于继续未完成录入或核对保存结果；已保留的原操作不会自动删除。").font(.caption2).foregroundColor(.secondary)
                    ForEach(model.localBusinessRecoveryStores(date: selectedKey).filter { recoverable.contains($0.id) }) { store in
                        Button { openV2(storeID: store.id, name: store.name) } label: {
                            HStack { Text(store.name); Spacer(); Text("继续／核对"); Image(systemName: "chevron.right") }
                        }.font(.caption)
                    }
                }.padding(.top, 5)
            } label: {
                Text("营业记录恢复").font(.caption).foregroundColor(.secondary)
            }.padding(.vertical, 4)
        }
    }

    private var businessFilters: some View {
        DisclosureGroup(isExpanded: $showFilters) {
            VStack(spacing: 8) {
                Picker("日期范围", selection: $period) {
                    Text("单日").tag("单日")
                    Text("近7天").tag("近7天")
                    Text("近30天").tag("近30天")
                    Text("全部").tag("全部")
                }
                .pickerStyle(.segmented)
                .onChange(of: period) { _ in visibleDays = 14 }
                Picker("位置", selection: $position) {
                    Text("全部位置").tag("")
                    ForEach(model.snapshot.locations, id: \.self) { Text($0).tag($0) }
                }.pickerStyle(.menu)
                SearchField(placeholder: "搜索日期或位置", text: $searchText)
            }
            .padding(.top, 7)
        } label: {
            HStack {
                Label("筛选与历史", systemImage: "line.3.horizontal.decrease")
                Spacer()
                Text("\(rows.count) 条记录")
                    .font(.caption).foregroundColor(.secondary)
            }
            .font(.caption)
        }
    }

    @ViewBuilder private var businessDraftSection: some View {
        if draftStatusRows.contains(where: { $0.status.needsAttention }) {
            VStack(alignment: .leading, spacing: 7) {
                Label("待处理营业",
                      systemImage: "square.and.pencil")
                    .font(.subheadline.bold()).foregroundColor(.orange)
                ForEach(draftStatusRows.filter { $0.status.needsAttention }) { item in
                    Button {
                        openBusinessEditor(storeID: item.draft.storeID)
                    } label: {
                        HStack(spacing: 8) {
                            VStack(alignment: .leading, spacing: 3) {
                                Text(item.draft.storeName)
                                    .foregroundColor(.primary)
                                Text(item.status.label)
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                            Spacer()
                            Image(systemName: "chevron.right")
                        }
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(7)
            .background(Color(UIColor.secondarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 8))
            .id(entryRevision)
        }
    }

    private func businessChannelText(_ row: StoreDailyRow) -> String? {
        guard let event = model.snapshot.records["store_daily_record|" + row.id],
              let wx = event.payload["wechat_income"]?.decimal,
              let ali = event.payload["alipay_income"]?.decimal,
              let cash = event.payload["cash_income"]?.decimal else { return nil }
        let channels = "微信 " + wx.formatted(.number) + " · 支付宝 " + ali.formatted(.number) + " · 现金 " + cash.formatted(.number)
        let splits = TestBusinessSplitInput.from(event)
        let people = splits.compactMap { split -> String? in
            guard let w = Double(split.wechat), let a = Double(split.alipay), let c = Double(split.cash) else { return nil }
            return split.partnerName + " " + (w + a + c).formatted(.number.precision(.fractionLength(2)))
        }
        return people.isEmpty ? channels : channels + " · " + people.joined(separator: " / ")
    }

    private func businessHistoryRow(_ row: StoreDailyRow) -> some View {
        let canDelete = !model.isUsingCachedAuthorization &&
            (model.cachedV33Allows("business_linked_delete_v62") ||
             (model.selectedBook?.name.hasPrefix("iOS_TEST_") == true && model.cachedV33Allows("business_history")))
        return HStack(alignment: .top, spacing: 5) {
            VStack(alignment: .leading, spacing: 6) {
                HStack(spacing: 5) {
                    Text(row.storeName).font(.headline).foregroundColor(.primary)
                    Spacer(minLength: 3)
                    Text("营业额 " + row.revenue.formatted(.number.precision(.fractionLength(2))))
                        .font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                        .lineLimit(1).minimumScaleFactor(0.75)
                }
                if let channels = businessChannelText(row) {
                    Text(channels).font(.caption).foregroundColor(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
                if existingRecordID == row.id {
                    Text("已载入此营业记录 · 在下方核对或修改")
                        .font(.caption).foregroundColor(TXTheme.primary)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .txHistoryPress(canDelete: canDelete, edit: { openExistingRecord(row) },
                            delete: { requestDeleteRecord(row) })
            .disabled(model.inlineLedgerEditing)
            TXBusinessCustomerShortcut(recordSyncID: row.id).disabled(model.inlineLedgerEditing)
        }
        .padding(10)
        .background(existingRecordID == row.id ? Color.green.opacity(0.10) : TXTheme.header,
                    in: RoundedRectangle(cornerRadius: 12))
    }

    private var queuedBusinessRows: [TXBusinessV2QueuedIntent] {
        model.localQueuedBusiness.filter { intent in
            intent.scope.permits(model.account, model.selectedBook) &&
            (period == "全部" || (intent.scope.date >= startingKey && intent.scope.date <= selectedKey)) &&
            (position.isEmpty || intent.scope.storeName == position) &&
            (searchText.isEmpty || intent.scope.storeName.localizedCaseInsensitiveContains(searchText) ||
             intent.scope.date.contains(searchText)) &&
            TXLocalBusinessDisplayPolicy.includes(intent, knownVersions: model.snapshot.versions)
        }
    }

    private func pendingRevenue(_ intent: TXBusinessV2QueuedIntent) -> Double? {
        // A legacy same-name row is not evidence of the same identity. Keep
        // the local request accessible, but never add an ambiguous amount.
        guard !model.snapshot.business.contains(where: {
            $0.date == intent.scope.date && $0.storeName == intent.scope.storeName
        }) else { return nil }
        return TXLocalBusinessDisplayPolicy.previewRevenue(intent,
            events: Array(model.customerSnapshot.events.values),
            sourcesCovered: model.customerOvernightCovered && model.customerError == nil)
    }

    private func localBusinessCard(_ intent: TXBusinessV2QueuedIntent) -> some View {
        let amount = pendingRevenue(intent)
        return Button {
            guard !model.inlineLedgerEditing, intent.scope.permits(model.account, model.selectedBook),
                  let date = BusinessDates.parse(intent.scope.date) else { return }
            selectedDate = date
            openV2(storeID: intent.scope.storeID, name: intent.scope.storeName)
        } label: {
            HStack {
                VStack(alignment: .leading, spacing: 3) {
                    Text(intent.scope.storeName).font(.subheadline.bold()).foregroundColor(.primary)
                    Text(intent.draft.start + "—" + intent.draft.end).font(.caption2).foregroundColor(.secondary)
                    if amount == nil, let natural = TXLocalBusinessDisplayPolicy.naturalAmount(intent) {
                        Text("自然日收款 " + natural + " · 营业额待核对").font(.caption2).foregroundColor(.secondary)
                    }
                }
                Spacer()
                if let amount {
                    Text(amount.formatted(.number.precision(.fractionLength(2))))
                        .font(.subheadline.bold()).foregroundColor(TXTheme.primary)
                } else {
                    Text("待核对").font(.caption2).foregroundColor(.orange)
                }
                Image(systemName: "chevron.right").font(.caption2).foregroundColor(.secondary)
            }.padding(7).background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
        }.buttonStyle(.plain).disabled(model.inlineLedgerEditing)
    }

    @ViewBuilder private var businessRecordList: some View {
        let days = grouped
        let queued = queuedBusinessRows
        let localByDate = Dictionary(grouping: queued, by: { $0.scope.date })
        let cloudByDate = Dictionary(uniqueKeysWithValues: days.map { ($0.date, $0.rows) })
        let dates = Set(cloudByDate.keys).union(localByDate.keys).sorted(by: >)
        Text(period == "单日" ? "当天营业记录" : "营业记录").font(.headline)
        if period == "单日" && !queued.isEmpty { businessSummary }
        if dates.isEmpty {
            Text("此日期暂无营业记录").font(.caption).foregroundColor(.secondary)
        }
        ForEach(Array(dates.prefix(visibleDays)), id: \.self) { date in
            businessDayRows(date, cloud: cloudByDate[date] ?? [], local: localByDate[date] ?? [])
        }
        if dates.count > visibleDays {
            Button("加载更早营业记录") { visibleDays += 14 }
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
        }
    }

    private func businessDayRows(_ date: String, cloud: [StoreDailyRow],
                                 local: [TXBusinessV2QueuedIntent]) -> some View {
        let amounts = local.compactMap { pendingRevenue($0) }
        let total = sum(cloud, \.revenue) + amounts.reduce(0, +)
        return LazyVStack(alignment: .leading, spacing: 6) {
            if period != "单日" || cloud.count + local.count > 1 {
                HStack {
                    Text(TXRecentLedgerHistoryPolicy.weekdayLabel(date)).font(.subheadline.bold())
                    Spacer()
                    Text(total.formatted(.number.precision(.fractionLength(2))) +
                        (amounts.count < local.count ? " · 部分待核对" : ""))
                        .font(.caption.bold()).foregroundColor(TXTheme.primary)
                }
            }
            ForEach(cloud) { row in businessHistoryRow(row) }
            ForEach(local, id: \.scope.id) { intent in localBusinessCard(intent) }
        }
    }

    private var businessWeatherStrip: some View {
        let stores = model.snapshot.testStores
        let names = Set(model.snapshot.business.filter { $0.date == selectedKey }.map(\.storeName))
        let matching = stores.filter { names.contains($0.name) }
        let location = matching.count == 1 ? matching.first : (stores.count == 1 ? stores.first : nil)
        return NavigationLink(destination: WeatherAlertsView()) {
            HStack(spacing: 6) {
                Image(systemName: "cloud.sun").foregroundColor(TXTheme.primary)
                if let location {
                    if model.snapshot.weatherLocations.contains(where: { $0.id == location.id }) {
                        Text(location.name + " · 查看天气").foregroundColor(.secondary)
                    } else {
                        Text(location.name + " · 当前营业位置未绑定天气坐标").foregroundColor(.secondary)
                    }
                } else {
                    Text("营业天气 · 查看位置预报").foregroundColor(.secondary)
                }
                Spacer(minLength: 0)
                Image(systemName: "chevron.right").font(.caption2).foregroundColor(.secondary)
            }.font(.caption)
                .padding(9).frame(maxWidth: .infinity)
                .background(Color.blue.opacity(0.05), in: RoundedRectangle(cornerRadius: 8))
        }.buttonStyle(.plain).disabled(model.inlineLedgerEditing)
    }

    private var businessInventoryAndHistory: some View {
        LazyVStack(alignment: .leading, spacing: 6) {
            // Android: selected day above, then the previous seven
            // actual BUSINESS days. Other date-range modes already show
            // those days in the main filtered list, so don't duplicate.
            DisclosureGroup("当日库存经营分析（全账本）", isExpanded: $showBusinessInventory) {
                TXInventory096Overview(date: selectedKey)
            }.font(.caption)
            if period == "单日" {
                Divider()
                TXRecentBusinessDaysView(selectedDate: selectedKey, onSelectRecord: openExistingRecord, onRequestDelete: requestDeleteRecord) {
                    period = "全部"
                    showFilters = true
                    visibleDays = 14
                }
            }
        }
    }

    private var historyContent: some View {
        LazyVStack(alignment: .leading, spacing: 9) {
            if period != "单日" { businessFilters; businessSummary }
            businessRecordList
            if period == "单日" { businessPositionBar }
            businessDraftSection
            businessInventoryAndHistory
            if period == "单日" { businessFilters }
            TXBusinessRestorePanel(date: selectedKey)
            TXBusinessLinkedReentryPanel(date: selectedKey)
            businessRecoverySection
        }
    }

    var body: some View {
        ScrollViewReader { proxy in
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 7) {
                TXCoreOperatingHeader(title: "营业", date: $model.workDate)
                    .disabled(showLocalEntry || v2EditorScope != nil || existingRecordID != nil)
                if model.errorMessage != nil || model.isUsingCachedAuthorization || model.lastSyncAt == nil {
                    TXCloudSyncStatusBar(showRefresh: false)
                }
                if !showLocalEntry && v2EditorScope == nil { businessWeatherStrip }
                if let recordID = existingRecordID {
                    businessRecordList
                    TXInlineBusinessHistory(recordID: recordID, bookID: model.selectedBookID ?? "",
                        date: selectedKey, onClose: closeExistingRecord, deleteRequested: existingDeleteMode,
                        preferredFormalMode: preferredFormalMode)
                        .id(recordID + "|" + String(existingDeleteMode))
                } else if showLocalEntry {
                    BusinessLocalEntryView(date: selectedDate, preferredStoreID: preferredStoreID,
                        expectedAccount: entryAccount, expectedBookID: entryBookID,
                        onClose: closeBusinessEditor)
                        .environmentObject(model)
                } else if let scope = v2EditorScope {
                    businessRecordList
                    TXBusinessV2DraftEditor(scope: scope, onClose: closeV2,
                        onSavedForCounts: { recordID in enterCountsAfterV2(recordID, scope: scope) })
                        .environmentObject(model).id(scope.id)
                } else {
                    historyContent
                }
            }
            .txCorePagePadding()
        }
        .txCoreKeyboardDismiss()
        .onChange(of: existingRecordID) { id in
            if let id {
                let target = id + "|" + String(existingDeleteMode)
                DispatchQueue.main.async { proxy.scrollTo(target, anchor: .top) }
            }
        }
        }
        .onChange(of: selectedDate) { _ in visibleDays = 14; showBusinessRecovery = false }
        .onChange(of: model.selectedBookID) { _ in
            showBusinessRecovery = false
            if showLocalEntry { closeBusinessEditor(selectedDate) }
            if v2EditorScope != nil { closeV2() }
            if existingRecordID != nil { closeExistingRecord() }
        }
        .onChange(of: model.account?.username) { _ in
            showBusinessRecovery = false
            if showLocalEntry { closeBusinessEditor(selectedDate) }
            if v2EditorScope != nil { closeV2() }
            if existingRecordID != nil { closeExistingRecord() }
        }
    }
}

struct PurchasesHistoryView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var period = "近30天"
    @State private var selectedDate = Date()
    @State private var buyer = ""
    @State private var searchText = ""
    @State private var visibleDays = 14

    private var rows: [PurchaseOrderRow] {
        TXPurchaseHistoryPolicy.filter(model.snapshot.purchases,
            range: period, selectedDate: selectedDate,
            buyer: buyer, search: searchText)
    }

    private func historyCard(_ row: PurchaseOrderRow, index: CloudPurchaseDetail.Index,
                             presentationPending: Bool) -> some View {
        let detail = CloudPurchaseDetail(order: row, snapshot: model.snapshot, index: index)
        let kind = TXDirectPurchaseRoute.classify(index.purchaseActivityTypes(orderID: row.id))
        return TXCompactPurchaseOrderCard(order: row, detail: detail,
            presentationKind: kind, presentationPending: presentationPending)
    }

    var body: some View {
        let visible = rows
        let grouped = DayRows<PurchaseOrderRow>.grouping(visible, date: { $0.date })
        let index = CloudPurchaseDetail.Index(snapshot: model.snapshot)
        let presentationPending = model.v33HasPending
        ScrollView {
            LazyVStack(alignment: .leading, spacing: 12) {
                TXDayBar(date: $selectedDate, label: "采购历史截止日",
                         allowFuture: false)
                    .onChange(of: selectedDate) { _ in visibleDays = 14 }
                HStack(spacing: 8) {
                    Picker("日期范围", selection: $period) {
                        ForEach(TXPurchaseHistoryPolicy.ranges, id: \.self) { value in
                            Text(value).tag(value)
                        }
                    }
                    .pickerStyle(MenuPickerStyle())
                    .onChange(of: period) { _ in visibleDays = 14 }
                    Picker("采购人", selection: $buyer) {
                        Text("全部采购人").tag("")
                        ForEach(model.snapshot.buyers, id: \.self) { Text($0).tag($0) }
                    }
                    .pickerStyle(MenuPickerStyle())
                    .onChange(of: buyer) { _ in visibleDays = 14 }
                }
                SearchField(placeholder: "搜索日期或采购人", text: $searchText)
                    .onChange(of: searchText) { _ in visibleDays = 14 }
                HStack {
                    Text("采购订单 · \(visible.count) 条").font(.headline)
                    Spacer()
                    Text(sum(visible, \.totalCost).formatted(.number.precision(.fractionLength(2))))
                        .font(.subheadline.bold())
                }
                if visible.isEmpty {
                    EmptyStateView(title: "此范围没有采购记录", icon: "cart")
                }
                ForEach(Array(grouped.prefix(visibleDays)), id: \.date) { day in
                    LazyVStack(alignment: .leading, spacing: 9) {
                        HStack {
                            Text(day.date).font(.subheadline.bold())
                            Spacer()
                            Text("合计 \(sum(day.rows, \.totalCost).formatted(.number.precision(.fractionLength(2))))")
                                .font(.caption.bold())
                        }
                        ForEach(day.rows) { row in
                            historyCard(row, index: index, presentationPending: presentationPending)
                        }
                    }
                    .padding(12)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 12))
                }
                Text("点击编辑或查看明细 · 已授权记录可长按删除。待采购计划不计入成本。")
                    .font(.caption2).foregroundColor(.secondary)
                if grouped.count > visibleDays {
                    Button("加载更早采购记录") { visibleDays += 14 }
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 8)
                }
                SyncFooter()
            }
            .padding(12)
        }
    }
}

private struct InventoryPage: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var showHistory = false
    @State private var searchText = ""
    @State private var visibleRows = 80

    private var rows: [InventoryRow] {
        (showHistory ? model.snapshot.inventory : model.snapshot.latestInventory)
            .filter { searchText.isEmpty || $0.name.localizedCaseInsensitiveContains(searchText) }
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Text("库存").font(.headline)
                    Spacer()
                    Toggle("历史", isOn: $showHistory).labelsHidden()
                    Text("全部日期").font(.caption)
                }
                if let day = model.snapshot.latestInventoryDate {
                    Text("最近一次云端盘点：\(day)")
                        .font(.caption).foregroundColor(.secondary)
                } else {
                    Text("云端没有同步的库存盘点")
                        .font(.caption).foregroundColor(.secondary)
                }
                SearchField(placeholder: "查找商品", text: $searchText)
                if rows.isEmpty {
                    EmptyStateView(title: "没有可展示的库存快照", icon: "shippingbox")
                }
                LazyVStack(spacing: 9) {
                    ForEach(Array(rows.prefix(visibleRows))) { row in
                        HStack {
                            VStack(alignment: .leading, spacing: 4) {
                                Text(row.name).font(.subheadline.bold())
                                Text("\(row.date) · 单位：\(row.unit)")
                                    .font(.caption2).foregroundColor(.secondary)
                            }
                            Spacer()
                            VStack(alignment: .trailing, spacing: 4) {
                                Text("剩余 \(row.remaining.formatted()) \(row.unit)")
                                    .font(.subheadline)
                                Text("损耗 \(row.loss.formatted()) \(row.unit)")
                                    .font(.caption).foregroundColor(.secondary)
                            }
                        }
                        .padding(12)
                        .background(Color(UIColor.secondarySystemGroupedBackground),
                                    in: RoundedRectangle(cornerRadius: 12))
                    }
                }
                // Only saved stock snapshots are displayed.
                if rows.count > visibleRows {
                    Button("加载更多库存盘点") { visibleRows += 80 }
                        .frame(maxWidth: .infinity)
                }
                SyncFooter()
            }
            .padding(12)
        }
    }
}

private struct MorePage: View {
    @EnvironmentObject private var model: LedgerViewModel
    @State private var showAccountDetails = false
    @State private var showSyncRecovery = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 8) {
                menuSection("经营数据") {
                    NavigationLink(destination: PurchasesHistoryView()) {
                        menuLine("采购历史", "clock.arrow.circlepath", "按日期查看")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: BusinessStatsView()) {
                        menuLine("经营统计", "chart.bar.xaxis", "位置 · 趋势")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: CustomerInsightsView()) {
                        menuLine("客户分析", "person.2", "客流 · 账单")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: CustomerInsightsView(initialTab: "位置")) {
                        menuLine("位置分析", "mappin", "历史与自定义日期对比")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: OperatingReportView()) {
                        menuLine("生成报表", "doc.text", "经营汇总")
                    }
                }
                menuSection("经营资料") {
                    NavigationLink(destination: TXBasicDirectoryView(kind: .partner)) {
                        menuLine("合伙人管理", "person.2", "合伙人资料")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: TXProfitRuleDirectoryView()) {
                        menuLine("利润分配规则", "chart.pie", "分配比例与资金中心")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: TXBasicDirectoryView(kind: .store)) {
                        menuLine("位置管理", "mappin.and.ellipse", "查看营业位置")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: TXBasicDirectoryView(kind: .fruit)) {
                        menuLine("商品管理", "shippingbox", "查看商品资料")
                    }
                }
                menuSection("账本与数据") {
                    NavigationLink(destination: TXBookDirectoryView()) {
                        menuLine("账本管理", "books.vertical", "查看与切换")
                    }
                    Divider().padding(.leading, 36)
                    NavigationLink(destination: TXFundHistoryView()) {
                        menuLine("资金余额与结算记录", "banknote", "历史结清")
                    }
                }
                menuSection("设置") {
                    NavigationLink(destination: WeatherAlertsView()) {
                        menuLine("天气提醒", "cloud.rain", "未来7天")
                    }
                }
                Text("账号与同步").font(.caption.bold()).foregroundColor(.secondary)
                DisclosureGroup(isExpanded: $showAccountDetails) {
                    VStack(alignment: .leading, spacing: 12) {
                        Label(model.account?.displayName ?? "未登录",
                              systemImage: "person.crop.circle")
                        Text("账本：" + (model.selectedBook?.name ?? "未选择"))
                        Text(model.lastSyncAt.map {
                            "最近同步：\($0.formatted(date: .abbreviated, time: .shortened))"
                        } ?? "尚未成功同步")
                        if model.isUsingCachedAuthorization {
                            Text("当前为离线缓存，数据可能不是最新")
                                .foregroundColor(.orange)
                        }
                        if let error = model.errorMessage {
                            Text(error).foregroundColor(.orange)
                        }
                        Button("立即同步") { Task { await model.refresh(); await model.refreshAllTestWriteCapabilities() } }
                            .disabled(model.isBusy)
                        DisclosureGroup("同步修复", isExpanded: $showSyncRecovery) {
                            Button("完整同步") { Task { await model.refresh(forceFull: true) } }
                                .disabled(model.isBusy)
                        }
                        Button(role: .destructive) { model.signOut() } label: {
                            Label("退出登录", systemImage: "rectangle.portrait.and.arrow.right")
                        }
                        .disabled(model.isBusy)
                    }
                    .font(.caption)
                    .padding(12)
                    .background(Color(UIColor.secondarySystemGroupedBackground),
                                in: RoundedRectangle(cornerRadius: 11))
                    .padding(.top, 8)
                } label: {
                    Label(model.account?.displayName ?? "账号详情", systemImage: "person.crop.circle")
                        .font(.subheadline.bold())
                }
                Text(TXAppPresentation.versionLabel(version: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String,
                    build: Bundle.main.object(forInfoDictionaryKey: "CFBundleVersion") as? String))
                    .font(.caption2).foregroundColor(.secondary)
            }
            .padding(8)
        }
    }

    private func menuSection<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title).font(.caption.bold()).foregroundColor(.secondary)
                .padding(.leading, 4)
            VStack(spacing: 0) { content() }
                .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 10))
        }
    }

    private func menuLine(_ title: String, _ symbol: String,
                          _ detail: String) -> some View {
        HStack(spacing: 7) {
            Image(systemName: symbol).font(.subheadline).foregroundColor(TXTheme.primary)
                .frame(width: 24)
            Text(title).font(.subheadline).foregroundColor(.primary).layoutPriority(1)
            Spacer(minLength: 4)
            Text(detail).font(.caption2).foregroundColor(.secondary)
                .lineLimit(1)
            Image(systemName: "chevron.right").font(.caption2).foregroundColor(.secondary)
        }
        .padding(.horizontal, 8)
        .frame(minHeight: 44)
        .contentShape(Rectangle())
    }
}

private struct AmountCard: View {
    let title: String
    let value: Double
    let color: Color
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.caption).foregroundColor(.secondary)
            Text(value.formatted(.number.precision(.fractionLength(2))))
                .font(.headline.bold()).foregroundColor(color)
                .minimumScaleFactor(0.65).lineLimit(1)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(12)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 12))
    }
}

private struct SearchField: View {
    let placeholder: String
    @Binding var text: String
    var body: some View {
        HStack {
            Image(systemName: "magnifyingglass").foregroundColor(.secondary)
            TextField(placeholder, text: $text)
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
        }
        .padding(9)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 9))
    }
}

/// Online sync is not the same as a successful cloud write. The badge
/// describes only last completed pull; it never grants write permission.
struct TXCloudSyncStatusBar: View {
    @EnvironmentObject private var model: LedgerViewModel
    var showRefresh = true
    var body: some View {
        HStack(spacing: 8) {
            if model.isBusy {
                ProgressView()
                Text("同步中").font(.caption)
            } else if model.isUsingCachedAuthorization {
                Label("离线缓存 · 禁止云端提交", systemImage: "wifi.slash")
                    .foregroundColor(.orange).font(.caption2)
            } else if let error = model.errorMessage {
                Label("同步未完成：" + error, systemImage: "exclamationmark.icloud")
                    .foregroundColor(.orange).font(.caption2)
                    .lineLimit(2)
            } else if let date = model.lastSyncAt {
                Label("最近拉取 " + date.formatted(date: .omitted, time: .shortened),
                      systemImage: "checkmark.icloud")
                    .foregroundColor(.secondary).font(.caption2)
            } else {
                Label("尚未同步", systemImage: "icloud.slash")
                    .foregroundColor(.secondary).font(.caption2)
            }
            Spacer(minLength: 0)
            if showRefresh {
                Button {
                    Task { await model.refresh(); await model.refreshCustomer(); await model.refreshAllTestWriteCapabilities() }
                } label: {
                    Label("刷新云端", systemImage: "arrow.clockwise")
                        .font(.caption)
                }
                .disabled(model.isBusy || model.isCustomerBusy || model.inlineLedgerEditing ||
                          model.account == nil || model.selectedBookID == nil)
            }
        }
    }
}

struct SyncFooter: View {
    @EnvironmentObject private var model: LedgerViewModel
    var body: some View {
        Group {
            if let time = model.lastSyncAt {
                HStack(spacing: 5) {
                    Image(systemName: model.errorMessage == nil && !model.isUsingCachedAuthorization ? "checkmark.icloud" : "exclamationmark.icloud")
                    Text((model.errorMessage == nil && !model.isUsingCachedAuthorization ? "最近同步 " : "缓存时间 ") + time.formatted(date: .abbreviated, time: .shortened))
                }
                .font(.caption2).foregroundColor(.secondary)
                .padding(.vertical, 4)
            }
        }
    }
}

private struct DayRows<Row> {
    let date: String
    let rows: [Row]
    static func grouping(_ rows: [Row], date: (Row) -> String) -> [DayRows<Row>] {
        let grouped = Dictionary(grouping: rows, by: date)
        return grouped.keys.sorted(by: >).map { key in
            DayRows(date: key, rows: grouped[key] ?? [])
        }
    }
}

private func sum<T>(_ rows: [T], _ keyPath: KeyPath<T, Double>) -> Double {
    rows.reduce(0) { $0 + $1[keyPath: keyPath] }
}

private struct EmptyStateView: View {
    let title: String
    let icon: String
    var detail: String? = nil

    var body: some View {
        VStack(spacing: 8) {
            Image(systemName: icon).font(.title2).foregroundColor(.secondary)
            Text(title).font(.subheadline.bold())
            if let detail = detail {
                Text(detail).font(.caption).foregroundColor(.secondary)
            }
        }
        .frame(maxWidth: .infinity)
        .padding(.vertical, 24)
    }
}
