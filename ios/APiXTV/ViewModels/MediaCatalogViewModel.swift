import Foundation
import SwiftUI

@MainActor
final class MediaCatalogViewModel: ObservableObject {
    @Published private(set) var sections: [MediaKind: [MediaBrowseSection]] = [:]
    @Published private(set) var loadingKinds: Set<MediaKind> = []
    @Published private(set) var errors: [MediaKind: String] = [:]
    @Published var searchResults: [MediaItem] = []
    @Published var isSearching = false
    @Published var searchError: String?

    private let api = MediaAPI()
    private var loadedKinds: Set<MediaKind> = []

    func sections(for kind: MediaKind) -> [MediaBrowseSection] {
        sections[kind] ?? []
    }

    func load(_ kind: MediaKind, forceRefresh: Bool = false) async {
        guard !loadingKinds.contains(kind) else { return }
        if loadedKinds.contains(kind) && !forceRefresh { return }
        loadingKinds.insert(kind)
        errors[kind] = nil
        defer { loadingKinds.remove(kind) }
        do {
            let result = try await api.homeSections(for: kind)
            sections[kind] = result
            loadedKinds.insert(kind)
        } catch {
            errors[kind] = error.localizedDescription
        }
    }

    func search(_ query: String, kind: MediaKind) async {
        let cleaned = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard cleaned.count >= 2 else {
            searchResults = []
            searchError = nil
            return
        }
        isSearching = true
        searchError = nil
        defer { isSearching = false }
        do {
            searchResults = try await api.search(cleaned, kind: kind)
        } catch {
            searchError = error.localizedDescription
            searchResults = []
        }
    }
}
