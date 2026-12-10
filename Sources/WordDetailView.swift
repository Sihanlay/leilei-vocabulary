import SwiftUI

@MainActor
final class WordAnalysis: ObservableObject {
    @Published private(set) var pending: Set<UUID> = []
    @Published private(set) var errors: [UUID: String] = [:]

    func run(for word: Word, key: String, store: WordStore) async {
        guard store.words.contains(where: { $0.id == word.id && $0.explanation == nil }),
              pending.insert(word.id).inserted else { return }
        errors[word.id] = nil
        defer { pending.remove(word.id) }

        do {
            let explanation = try await AnthropicClient().explain(word.text, token: key)
            try store.saveExplanation(explanation, for: word.id)
        } catch {
            errors[word.id] = error.localizedDescription
        }
    }
}

struct WordDetailView: View {
    @ObservedObject var store: WordStore
    @ObservedObject var analysis: WordAnalysis
    @ObservedObject var speaker: WordSpeaker
    let wordID: UUID
    var onDelete: () -> Void = {}
    @Environment(\.colorScheme) private var scheme
    @State private var showingKeyEditor = false
    @State private var analyzeAfterSavingKey = false
    @State private var keyInput = ""
    @State private var keyError: String?
    @State private var classificationError: String?
    @State private var copied = false
    @State private var confirmingDelete = false
    private var theme: WordbookTheme { WordbookTheme(scheme: scheme) }

    var body: some View {
        if let word = store.words.first(where: { $0.id == wordID }) {
            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    VStack(alignment: .leading, spacing: 7) {
                        HStack(alignment: .firstTextBaseline, spacing: 12) {
                            Text(word.text)
                                .font(.system(size: 43, weight: .medium, design: .serif))
                                .textSelection(.enabled)
                                .accessibilityAddTraits(.isHeader)
                            Spacer(minLength: 8)
                            HStack(spacing: 6) {
                                let isSpeaking = speaker.speakingWordID == word.id
                                Button {
                                    speaker.speak(word.text, id: word.id)
                                } label: {
                                    Label(isSpeaking ? "停止" : "朗读", systemImage: isSpeaking ? "speaker.wave.2.fill" : "speaker.wave.2")
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(isSpeaking ? theme.accent : theme.ink)
                                        .padding(.horizontal, 10)
                                        .frame(height: 28)
                                        .background(theme.surface, in: RoundedRectangle(cornerRadius: 7))
                                        .overlay { RoundedRectangle(cornerRadius: 7).strokeBorder(theme.line) }
                                }
                                .buttonStyle(.plain)
                                .help("朗读发音")

                                Button {
                                    NSPasteboard.general.clearContents()
                                    NSPasteboard.general.setString(word.text, forType: .string)
                                    copied = true
                                    DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) { copied = false }
                                } label: {
                                    Label(copied ? "已复制" : "复制", systemImage: copied ? "checkmark" : "doc.on.doc")
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(copied ? theme.familiar : theme.ink)
                                        .padding(.horizontal, 10)
                                        .frame(height: 28)
                                        .background(theme.surface, in: RoundedRectangle(cornerRadius: 7))
                                        .overlay { RoundedRectangle(cornerRadius: 7).strokeBorder(theme.line) }
                                }
                                .buttonStyle(.plain)
                                .help("复制单词")

                                Button {
                                    confirmingDelete = true
                                } label: {
                                    Image(systemName: "trash")
                                        .font(.system(size: 12, weight: .medium))
                                        .foregroundStyle(theme.muted)
                                        .frame(width: 28, height: 28)
                                        .background(theme.surface, in: RoundedRectangle(cornerRadius: 7))
                                        .overlay { RoundedRectangle(cornerRadius: 7).strokeBorder(theme.line) }
                                }
                                .buttonStyle(.plain)
                                .help("删除单词")
                                .accessibilityLabel("删除 \(word.text)")
                            }
                        }
                        if let pronunciation = word.explanation?.pronunciation, !pronunciation.isEmpty {
                            Text(pronunciation)
                                .font(.system(size: 15))
                                .foregroundStyle(theme.accent)
                                .textSelection(.enabled)
                        }
                    }

                    classificationControls(for: word)
                    Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true)

                    if let result = word.explanation {
                        explanationContent(result)
                    } else {
                        analysisPanel(for: word)
                    }
                    Text("添加于 \(word.date.formatted(date: .abbreviated, time: .omitted))")
                        .font(.system(size: 11))
                        .foregroundStyle(theme.muted)
                }
                .frame(maxWidth: 640, alignment: .leading)
                .padding(.horizontal, 30)
                .padding(.top, 12)
                .padding(.bottom, 28)
                .frame(maxWidth: .infinity, alignment: .leading)
            }
            .sheet(isPresented: $showingKeyEditor) {
                VStack(alignment: .leading, spacing: 14) {
                    Text("AxonHub 访问令牌").font(.system(size: 22, weight: .semibold))
                    Text("令牌保存在这台 Mac 上的单词本设置中。").foregroundStyle(theme.muted)
                    SecureField("粘贴 AxonHub 访问令牌", text: $keyInput)
                        .controlSize(.large)
                        .textFieldStyle(.roundedBorder)
                        .onSubmit { saveKey(for: word) }
                    if let keyError { Text(keyError).foregroundStyle(.red) }
                    HStack(spacing: 10) {
                        Spacer()
                        Button("取消", role: .cancel) { showingKeyEditor = false }
                        Button(analyzeAfterSavingKey ? "保存并解析" : "保存") { saveKey(for: word) }
                            .buttonStyle(WordbookPrimaryButton())
                            .keyboardShortcut(.defaultAction)
                            .disabled(cleanKey.isEmpty)
                    }
                }
                .padding(24)
                .frame(width: 420)
                .background(theme.page)
            }
            .onChange(of: showingKeyEditor) { isOpen in
                if !isOpen { keyInput = "" }
            }
            .alert("删除「\(word.text)」？", isPresented: $confirmingDelete) {
                Button("删除", role: .destructive) {
                    do {
                        try store.remove(id: word.id)
                        onDelete()
                    } catch {
                        classificationError = error.localizedDescription
                    }
                }
                Button("取消", role: .cancel) {}
            } message: {
                Text("删除后将无法恢复。")
            }
        } else {
            Text("这个词条已删除。").foregroundStyle(.secondary)
        }
    }

    private func explanationContent(_ result: WordExplanation) -> some View {
        VStack(alignment: .leading, spacing: 20) {
            section("中文释义") {
                ForEach(Array(result.meanings.enumerated()), id: \.offset) { _, meaning in
                    Text(meaning).textSelection(.enabled)
                }
            }
            if !result.examples.isEmpty {
                section("例句") {
                    VStack(alignment: .leading, spacing: 14) {
                        ForEach(Array(result.examples.enumerated()), id: \.offset) { _, example in
                            VStack(alignment: .leading, spacing: 5) {
                                Text(example.sentence)
                                    .font(.system(size: 16, weight: .medium, design: .serif))
                                Text(example.translation)
                                    .font(.system(size: 13))
                                    .foregroundStyle(theme.muted)
                            }
                            .textSelection(.enabled)
                        }
                    }
                    .padding(14)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 8))
                    .overlay(alignment: .leading) {
                        Capsule().fill(theme.accent).frame(width: 3).padding(.vertical, 9).accessibilityHidden(true)
                    }
                }
            }
            if !result.usage.isEmpty {
                section("用法") { Text(result.usage).textSelection(.enabled) }
            }
        }
        .font(.system(size: 14))
    }

    private func analysisPanel(for word: Word) -> some View {
        VStack(alignment: .leading, spacing: 12) {
            if analysis.pending.contains(wordID) {
                ProgressView("正在解析…").controlSize(.small)
            } else {
                Text(keyError ?? analysis.errors[wordID] ?? "通过 AxonHub 查询释义和例句，结果保存在本机。")
                    .font(.system(size: 13))
                    .foregroundStyle(theme.muted)
                    .textSelection(.enabled)
            }
            HStack(spacing: 13) {
                Button {
                    analyze(word)
                } label: {
                    Label("AI 解析", systemImage: "sparkles")
                }
                .buttonStyle(WordbookPrimaryButton())
                .disabled(analysis.pending.contains(wordID))

                Button("设置访问令牌") { editKey(thenAnalyze: false) }
                    .buttonStyle(.link)
                    .disabled(analysis.pending.contains(wordID))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 9))
        .overlay { RoundedRectangle(cornerRadius: 9).strokeBorder(theme.line) }
    }

    private func classificationControls(for word: Word) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(alignment: .top, spacing: 18) {
                VStack(alignment: .leading, spacing: 6) {
                    Text("分类").font(.system(size: 11, weight: .semibold)).foregroundStyle(theme.muted)
                    Picker("分类", selection: Binding(
                        get: { word.categoryID },
                        set: { category in updateClassification { try store.setCategory(category, for: wordID) } }
                    )) {
                        Text("未分类").tag(UUID?.none)
                        ForEach(store.categories) { category in
                            Text(category.name).tag(Optional(category.id))
                        }
                    }
                    .labelsHidden()
                    .frame(width: 150)
                }
                VStack(alignment: .leading, spacing: 6) {
                    Text("熟悉度").font(.system(size: 11, weight: .semibold)).foregroundStyle(theme.muted)
                    Picker("熟悉度", selection: Binding(
                        get: { word.familiarity ?? .unmarked },
                        set: { status in updateClassification { try store.setFamiliarity(status, for: wordID) } }
                    )) {
                        ForEach(Familiarity.allCases, id: \.self) { status in
                            Text(status.title).tag(status)
                        }
                    }
                    .labelsHidden()
                    .pickerStyle(.segmented)
                    .fixedSize()
                }
            }
            if let classificationError {
                Text(classificationError).font(.callout).foregroundStyle(.red)
            }
        }
    }

    private func updateClassification(_ action: () throws -> Void) {
        do {
            try action()
            classificationError = nil
        } catch {
            classificationError = error.localizedDescription
        }
    }

    private var cleanKey: String { keyInput.trimmingCharacters(in: .whitespacesAndNewlines) }

    private func section<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title).font(.system(size: 14, weight: .semibold)).accessibilityAddTraits(.isHeader)
            content()
        }
    }

    private func analyze(_ word: Word) {
        keyError = nil
        do {
            if let key = try GatewayToken().load() {
                Task { await analysis.run(for: word, key: key, store: store) }
            } else {
                editKey(thenAnalyze: true)
            }
        } catch {
            keyError = error.localizedDescription
        }
    }

    private func editKey(thenAnalyze: Bool) {
        keyInput = ""
        keyError = nil
        analyzeAfterSavingKey = thenAnalyze
        showingKeyEditor = true
    }

    private func saveKey(for word: Word) {
        let key = cleanKey
        guard !key.isEmpty else { return }
        guard !key.contains(where: \.isWhitespace) else {
            keyError = "请粘贴单个访问令牌，密钥中不能有空格或换行。"
            return
        }
        do {
            try GatewayToken().save(key)
            keyError = nil
            showingKeyEditor = false
            if analyzeAfterSavingKey {
                Task { await analysis.run(for: word, key: key, store: store) }
            }
        } catch {
            keyError = error.localizedDescription
        }
    }
}
