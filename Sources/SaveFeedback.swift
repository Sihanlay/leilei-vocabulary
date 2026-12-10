import AppKit
import SwiftUI

final class SaveFeedback {
    private var dismissWork: DispatchWorkItem?

    private lazy var panel: NSPanel = {
        let panel = NSPanel(
            contentRect: NSRect(x: 0, y: 0, width: 300, height: 62),
            styleMask: [.borderless, .nonactivatingPanel],
            backing: .buffered,
            defer: false
        )
        panel.level = .floating
        panel.isOpaque = false
        panel.backgroundColor = .clear
        panel.hasShadow = true
        panel.hidesOnDeactivate = false
        panel.ignoresMouseEvents = true
        panel.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary, .ignoresCycle]
        return panel
    }()

    func show(_ result: WordAddition, shortcutHint: String = ShortcutBinding.defaultGlobal.displayString) {
        switch result {
        case .added(let word):
            show(title: "已添加到累累单词本", detail: word, icon: "checkmark.circle.fill")
        case .duplicate(let word):
            show(title: "已在单词本中", detail: word, icon: "book.closed")
        case .empty:
            let detail = shortcutHint.isEmpty ? "请先复制单词后重试。" : "先复制单词，再按 \(shortcutHint)。"
            show(title: "剪贴板里没有文字", detail: detail, icon: "clipboard")
        }
    }

    func showFailure() {
        show(title: "单词未保存", detail: "请打开累累单词本后重试。", icon: "exclamationmark.circle")
    }

    private func show(title: String, detail: String, icon: String) {
        let pointer = NSEvent.mouseLocation
        guard let screen = NSScreen.screens.first(where: { $0.frame.contains(pointer) }) ?? NSScreen.main else { return }
        let frame = screen.visibleFrame
        let message = String(detail.prefix(80))
        panel.contentView = NSHostingView(rootView: HStack(spacing: 12) {
            Image(systemName: icon)
                .font(.system(size: 21, weight: .medium))
                .foregroundStyle(Color(red: 0.88, green: 0.76, blue: 0.97))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 3) {
                Text(title).font(.system(size: 13, weight: .semibold))
                Text(message)
                    .font(.system(size: 12))
                    .foregroundStyle(Color(white: 0.86))
                    .lineLimit(1)
            }
            .accessibilityElement(children: .combine)
            Spacer(minLength: 0)
        }
        .foregroundStyle(.white)
        .padding(.horizontal, 14)
        .frame(width: 300, height: 62)
        .background(Color(red: 0.17, green: 0.13, blue: 0.21).opacity(0.96), in: RoundedRectangle(cornerRadius: 12))
        .overlay {
            RoundedRectangle(cornerRadius: 12)
                .strokeBorder(Color.white.opacity(0.14), lineWidth: 1)
        })
        panel.setFrameOrigin(NSPoint(x: frame.maxX - panel.frame.width - 20, y: frame.maxY - panel.frame.height - 18))
        panel.alphaValue = 0
        panel.orderFrontRegardless()
        panel.invalidateShadow()
        NSAnimationContext.runAnimationGroup { context in
            context.duration = 0.16
            panel.animator().alphaValue = 1
        }
        NSAccessibility.post(
            element: panel, notification: .announcementRequested,
            userInfo: [.announcement: "\(title) \(message)", .priority: NSAccessibilityPriorityLevel.medium.rawValue]
        )

        dismissWork?.cancel()
        let dismissWork = DispatchWorkItem { [weak self] in
            guard let self else { return }
            NSAnimationContext.runAnimationGroup({ context in
                context.duration = 0.22
                self.panel.animator().alphaValue = 0
            }, completionHandler: {
                if self.panel.alphaValue == 0 {
                    self.panel.orderOut(nil)
                }
            })
        }
        self.dismissWork = dismissWork
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.3, execute: dismissWork)
    }
}
