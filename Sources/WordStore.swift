import Foundation
import Combine

enum Familiarity: String, Codable, CaseIterable {
    case unmarked, unfamiliar, familiar

    var title: String {
        switch self {
        case .unmarked: return "未标记"
        case .unfamiliar: return "不熟悉"
        case .familiar: return "熟悉"
        }
    }
}

struct Word: Codable, Identifiable {
    let id: UUID
    let text: String
    let date: Date
    var explanation: WordExplanation? = nil
    var categoryID: UUID? = nil
    var familiarity: Familiarity? = nil
}

struct WordCategory: Codable, Identifiable {
    let id: UUID
    var name: String
}

enum CategoryFilter: Hashable {
    case all, uncategorized, category(UUID)

    func includes(_ word: Word) -> Bool {
        switch self {
        case .all: return true
        case .uncategorized: return word.categoryID == nil
        case .category(let id): return word.categoryID == id
        }
    }
}

enum WordAddition: Equatable {
    case empty
    case added(String)
    case duplicate(String)
}

final class WordStore: ObservableObject {
    private struct DataFile: Codable {
        var words: [Word] = []
        var categories: [WordCategory] = []
    }

    @Published private var data = DataFile()
    private(set) var loadError: Error?
    private let url: URL

    var words: [Word] { data.words }
    var categories: [WordCategory] { data.categories }

    init(url: URL) {
        self.url = url
        do {
            let bytes = try Data(contentsOf: url)
            let decoder = JSONDecoder()
            if let legacy = try? decoder.decode([Word].self, from: bytes) {
                data = DataFile(words: legacy)
            } else {
                data = try decoder.decode(DataFile.self, from: bytes)
            }
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            // A new wordbook starts empty.
        } catch {
            loadError = error
        }
    }

    func matchingWords(query: String, category: CategoryFilter, familiarity: Familiarity?) -> [Word] {
        let search = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return words.filter { word in
            category.includes(word) &&
            (familiarity == nil || familiarity == (word.familiarity ?? .unmarked)) &&
            (search.isEmpty || word.text.localizedCaseInsensitiveContains(search))
        }
    }

    @discardableResult
    func add(_ selection: String) throws -> WordAddition {
        let text = Self.normalized(selection)
        guard !text.isEmpty else { return .empty }
        if let existing = words.first(where: { $0.text.caseInsensitiveCompare(text) == .orderedSame }) {
            return .duplicate(existing.text)
        }
        var updated = data
        updated.words.insert(Word(id: UUID(), text: text, date: Date()), at: 0)
        try save(updated)
        return .added(text)
    }

    func remove(id: UUID) throws {
        var updated = data
        updated.words.removeAll { $0.id == id }
        try save(updated)
    }

    func saveExplanation(_ explanation: WordExplanation, for id: UUID) throws {
        guard let index = words.firstIndex(where: { $0.id == id }),
              words[index].explanation == nil else { return }
        var updated = data
        updated.words[index].explanation = explanation
        try save(updated)
    }

    @discardableResult
    func addCategory(_ name: String) throws -> UUID {
        let category = WordCategory(id: UUID(), name: try categoryName(name))
        var updated = data
        updated.categories.append(category)
        try save(updated)
        return category.id
    }

    func renameCategory(_ id: UUID, to name: String) throws {
        guard let index = categories.firstIndex(where: { $0.id == id }) else { return }
        var updated = data
        updated.categories[index].name = try categoryName(name, excluding: id)
        try save(updated)
    }

    func deleteCategory(_ id: UUID) throws {
        var updated = data
        updated.categories.removeAll { $0.id == id }
        for index in updated.words.indices where updated.words[index].categoryID == id {
            updated.words[index].categoryID = nil
        }
        try save(updated)
    }

    func setCategory(_ categoryID: UUID?, for wordID: UUID) throws {
        if let categoryID, !categories.contains(where: { $0.id == categoryID }) { return }
        guard let index = words.firstIndex(where: { $0.id == wordID }) else { return }
        var updated = data
        updated.words[index].categoryID = categoryID
        try save(updated)
    }

    func setFamiliarity(_ status: Familiarity, for wordID: UUID) throws {
        guard let index = words.firstIndex(where: { $0.id == wordID }) else { return }
        var updated = data
        updated.words[index].familiarity = status == .unmarked ? nil : status
        try save(updated)
    }

    private func categoryName(_ input: String, excluding id: UUID? = nil) throws -> String {
        let name = Self.normalized(input)
        guard !name.isEmpty else { throw CategoryError.emptyName }
        guard !categories.contains(where: { $0.id != id && $0.name.caseInsensitiveCompare(name) == .orderedSame }) else {
            throw CategoryError.duplicateName
        }
        return name
    }

    private static func normalized(_ text: String) -> String {
        text.split(whereSeparator: \.isWhitespace).joined(separator: " ")
    }

    private func save(_ updated: DataFile) throws {
        if let loadError { throw loadError }
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        try JSONEncoder().encode(updated).write(to: url, options: .atomic)
        data = updated
    }

    private enum CategoryError: LocalizedError {
        case emptyName, duplicateName

        var errorDescription: String? {
            switch self {
            case .emptyName: return "请输入分类名称。"
            case .duplicateName: return "这个分类名称已经存在。"
            }
        }
    }
}
