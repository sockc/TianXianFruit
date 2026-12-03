import SwiftUI

/// Native purchase entry for signed-in ledgers. Local drafts are not cloud
/// purchase orders and must never enter Android settlement until saved through
/// a future atomic purchase endpoint.
struct PurchaseWorkspaceEditorView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Environment(\.dismiss) private var dismiss

    let original: PurchaseWorkspaceDraft?
    let account: String
    let bookID: String
    let onSave: (PurchaseWorkspaceDraft) -> Bool
    private let onClose: (() -> Void)?
    private let allowPlanSave: Bool
    @State private var savingPlan = false
    @State private var initialCursor: Int64?
    private let initialImportSource: Int?

    @State private var date: Date
    @State private var buyerSyncID: String
    @State private var purchaseType: String
    @State private var remark: String
    @State private var lines: [PurchaseDraftLine]
    @State private var errorText: String?
    @State private var showImportPicker = false
    @State private var importSource = 0
    @State private var openedInitialImport = false
    @State private var importNotice: String?
    @State private var showDiscardConfirmation = false
    @State private var defaultsApplied = false
    @State private var automaticBuyerID = ""
    @State private var automaticLines: [PurchaseDraftLine]?
    private var buyerPreferenceKey: String { "tx.purchase.lastBuyer." + account.lowercased() + "|" + bookID.lowercased() }
    private let originalDateKey: String
    private let originalBuyerID: String
    private let originalPurchaseType: String
    private let originalRemark: String
    private let originalLines: [PurchaseDraftLine]

    init(original: PurchaseWorkspaceDraft?, date: Date,
         account: String, bookID: String,
         initialBuyerSyncID: String? = nil,
         initialLines: [PurchaseDraftLine]? = nil,
         initialImportSource: Int? = nil,
         onClose: (() -> Void)? = nil,
         allowPlanSave: Bool = false,
         onSave: @escaping (PurchaseWorkspaceDraft) -> Bool) {
        self.original = original
        self.account = account
        self.bookID = bookID
        self.onSave = onSave
        self.onClose = onClose
        self.allowPlanSave = allowPlanSave
        self.initialImportSource = initialImportSource
        let startingDate = original.flatMap { BusinessDates.parse($0.date) } ?? date
        let startingBuyerID = original?.buyerSyncID ?? initialBuyerSyncID ?? ""
        let startingType = original?.purchaseType ?? (initialLines?.contains { $0.sourcePlanItemSyncID != nil } == true ? "PLANNED" : "TEMPORARY")
        let startingRemark = original?.remark ?? ""
        let startingLines = original?.lines ?? initialLines ?? [.blank()]
        originalDateKey = BusinessDates.key(startingDate)
        originalBuyerID = startingBuyerID
        originalPurchaseType = startingType
        originalRemark = startingRemark
        originalLines = startingLines
        _date = State(initialValue: startingDate)
        _buyerSyncID = State(initialValue: startingBuyerID)
        _purchaseType = State(initialValue: startingType)
        _remark = State(initialValue: startingRemark)
        _lines = State(initialValue: startingLines)
    }

    private var canEdit: Bool {
        guard model.account?.username.lowercased() == account.lowercased(),
              model.selectedBookID == bookID,
              let book = model.selectedBook else { return false }
        return PurchaseWorkspaceDraftPolicy.authorized(
            book: book, account: model.account)
    }

    private var total: Decimal? { try? PurchaseDraftPolicy.total(lines) }

    private var hasUnsavedInput: Bool {
        let changedFields = BusinessDates.key(date) != originalDateKey ||
            purchaseType != originalPurchaseType ||
            remark != originalRemark || lines != (automaticLines ?? originalLines)
        if changedFields { return true }
        // Do not warn merely because the only available buyer was autofilled.
        return buyerSyncID != originalBuyerID &&
            !(originalBuyerID.isEmpty && automaticBuyerID == buyerSyncID)
    }
    private var hasPlanSource: Bool {
        lines.contains { $0.sourcePlanItemSyncID != nil }
    }

    private func closeEditor() {
        if let onClose { onClose() }
        else { dismiss() }
    }

    private func requestClose() {
        guard !savingPlan else { return }
        if hasUnsavedInput { showDiscardConfirmation = true }
        else { closeEditor() }
    }

    private var editorContent: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack {
                Text(original == nil ? "新增采购" : "修改采购")
                    .font(.headline)
                Spacer()
                Text("未保存")
                    .font(.caption).foregroundColor(.secondary)
                if onClose != nil { Button("取消", action: requestClose).font(.caption) }
            }
            if model.selectedBook.map({ book in
                model.purchaseCommitCapabilities?.eligible(book: book) != true
            }) ?? true {
                Label("本机草稿 · 云端未授权，不计入结算",
                      systemImage: "lock.shield")
                    .font(.caption2).foregroundColor(.secondary)
            }

            if onClose == nil {
                TXDayBar(date: $date, label: "采购日期").disabled(hasPlanSource)
            }
            HStack(spacing: 6) {
                Text("采购人").font(.caption).foregroundColor(.secondary)
                Picker("采购人", selection: $buyerSyncID) {
                    Text("请选择采购人").tag("")
                    ForEach(model.snapshot.testPartners) { buyer in
                        Text(buyer.name).tag(buyer.id)
                    }
                }
                .pickerStyle(MenuPickerStyle())
                Spacer(minLength: 0)
                if hasPlanSource {
                    Text("完成已有计划").font(.caption2).foregroundColor(TXTheme.primary)
                } else {
                    Text("临时采购").font(.caption2).foregroundColor(.secondary)
                }
            }
            .disabled(hasPlanSource)
            if hasPlanSource {
                Label("已关联待采购计划 · 日期、采购人锁定",
                      systemImage: "link.circle")
                    .font(.caption2).foregroundColor(.green)
            }
            HStack(spacing: 6) {
                Button {
                    importSource = 0
                    showImportPicker = true
                } label: {
                    Label("导入库存", systemImage: "square.and.arrow.down")
                        .frame(maxWidth: .infinity, minHeight: 24)
                }
                Button {
                    importSource = 1
                    showImportPicker = true
                } label: {
                    Label("导入计划", systemImage: "list.bullet.clipboard")
                        .frame(maxWidth: .infinity, minHeight: 24)
                }
            }
            .font(.caption)
            .buttonStyle(.bordered)
            .disabled(!canEdit || hasPlanSource)
            if let importNotice {
                Text(importNotice)
                    .font(.caption)
                    .foregroundColor(.secondary)
            }
            HStack {
                Text("商品明细").font(.caption.bold())
                Spacer()
                Text(String(lines.count) + " 种")
                    .font(.caption).foregroundColor(.secondary)
            }
            ForEach($lines) { $line in
                PurchaseWorkspaceLineCard(
                    line: $line,
                    fruits: model.snapshot.testFruits,
                    purchaseDate: BusinessDates.key(date),
                    canDelete: lines.count > 1,
                    onDelete: {
                        lines.removeAll { $0.id == line.id }
                    })
            }
            Button {
                if lines.count < PurchaseDraftPolicy.maxLines {
                    lines.append(.blank())
                }
            } label: {
                Label("添加商品", systemImage: "plus.circle")
                    .font(.subheadline)
                    .frame(maxWidth: .infinity, minHeight: 26)
            }
            .buttonStyle(.bordered)
            .disabled(lines.count >= PurchaseDraftPolicy.maxLines || hasPlanSource)
            VStack(spacing: 6) {
                HStack {
                    Text("本单合计").font(.subheadline.bold())
                    Spacer()
                    Text(total.map {
                        PurchaseDraftPolicy.display($0)
                    } ?? "待核对")
                        .font(.headline.bold())
                        .foregroundColor(total == nil ? .orange : .green)
                }
                TextField("采购备注（可选）", text: $remark)
                    .textFieldStyle(.roundedBorder)
            }
            .padding(7)
            .background(Color(UIColor.secondarySystemGroupedBackground),
                        in: RoundedRectangle(cornerRadius: 8))
            if let errorText {
                Label(errorText, systemImage: "exclamationmark.triangle")
                    .font(.caption).foregroundColor(.orange)
            }
            HStack(spacing: 8) {
                if allowPlanSave && original == nil && !hasPlanSource {
                    Button("计划采购") { savePlan() }
                        .buttonStyle(.bordered)
                        .frame(maxWidth: .infinity)
                        .disabled(!canEdit || savingPlan || model.isBusy || model.isLedgerV33Busy || model.v33HasPending ||
                            !model.cachedV33Allows("purchase_pending_v63"))
                }
                Button(action: save) {
                Label(model.selectedBook.map { book in
                          model.purchaseCommitCapabilities?.eligible(book: book) == true
                      } == true
                      ? "完成采购" : "保存本机采购",
                      systemImage: "square.and.arrow.down")
                    .frame(maxWidth: .infinity, minHeight: 36)
            }
            .buttonStyle(.borderedProminent)
            .disabled(!canEdit || model.isBusy || savingPlan || model.isLedgerV33Busy || model.v33HasPending)
            }
            if savingPlan { ProgressView("正在保存并核对采购计划").font(.caption) }
            if allowPlanSave && !hasPlanSource && !model.cachedV33Allows("purchase_pending_v63") {
                Text("计划采购尚未授权；不会把计划写成实际采购。").font(.caption2).foregroundColor(.secondary)
            }
            Text(model.selectedBook.map { book in
                    model.purchaseCommitCapabilities?.eligible(book: book) == true
                        ? (onClose == nil || hasPlanSource ? "保存后确认同步。" : "完成采购后直接同步，失败保留本机记录。")
                        : "未授权云端写入，本机录入不计入结算。"
                 } ?? "请先选择账本")
                .font(.caption2).foregroundColor(.secondary)
        }
    }

    @ViewBuilder private var presentation: some View {
        if onClose != nil {
            editorContent.padding(6)
                .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 8))
        } else {
            NavigationView {
                ScrollView { editorContent.txCorePagePadding() }
                    .txCoreKeyboardDismiss()
                    .navigationBarTitle("采购录入", displayMode: .inline)
                    .navigationBarItems(leading: Button("取消", action: requestClose))
            }.navigationViewStyle(StackNavigationViewStyle())
        }
    }

    var body: some View {
        presentation
        .onAppear {
            if initialCursor == nil { initialCursor = model.currentCursor }
            if !defaultsApplied {
                defaultsApplied = true
            if original == nil, initialImportSource == nil,
               lines.count == 1, lines[0].fruitSyncID.isEmpty,
               model.snapshot.testFruits.filter({ $0.name == "总价" }).count == 1,
               let placeholder = model.snapshot.testFruits.first(where: { $0.name == "总价" }) {
                lines[0].fruitSyncID = placeholder.id
                lines[0].fruitName = placeholder.name
                automaticLines = lines
            }
            if original == nil, buyerSyncID.isEmpty {
                let buyers = model.snapshot.testPartners
                if let remembered = UserDefaults.standard.string(forKey: buyerPreferenceKey),
                   buyers.contains(where: { $0.id == remembered }) {
                    buyerSyncID = remembered
                } else if buyers.count == 1 {
                    buyerSyncID = buyers[0].id
                }
                automaticBuyerID = buyerSyncID
            }
            }
            if !openedInitialImport, let initialImportSource, canEdit, !hasPlanSource {
                openedInitialImport = true
                importSource = initialImportSource
                showImportPicker = true
            }
        }
        .interactiveDismissDisabled(hasUnsavedInput || savingPlan)
        .confirmationDialog("采购内容尚未保存",
                            isPresented: $showDiscardConfirmation,
                            titleVisibility: .visible) {
            Button("放弃未保存的采购输入", role: .destructive) { closeEditor() }
            Button("继续录入", role: .cancel) {}
        } message: {
            Text("离开后本次未保存的数量、单价和商品明细会丢失；已保存的本机采购不受影响。")
        }
        .sheet(isPresented: $showImportPicker) {
            PurchaseImportPickerView(
                date: BusinessDates.key(date),
                buyerSyncID: buyerSyncID,
                events: Array(model.snapshot.records.values),
                initialSource: importSource) { chosen in
                    let originalLines = lines.count == 1 &&
                        (lines[0].fruitSyncID.isEmpty ||
                         (lines[0].fruitName == "总价" && lines[0].quantity == "1" &&
                          lines[0].unitPrice == "0" && lines[0].unitWeightJin == "0")) ? [] : lines
                    let imported = PurchaseImportPolicy.append(
                        chosen, to: originalLines)
                    if imported.added > 0 {
                        lines = imported.lines
                        if lines.allSatisfy({ $0.sourcePlanItemSyncID != nil }) { purchaseType = "PLANNED" }
                    }
                    importNotice = "已导入 " + String(imported.added) +
                        " 种，重复或超过上限跳过 " + String(imported.skipped) +
                        " 种。采购单价需要实际核实。"
                }
        }
    }

    private func savePlan() {
        guard !savingPlan, allowPlanSave, original == nil, !hasPlanSource, canEdit,
              let cursor = initialCursor else { return }
        do {
            let buyer = buyerSyncID.isEmpty ? nil : try resolvedBuyer()
            let now = Date()
            let draft = PurchaseWorkspaceDraft(id: UUID().uuidString, account: account, bookID: bookID,
                date: BusinessDates.key(date), buyerSyncID: buyer?.id ?? "", buyerName: buyer?.name ?? "",
                purchaseType: "PLANNED", remark: remark, lines: lines, createdAt: now, updatedAt: now)
            _ = try PurchaseDraftPolicy.total(draft.lines)
            savingPlan = true
            Task {
                let result = await model.v63SavePurchasePlan(draft, expectedCursor: cursor)
                savingPlan = false
                guard model.selectedBookID == bookID, model.account?.username.lowercased() == account.lowercased() else { return }
                if result == "服务端提交成功，已同步核对全部变更记录" {
                    if let buyer { UserDefaults.standard.set(buyer.id, forKey: buyerPreferenceKey) }
                    closeEditor()
                } else { errorText = result }
            }
        } catch { errorText = error.localizedDescription }
    }

    private func save() {
        do {
            guard canEdit else { throw PurchaseWorkspaceStoreError.scope }
            let buyer = try resolvedBuyer()
            let now = Date()
            let proposed = PurchaseWorkspaceDraft(
                id: original?.id ?? UUID().uuidString,
                account: account, bookID: bookID,
                date: BusinessDates.key(date),
                buyerSyncID: buyer.id, buyerName: buyer.name,
                purchaseType: purchaseType,
                remark: remark.trimmingCharacters(in: .whitespacesAndNewlines),
                lines: lines,
                createdAt: original?.createdAt ?? now,
                updatedAt: now)
            try PurchaseWorkspaceDraftPolicy.validate(
                proposed, buyers: model.snapshot.testPartners,
                fruits: model.snapshot.testFruits)
            guard onSave(proposed) else {
                throw PurchaseWorkspaceStoreError.invalid
            }
            UserDefaults.standard.set(buyer.id, forKey: buyerPreferenceKey)
            closeEditor()
        } catch {
            errorText = error.localizedDescription
        }
    }

    private func resolvedBuyer() throws -> TestLookup {
        guard let value = model.snapshot.testPartners.first(where: {
            $0.id == buyerSyncID
        }) else { throw TestWriteError.missingData("采购人") }
        return value
    }
}

private struct PurchaseWorkspaceLineCard: View {
    @EnvironmentObject private var model: LedgerViewModel
    @Environment(\.sizeCategory) private var sizeCategory
    @Binding var line: PurchaseDraftLine
    let fruits: [TestLookup]
    let purchaseDate: String
    let canDelete: Bool
    let onDelete: () -> Void
    @State private var enteredTotal: String?
    @State private var showFruitPicker = false
    @State private var fruitQuery = ""

    private var subtotal: Decimal? {
        try? PurchaseDraftPolicy.subtotal(line)
    }

    private var lastPrice: PurchaseLastPrice? {
        guard !line.fruitSyncID.isEmpty else { return nil }
        return PurchaseLastPricePolicy.latest(
            fruitSyncID: line.fruitSyncID, unit: line.unit,
            records: Array(model.snapshot.records.values),
            onOrBefore: purchaseDate)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 5) {
            HStack(spacing: 6) {
                Button {
                    fruitQuery = ""
                    showFruitPicker = true
                } label: {
                    HStack {
                        Text(line.fruitName.isEmpty ? "选择商品" : line.fruitName)
                            .font(.subheadline.bold())
                            .foregroundColor(line.fruitName == "总价" ? .orange : TXTheme.primary)
                        Spacer(minLength: 2)
                        Image(systemName: "chevron.down").font(.caption2)
                    }.lineLimit(1).minimumScaleFactor(0.75)
                    .padding(.horizontal, 10).frame(minHeight: 36)
                    .overlay(Capsule().stroke(Color.secondary.opacity(0.5)))
                }.buttonStyle(.plain)
                .disabled(line.sourcePlanItemSyncID != nil)
                if !sizeCategory.isAccessibilityCategory {
                    stockField.frame(maxWidth: 52)
                }
                Spacer(minLength: 2)
                Button(role: .destructive, action: onDelete) {
                    Image(systemName: "minus.circle")
                }
                .disabled(!canDelete)
                .accessibilityLabel("移除商品")
            }
            if line.sourcePlanItemSyncID != nil {
                Text("原计划商品与单位已锁定；填写实际采购数量、单价和重量")
                    .font(.caption2)
                    .foregroundColor(.secondary)
            }

            if sizeCategory.isAccessibilityCategory {
                HStack(spacing: 6) {
                    stockField
                    input("数量", value: $line.quantity)
                    unitField
                }
                HStack(spacing: 6) {
                    input("重量", value: $line.unitWeightJin)
                    input("单价", value: $line.unitPrice)
                    totalField
                }
            } else {
                HStack(alignment: .bottom, spacing: 4) {
                    input("数量", value: $line.quantity)
                    unitField.frame(maxWidth: 46)
                    input("重量", value: $line.unitWeightJin)
                    input("单价", value: $line.unitPrice)
                    totalField
                }
            }
            if let lastPrice {
                HStack(spacing: 7) {
                    Text("上次有效进价 " +
                         String(format: "%.2f", lastPrice.price) +
                         "/" + lastPrice.unit + " · " + lastPrice.date)
                        .font(.caption2).foregroundColor(.secondary)
                    Spacer(minLength: 0)
                    Button("填入") {
                        // Explicit user action; the exact same unit is required.
                        enteredTotal = nil
                        line.unitPrice = String(
                            format: "%.2f", locale: Locale(identifier: "en_US_POSIX"), lastPrice.price)
                    }
                    .font(.caption2)
                }
            }
            if let enteredTotal, !enteredTotal.isEmpty, line.unitPrice.isEmpty {
                Text("总价无法精确反算为两位小数单价，请核对数量或单价。")
                    .font(.caption2).foregroundColor(.orange)
            }
            if sizeCategory.isAccessibilityCategory {
                Text("重量为每件重量（斤）").font(.caption2).foregroundColor(.secondary)
            }
         }
        .padding(6)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 8))
        .onChange(of: line.quantity) { _ in enteredTotal = nil }
        .onChange(of: line.unitPrice) { next in
            if let raw = enteredTotal, !next.isEmpty,
               (try? PurchaseDraftPolicy.unitPriceForExactLineTotal(raw, line: line)) != next {
                enteredTotal = nil
            }
        }
        .sheet(isPresented: $showFruitPicker) {
            NavigationView {
                List(fruits.filter { fruitQuery.isEmpty || $0.name.localizedCaseInsensitiveContains(fruitQuery) }) { fruit in
                    Button {
                        selectFruit(fruit)
                        showFruitPicker = false
                    } label: {
                        HStack {
                            Text(fruit.name).foregroundColor(.primary)
                            Spacer()
                            if line.fruitSyncID == fruit.id { Image(systemName: "checkmark").foregroundColor(TXTheme.primary) }
                        }
                    }
                }.searchable(text: $fruitQuery, prompt: "搜索商品")
                .navigationTitle("选择商品").navigationBarTitleDisplayMode(.inline)
                .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { showFruitPicker = false } } }
            }.navigationViewStyle(.stack)
        }
    }

    // Only explicit identity changes may seed a historical price. Loading,
    // importing, refreshing, or re-rendering an existing draft does not.
    private func selectFruit(_ fruit: TestLookup) {
        guard line.sourcePlanItemSyncID == nil, fruit.id != line.fruitSyncID else { return }
        enteredTotal = nil
        line.fruitSyncID = fruit.id
        line.fruitName = fruit.name
        applyPriceForNewIdentity()
    }

    private func selectUnit(_ unit: String) {
        guard line.sourcePlanItemSyncID == nil, unit != line.unit else { return }
        enteredTotal = nil
        line.unit = unit
        // A per-piece weight from a different unit is not interchangeable.
        line.unitWeightJin = "0"
        applyPriceForNewIdentity()
    }

    private func applyPriceForNewIdentity() {
        line.unitPrice = "0"
        guard !model.isUsingCachedAuthorization, model.lastSyncAt != nil,
              model.errorMessage == nil, line.fruitName != "总价",
              let hint = PurchaseLastPricePolicy.unambiguousSuggestion(
                fruitSyncID: line.fruitSyncID, unit: line.unit,
                records: Array(model.snapshot.records.values), onOrBefore: purchaseDate) else { return }
        line.unitPrice = hint
    }

    private var unitField: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("单位").font(.caption2).foregroundColor(.secondary)
            Menu {
                ForEach(["箱", "筐", "件", "袋"], id: \.self) { unit in
                    Button(unit) { selectUnit(unit) }
                }
            } label: {
                HStack(spacing: 2) {
                    Text(line.unit.isEmpty ? "单位" : line.unit)
                        .lineLimit(1).minimumScaleFactor(0.7)
                    Image(systemName: "chevron.down").font(.system(size: 8))
                }
                .font(.subheadline)
                .foregroundColor(.primary)
                .frame(maxWidth: .infinity, minHeight: TXCoreLayout.compactFieldHeight)
                .overlay(RoundedRectangle(cornerRadius: 6).stroke(Color.secondary.opacity(0.4)))
            }
            .disabled(line.sourcePlanItemSyncID != nil)
            .accessibilityLabel("单位 " + line.unit)
        }.frame(maxWidth: .infinity)
    }

    // Reference only. Missing stock is unknown, never fabricated as zero.
    private var stockField: some View {
        let matches = PurchaseImportPolicy.inventory(Array(model.snapshot.records.values), on: purchaseDate)
            .filter { $0.fruitSyncID == line.fruitSyncID && $0.unit == line.unit }
        let value = matches.count == 1 ? matches[0].referenceQuantity : "—"
        return VStack(alignment: .leading, spacing: 2) {
            Text("库存").font(.caption2).foregroundColor(.secondary)
            Text(value).font(.subheadline.monospacedDigit()).lineLimit(1)
                .minimumScaleFactor(0.6)
                .frame(maxWidth: .infinity, minHeight: TXCoreLayout.compactFieldHeight)
        }.accessibilityLabel("最近已保存库存 " + value)
    }

    private var totalField: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("总价").font(.caption2).foregroundColor(.secondary)
            if line.fruitName.trimmingCharacters(in: .whitespacesAndNewlines) == "总价" && line.quantity == "1" {
                TXFastNumericField(text: $line.unitPrice, label: "整单总价")
                    .frame(height: TXCoreLayout.compactFieldHeight)
            } else {
                TXFastNumericField(text: Binding(
                    get: { enteredTotal ?? subtotal.map(PurchaseDraftPolicy.display) ?? "" },
                    set: { raw in
                        enteredTotal = raw
                        // Invalid intermediate input invalidates canonical price.
                        // The original strict draft validation blocks save.
                        line.unitPrice = (try? PurchaseDraftPolicy.unitPriceForExactLineTotal(raw, line: line)) ?? ""
                    }), label: "商品总价",
                    enabled: !line.fruitSyncID.isEmpty && line.fruitName != "总价", distinguishEmpty: true)
                    .frame(height: TXCoreLayout.compactFieldHeight)
            }
        }.frame(maxWidth: .infinity)
    }

    private func input(_ name: String, value: Binding<String>,
                       numeric: Bool = true,
                       editable: Bool = true) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(name).font(.caption2).foregroundColor(.secondary)
            if numeric {
                TXFastNumericField(text: value, label: name, enabled: editable)
                    .frame(height: TXCoreLayout.compactFieldHeight)
            } else {
                TextField(name, text: value)
                    .disabled(!editable)
                    .textFieldStyle(.roundedBorder)
                    .font(.subheadline)
                    .frame(height: TXCoreLayout.compactFieldHeight)
                    .accessibilityLabel(name)
            }
        }
        .frame(maxWidth: .infinity)
    }
}
