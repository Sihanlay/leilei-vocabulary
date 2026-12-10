import SwiftUI

struct StudyView: View {
    @ObservedObject var store: WordStore
    @ObservedObject var analysis: WordAnalysis
    @ObservedObject var speaker: WordSpeaker
    let initialWords: [Word]
    let title: String
    let onClose: () -> Void

    @Environment(\.colorScheme) private var scheme
    @State private var deck: [Word] = []
    @State private var index = 0
    @State private var isTranslationRevealed = false
    @State private var dragOffset: CGSize = .zero
    @State private var familiarIDs: Set<UUID> = []
    @State private var unfamiliarIDs: Set<UUID> = []
    @State private var autoSpeak = false
    @State private var errorMessage: String?

    private var theme: WordbookTheme { WordbookTheme(scheme: scheme) }
    private var currentWord: Word? {
        guard index >= 0, index < deck.count else { return nil }
        let id = deck[index].id
        return store.words.first(where: { $0.id == id }) ?? deck[index]
    }
    private var isFinished: Bool { !deck.isEmpty && index >= deck.count }

    var body: some View {
        VStack(spacing: 0) {
            headerBar
            Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true)

            if deck.isEmpty {
                emptyDeckView
            } else if isFinished {
                completionView
            } else if let word = currentWord {
                studyStage(for: word)
            }
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.page)
        .onAppear {
            startDeck(with: initialWords)
        }
        .alert("操作失败", isPresented: Binding(
            get: { errorMessage != nil },
            set: { if !$0 { errorMessage = nil } }
        )) {
            Button("好", role: .cancel) {}
        } message: {
            Text(errorMessage ?? "")
        }
    }

    private var headerBar: some View {
        HStack(spacing: 14) {
            Button(action: onClose) {
                Label("退出背单词", systemImage: "chevron.left")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(theme.accent)
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.cancelAction)

            Text(title)
                .font(.system(size: 13, weight: .semibold))
                .foregroundStyle(theme.ink)
                .lineLimit(1)

            Spacer()

            if !deck.isEmpty && !isFinished {
                HStack(spacing: 12) {
                    Toggle("自动朗读", isOn: $autoSpeak)
                        .toggleStyle(.checkbox)
                        .font(.system(size: 12))
                        .foregroundStyle(theme.muted)

                    Button {
                        shuffleRemaining()
                    } label: {
                        Label("乱序", systemImage: "shuffle")
                            .font(.system(size: 12, weight: .medium))
                            .foregroundStyle(theme.ink)
                            .padding(.horizontal, 9)
                            .frame(height: 26)
                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
                            .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                    }
                    .buttonStyle(.plain)
                    .help("打乱剩余单词顺序")

                    Text("\(min(index + 1, deck.count)) / \(deck.count)")
                        .font(.system(size: 12, weight: .medium))
                        .monospacedDigit()
                        .foregroundStyle(theme.muted)
                }
            }
        }
        .padding(.horizontal, 30)
        .padding(.vertical, 14)
    }

    private func studyStage(for word: Word) -> some View {
        VStack(spacing: 18) {
            progressBar

            Spacer(minLength: 4)

            flashcard(for: word)
                .frame(maxWidth: 560, minHeight: 330, maxHeight: 400)
                .offset(x: dragOffset.width, y: dragOffset.height * 0.15)
                .rotationEffect(.degrees(Double(dragOffset.width / 28)))
                .gesture(
                    DragGesture(minimumDistance: 12)
                        .onChanged { value in
                            dragOffset = value.translation
                        }
                        .onEnded { value in
                            if value.translation.width > 100 {
                                slipCard(familiar: true, word: word)
                            } else if value.translation.width < -100 {
                                slipCard(familiar: false, word: word)
                            } else {
                                withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                                    dragOffset = .zero
                                }
                            }
                        }
                )

            Spacer(minLength: 4)

            actionBar(for: word)
        }
        .padding(.horizontal, 30)
        .padding(.top, 14)
        .padding(.bottom, 24)
    }

    private var progressBar: some View {
        let total = max(deck.count, 1)
        let progress = CGFloat(index) / CGFloat(total)
        return VStack(spacing: 6) {
            GeometryReader { geo in
                ZStack(alignment: .leading) {
                    Capsule().fill(theme.line)
                    Capsule()
                        .fill(theme.accent)
                        .frame(width: max(0, geo.size.width * progress))
                        .animation(.easeOut(duration: 0.22), value: index)
                }
            }
            .frame(height: 5)

            HStack {
                Text("左滑 / ← 标记不熟悉 · 右滑 / → 标记熟悉")
                    .font(.system(size: 11))
                    .foregroundStyle(theme.muted)
                Spacer()
                HStack(spacing: 10) {
                    Label("\(familiarIDs.count)", systemImage: "checkmark.circle.fill")
                        .foregroundStyle(theme.familiar)
                    Label("\(unfamiliarIDs.count)", systemImage: "arrow.uturn.backward.circle.fill")
                        .foregroundStyle(theme.unfamiliar)
                }
                .font(.system(size: 11, weight: .medium))
                .monospacedDigit()
            }
        }
        .frame(maxWidth: 560)
    }

    private func flashcard(for word: Word) -> some View {
        let swipeRatio = min(abs(dragOffset.width) / 110, 1)
        let swipeColor: Color = dragOffset.width >= 0 ? theme.familiar : theme.unfamiliar
        let category = store.categories.first { $0.id == word.categoryID }
        let isSpeaking = speaker.speakingWordID == word.id

        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                if let category {
                    badge(category.name, color: theme.accent)
                }
                let status = word.familiarity ?? .unmarked
                badge(status.title, color: statusColor(status))
                Spacer()
                Button {
                    speaker.speak(word.text, id: word.id)
                } label: {
                    Label(isSpeaking ? "停止" : "朗读", systemImage: isSpeaking ? "speaker.wave.2.fill" : "speaker.wave.2")
                        .font(.system(size: 12, weight: .medium))
                        .foregroundStyle(isSpeaking ? theme.accent : theme.muted)
                        .padding(.horizontal, 10)
                        .frame(height: 26)
                        .background(theme.page, in: RoundedRectangle(cornerRadius: 6))
                        .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                }
                .buttonStyle(.plain)
            }
            .padding(.horizontal, 24)
            .padding(.top, 20)

            VStack(spacing: 8) {
                Text(word.text)
                    .font(.system(size: 42, weight: .medium, design: .serif))
                    .foregroundStyle(theme.ink)
                    .multilineTextAlignment(.center)
                    .lineLimit(3)
                    .minimumScaleFactor(0.7)
                    .textSelection(.enabled)

                if let pronunciation = word.explanation?.pronunciation, !pronunciation.isEmpty {
                    Text(pronunciation)
                        .font(.system(size: 15))
                        .foregroundStyle(theme.accent)
                }
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 24)
            .padding(.vertical, 22)

            Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true)

            ZStack {
                if isTranslationRevealed {
                    revealedTranslation(for: word)
                        .transition(.opacity.combined(with: .move(edge: .bottom)))
                } else {
                    coveredTranslation
                        .transition(.opacity)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .contentShape(Rectangle())
            .onTapGesture {
                toggleTranslation()
            }
        }
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 16))
        .overlay {
            RoundedRectangle(cornerRadius: 16)
                .strokeBorder(
                    swipeRatio > 0.12 ? swipeColor.opacity(0.65 * swipeRatio) : theme.line,
                    lineWidth: swipeRatio > 0.12 ? 2 : 1
                )
        }
        .overlay(alignment: dragOffset.width >= 0 ? .topLeading : .topTrailing) {
            if swipeRatio > 0.25 {
                Text(dragOffset.width >= 0 ? "熟悉" : "不熟悉")
                    .font(.system(size: 14, weight: .bold))
                    .foregroundStyle(swipeColor)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 8))
                    .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(swipeColor, lineWidth: 1.5) }
                    .padding(18)
                    .opacity(swipeRatio)
            }
        }
        .shadow(color: Color.black.opacity(scheme == .dark ? 0.28 : 0.06), radius: 14, y: 6)
    }

    private var coveredTranslation: some View {
        VStack(spacing: 10) {
            Image(systemName: "eye.slash")
                .font(.system(size: 22, weight: .medium))
                .foregroundStyle(theme.accent)
                .frame(width: 44, height: 44)
                .background(theme.selected, in: RoundedRectangle(cornerRadius: 11))
            Text("中文释义已遮盖")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(theme.ink)
            Text("点击此处或按空格键显示中文翻译")
                .font(.system(size: 12))
                .foregroundStyle(theme.muted)
        }
        .padding(20)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(theme.sidebar.opacity(0.55), in: RoundedRectangle(cornerRadius: 12))
        .padding(14)
    }

    private func revealedTranslation(for word: Word) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 12) {
                if let explanation = word.explanation {
                    if !explanation.meanings.isEmpty {
                        VStack(alignment: .leading, spacing: 5) {
                            ForEach(Array(explanation.meanings.enumerated()), id: \.offset) { _, meaning in
                                Text(meaning)
                                    .font(.system(size: 15, weight: .medium))
                                    .foregroundStyle(theme.ink)
                            }
                        }
                    }
                    if let example = explanation.examples.first {
                        VStack(alignment: .leading, spacing: 3) {
                            Text(example.sentence)
                                .font(.system(size: 13, design: .serif))
                                .foregroundStyle(theme.ink)
                            Text(example.translation)
                                .font(.system(size: 12))
                                .foregroundStyle(theme.muted)
                        }
                        .padding(10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(theme.page, in: RoundedRectangle(cornerRadius: 8))
                    }
                    if !explanation.usage.isEmpty {
                        Text(explanation.usage)
                            .font(.system(size: 12))
                            .foregroundStyle(theme.muted)
                    }
                } else {
                    VStack(spacing: 10) {
                        if analysis.pending.contains(word.id) {
                            ProgressView("正在 AI 解析中文释义…")
                                .controlSize(.small)
                        } else {
                            Text(analysis.errors[word.id] ?? "暂无中文释义")
                                .font(.system(size: 13))
                                .foregroundStyle(theme.muted)
                            if let token = try? GatewayToken().load(), !token.isEmpty {
                                Button {
                                    Task { await analysis.run(for: word, key: token, store: store) }
                                } label: {
                                    Label("AI 解析释义", systemImage: "sparkles")
                                }
                                .buttonStyle(WordbookPrimaryButton())
                            }
                        }
                    }
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 16)
                }
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.horizontal, 24)
            .padding(.vertical, 18)
        }
    }

    private func actionBar(for word: Word) -> some View {
        HStack(spacing: 14) {
            Button {
                goBack()
            } label: {
                Image(systemName: "arrow.uturn.backward")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(theme.muted)
                    .frame(width: 40, height: 40)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
                    .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(theme.line) }
            }
            .buttonStyle(.plain)
            .disabled(index == 0)
            .help("上一张卡片")

            Button {
                slipCard(familiar: false, word: word)
            } label: {
                Label("不熟悉 (←)", systemImage: "xmark.circle")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(theme.unfamiliar)
                    .frame(width: 148, height: 42)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
                    .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(theme.unfamiliar.opacity(0.45), lineWidth: 1.2) }
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.leftArrow, modifiers: [])

            Button {
                toggleTranslation()
            } label: {
                Label(isTranslationRevealed ? "遮盖释义" : "显示释义", systemImage: isTranslationRevealed ? "eye.slash" : "eye")
                    .font(.system(size: 13, weight: .medium))
                    .foregroundStyle(theme.ink)
                    .frame(width: 118, height: 42)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
                    .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(theme.line) }
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.space, modifiers: [])

            Button {
                slipCard(familiar: true, word: word)
            } label: {
                Label("熟悉 (→)", systemImage: "checkmark.circle")
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(theme.familiar)
                    .frame(width: 148, height: 42)
                    .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
                    .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(theme.familiar.opacity(0.45), lineWidth: 1.2) }
            }
            .buttonStyle(.plain)
            .keyboardShortcut(.rightArrow, modifiers: [])
        }
    }

    private var completionView: some View {
        let unfamiliarWords = deck.filter { unfamiliarIDs.contains($0.id) }
        return VStack(spacing: 18) {
            Image(systemName: "sparkles")
                .font(.system(size: 26, weight: .medium))
                .foregroundStyle(theme.accent)
                .frame(width: 60, height: 60)
                .background(theme.selected, in: RoundedRectangle(cornerRadius: 16))

            Text("本轮背诵完成")
                .font(.system(size: 24, weight: .semibold))

            HStack(spacing: 24) {
                statPill("共复习", value: deck.count, color: theme.ink)
                statPill("熟悉", value: familiarIDs.count, color: theme.familiar)
                statPill("不熟悉", value: unfamiliarIDs.count, color: theme.unfamiliar)
            }
            .padding(.vertical, 4)

            HStack(spacing: 12) {
                if !unfamiliarWords.isEmpty {
                    Button {
                        startDeck(with: unfamiliarWords)
                    } label: {
                        Label("只复习不熟悉 (\(unfamiliarWords.count))", systemImage: "arrow.clockwise")
                    }
                    .buttonStyle(WordbookPrimaryButton())
                }

                Button("再背一轮") {
                    startDeck(with: deck)
                }
                .buttonStyle(.bordered)

                Button("返回单词本", action: onClose)
                    .buttonStyle(.bordered)
            }
        }
        .padding(32)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var emptyDeckView: some View {
        VStack(spacing: 12) {
            Image(systemName: "rectangle.stack")
                .font(.system(size: 24, weight: .medium))
                .foregroundStyle(theme.accent)
                .frame(width: 52, height: 52)
                .background(theme.selected, in: RoundedRectangle(cornerRadius: 14))
            Text("当前列表没有可背诵的单词")
                .font(.system(size: 16, weight: .semibold))
            Button("返回单词本", action: onClose)
                .buttonStyle(WordbookPrimaryButton())
        }
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private func statPill(_ title: String, value: Int, color: Color) -> some View {
        VStack(spacing: 4) {
            Text("\(value)")
                .font(.system(size: 22, weight: .semibold))
                .monospacedDigit()
                .foregroundStyle(color)
            Text(title)
                .font(.system(size: 12))
                .foregroundStyle(theme.muted)
        }
        .frame(width: 84, height: 64)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 10))
        .overlay { RoundedRectangle(cornerRadius: 10).strokeBorder(theme.line) }
    }

    private func badge(_ text: String, color: Color) -> some View {
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 6, height: 6)
            Text(text).lineLimit(1)
        }
        .font(.system(size: 11, weight: .medium))
        .foregroundStyle(theme.ink)
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(theme.page, in: RoundedRectangle(cornerRadius: 6))
        .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
    }

    private func statusColor(_ status: Familiarity) -> Color {
        switch status {
        case .familiar: return theme.familiar
        case .unfamiliar: return theme.unfamiliar
        case .unmarked: return theme.muted
        }
    }

    private func toggleTranslation() {
        withAnimation(.spring(response: 0.28, dampingFraction: 0.86)) {
            isTranslationRevealed.toggle()
        }
    }

    private func slipCard(familiar: Bool, word: Word) {
        do {
            try store.setFamiliarity(familiar ? .familiar : .unfamiliar, for: word.id)
            if familiar {
                familiarIDs.insert(word.id)
                unfamiliarIDs.remove(word.id)
            } else {
                unfamiliarIDs.insert(word.id)
                familiarIDs.remove(word.id)
            }
        } catch {
            errorMessage = error.localizedDescription
            withAnimation(.spring(response: 0.28, dampingFraction: 0.8)) {
                dragOffset = .zero
            }
            return
        }

        let targetX: CGFloat = familiar ? 420 : -420
        withAnimation(.easeIn(duration: 0.16)) {
            dragOffset = CGSize(width: targetX, height: 0)
        }
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.16) {
            dragOffset = .zero
            isTranslationRevealed = false
            index += 1
            speakCurrentIfNeeded()
        }
    }

    private func goBack() {
        guard index > 0 else { return }
        withAnimation(.easeOut(duration: 0.18)) {
            index -= 1
            isTranslationRevealed = false
            dragOffset = .zero
        }
        speakCurrentIfNeeded()
    }

    private func shuffleRemaining() {
        guard index < deck.count else { return }
        let prefix = Array(deck[..<index])
        var remaining = Array(deck[index...])
        remaining.shuffle()
        deck = prefix + remaining
        isTranslationRevealed = false
        speakCurrentIfNeeded()
    }

    private func startDeck(with words: [Word]) {
        deck = words
        index = 0
        isTranslationRevealed = false
        dragOffset = .zero
        familiarIDs = []
        unfamiliarIDs = []
        speakCurrentIfNeeded()
    }

    private func speakCurrentIfNeeded() {
        guard autoSpeak, let word = currentWord else { return }
        speaker.speak(word.text, id: word.id)
    }
}
