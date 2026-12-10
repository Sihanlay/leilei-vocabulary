import Foundation

struct WordExplanation: Codable, Equatable {
    struct Example: Codable, Equatable {
        let sentence: String
        let translation: String
    }

    let pronunciation: String
    let meanings: [String]
    let usage: String
    let examples: [Example]
}
