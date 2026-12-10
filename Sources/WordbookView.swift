import SwiftUI

struct WordbookView: View {
    private enum SidebarSelection: Equatable {
        case category(CategoryFilter)
        case familiarity(Familiarity)
    }

    private enum RowPicker: Equatable {
        case familiarity(UUID)
        case category(UUID)
    }

    @ObservedObject var store: WordStore
    @ObservedObject var shortcutSettings = ShortcutSettings()
    var onSave: (WordAddition) -> Void = { _ in }
    @StateObject private var analysis = WordAnalysis()
    @StateObject private var speaker = WordSpeaker()
    @Environment(\.colorScheme) private var scheme
    @State private var selectedWordID: UUID?
    @State private var hoveredWordID: UUID?
    @State private var copiedWordID: UUID?
    @State private var rowPicker: RowPicker?
    @State private var query = ""
    @State private var entry = ""
    @State private var errorMessage = ""
    @State private var showingError = false
    @State private var sidebarSelection: SidebarSelection = .category(.all)
    @State private var familiarityFilter: Familiarity?
    @State private var showingCategories = false
    @State private var showingShortcutSettings = false
    @State private var showingAddWord = false
    @State private var isStudying = false
    @FocusState private var entryFocused: Bool
    @FocusState private var searchFocused: Bool

    private var theme: WordbookTheme { WordbookTheme(scheme: scheme) }
    private var filtered: [Word] {
        switch sidebarSelection {
        case .category(let category):
            return store.matchingWords(query: query, category: category, familiarity: familiarityFilter)
        case .familiarity(let status):
            return store.matchingWords(query: query, category: .all, familiarity: status)
        }
    }

    private var currentTitle: String {
        switch sidebarSelection {
        case .category(.all): return "全部单词"
        case .category(.uncategorized): return "未分类"
        case .category(.category(let id)): return store.categories.first { $0.id == id }?.name ?? "全部单词"
        case .familiarity(let status): return status.title
        }
    }

    var body: some View {
        HStack(spacing: 0) {
            sidebar
                .frame(width: 192)
                .frame(maxHeight: .infinity)
                .background(theme.sidebar)

            Rectangle().fill(theme.line).frame(width: 1).accessibilityHidden(true)

            Group {
                if isStudying {
                    StudyView(
                        store: store,
                        analysis: analysis,
                        speaker: speaker,
                        initialWords: filtered,
                        title: currentTitle,
                        onClose: { isStudying = false }
                    )
                } else if let selectedWordID {
                    let words = filtered
                    let currentIndex = words.firstIndex(where: { $0.id == selectedWordID })
                    VStack(alignment: .leading, spacing: 0) {
                        HStack(spacing: 10) {
                            Button {
                                self.selectedWordID = nil
                            } label: {
                                Label("返回\(currentTitle)", systemImage: "chevron.left")
                                    .lineLimit(1)
                                    .font(.system(size: 13, weight: .medium))
                                    .foregroundStyle(theme.accent)
                                    .padding(.vertical, 8)
                            }
                            .buttonStyle(.plain)
                            .keyboardShortcut(.cancelAction)

                            Spacer()

                            if let currentIndex {
                                HStack(spacing: 4) {
                                    Text("\(currentIndex + 1) / \(words.count)")
                                        .font(.system(size: 11))
                                        .monospacedDigit()
                                        .foregroundStyle(theme.muted)
                                        .padding(.trailing, 4)
                                    Button {
                                        if currentIndex > 0 {
                                            self.selectedWordID = words[currentIndex - 1].id
                                        }
                                    } label: {
                                        Image(systemName: "chevron.up")
                                            .font(.system(size: 11, weight: .semibold))
                                            .frame(width: 26, height: 26)
                                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
                                            .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                                    }
                                    .buttonStyle(.plain)
                                    .disabled(currentIndex == 0)
                                    .keyboardShortcut("[", modifiers: .command)
                                    .help("上一个单词 (⌘[)")

                                    Button {
                                        if currentIndex + 1 < words.count {
                                            self.selectedWordID = words[currentIndex + 1].id
                                        }
                                    } label: {
                                        Image(systemName: "chevron.down")
                                            .font(.system(size: 11, weight: .semibold))
                                            .frame(width: 26, height: 26)
                                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
                                            .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                                    }
                                    .buttonStyle(.plain)
                                    .disabled(currentIndex + 1 >= words.count)
                                    .keyboardShortcut("]", modifiers: .command)
                                    .help("下一个单词 (⌘])")
                                }
                            }
                        }
                        .padding(.horizontal, 30)
                        .padding(.top, 14)

                        WordDetailView(
                            store: store,
                            analysis: analysis,
                            speaker: speaker,
                            wordID: selectedWordID,
                            onDelete: {
                                if let currentIndex {
                                    if currentIndex + 1 < words.count {
                                        self.selectedWordID = words[currentIndex + 1].id
                                    } else if currentIndex > 0 {
                                        self.selectedWordID = words[currentIndex - 1].id
                                    } else {
                                        self.selectedWordID = nil
                                    }
                                } else {
                                    self.selectedWordID = nil
                                }
                            }
                        )
                    }
                } else {
                    wordList
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .background(theme.page)
        }
        .foregroundStyle(theme.ink)
        .tint(theme.accent)
        .frame(minWidth: 700, minHeight: 460)
        .sheet(isPresented: $showingCategories) { CategoriesView(store: store) }
        .sheet(isPresented: $showingShortcutSettings) { ShortcutSettingsView(settings: shortcutSettings) }
        .sheet(isPresented: $showingAddWord) { addWordSheet }
        .onChange(of: store.categories.map(\.id)) { categoryIDs in
            if case .category(.category(let id)) = sidebarSelection, !categoryIDs.contains(id) {
                sidebarSelection = .category(.all)
            }
        }
        .alert("单词本操作失败", isPresented: $showingError) {
            Button("好", role: .cancel) {}
        } message: {
            Text(errorMessage)
        }
    }

    private var sidebar: some View {
        let counts = Dictionary(grouping: store.words, by: \.categoryID).mapValues(\.count)
        let familiarityCounts = Dictionary(grouping: store.words, by: { $0.familiarity ?? .unmarked }).mapValues(\.count)
        return VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 8) {
                Image(systemName: "book.closed")
                    .font(.system(size: 15, weight: .semibold))
                    .foregroundStyle(theme.accent)
                    .accessibilityHidden(true)
                Text("累累单词本").font(.system(size: 16, weight: .semibold))
            }
            .padding(.horizontal, 17)
            .padding(.top, 24)
            .padding(.bottom, 20)

            ScrollView {
                VStack(alignment: .leading, spacing: 4) {
                    sidebarHeading("分类")
                    categoryLink("全部单词", icon: "books.vertical", color: theme.accent,
                                 count: store.words.count, selection: .category(.all))
                    categoryLink(Familiarity.familiar.title, icon: "checkmark.circle", color: theme.familiar,
                                 count: familiarityCounts[.familiar, default: 0], selection: .familiarity(.familiar))
                    categoryLink(Familiarity.unfamiliar.title, icon: "circle.dashed", color: theme.unfamiliar,
                                 count: familiarityCounts[.unfamiliar, default: 0], selection: .familiarity(.unfamiliar))
                    categoryLink("未分类", icon: "tray", color: theme.muted,
                                 count: counts[nil, default: 0], selection: .category(.uncategorized))

                    if !store.categories.isEmpty {
                        sidebarHeading("自定义分类").padding(.top, 14)
                        ForEach(store.categories) { category in
                            categoryLink(category.name, icon: "circle.fill", color: categoryColor(category.id),
                                         count: counts[category.id, default: 0], selection: .category(.category(category.id)))
                        }
                    }
                }
                .padding(.horizontal, 10)
            }

            VStack(spacing: 2) {
                Button {
                    showingCategories = true
                } label: {
                    Label("管理分类", systemImage: "folder.badge.plus")
                        .font(.system(size: 13, weight: .medium))
                        .foregroundStyle(theme.accent)
                        .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                }
                .buttonStyle(.plain)
                .disabled(store.loadError != nil)

                Button {
                    showingShortcutSettings = true
                } label: {
                    HStack(spacing: 6) {
                        Label("快捷键设置", systemImage: "keyboard")
                            .font(.system(size: 13, weight: .medium))
                            .foregroundStyle(theme.accent)
                        Spacer(minLength: 4)
                        if !shortcutSettings.activeShortcutHint.isEmpty {
                            Text(shortcutSettings.activeShortcutHint)
                                .font(.system(size: 11, weight: .medium, design: .monospaced))
                                .foregroundStyle(theme.muted)
                                .padding(.horizontal, 6)
                                .padding(.vertical, 2)
                                .background(theme.surface, in: RoundedRectangle(cornerRadius: 4))
                        }
                    }
                    .frame(maxWidth: .infinity, minHeight: 32, alignment: .leading)
                }
                .buttonStyle(.plain)
                .keyboardShortcut(",", modifiers: .command)
            }
            .padding(.horizontal, 17)
            .padding(.vertical, 10)
            .overlay(alignment: .top) { Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true) }
        }
    }

    private func sidebarHeading(_ title: String) -> some View {
        Text(title)
            .font(.system(size: 11, weight: .semibold))
            .foregroundStyle(theme.muted)
            .padding(.leading, 10)
            .padding(.bottom, 3)
            .accessibilityAddTraits(.isHeader)
    }

    private func categoryLink(
        _ title: String, icon: String, color: Color, count: Int, selection: SidebarSelection
    ) -> some View {
        let selected = sidebarSelection == selection
        return Button {
            rowPicker = nil
            sidebarSelection = selection
            selectedWordID = nil
            isStudying = false
        } label: {
            HStack(spacing: 8) {
                Image(systemName: icon)
                    .font(.system(size: icon == "circle.fill" ? 7 : 13))
                    .foregroundStyle(color)
                    .frame(width: 17)
                    .accessibilityHidden(true)
                Text(title).font(.system(size: 13, weight: selected ? .semibold : .regular)).lineLimit(1)
                Spacer(minLength: 4)
                Text(count, format: .number)
                    .font(.system(size: 11))
                    .monospacedDigit()
                    .foregroundStyle(selected ? theme.accent : theme.muted)
            }
            .foregroundStyle(selected ? theme.accent : theme.ink)
            .padding(.horizontal, 9)
            .frame(height: 34)
            .background(selected ? theme.selected : Color.clear, in: RoundedRectangle(cornerRadius: 7))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
        .help(title)
    }

    private var wordList: some View {
        let words = filtered
        return VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 19) {
                HStack(alignment: .center, spacing: 16) {
                    VStack(alignment: .leading, spacing: 4) {
                        Text(currentTitle)
                            .font(.system(size: 31, weight: .semibold))
                            .lineLimit(2)
                            .accessibilityAddTraits(.isHeader)
                        Text("\(words.count) 个词条").font(.system(size: 12)).foregroundStyle(theme.muted)
                    }
                    Spacer(minLength: 12)
                    Button {
                        selectedWordID = nil
                        isStudying = true
                    } label: {
                        Label("背单词", systemImage: "rectangle.stack")
                            .font(.system(size: 13, weight: .semibold))
                            .foregroundStyle(theme.accent)
                            .padding(.horizontal, 14)
                            .frame(minHeight: 34)
                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 8))
                            .overlay { RoundedRectangle(cornerRadius: 8).strokeBorder(theme.line) }
                    }
                    .buttonStyle(.plain)
                    .keyboardShortcut("r", modifiers: .command)
                    .disabled(words.isEmpty || store.loadError != nil)
                    .help("开始背诵当前列表的单词 (⌘R)")

                    Button {
                        entry = ""
                        showingAddWord = true
                    } label: {
                        Label("添加单词", systemImage: "plus")
                    }
                    .buttonStyle(WordbookPrimaryButton())
                    .keyboardShortcut("n", modifiers: .command)
                    .disabled(store.loadError != nil)
                }

                HStack(spacing: 14) {
                    searchField
                    if case .category = sidebarSelection {
                        Picker("熟悉度", selection: $familiarityFilter) {
                            Text("全部状态").tag(Familiarity?.none)
                            ForEach(Familiarity.allCases, id: \.self) { status in
                                Text(status.title).tag(Optional(status))
                            }
                        }
                        .fixedSize()
                        .controlSize(.regular)
                    }
                }
            }
            .padding(.horizontal, 30)
            .padding(.top, 26)
            .padding(.bottom, 19)

            Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true)

            if let error = store.loadError {
                emptyState("暂时无法读取单词本", detail: error.localizedDescription, icon: "exclamationmark.circle")
            } else if store.words.isEmpty {
                let hint = shortcutSettings.activeShortcutHint
                let shortcutTip = hint.isEmpty ? "或在「快捷键设置」中开启全局快捷键。" : "或在浏览器、Codex 等任意应用中复制单词后按 \(hint) 快速收藏。"
                emptyState("还没有单词", detail: "点「添加单词」，\(shortcutTip)", icon: "book.closed")
            } else if words.isEmpty {
                emptyState("没有符合条件的单词", detail: "试试调整熟悉度、分类或搜索关键词。", icon: "magnifyingglass")
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 19) {
                        if sidebarSelection == .category(.all) && !store.categories.isEmpty {
                            let groups = Dictionary(grouping: words, by: \.categoryID)
                            ForEach(store.categories) { category in
                                if let entries = groups[category.id] { group(category.name, words: entries) }
                            }
                            if let entries = groups[nil] { group("未分类", words: entries) }
                        } else {
                            group(nil, words: words)
                        }
                    }
                    .padding(.horizontal, 30)
                    .padding(.vertical, 19)
                }
            }
        }
    }

    private var searchField: some View {
        HStack(spacing: 9) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(theme.muted)
                .accessibilityHidden(true)
            TextField("搜索单词或短语 (⌘F)", text: $query)
                .textFieldStyle(.plain)
                .focused($searchFocused)
            if !query.isEmpty {
                Button {
                    query = ""
                    searchFocused = true
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(theme.muted)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("清除搜索")
            }
        }
        .font(.system(size: 13))
        .padding(.horizontal, 11)
        .frame(height: 34)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 8))
        .overlay {
            RoundedRectangle(cornerRadius: 8).strokeBorder(searchFocused ? theme.accent : theme.line, lineWidth: 1)
        }
        .background {
            Button("") { searchFocused = true }
                .keyboardShortcut("f", modifiers: .command)
                .hidden()
        }
    }

    private func group(_ title: String?, words: [Word]) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            if let title {
                Text(title)
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(theme.muted)
                    .lineLimit(1)
                    .padding(.bottom, 3)
                    .accessibilityAddTraits(.isHeader)
            }
            ForEach(words) { word in
                wordRow(word)
                    .overlay(alignment: .bottom) {
                        Rectangle().fill(theme.line).frame(height: 1).accessibilityHidden(true)
                    }
            }
        }
    }

    private func wordRow(_ word: Word) -> some View {
        let status = word.familiarity ?? .unmarked
        let category = store.categories.first { $0.id == word.categoryID }
        let isHovered = hoveredWordID == word.id
        let isSpeaking = speaker.speakingWordID == word.id
        let isCopied = copiedWordID == word.id
        return HStack(spacing: 10) {
            Button {
                selectedWordID = word.id
            } label: {
                VStack(alignment: .leading, spacing: 3) {
                    HStack(alignment: .firstTextBaseline, spacing: 8) {
                        Text(word.text)
                            .font(.system(size: 18, weight: .medium, design: .serif))
                            .foregroundStyle(theme.ink)
                            .lineLimit(2)
                        if let pronunciation = word.explanation?.pronunciation, !pronunciation.isEmpty {
                            Text(pronunciation)
                                .font(.system(size: 12))
                                .foregroundStyle(theme.accent.opacity(0.85))
                                .lineLimit(1)
                        }
                    }
                    if let meaning = word.explanation?.meanings.first {
                        Text(meaning)
                            .font(.system(size: 12))
                            .foregroundStyle(theme.muted)
                            .lineLimit(1)
                    } else {
                        Text("点击查看详情或 AI 解析")
                            .font(.system(size: 11))
                            .foregroundStyle(theme.muted.opacity(0.7))
                            .lineLimit(1)
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .help("查看词条详情")

            if isHovered || isSpeaking || isCopied {
                HStack(spacing: 4) {
                    Button {
                        speaker.speak(word.text, id: word.id)
                    } label: {
                        Image(systemName: isSpeaking ? "speaker.wave.2.fill" : "speaker.wave.2")
                            .font(.system(size: 12))
                            .foregroundStyle(isSpeaking ? theme.accent : theme.muted)
                            .frame(width: 26, height: 26)
                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
                            .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                    }
                    .buttonStyle(.plain)
                    .help("朗读发音")
                    .accessibilityLabel("朗读 \(word.text)")

                    Button {
                        copyWord(word)
                    } label: {
                        Image(systemName: isCopied ? "checkmark" : "doc.on.doc")
                            .font(.system(size: 11, weight: .medium))
                            .foregroundStyle(isCopied ? theme.familiar : theme.muted)
                            .frame(width: 26, height: 26)
                            .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
                            .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
                    }
                    .buttonStyle(.plain)
                    .help("复制单词")
                    .accessibilityLabel("复制 \(word.text)")
                }
                .transition(.opacity)
            }

            Button {
                rowPicker = .familiarity(word.id)
            } label: {
                categoryChip(status.title, color: statusColor(status))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(word.text) 的熟悉度，\(status.title)")
            .popover(isPresented: pickerBinding(.familiarity(word.id)), arrowEdge: .bottom) {
                pickerPanel("标记熟悉度") {
                    ForEach(Familiarity.allCases, id: \.self) { choice in
                        pickerOption(choice.title, color: statusColor(choice), selected: choice == status) {
                            perform { try store.setFamiliarity(choice, for: word.id) }
                        }
                    }
                }
            }

            Button {
                rowPicker = .category(word.id)
            } label: {
                categoryChip(category?.name ?? "未分类", color: categoryColor(category?.id))
            }
            .buttonStyle(.plain)
            .accessibilityLabel("\(word.text) 的自定义分类，\(category?.name ?? "未分类")")
            .popover(isPresented: pickerBinding(.category(word.id)), arrowEdge: .bottom) {
                pickerPanel("移到自定义分类") {
                    ScrollView {
                        VStack(spacing: 2) {
                            ForEach(store.categories) { choice in
                                pickerOption(choice.name, color: categoryColor(choice.id), selected: choice.id == category?.id) {
                                    perform { try store.setCategory(choice.id, for: word.id) }
                                }
                            }
                            pickerOption("未分类", color: theme.muted, selected: category == nil) {
                                perform { try store.setCategory(nil, for: word.id) }
                            }
                        }
                    }
                    .frame(height: min(CGFloat(store.categories.count + 1) * 29, 188))
                    Divider()
                    Button {
                        rowPicker = nil
                        showingCategories = true
                    } label: {
                        Label("管理分类", systemImage: "folder.badge.plus")
                            .frame(maxWidth: .infinity, alignment: .leading)
                            .foregroundStyle(theme.accent)
                            .padding(6)
                    }
                    .buttonStyle(.plain)
                }
            }

            Menu {
                Button("查看详情") { selectedWordID = word.id }
                Button("朗读发音") { speaker.speak(word.text, id: word.id) }
                Button("复制单词") { copyWord(word) }
                Divider()
                Button("删除单词", role: .destructive) {
                    perform { try store.remove(id: word.id) }
                }
            } label: {
                Image(systemName: "ellipsis")
                    .foregroundStyle(theme.muted)
                    .frame(width: 24, height: 24)
                    .contentShape(Rectangle())
            }
            .menuStyle(.borderlessButton)
            .menuIndicator(.hidden)
            .fixedSize()
            .accessibilityLabel("\(word.text) 的操作")
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 2)
        .background(
            RoundedRectangle(cornerRadius: 10)
                .fill(isHovered ? theme.selected.opacity(0.42) : Color.clear)
        )
        .animation(.easeOut(duration: 0.14), value: isHovered)
        .onHover { hovering in
            hoveredWordID = hovering ? word.id : (hoveredWordID == word.id ? nil : hoveredWordID)
        }
        .contextMenu {
            Button("查看详情") { selectedWordID = word.id }
            Button("朗读发音") { speaker.speak(word.text, id: word.id) }
            Button("复制单词") { copyWord(word) }
            Divider()
            Button("删除单词", role: .destructive) {
                perform { try store.remove(id: word.id) }
            }
        }
    }

    private func copyWord(_ word: Word) {
        NSPasteboard.general.clearContents()
        NSPasteboard.general.setString(word.text, forType: .string)
        copiedWordID = word.id
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.2) {
            if copiedWordID == word.id {
                copiedWordID = nil
            }
        }
    }

    private func pickerBinding(_ picker: RowPicker) -> Binding<Bool> {
        Binding(
            get: { rowPicker == picker },
            set: { if !$0 && rowPicker == picker { rowPicker = nil } }
        )
    }

    private func pickerPanel<Content: View>(_ title: String, @ViewBuilder content: () -> Content) -> some View {
        VStack(alignment: .leading, spacing: 4) {
            Text(title)
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(theme.muted)
                .accessibilityAddTraits(.isHeader)
                .padding(.leading, 6)
                .padding(.bottom, 3)
            content()
        }
        .padding(9)
        .frame(width: 182)
    }

    private func pickerOption(_ title: String, color: Color, selected: Bool, action: @escaping () -> Void) -> some View {
        Button {
            rowPicker = nil
            action()
        } label: {
            HStack(spacing: 7) {
                Circle().fill(color).frame(width: 6, height: 6).accessibilityHidden(true)
                Text(title).lineLimit(1)
                Spacer(minLength: 4)
                if selected {
                    Image(systemName: "checkmark")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(theme.accent)
                        .accessibilityHidden(true)
                }
            }
            .padding(.horizontal, 6)
            .frame(height: 26)
            .background(selected ? theme.selected : Color.clear, in: RoundedRectangle(cornerRadius: 5))
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }

    private func categoryChip(_ title: String, color: Color) -> some View {
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 6, height: 6).accessibilityHidden(true)
            Text(title)
                .lineLimit(1)
                .frame(maxWidth: 92)
            Image(systemName: "chevron.down")
                .font(.system(size: 8, weight: .semibold))
                .foregroundStyle(theme.muted)
                .accessibilityHidden(true)
        }
        .font(.system(size: 11, weight: .medium))
        .foregroundStyle(theme.ink)
        .padding(.horizontal, 8)
        .padding(.vertical, 5)
        .background(theme.surface, in: RoundedRectangle(cornerRadius: 6))
        .overlay { RoundedRectangle(cornerRadius: 6).strokeBorder(theme.line) }
        .fixedSize(horizontal: true, vertical: false)
    }

    private func statusColor(_ status: Familiarity) -> Color {
        switch status {
        case .familiar: return theme.familiar
        case .unfamiliar: return theme.unfamiliar
        case .unmarked: return theme.muted
        }
    }

    private func categoryColor(_ id: UUID?) -> Color {
        guard let id else { return theme.muted }
        let colors = [theme.accent, theme.familiar, theme.categoryBlue]
        return colors[Int(id.uuid.0) % colors.count]
    }

    private func emptyState(_ title: String, detail: String, icon: String) -> some View {
        VStack(spacing: 10) {
            Image(systemName: icon)
                .font(.system(size: 21, weight: .medium))
                .foregroundStyle(theme.accent)
                .frame(width: 49, height: 49)
                .background(theme.selected, in: RoundedRectangle(cornerRadius: 13))
                .accessibilityHidden(true)
            Text(title).font(.system(size: 17, weight: .semibold))
            Text(detail)
                .font(.system(size: 13))
                .foregroundStyle(theme.muted)
                .multilineTextAlignment(.center)
        }
        .padding(26)
        .frame(maxWidth: .infinity, maxHeight: .infinity)
    }

    private var addWordSheet: some View {
        VStack(alignment: .leading, spacing: 16) {
            Text("添加单词").font(.system(size: 22, weight: .semibold))
            TextField("输入单词或短语", text: $entry)
                .textFieldStyle(.roundedBorder)
                .controlSize(.large)
                .focused($entryFocused)
                .onSubmit(addWord)

            HStack(spacing: 10) {
                Spacer()
                Button("取消", role: .cancel) { showingAddWord = false }
                    .keyboardShortcut(.cancelAction)
                Button("添加", action: addWord)
                    .buttonStyle(WordbookPrimaryButton())
                    .disabled(entry.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
        .padding(24)
        .frame(width: 396)
        .background(theme.page)
        .task { entryFocused = true }
    }

    private func addWord() {
        perform {
            let addition = try store.add(entry)
            showingAddWord = false
            entry = ""
            if addition != .empty { onSave(addition) }
        }
    }

    private func perform(_ action: () throws -> Void) {
        do {
            try action()
        } catch {
            errorMessage = error.localizedDescription
            showingError = true
        }
    }
}
