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
                .onChange(of: scenePhase) { phase in
                    if phase == .active {
                        Task { await model.refreshSessionIfNeeded() }
                    }
                }
        }
    }
}
