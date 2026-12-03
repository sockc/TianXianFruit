import Foundation

/// A preference, never an authorization source. The server's available book
/// list is the only list from which a selected book may be restored.
enum TXLastBookPreference {
    private static func key(_ account: String) -> String {
        "ios.last-selected-book.v1." + Data(account.utf8).base64EncodedString()
    }
    static func load(account: String, defaults: UserDefaults = .standard) -> String? {
        defaults.string(forKey: key(account))
    }
    static func save(_ bookID: String, account: String, defaults: UserDefaults = .standard) {
        guard !account.isEmpty, !bookID.isEmpty else { return }
        defaults.set(bookID, forKey: key(account))
    }
    static func choose(books: [CloudBook], preferred: String?) -> String? {
        let available = books.filter(\.isAvailable)
        if let preferred, available.contains(where: { $0.id == preferred }) { return preferred }
        return available.first?.id
    }
}
