import AppKit
import Carbon.HIToolbox

enum ClipboardWord {
    static func save(from pasteboard: NSPasteboard, to store: WordStore) throws -> WordAddition {
        guard let text = pasteboard.string(forType: .string) else { return .empty }
        return try store.add(text)
    }
}

struct ShortcutBinding: Equatable, Codable {
    var keyCode: UInt32
    var modifiers: UInt32

    static let defaultGlobal = ShortcutBinding(keyCode: UInt32(kVK_ANSI_L), modifiers: UInt32(cmdKey | controlKey))
    static let codex = ShortcutBinding(keyCode: UInt32(kVK_ANSI_L), modifiers: UInt32(cmdKey))
    static let optionCmdL = ShortcutBinding(keyCode: UInt32(kVK_ANSI_L), modifiers: UInt32(cmdKey | optionKey))
    static let shiftCmdL = ShortcutBinding(keyCode: UInt32(kVK_ANSI_L), modifiers: UInt32(cmdKey | shiftKey))

    static let presets: [ShortcutBinding] = [.defaultGlobal, .optionCmdL, .shiftCmdL, .codex]

    var conflictsWithBrowserAddressBar: Bool {
        self == .codex
    }

    var displayString: String {
        var result = ""
        if modifiers & UInt32(controlKey) != 0 { result += "⌃" }
        if modifiers & UInt32(optionKey) != 0 { result += "⌥" }
        if modifiers & UInt32(shiftKey) != 0 { result += "⇧" }
        if modifiers & UInt32(cmdKey) != 0 { result += "⌘" }
        return result + Self.keyLabel(for: keyCode)
    }

    static func from(event: NSEvent) -> ShortcutBinding? {
        let flags = event.modifierFlags.intersection(.deviceIndependentFlagsMask)
        var carbonModifiers: UInt32 = 0
        if flags.contains(.control) { carbonModifiers |= UInt32(controlKey) }
        if flags.contains(.option) { carbonModifiers |= UInt32(optionKey) }
        if flags.contains(.shift) { carbonModifiers |= UInt32(shiftKey) }
        if flags.contains(.command) { carbonModifiers |= UInt32(cmdKey) }

        let hasPrimaryModifier = (carbonModifiers & UInt32(cmdKey | controlKey | optionKey)) != 0
        guard hasPrimaryModifier else { return nil }
        return ShortcutBinding(keyCode: UInt32(event.keyCode), modifiers: carbonModifiers)
    }

    private static func keyLabel(for keyCode: UInt32) -> String {
        keyLabels[Int(keyCode)] ?? "Key\(keyCode)"
    }

    private static let keyLabels: [Int: String] = [
        kVK_ANSI_A: "A", kVK_ANSI_B: "B", kVK_ANSI_C: "C", kVK_ANSI_D: "D",
        kVK_ANSI_E: "E", kVK_ANSI_F: "F", kVK_ANSI_G: "G", kVK_ANSI_H: "H",
        kVK_ANSI_I: "I", kVK_ANSI_J: "J", kVK_ANSI_K: "K", kVK_ANSI_L: "L",
        kVK_ANSI_M: "M", kVK_ANSI_N: "N", kVK_ANSI_O: "O", kVK_ANSI_P: "P",
        kVK_ANSI_Q: "Q", kVK_ANSI_R: "R", kVK_ANSI_S: "S", kVK_ANSI_T: "T",
        kVK_ANSI_U: "U", kVK_ANSI_V: "V", kVK_ANSI_W: "W", kVK_ANSI_X: "X",
        kVK_ANSI_Y: "Y", kVK_ANSI_Z: "Z",
        kVK_ANSI_0: "0", kVK_ANSI_1: "1", kVK_ANSI_2: "2", kVK_ANSI_3: "3",
        kVK_ANSI_4: "4", kVK_ANSI_5: "5", kVK_ANSI_6: "6", kVK_ANSI_7: "7",
        kVK_ANSI_8: "8", kVK_ANSI_9: "9",
        kVK_ANSI_Minus: "-", kVK_ANSI_Equal: "=", kVK_ANSI_LeftBracket: "[",
        kVK_ANSI_RightBracket: "]", kVK_ANSI_Quote: "'", kVK_ANSI_Semicolon: ";",
        kVK_ANSI_Backslash: "\\", kVK_ANSI_Comma: ",", kVK_ANSI_Slash: "/",
        kVK_ANSI_Period: ".", kVK_ANSI_Grave: "`",
        kVK_Space: "Space", kVK_Return: "↩", kVK_Tab: "⇥", kVK_Delete: "⌫",
        kVK_Escape: "⎋", kVK_LeftArrow: "←", kVK_RightArrow: "→",
        kVK_DownArrow: "↓", kVK_UpArrow: "↑"
    ]
}

final class ShortcutSettings: ObservableObject {
    private enum Keys {
        static let globalEnabled = "shortcut.globalEnabled"
        static let globalBinding = "shortcut.globalBinding"
        static let codexCmdLEnabled = "shortcut.codexCmdLEnabled"
    }

    private let defaults: UserDefaults

    @Published var globalEnabled: Bool {
        didSet { defaults.set(globalEnabled, forKey: Keys.globalEnabled) }
    }

    @Published var globalBinding: ShortcutBinding {
        didSet {
            if let data = try? JSONEncoder().encode(globalBinding) {
                defaults.set(data, forKey: Keys.globalBinding)
            }
        }
    }

    @Published var codexCmdLEnabled: Bool {
        didSet { defaults.set(codexCmdLEnabled, forKey: Keys.codexCmdLEnabled) }
    }

    @Published var registrationError: String?

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        self.globalEnabled = defaults.object(forKey: Keys.globalEnabled) as? Bool ?? true
        if let data = defaults.data(forKey: Keys.globalBinding),
           let decoded = try? JSONDecoder().decode(ShortcutBinding.self, from: data) {
            self.globalBinding = decoded
        } else {
            self.globalBinding = .defaultGlobal
        }
        self.codexCmdLEnabled = defaults.object(forKey: Keys.codexCmdLEnabled) as? Bool ?? true
    }

    var activeShortcutHint: String {
        if globalEnabled { return globalBinding.displayString }
        if codexCmdLEnabled { return ShortcutBinding.codex.displayString }
        return ""
    }

    func resetToDefaults() {
        globalEnabled = true
        globalBinding = .defaultGlobal
        codexCmdLEnabled = true
    }
}

final class ClipboardShortcut {
    static let codexBundleIdentifier = "com.openai.codex"
    private static let signature: OSType = 0x4C45494C
    private static let globalID = EventHotKeyID(signature: signature, id: 1)
    private static let codexID = EventHotKeyID(signature: signature, id: 2)

    private let onPress: () -> Void
    private var eventHandler: EventHandlerRef?
    private var globalRegistration: EventHotKeyRef?
    private var registeredGlobalBinding: ShortcutBinding?
    private var codexRegistration: EventHotKeyRef?

    static func appliesCodexFallback(to bundleIdentifier: String?, settings: ShortcutSettings) -> Bool {
        guard settings.codexCmdLEnabled, bundleIdentifier == codexBundleIdentifier else { return false }
        return !settings.globalEnabled || settings.globalBinding != .codex
    }

    init(onPress: @escaping () -> Void) {
        self.onPress = onPress
    }

    func sync(settings: ShortcutSettings, frontmostBundleIdentifier: String?) -> String? {
        guard ensureEventHandler() else {
            unregisterGlobal()
            unregisterCodex()
            return "无法安装系统快捷键监听器。"
        }

        var errorMessage: String?

        if settings.globalEnabled {
            if registeredGlobalBinding != settings.globalBinding || globalRegistration == nil {
                unregisterGlobal()
                let status = register(binding: settings.globalBinding, id: Self.globalID, into: &globalRegistration)
                if status == noErr {
                    registeredGlobalBinding = settings.globalBinding
                } else {
                    registeredGlobalBinding = nil
                    errorMessage = "全局快捷键 \(settings.globalBinding.displayString) 注册失败（可能已被其他应用占用），请更换组合键。"
                }
            }
        } else {
            unregisterGlobal()
        }

        if Self.appliesCodexFallback(to: frontmostBundleIdentifier, settings: settings) {
            if codexRegistration == nil {
                let status = register(binding: .codex, id: Self.codexID, into: &codexRegistration)
                if status != noErr && errorMessage == nil {
                    errorMessage = "Codex 专属快捷键 ⌘L 注册失败。"
                }
            }
        } else {
            unregisterCodex()
        }

        return errorMessage
    }

    private func ensureEventHandler() -> Bool {
        if eventHandler != nil { return true }
        let target = GetApplicationEventTarget()
        var eventType = EventTypeSpec(eventClass: OSType(kEventClassKeyboard), eventKind: UInt32(kEventHotKeyPressed))
        let context = Unmanaged.passUnretained(self).toOpaque()
        let status = InstallEventHandler(target, { _, event, context in
            guard let event, let context else { return OSStatus(eventNotHandledErr) }
            var identifier = EventHotKeyID()
            let paramStatus = GetEventParameter(
                event,
                EventParamName(kEventParamDirectObject),
                EventParamType(typeEventHotKeyID),
                nil,
                MemoryLayout<EventHotKeyID>.size,
                nil,
                &identifier
            )
            guard paramStatus == noErr,
                  identifier.signature == ClipboardShortcut.signature,
                  identifier.id == ClipboardShortcut.globalID.id || identifier.id == ClipboardShortcut.codexID.id else {
                return OSStatus(eventNotHandledErr)
            }
            Unmanaged<ClipboardShortcut>.fromOpaque(context).takeUnretainedValue().onPress()
            return noErr
        }, 1, &eventType, context, &eventHandler)
        return status == noErr
    }

    private func register(binding: ShortcutBinding, id: EventHotKeyID, into ref: inout EventHotKeyRef?) -> OSStatus {
        RegisterEventHotKey(
            binding.keyCode,
            binding.modifiers,
            id,
            GetApplicationEventTarget(),
            OptionBits(kEventHotKeyExclusive),
            &ref
        )
    }

    private func unregisterGlobal() {
        if let globalRegistration {
            UnregisterEventHotKey(globalRegistration)
            self.globalRegistration = nil
        }
        registeredGlobalBinding = nil
    }

    private func unregisterCodex() {
        if let codexRegistration {
            UnregisterEventHotKey(codexRegistration)
            self.codexRegistration = nil
        }
    }

    deinit {
        unregisterGlobal()
        unregisterCodex()
        if let eventHandler { RemoveEventHandler(eventHandler) }
    }
}
