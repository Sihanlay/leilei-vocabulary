import AppKit

@main
struct ClipboardWordTests {
    static func main() throws {
        precondition(ShortcutBinding.defaultGlobal.displayString == "⌃⌘L")
        precondition(ShortcutBinding.codex.displayString == "⌘L")
        precondition(ShortcutBinding.optionCmdL.displayString == "⌥⌘L")
        precondition(ShortcutBinding.shiftCmdL.displayString == "⇧⌘L")
        precondition(!ShortcutBinding.defaultGlobal.conflictsWithBrowserAddressBar)
        precondition(ShortcutBinding.codex.conflictsWithBrowserAddressBar)

        let suiteName = "local.leilei.vocabulary.tests.\(UUID().uuidString)"
        let defaults = UserDefaults(suiteName: suiteName)!
        defer { defaults.removePersistentDomain(forName: suiteName) }

        let settings = ShortcutSettings(defaults: defaults)
        precondition(settings.globalEnabled)
        precondition(settings.globalBinding == .defaultGlobal)
        precondition(settings.codexCmdLEnabled)
        precondition(settings.activeShortcutHint == "⌃⌘L")
        precondition(ClipboardShortcut.appliesCodexFallback(to: "com.openai.codex", settings: settings))
        precondition(!ClipboardShortcut.appliesCodexFallback(to: "com.apple.Safari", settings: settings))
        precondition(!ClipboardShortcut.appliesCodexFallback(to: nil, settings: settings))

        settings.globalBinding = .codex
        precondition(!ClipboardShortcut.appliesCodexFallback(to: "com.openai.codex", settings: settings))

        settings.globalEnabled = false
        precondition(settings.activeShortcutHint == "⌘L")
        precondition(ClipboardShortcut.appliesCodexFallback(to: "com.openai.codex", settings: settings))

        let reloaded = ShortcutSettings(defaults: defaults)
        precondition(!reloaded.globalEnabled)
        precondition(reloaded.globalBinding == .codex)

        let directory = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: directory) }
        let url = directory.appendingPathComponent("Words.json")
        let store = WordStore(url: url)
        let clipboard = NSPasteboard.withUniqueName()
        defer { clipboard.releaseGlobally() }
        clipboard.clearContents()
        let empty = try ClipboardWord.save(from: clipboard, to: store)
        precondition(empty == .empty)
        precondition(clipboard.setString(" \n serendipity \t ", forType: .string))
        let added = try ClipboardWord.save(from: clipboard, to: store)
        precondition(added == .added("serendipity"))
        precondition(clipboard.setString("Serendipity", forType: .string))
        let duplicate = try ClipboardWord.save(from: clipboard, to: store)
        precondition(duplicate == .duplicate("serendipity"))
        precondition(WordStore(url: url).words.map(\.text) == ["serendipity"])
        precondition(clipboard.string(forType: .string) == "Serendipity")
        print("PASS: global & Codex shortcut settings, clipboard saved exactly once, clipboard preserved")
    }
}
