import Foundation

@main
struct GatewayTokenTests {
    static func main() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: root) }
        let directory = root.appendingPathComponent("Credentials")
        let store = GatewayToken(directory: directory)
        let missing = try store.load()
        precondition(missing == nil)

        try store.save("fixture-token")
        let reopened = try GatewayToken(directory: directory).load()
        precondition(reopened == "fixture-token")
        let files = try FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)
        precondition(files.count == 1)
        precondition(tryPermissions(directory) == 0o700)
        precondition(tryPermissions(files[0]) == 0o600)

        try store.save("rotated-fixture-token")
        let rotated = try GatewayToken(directory: directory).load()
        precondition(rotated == "rotated-fixture-token")
        precondition(tryPermissions(files[0]) == 0o600)
        print("PASS: missing token, persistence across instances, replacement, private permissions")
    }

    private static func tryPermissions(_ url: URL) -> Int? {
        (try? FileManager.default.attributesOfItem(atPath: url.path)[.posixPermissions]) as? Int
    }
}
