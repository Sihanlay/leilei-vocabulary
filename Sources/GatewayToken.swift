import Foundation

struct GatewayToken {
    private let directory: URL
    private var file: URL { directory.appendingPathComponent("AxonHubToken") }

    init(directory: URL = URL.applicationSupportDirectory
        .appendingPathComponent("累累单词本", isDirectory: true)
        .appendingPathComponent("Credentials", isDirectory: true)
    ) {
        self.directory = directory
    }

    func load() throws -> String? {
        do {
            return try Self.validated(String(contentsOf: file, encoding: .utf8))
        } catch let error as CocoaError where error.code == .fileReadNoSuchFile {
            return nil
        }
    }

    func save(_ token: String) throws {
        let token = try Self.validated(token)
        let fileManager = FileManager.default
        let privateDirectory: [FileAttributeKey: Any] = [.posixPermissions: 0o700]
        try fileManager.createDirectory(at: directory, withIntermediateDirectories: true, attributes: privateDirectory)
        let attributes = try fileManager.attributesOfItem(atPath: directory.path)
        guard attributes[.type] as? FileAttributeType == .typeDirectory else {
            throw CocoaError(.fileWriteInvalidFileName)
        }
        // Keep atomic-write temporary files inside a directory readable only by this user.
        try fileManager.setAttributes(privateDirectory, ofItemAtPath: directory.path)
        try Data(token.utf8).write(to: file, options: .atomic)
        try fileManager.setAttributes([.posixPermissions: 0o600], ofItemAtPath: file.path)
    }

    private static func validated(_ input: String) throws -> String {
        let token = input.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !token.isEmpty, !token.contains(where: \.isWhitespace) else { throw InvalidToken() }
        return token
    }

    private struct InvalidToken: LocalizedError {
        var errorDescription: String? { "AxonHub 访问令牌格式无效，请在设置中重新保存。" }
    }
}
