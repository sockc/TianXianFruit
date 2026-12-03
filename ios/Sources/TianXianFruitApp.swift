import SwiftUI

@main
struct TianXianFruitApp: App {
    @StateObject private var model = LedgerViewModel()
    @Environment(\.scenePhase) private var scenePhase

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(model)
                .task { await model.restoreSession() }
                .task(id: scenePhase) {
                    guard scenePhase == .active else { return }
                    await model.refreshSessionIfNeeded()
                    // Foreground recovery, without a separate per-page poll.
                    // iOS suspension cancels this task; persisted intents survive.
                    while !Task.isCancelled {
                        do { try await Task.sleep(nanoseconds: 30_000_000_000) }
                        catch { return }
                        if Task.isCancelled { return }
                        await model.refreshSessionIfNeeded()
                    }
                }
        }
    }
}
