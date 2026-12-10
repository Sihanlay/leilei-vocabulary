import AppKit
import Combine
import SwiftUI

final class WordbookDelegate: NSObject, NSApplicationDelegate {
    private let store = WordStore(
        url: URL.applicationSupportDirectory
            .appendingPathComponent("累累单词本", isDirectory: true)
            .appendingPathComponent("Words.json")
    )
    private let shortcutSettings = ShortcutSettings()
    private var window: NSWindow?
    private var clipboardShortcut: ClipboardShortcut?
    private var shortcutCancellables: Set<AnyCancellable> = []
    private let saveFeedback = SaveFeedback()

    func applicationWillFinishLaunching(_ notification: Notification) {
        let mainMenu = NSMenu()
        let appItem = NSMenuItem()
        mainMenu.addItem(appItem)
        let appMenu = NSMenu(title: "累累单词本")
        appItem.submenu = appMenu
        let servicesItem = NSMenuItem(title: "服务", action: nil, keyEquivalent: "")
        servicesItem.submenu = NSMenu()
        appMenu.addItem(servicesItem)
        NSApp.servicesMenu = servicesItem.submenu
        appMenu.addItem(.separator())
        let clipboardItem = appMenu.addItem(
            withTitle: "添加剪贴板中的单词", action: #selector(addClipboardWord), keyEquivalent: ""
        )
        clipboardItem.target = self
        appMenu.addItem(.separator())
        appMenu.addItem(withTitle: "隐藏累累单词本", action: #selector(NSApplication.hide(_:)), keyEquivalent: "h")
        appMenu.addItem(withTitle: "退出累累单词本", action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")

        let editItem = NSMenuItem()
        let editMenu = NSMenu(title: "编辑")
        editItem.submenu = editMenu
        for (title, action, key) in [
            ("剪切", "cut:", "x"), ("复制", "copy:", "c"),
            ("粘贴", "paste:", "v"), ("全选", "selectAll:", "a")
        ] {
            editMenu.addItem(withTitle: title, action: NSSelectorFromString(action), keyEquivalent: key)
        }
        mainMenu.addItem(editItem)
        NSApp.mainMenu = mainMenu
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.servicesProvider = self
        clipboardShortcut = ClipboardShortcut { [weak self] in
            self?.addClipboardWord()
        }
        NSWorkspace.shared.notificationCenter.addObserver(
            self, selector: #selector(activeApplicationChanged), name: NSWorkspace.didActivateApplicationNotification, object: nil
        )
        observeShortcutSettings()
        syncClipboardShortcut(for: NSWorkspace.shared.frontmostApplication?.bundleIdentifier)
        if NSApp.isActive {
            showWindow()
        }
    }

    private func observeShortcutSettings() {
        Publishers.CombineLatest3(
            shortcutSettings.$globalEnabled,
            shortcutSettings.$globalBinding,
            shortcutSettings.$codexCmdLEnabled
        )
        .dropFirst()
        .receive(on: DispatchQueue.main)
        .sink { [weak self] _ in
            self?.syncClipboardShortcut(for: NSWorkspace.shared.frontmostApplication?.bundleIdentifier)
        }
        .store(in: &shortcutCancellables)
    }

    @objc private func activeApplicationChanged(_ notification: Notification) {
        let application = notification.userInfo?[NSWorkspace.applicationUserInfoKey] as? NSRunningApplication
        syncClipboardShortcut(for: application?.bundleIdentifier ?? NSWorkspace.shared.frontmostApplication?.bundleIdentifier)
    }

    private func syncClipboardShortcut(for bundleIdentifier: String?) {
        let error = clipboardShortcut?.sync(settings: shortcutSettings, frontmostBundleIdentifier: bundleIdentifier)
        if shortcutSettings.registrationError != error {
            shortcutSettings.registrationError = error
        }
        if let error { NSLog("累累单词本快捷键注册提示：%@", error) }
    }

    func applicationDidBecomeActive(_ notification: Notification) {
        if window == nil { showWindow() }
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows: Bool) -> Bool {
        if !hasVisibleWindows { showWindow() }
        return false
    }

    private func showWindow() {
        if let window {
            window.makeKeyAndOrderFront(nil)
            return
        }
        let newWindow = NSWindow(
            contentRect: NSRect(x: 0, y: 0, width: 860, height: 600),
            styleMask: [.titled, .closable, .miniaturizable, .resizable],
            backing: .buffered,
            defer: false
        )
        newWindow.title = "累累单词本"
        newWindow.appearance = NSAppearance(named: .aqua)
        newWindow.isReleasedWhenClosed = false
        newWindow.contentMinSize = NSSize(width: 700, height: 460)
        newWindow.contentView = NSHostingView(rootView: WordbookView(
            store: store,
            shortcutSettings: shortcutSettings,
            onSave: { [weak self] in
                guard let self else { return }
                self.saveFeedback.show($0, shortcutHint: self.shortcutSettings.activeShortcutHint)
            }
        ))
        newWindow.center()
        window = newWindow
        newWindow.makeKeyAndOrderFront(nil)
    }

    @objc private func addClipboardWord() {
        do {
            saveFeedback.show(
                try ClipboardWord.save(from: .general, to: store),
                shortcutHint: shortcutSettings.activeShortcutHint
            )
        } catch {
            saveFeedback.showFailure()
            NSLog("累累单词本无法保存剪贴板中的单词：%@", error.localizedDescription)
        }
    }

    @objc(addWord:userData:error:)
    func addWord(
        _ pasteboard: NSPasteboard,
        userData: String?,
        error: AutoreleasingUnsafeMutablePointer<NSString?>?
    ) {
        do {
            let addition = try ClipboardWord.save(from: pasteboard, to: store)
            if addition == .empty {
                error?.pointee = "请先选中单词或短语。"
            } else {
                saveFeedback.show(addition)
            }
        } catch let saveError {
            error?.pointee = "无法保存到累累单词本：\(saveError.localizedDescription)" as NSString
        }
    }
}

let app = NSApplication.shared
let delegate = WordbookDelegate()
app.delegate = delegate
app.run()
