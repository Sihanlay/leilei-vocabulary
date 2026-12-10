import Foundation

private struct LegacyWord: Encodable {
    let id: UUID
    let text: String
    let date: Date
    let explanation: WordExplanation?
}

@main
struct StoreTests {
    static func main() throws {
        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appendingPathComponent("Words.json")
        let store = WordStore(url: url)
        try store.add("  Serendipity\n")
        try store.add("serendipity")
        try store.add(" \t\n")
        try store.add("look   up")
        let reopened = WordStore(url: url)
        precondition(reopened.words.map(\.text) == ["look up", "Serendipity"])
        try reopened.remove(id: reopened.words[0].id)
        precondition(WordStore(url: url).words.map(\.text) == ["Serendipity"])
        let explanation = WordExplanation(
            pronunciation: "/ˌser.ənˈdɪp.ə.ti/",
            meanings: ["名词：意外发现有价值事物的运气"],
            usage: "强调意外的幸运发现。",
            examples: [.init(sentence: "It was pure serendipity.", translation: "这纯属意外之喜。")]
        )
        let legacy = LegacyWord(id: UUID(), text: "serendipity", date: Date(), explanation: explanation)
        try JSONEncoder().encode([legacy]).write(to: url)
        let migrated = WordStore(url: url)
        precondition(migrated.words.first?.explanation == explanation)
        precondition(migrated.words.first?.categoryID == nil && migrated.words.first?.familiarity == nil)

        let work = try migrated.addCategory("  工作英语  ")
        let empty = try migrated.addCategory("旅行")
        try migrated.setCategory(work, for: legacy.id)
        try migrated.setFamiliarity(.unfamiliar, for: legacy.id)
        try migrated.add("lookup")

        let categorized = WordStore(url: url)
        precondition(categorized.categories.map(\.name) == ["工作英语", "旅行"])
        precondition(categorized.words.first(where: { $0.id == legacy.id })?.explanation == explanation)
        precondition(categorized.matchingWords(query: "SEREN", category: .category(work), familiarity: .unfamiliar).map(\.id) == [legacy.id])
        precondition(categorized.matchingWords(query: "", category: .category(empty), familiarity: nil).isEmpty)
        precondition(categorized.matchingWords(query: "", category: .uncategorized, familiarity: .unmarked).map(\.text) == ["lookup"])

        try categorized.renameCategory(work, to: "商务英语")
        try categorized.setFamiliarity(.familiar, for: legacy.id)
        let renamed = WordStore(url: url)
        precondition(renamed.categories.first?.name == "商务英语")
        precondition(renamed.matchingWords(query: "", category: .category(work), familiarity: .familiar).map(\.id) == [legacy.id])
        try renamed.deleteCategory(work)
        let afterRemoval = WordStore(url: url)
        precondition(afterRemoval.words.first(where: { $0.id == legacy.id })?.categoryID == nil)
        precondition(afterRemoval.words.first(where: { $0.id == legacy.id })?.familiarity == .familiar)
        precondition(afterRemoval.words.first(where: { $0.id == legacy.id })?.explanation == explanation)
        precondition(afterRemoval.categories.map(\.id) == [empty])
        do {
            _ = try afterRemoval.addCategory(" 旅行 ")
            preconditionFailure("A duplicate category must be rejected")
        } catch {
            precondition(afterRemoval.categories.count == 1)
        }
        try afterRemoval.remove(id: legacy.id)
        try afterRemoval.saveExplanation(explanation, for: legacy.id)
        precondition(WordStore(url: url).words.map(\.text) == ["lookup"])
        try Data("invalid json".utf8).write(to: url)
        do {
            try WordStore(url: url).add("new word")
            preconditionFailure("Unreadable data must be preserved")
        } catch {
            let contents = try String(contentsOf: url, encoding: .utf8)
            precondition(contents == "invalid json")
        }
        print("PASS: normalization, deduplication, legacy compatibility, explanation persistence, category lifecycle, combined filters, familiarity, deletion, corrupt-data protection")
    }
}
