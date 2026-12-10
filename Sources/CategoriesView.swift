import SwiftUI

struct CategoriesView: View {
    @ObservedObject var store: WordStore
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @State private var name = ""
    @State private var editingID: UUID?
    @State private var deletion: WordCategory?
    @State private var errorMessage = ""

    var body: some View {
        let theme = WordbookTheme(scheme: scheme)
        VStack(alignment: .leading, spacing: 14) {
            Text("管理分类").font(.system(size: 22, weight: .semibold))
            HStack {
                TextField(editingID == nil ? "新分类名称" : "修改分类名称", text: $name)
                    .textFieldStyle(.roundedBorder)
                    .controlSize(.large)
                    .onSubmit(save)
                if editingID != nil {
                    Button("取消编辑", action: clearEditor)
                }
                Button(editingID == nil ? "新建" : "保存", action: save)
                    .buttonStyle(WordbookPrimaryButton())
                    .disabled(name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
            if !errorMessage.isEmpty {
                Text(errorMessage).font(.callout).foregroundStyle(.red)
            }
            if store.categories.isEmpty {
                Text("还没有分类").foregroundStyle(theme.muted).frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                List(store.categories) { category in
                    HStack {
                        Image(systemName: "folder").foregroundStyle(theme.accent).accessibilityHidden(true)
                        Text(category.name).lineLimit(1)
                        Spacer()
                        Button("重命名") {
                            name = category.name
                            editingID = category.id
                            errorMessage = ""
                        }
                        Button {
                            deletion = category
                        } label: {
                            Image(systemName: "trash")
                        }
                        .accessibilityLabel("删除分类 \(category.name)")
                    }
                    .buttonStyle(.borderless)
                    .padding(.vertical, 3)
                }
                .listStyle(.inset)
                .scrollContentBackground(.hidden)
            }
            HStack {
                Spacer()
                Button("完成") { dismiss() }
                    .keyboardShortcut(.cancelAction)
            }
        }
        .padding(22)
        .frame(width: 440, height: 330)
        .foregroundStyle(theme.ink)
        .background(theme.page)
        .alert("删除这个分类？", isPresented: Binding(
            get: { deletion != nil },
            set: { if !$0 { deletion = nil } }
        ), presenting: deletion) { category in
            Button("删除分类", role: .destructive) {
                do {
                    try store.deleteCategory(category.id)
                    if editingID == category.id { clearEditor() }
                } catch {
                    errorMessage = error.localizedDescription
                }
            }
            Button("取消", role: .cancel) {}
        } message: { category in
            Text("「\(category.name)」中的单词会移到「未分类」。")
        }
    }

    private func save() {
        do {
            if let editingID {
                try store.renameCategory(editingID, to: name)
            } else {
                try store.addCategory(name)
            }
            clearEditor()
        } catch {
            errorMessage = error.localizedDescription
        }
    }

    private func clearEditor() {
        editingID = nil
        name = ""
        errorMessage = ""
    }
}
