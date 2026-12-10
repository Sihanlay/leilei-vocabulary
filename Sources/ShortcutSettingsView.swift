import AppKit
import Carbon.HIToolbox
import SwiftUI

struct ShortcutSettingsView: View {
    @ObservedObject var settings: ShortcutSettings
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @State private var isRecording = false
    @State private var recorderMonitor: Any?

    var body: some View {
        let theme = WordbookTheme(scheme: scheme)
        VStack(alignment: .leading, spacing: 16) {
            Text("快捷键设置").font(.system(size: 22, weight: .semibold))

            Text("在浏览器（Safari、Chrome 等）或任意应用中复制单词后，按下全局快捷键即可直接添加到累累单词本。")
                .font(.system(size: 12))
                .foregroundStyle(theme.muted)

            VStack(alignment: .leading, spacing: 12) {
                Toggle("在所有应用中启用全局快捷键", isOn: $settings.globalEnabled)
                    .font(.system(size: 13, weight: .medium))

                if settings.globalEnabled {
                    HStack(spacing: 10) {
                        Text("当前快捷键")
                            .font(.system(size: 13))
                            .foregroundStyle(theme.muted)
                        Spacer()
                        Button {
                            toggleRecording()
                        } label: {
                            Text(isRecording ? "请按下新的快捷键…" : settings.globalBinding.displayString)
                                .font(.system(size: 13, weight: .semibold, design: .monospaced))
                                .foregroundStyle(isRecording ? theme.accentInk : theme.ink)
                                .padding(.horizontal, 12)
                                .padding(.vertical, 6)
                                .background(
                                    isRecording ? theme.accent : theme.surface,
                                    in: RoundedRectangle(cornerRadius: 7)
                                )
                                .overlay {
                                    RoundedRectangle(cornerRadius: 7)
                                        .strokeBorder(isRecording ? theme.accent : theme.line, lineWidth: 1)
                                }
                        }
                        .buttonStyle(.plain)
                    }

                    HStack(spacing: 8) {
                        Text("常用预设")
                            .font(.system(size: 12))
                            .foregroundStyle(theme.muted)
                        Spacer()
                        ForEach(ShortcutBinding.presets, id: \.displayString) { preset in
                            let selected = settings.globalBinding == preset
                            Button {
                                stopRecording()
                                settings.globalBinding = preset
                            } label: {
                                Text(preset.displayString)
                                    .font(.system(size: 12, weight: .medium, design: .monospaced))
                                    .foregroundStyle(selected ? theme.accent : theme.ink)
                                    .padding(.horizontal, 9)
                                    .padding(.vertical, 4)
                                    .background(
                                        selected ? theme.selected : theme.surface,
                                        in: RoundedRectangle(cornerRadius: 6)
                                    )
                                    .overlay {
                                        RoundedRectangle(cornerRadius: 6)
                                            .strokeBorder(selected ? theme.accent : theme.line, lineWidth: 1)
                                    }
                            }
                            .buttonStyle(.plain)
                        }
                    }

                    if settings.globalBinding.conflictsWithBrowserAddressBar {
                        Label("提示：⌘L 在浏览器中通常用于聚焦地址栏，建议改用 ⌃⌘L 或 ⌥⌘L。", systemImage: "exclamationmark.triangle")
                            .font(.system(size: 12))
                            .foregroundStyle(theme.unfamiliar)
                    }
                }
            }
            .padding(14)
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
            .overlay {
                RoundedRectangle(cornerRadius: 10).strokeBorder(theme.line, lineWidth: 1)
            }

            VStack(alignment: .leading, spacing: 6) {
                Toggle("在 Codex 中额外保留 ⌘L", isOn: $settings.codexCmdLEnabled)
                    .font(.system(size: 13, weight: .medium))
                Text("开启后，在 Codex 中仍可直接使用原有的 ⌘L，同时不影响其他应用的 ⌘L。")
                    .font(.system(size: 12))
                    .foregroundStyle(theme.muted)
            }
            .padding(14)
            .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
            .overlay {
                RoundedRectangle(cornerRadius: 10).strokeBorder(theme.line, lineWidth: 1)
            }

            if let error = settings.registrationError {
                Label(error, systemImage: "exclamationmark.circle")
                    .font(.system(size: 12))
                    .foregroundStyle(.red)
            }

            Spacer(minLength: 0)

            HStack {
                Button("恢复默认") {
                    stopRecording()
                    settings.resetToDefaults()
                }
                Spacer()
                Button("完成") {
                    stopRecording()
                    dismiss()
                }
                .buttonStyle(WordbookPrimaryButton())
                .keyboardShortcut(.cancelAction)
            }
        }
        .padding(22)
        .frame(width: 460, height: 390)
        .foregroundStyle(theme.ink)
        .background(theme.page)
        .onDisappear(perform: stopRecording)
    }

    private func toggleRecording() {
        if isRecording {
            stopRecording()
        } else {
            startRecording()
        }
    }

    private func startRecording() {
        stopRecording()
        isRecording = true
        recorderMonitor = NSEvent.addLocalMonitorForEvents(matching: .keyDown) { event in
            if event.keyCode == UInt16(kVK_Escape) {
                stopRecording()
                return nil
            }
            if let binding = ShortcutBinding.from(event: event) {
                settings.globalBinding = binding
                stopRecording()
                return nil
            }
            return event
        }
    }

    private func stopRecording() {
        isRecording = false
        if let recorderMonitor {
            NSEvent.removeMonitor(recorderMonitor)
            self.recorderMonitor = nil
        }
    }
}
