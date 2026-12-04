import SwiftUI

@MainActor
final class TXSettlementAtomicCoordinator: ObservableObject {
    @Published private(set) var attempt: TXSettlementCommitAttempt?
    @Published private(set) var busy = false
    @Published private(set) var message = ""
    private let store: TXSettlementCommitStore?
    init() { store = try? TXSettlementCommitStore() }

    func restore(_ proposal: TXSettlementLocalPreparation) {
        guard !busy else { return }
        do {
            guard let store else { throw TXSettlementAtomicError.storage }
            attempt = try store.load(account: proposal.account, book: proposal.bookID)
            message = attempt?.label ?? "尚未实际提交；服务端确认前操作将持久锁定"
        } catch { message = error.localizedDescription }
    }

    func submit(_ proposal: TXSettlementLocalPreparation,
                model: LedgerViewModel) async {
        guard !busy else { return }
        busy = true
        defer { busy = false }
        do {
            // Avoid creating a durable unknown-operation lock when the current
            // book/account/capability already forbids submission.
            guard scopeMatches(proposal, model), !model.isBusy,
                  !model.isSettlementCommitBusy, !model.isLedgerV33Busy, !model.v33HasPending,
                  model.settlementCloudBookAllowed else {
                throw TXSettlementAtomicError.scope
            }
            guard let store else { throw TXSettlementAtomicError.storage }
            let prior = try store.load(account: proposal.account, book: proposal.bookID)
            guard TXSettlementSubmissionPolicy.canBegin(proposal, prior: prior)
            else { throw TXSettlementAtomicError.locked }
            guard TXSettlementCommitReadback.original(proposal, in: model.snapshot)
            else { throw TXSettlementAtomicError.stale }
            if model.settlementCommitCapabilities?.scope == "formal" {
                try await TXFormalLedgerAccess.confirmFinance()
                guard scopeMatches(proposal, model), model.settlementCloudBookAllowed,
                      !model.isBusy, !model.isLedgerV33Busy, !model.v33HasPending,
                      TXSettlementCommitReadback.original(proposal, in: model.snapshot) else { throw TXSettlementAtomicError.stale }
                let latest = try store.load(account: proposal.account, book: proposal.bookID)
                guard TXSettlementSubmissionPolicy.canBegin(proposal, prior: latest) else { throw TXSettlementAtomicError.locked }
            }
            // Save immutable account/book/UUID/expected versions BEFORE any POST.
            guard scopeMatches(proposal, model), !model.isLedgerV33Busy,
                  !model.isSettlementCommitBusy, !model.v33HasPending,
                  TXSettlementCommitReadback.original(proposal, in: model.snapshot),
                  TXSettlementSubmissionPolicy.canBegin(proposal, prior: try store.load(account: proposal.account, book: proposal.bookID))
            else { throw TXSettlementAtomicError.stale }
            let locked = TXSettlementCommitAttempt(
                proposal: proposal, phase: .unknown, receipt: nil, updatedAt: Date(),
                localDispatchState: "ready")
            try store.save(locked)
            attempt = locked
            message = locked.label
            model.requestLocalWriteSync()
        } catch {
            message = error.localizedDescription + "；不得使用新操作ID重发"
        }
    }

    func recover(model: LedgerViewModel) async {
        guard !busy, var previous = attempt,
              previous.phase != .confirmed else { return }
        if previous.localDispatchState != nil {
            model.requestLocalWriteSync()
            return
        }
        busy = true
        defer { busy = false }
        do {
            guard scopeMatches(previous.proposal, model) else {
                throw TXSettlementAtomicError.scope
            }
            guard let store else { throw TXSettlementAtomicError.storage }
            let receipt: TXSettlementCommitReceipt
            if let saved = previous.receipt { receipt = saved }
            else {
                guard let fetched = try await model.findSettlementOperation(previous.proposal)
                else { throw TXSettlementAtomicError.unknown }
                receipt = fetched
            }
            guard receipt.matches(previous.proposal) else {
                throw TXSettlementAtomicError.invalidReceipt
            }
            previous.receipt = receipt
            previous.phase = .accepted
            previous.updatedAt = Date()
            try store.save(previous)
            attempt = previous
            await model.refresh(forceFull: true)
            try confirmReadback(model)
        } catch {
            message = error.localizedDescription + "；只允许查询同一操作ID"
        }
    }

    private func scopeMatches(_ proposal: TXSettlementLocalPreparation,
                              _ model: LedgerViewModel) -> Bool {
        model.v34LocalCandidate &&
        model.selectedBookID?.lowercased() == proposal.bookID.lowercased() &&
        model.account?.username.lowercased() == proposal.account.lowercased()
    }

    private func confirmReadback(_ model: LedgerViewModel) throws {
        guard let store, var saved = attempt, let receipt = saved.receipt else {
            throw TXSettlementAtomicError.storage
        }
        guard scopeMatches(saved.proposal, model) else {
            throw TXSettlementAtomicError.scope
        }
        let assessment = TXSettlementCommitReadback.assessment(
            saved.proposal, receipt: receipt,
            snap: model.snapshot, cursor: model.currentCursor)
        guard assessment == .verified else {
            message = assessment.explanation
            return
        }
        saved.phase = .confirmed
        saved.updatedAt = Date()
        try store.save(saved)
        attempt = saved
        message = saved.label
    }
}

struct TXSettlementAtomicSubmitView: View {
    @EnvironmentObject private var model: LedgerViewModel
    @StateObject private var coordinator = TXSettlementAtomicCoordinator()
    @Environment(\.dismiss) private var dismiss
    @State private var cancelUnsentConfirmation = false
    let proposal: TXSettlementLocalPreparation

    private var matchingTestBook: Bool {
        model.v34LocalCandidate &&
        model.selectedBookID?.lowercased() == proposal.bookID.lowercased() &&
        model.account?.username.lowercased() == proposal.account.lowercased()
    }
    private var canSubmit: Bool {
        matchingTestBook && model.settlementCloudBookAllowed
    }

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                Label("确认当日结算", systemImage: "checkmark.shield.fill")
                    .font(.headline).foregroundColor(TXTheme.primary)
                HStack {
                    Text("当前已登记").foregroundColor(.secondary)
                    Spacer()
                    Text(TXSettlementPreparationPolicy.yuan(
                        proposal.expectedSettledCents)).bold()
                }.font(.subheadline)
                HStack {
                    Text("修改后登记").foregroundColor(.secondary)
                    Spacer()
                    Text(TXSettlementPreparationPolicy.yuan(
                        proposal.targetSettledCents)).bold()
                        .foregroundColor(TXTheme.primary)
                }.font(.subheadline)
                DisclosureGroup("操作详情") {
                    Text(proposal.verificationSummary)
                        .font(.caption2).textSelection(.enabled)
                }
                .font(.caption).foregroundColor(.secondary)
                if !matchingTestBook {
                    Label("账号或账本已变化，资金操作禁止执行。",
                          systemImage: "lock.shield.fill")
                        .font(.caption).foregroundColor(.orange)
                } else if !canSubmit {
                    Label("服务器结算权限未启用或权限不匹配。",
                          systemImage: "lock.shield.fill")
                        .font(.caption).foregroundColor(.orange)
                } else {
                    Label("只修改已保存的单笔当日转账金额及其日结状态，保留安卓计算规则。",
                          systemImage: "info.circle")
                        .font(.caption).foregroundColor(.secondary)
                }
                if let attempt = coordinator.attempt {
                    Text(attempt.label).font(.subheadline.bold())
                        .foregroundColor(attempt.phase == .confirmed ?
                                         TXTheme.primary : .orange)
                    Text("操作ID：" + attempt.proposal.id)
                        .font(.caption2).textSelection(.enabled)
                }
                Button {
                    Task { await coordinator.submit(proposal, model: model) }
                } label: {
                    Label("确认结算", systemImage: "checkmark.shield")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.borderedProminent)
                .disabled(!canSubmit || coordinator.busy ||
                          !TXSettlementSubmissionPolicy.canBegin(
                            proposal, prior: coordinator.attempt))
                Button {
                    Task { await coordinator.recover(model: model) }
                } label: {
                    Label("重新核对结算结果", systemImage: "arrow.clockwise")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.bordered)
                .disabled(!matchingTestBook || coordinator.busy ||
                          coordinator.attempt == nil ||
                          coordinator.attempt?.phase == .confirmed)
                if coordinator.busy { ProgressView() }
                if !coordinator.message.isEmpty {
                    Text(coordinator.message)
                        .font(.caption).foregroundColor(.secondary)
                }
                if coordinator.attempt?.phase == .confirmed {
                    Button("完成并返回结算表") { dismiss() }
                        .buttonStyle(.borderedProminent)
                } else if coordinator.attempt?.localDispatchState != nil {
                    Text("本机已保存，服务器确认前不计作已结清。")
                        .font(.caption).foregroundColor(.orange)
                    Button("返回结算表") { dismiss() }.buttonStyle(.bordered)
                    if coordinator.attempt?.localDispatchState == "ready" {
                        Button("取消尚未发送的登记", role: .destructive) {
                            cancelUnsentConfirmation = true
                        }.font(.caption).disabled(model.localWriteSyncBusy || model.isSettlementCommitBusy)
                    }
                }
                // Recover the original operation before any new financial write.
                SyncFooter()
            }.padding(12)
        }
        .navigationTitle("结算操作核对")
        .navigationBarTitleDisplayMode(.inline)
        .alert("取消尚未发送的登记？", isPresented: $cancelUnsentConfirmation) {
            Button("取消登记", role: .destructive) {
                model.cancelUnsentSettlement(proposal)
                coordinator.restore(proposal)
            }
            Button("保留", role: .cancel) {}
        } message: { Text("仅取消本机待发送请求，不改变已登记金额。已发送的操作不能取消。") }
        .onChange(of: model.localWriteSyncRevision) { _ in coordinator.restore(proposal) }
        .task {
            coordinator.restore(proposal)
            if matchingTestBook && model.settlementCommitCapabilities == nil {
                await model.refreshSettlementCapabilities()
            }
        }
    }
}
