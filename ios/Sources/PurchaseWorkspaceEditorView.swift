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
         onSave: @escaping (PurchaseWorkspaceDraft) -> Bool) {
        self.original = original
        self.account = account
        self.bookID = bookID
        self.onSave = onSave
        self.onClose = onClose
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
            remark != originalRemark || lines != originalLines
        if changedFields { return true }
        // Do not warn merely because the only available buyer was autofilled.
        return buyerSyncID != originalBuyerID &&
            !(originalBuyerID.isEmpty &&
              model.snapshot.testPartners.count == 1 &&
              model.snapshot.testPartners[0].id == buyerSyncID)
    }
    private var hasPlanSource: Bool {
        lines.contains { $0.sourcePlanItemSyncID != nil }
    }

    private func closeEditor() {
        if let onClose { onClose() }
        else { dismiss() }
    }

    private func requestClose() {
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
            Button(action: save) {
                Label(model.selectedBook.map { book in
                          model.purchaseCommitCapabilities?.eligible(book: book) == true
                      } == true
                      ? "完成采购" : "保存本机采购",
                      systemImage: "square.and.arrow.down")
                    .frame(maxWidth: .infinity, minHeight: 36)
            }
            .buttonStyle(.borderedProminent)
            .disabled(!canEdit || model.isBusy)
            Text(model.selectedBook.map { book in
                    model.purchaseCommitCapabilities?.eligible(book: book) == true
                        ? "保存后确认同步，云端核对成功才算完成。"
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
            if original == nil, initialImportSource == nil,
               lines.count == 1, lines[0].fruitSyncID.isEmpty,
               model.snapshot.testFruits.filter({ $0.name == "总价" }).count == 1,
               let placeholder = model.snapshot.testFruits.first(where: { $0.name == "总价" }) {
                lines[0].fruitSyncID = placeholder.id
                lines[0].fruitName = placeholder.name
            }
            if original == nil, buyerSyncID.isEmpty,
               model.snapshot.testPartners.count == 1 {
                buyerSyncID = model.snapshot.testPartners[0].id
            }
            if !openedInitialImport, let initialImportSource, canEdit, !hasPlanSource {
                openedInitialImport = true
                importSource = initialImportSource
                showImportPicker = true
            }
        }
        .interactiveDismissDisabled(hasUnsavedInput)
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
    @State private var showTotalEditor = false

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
                Picker("商品", selection: $line.fruitSyncID) {
                    Text("请选择商品").tag("")
                    ForEach(fruits) { fruit in
                        Text(fruit.name).tag(fruit.id)
                    }
                }
                .pickerStyle(MenuPickerStyle())
                .lineLimit(1)
                .minimumScaleFactor(0.8)
                .padding(.horizontal, 8).frame(minHeight: 34)
                .background(TXTheme.header, in: Capsule())
                .overlay(Capsule().stroke(Color.secondary.opacity(0.35)))
                .disabled(line.sourcePlanItemSyncID != nil)
                .onChange(of: line.fruitSyncID) { next in
                    // Different goods must not inherit the previous goods'
                    // unit price. A valid historical price is optional and
                    // only copied via the explicit "填入" action below.
                    line.unitPrice = "0"
                    line.fruitName = fruits.first { $0.id == next }?.name ?? ""
                    line.sourcePlanItemSyncID = nil
                }
                .onChange(of: line.unit) { _ in
                    // "件" and "箱" may have completely different unit costs.
                    // Retain quantity and weight, but require the new price
                    // to be explicitly entered or selected from its own unit.
                    line.unitPrice = "0"
                    line.sourcePlanItemSyncID = nil
                }
                Spacer(minLength: 4)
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
                    input("单位", value: $line.unit, numeric: false,
                          editable: line.sourcePlanItemSyncID == nil)
                }
                HStack(spacing: 6) {
                    input("重量", value: $line.unitWeightJin)
                    input("单价", value: $line.unitPrice)
                    totalField
                }
            } else {
                HStack(alignment: .bottom, spacing: 4) {
                    stockField.frame(maxWidth: 38)
                    input("数量", value: $line.quantity)
                    input("单位", value: $line.unit, numeric: false,
                          editable: line.sourcePlanItemSyncID == nil).frame(maxWidth: 46)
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
                        // Never auto-overwrite a user's real input.
                        line.unitPrice = String(
                            format: "%.2f", lastPrice.price)
                    }
                    .font(.caption2)
                }
            }
            if sizeCategory.isAccessibilityCategory {
                Text("重量为每件重量（斤）").font(.caption2).foregroundColor(.secondary)
            }
         }
        .padding(6)
        .background(Color(UIColor.secondarySystemGroupedBackground),
                    in: RoundedRectangle(cornerRadius: 8))
        .sheet(isPresented: $showTotalEditor) {
            TXPurchaseLineTotalEditor(line: line, initialTotal: subtotal.map(PurchaseDraftPolicy.display) ?? "") { price in
                line.unitPrice = price
            }
        }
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
            if line.fruitName.trimmingCharacters(in: .whitespacesAndNewlines) == "总价" &&
                line.quantity == "1" {
                TXFastNumericField(text: $line.unitPrice, label: "整单总价")
                    .frame(height: TXCoreLayout.compactFieldHeight)
            } else {
            Button {
                showTotalEditor = true
            } label: {
                HStack(spacing: 3) {
                    Spacer(minLength: 0)
                    Text(subtotal.map { PurchaseDraftPolicy.display($0) } ?? "待核对")
                        .monospacedDigit().lineLimit(1).minimumScaleFactor(0.7)
                    Image(systemName: "pencil").font(.caption2)
                }
                .font(.subheadline.bold())
                .foregroundColor(subtotal == nil ? .orange : TXTheme.primary)
                .padding(.horizontal, 5)
                .frame(height: TXCoreLayout.compactFieldHeight)
                .background(TXTheme.header, in: RoundedRectangle(cornerRadius: 5))
                .overlay(RoundedRectangle(cornerRadius: 5).stroke(Color.secondary.opacity(0.3)))
            }.buttonStyle(.plain)
            .disabled(line.fruitSyncID.isEmpty || line.fruitName.trimmingCharacters(in: .whitespacesAndNewlines) == "总价")
            .accessibilityLabel("编辑商品总价")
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

/// Explicit confirmation keeps incomplete/invalid totals from leaking into a
/// persisted draft; existing order construction still sums quantity × price.
private struct TXPurchaseLineTotalEditor: View {
    @Environment(\.dismiss) private var dismiss
    let line: PurchaseDraftLine
    let onApply: (String) -> Void
    @State private var amount: String

    init(line: PurchaseDraftLine, initialTotal: String, onApply: @escaping (String) -> Void) {
        self.line = line
        self.onApply = onApply
        _amount = State(initialValue: initialTotal)
    }

    private var result: Result<String, Error> {
        Result { try PurchaseDraftPolicy.unitPriceForExactLineTotal(amount, line: line) }
    }

    var body: some View {
        NavigationView {
            Form {
                Section {
                    Text(line.fruitName + " · " + line.quantity + line.unit)
                    HStack {
                        Text("商品总价")
                        Spacer()
                        TXFastNumericField(text: $amount, label: "商品总价").frame(width: 125, height: 36)
                    }
                    switch result {
                    case .success(let price):
                        Text("反算单价 " + price + "/" + line.unit).foregroundColor(TXTheme.primary)
                    case .failure:
                        Text("请填写有效总价；两位小数单价必须能精确对应总价，不自动改变实付金额。")
                            .font(.caption).foregroundColor(.orange)
                    }
                }
                Button("确定并填入单价") {
                    guard case .success(let price) = result else { return }
                    onApply(price)
                    dismiss()
                }.disabled((try? result.get()) == nil)
            }
            .navigationTitle("修改商品总价")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } } }
        }.navigationViewStyle(StackNavigationViewStyle())
    }
}
