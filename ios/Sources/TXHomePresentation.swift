import SwiftUI
import UniformTypeIdentifiers
import ImageIO
import UIKit

/// Local display preferences only, never a ledger event or permission.
enum TXHomeShortcut: String, CaseIterable, Codable, Identifiable {
    case history, statistics, customers, locations, analysis, report, funds, calendar
    case partners, products, stores, weather, books, rules
    var id: String { rawValue }
    var title: String {
        switch self {
        case .history: return "历史记录"
        case .statistics: return "经营统计"
        case .customers: return "客户分析"
        case .locations: return "位置分析"
        case .analysis: return "经营分析"
        case .report: return "生成报表"
        case .funds: return "资金余额"
        case .calendar: return "经营日历"
        case .partners: return "合伙人管理"
        case .products: return "商品管理"
        case .stores: return "位置管理"
        case .weather: return "天气提醒"
        case .books: return "账本管理"
        case .rules: return "利润规则"
        }
    }
    var symbol: String {
        switch self {
        case .history: return "clock.arrow.circlepath"
        case .statistics: return "chart.bar.xaxis"
        case .customers: return "person.2"
        case .locations, .stores: return "mappin"
        case .analysis: return "chart.pie"
        case .report: return "doc.text"
        case .funds: return "banknote"
        case .calendar: return "calendar"
        case .partners: return "person.2.fill"
        case .products: return "shippingbox"
        case .weather: return "cloud.rain"
        case .books: return "books.vertical"
        case .rules: return "percent"
        }
    }
    static let initial: [Self] = [.history, .statistics, .customers, .locations, .analysis, .report, .funds, .calendar]
    static func normalized(_ items: [Self]) -> [Self] {
        var seen = Set<Self>()
        return Array(items.filter { seen.insert($0).inserted }.prefix(8))
    }
    @ViewBuilder func destination(date: Date) -> some View {
        switch self {
        case .history: PurchasesHistoryView()
        case .statistics, .calendar: BusinessStatsView(initialDate: date)
        case .customers: CustomerInsightsView(initialDate: BusinessDates.key(date))
        case .locations: CustomerInsightsView(initialDate: BusinessDates.key(date), initialTab: "位置")
        case .analysis: TXInventory096Detail(initialDate: date)
        case .report: OperatingReportView()
        case .funds: TXFundHistoryView()
        case .partners: TXBasicDirectoryView(kind: .partner)
        case .products: TXBasicDirectoryView(kind: .fruit)
        case .stores: TXBasicDirectoryView(kind: .store)
        case .weather: WeatherAlertsView()
        case .books: TXBookDirectoryView()
        case .rules: TXProfitRuleDirectoryView()
        }
    }
}

struct TXHomePreferences: Codable, Equatable {
    var title = "天鲜果业"
    var subtitle = "新鲜水果 · 诚信经营"
    var tagline = ""
    var fruitIcons = true
    var background: Data? = nil
    var shortcuts = TXHomeShortcut.initial

    mutating func normalize() {
        title = String(title.trimmingCharacters(in: .whitespacesAndNewlines).prefix(32))
        if title.isEmpty { title = "天鲜果业" }
        subtitle = String(subtitle.prefix(80))
        tagline = String(tagline.prefix(32))
        shortcuts = TXHomeShortcut.normalized(shortcuts)
        if let background, background.count > 400_000 { self.background = nil }
    }

    static func key(account: String, book: String) -> String {
        "ios.home-display.v1." + Data(account.utf8).base64EncodedString() + "." + Data(book.utf8).base64EncodedString()
    }

    static func load(key: String, defaults: UserDefaults = .standard) -> Self {
        guard !key.isEmpty, let bytes = defaults.data(forKey: key),
              var value = try? JSONDecoder().decode(Self.self, from: bytes) else { return Self() }
        value.normalize()
        return value
    }

    func save(key: String, defaults: UserDefaults = .standard) {
        guard !key.isEmpty else { return }
        var copy = self
        copy.normalize()
        if let data = try? JSONEncoder().encode(copy) { defaults.set(data, forKey: key) }
    }
}

struct TXHomeSettingsView: View {
    @Environment(\.dismiss) private var dismiss
    @State var draft: TXHomePreferences
    let onSave: (TXHomePreferences) -> Void
    @State private var pickingImage = false
    @State private var imageError: String?

    init(draft: TXHomePreferences, onSave: @escaping (TXHomePreferences) -> Void) {
        _draft = State(initialValue: draft)
        self.onSave = onSave
    }

    var body: some View {
        NavigationView {
            Form {
                Section("首页顶部") {
                    TextField("标题", text: $draft.title)
                    TextField("副标题", text: $draft.subtitle)
                    TextField("右下角文案", text: $draft.tagline)
                    Toggle("显示水果图标", isOn: $draft.fruitIcons)
                    if let bytes = draft.background, let image = UIImage(data: bytes) {
                        Image(uiImage: image).resizable().scaledToFill()
                            .frame(height: 100).clipped()
                        Button("移除背景图片", role: .destructive) { draft.background = nil }
                    }
                    Button("从文件选择背景图片") { pickingImage = true }
                    if let imageError { Text(imageError).font(.caption).foregroundColor(.orange) }
                }
                Section("快捷操作 · 最多8个") {
                    ForEach(Array(draft.shortcuts.enumerated()), id: \.element) { index, item in
                        HStack {
                            Label(item.title, systemImage: item.symbol)
                            Spacer()
                            Button { draft.shortcuts.swapAt(index, index - 1) } label: {
                                Image(systemName: "arrow.up")
                            }.disabled(index == 0).buttonStyle(.borderless).accessibilityLabel("上移 " + item.title)
                            Button { draft.shortcuts.swapAt(index, index + 1) } label: {
                                Image(systemName: "arrow.down")
                            }.disabled(index + 1 == draft.shortcuts.count).buttonStyle(.borderless).accessibilityLabel("下移 " + item.title)
                            Button { draft.shortcuts.removeAll { $0 == item } } label: {
                                Image(systemName: "minus.circle").foregroundColor(.red)
                            }.buttonStyle(.borderless).accessibilityLabel("移除 " + item.title)
                        }
                    }
                    ForEach(TXHomeShortcut.allCases.filter { !draft.shortcuts.contains($0) }) { item in
                        Button { if draft.shortcuts.count < 8 { draft.shortcuts.append(item) } } label: {
                            Label(item.title, systemImage: "plus.circle")
                        }.disabled(draft.shortcuts.count >= 8)
                    }
                }
                Section {
                    Button("恢复默认布局") { draft = TXHomePreferences() }
                    Text("仅保存在本机，按登录账号及账本区分，不参与经营数据同步。").font(.caption).foregroundColor(.secondary)
                }
            }
            .navigationTitle("首页设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("保存") { draft.normalize(); onSave(draft); dismiss() }
                }
            }
            .fileImporter(isPresented: $pickingImage, allowedContentTypes: [.image]) { result in
                do {
                    let url = try result.get()
                    let accessed = url.startAccessingSecurityScopedResource()
                    defer { if accessed { url.stopAccessingSecurityScopedResource() } }
                    guard let source = CGImageSourceCreateWithURL(url as CFURL, nil),
                          let image = CGImageSourceCreateThumbnailAtIndex(source, 0, [
                              kCGImageSourceCreateThumbnailFromImageAlways: true,
                              kCGImageSourceCreateThumbnailWithTransform: true,
                              kCGImageSourceThumbnailMaxPixelSize: 1000
                          ] as CFDictionary),
                          let bytes = UIImage(cgImage: image).jpegData(compressionQuality: 0.65),
                          bytes.count <= 400_000 else {
                        imageError = "图片无法读取或过大，请选择其他图片。"; return
                    }
                    draft.background = bytes
                    imageError = nil
                } catch { imageError = error.localizedDescription }
            }
        }.navigationViewStyle(.stack)
    }
}

/// Pure, read-only home projection. No financial calculation or writes.
/// Missing manual counts and missing daily revenue remain unknown, not zero.
struct TXHomeReadout {
    struct Ranking: Identifiable {
        let id: String
        let name: String
        let amount: Double
    }
    let daily: [StoreDailyRow]
    let purchases: Double
    let days: [String]
    let trend: [Double?]
    let newCustomers: Int64?
    let oldCustomers: Int64?
    let rankings: [Ranking]

    init(snapshot: ReadOnlySnapshot, date: Date) {
        let key = BusinessDates.key(date)
        let all = snapshot.business
        daily = all.filter { $0.date == key }
        purchases = snapshot.purchases.filter { $0.date == key }.reduce(0) { $0 + $1.totalCost }
        let recent = BusinessDates.recentDays(7, from: date)
        days = recent
        let byDay = Dictionary(grouping: all.filter { $0.date >= (recent.first ?? key) && $0.date <= key }, by: \.date)
        trend = recent.map { day in byDay[day]?.reduce(0.0) { $0 + $1.revenue } }
        func counts(_ field: String, rows: [StoreDailyRow]) -> Int64? {
            guard !rows.isEmpty else { return nil }
            let values = rows.compactMap { row in
                TXBusinessManualCountPolicy.count(snapshot.records["store_daily_record|" + row.id]?.payload[field])
            }
            return values.count == rows.count ? values.reduce(0, +) : nil
        }
        newCustomers = counts("new_customer", rows: daily)
        oldCustomers = counts("old_customer", rows: daily)
        let monthly = all.filter { $0.date.hasPrefix(String(key.prefix(7))) }
        let grouped = Dictionary(grouping: monthly) { row in
            let id = snapshot.records["store_daily_record|" + row.id]?.payload["store_sync_id"]?.text ?? ""
            return id.isEmpty ? "legacy:" + row.storeName : "id:" + id
        }
        var totals: [Ranking] = []
        for (id, rows) in grouped {
            let amount: Double = rows.reduce(0.0) { total, row in total + row.revenue }
            let name = rows.first?.storeName ?? "未知位置"
            totals.append(Ranking(id: id, name: name, amount: amount))
        }
        totals.sort { lhs, rhs in
            if lhs.amount == rhs.amount { return lhs.id < rhs.id }
            return lhs.amount > rhs.amount
        }
        rankings = Array(totals.prefix(3))
    }
}
