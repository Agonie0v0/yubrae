import SwiftUI

/// 智能记账草稿和快捷指令测试共用。浏览一级分类时保留原选择，直到用户确认。
struct CaptureCategoryPicker: View {
    let type: String
    let selectedID: Int64?
    let palette: YubraePalette
    let onSelect: (CategoryDto) -> Void

    private let categories: [CategoryDto]
    private let children: [Int64: [CategoryDto]]
    @Environment(\.dismiss) private var dismiss
    @State private var query = ""
    @State private var expandedID: Int64?

    init(
        type: String,
        categories: [CategoryDto],
        selectedID: Int64?,
        palette: YubraePalette,
        onSelect: @escaping (CategoryDto) -> Void
    ) {
        let typed = categories
            .filter { $0.type.caseInsensitiveCompare(type) == .orderedSame }
            .sorted { ($0.sortOrder, $0.id) < ($1.sortOrder, $1.id) }
        var groups: [Int64: [CategoryDto]] = [:]
        for category in typed {
            if let parent = category.parentId { groups[parent, default: []].append(category) }
        }
        self.type = type
        self.categories = typed
        self.children = groups
        self.selectedID = selectedID
        self.palette = palette
        self.onSelect = onSelect
        _expandedID = State(initialValue: typed.first { $0.id == selectedID }?.parentId)
    }

    private var rows: [CategoryDto] {
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        if term.isEmpty {
            let roots = Set(categories.filter { $0.parentId == nil }.map(\.id))
            // 导入数据缺少父级时仍可选中对应子项。
            return categories.filter { category in
                guard let parent = category.parentId else { return true }
                return !roots.contains(parent)
            }
        }
        let matches = IOSRecordUsageRanker.searchCategories(query: term, type: type, categories: categories)
        if matches.isEmpty, let exact = PresetCatalog.exactMatch(term, in: categories) {
            return [exact]
        }
        let matchedIDs = Set(matches.map(\.id))
        return matches.compactMap { match in
            if let parent = match.parent, matchedIDs.contains(parent.id) { return nil }
            return match.category
        }
    }

    var body: some View {
        let visible = rows
        ScrollViewReader { proxy in
            List {
                if visible.isEmpty {
                    Text(categories.isEmpty ? "暂无可选分类" : "没有找到匹配的分类")
                        .foregroundColor(palette.textSecondary)
                        .yubraeGlassListRowBackground(palette: palette)
                }
                ForEach(visible) { category in
                    if let items = children[category.id] {
                        parentRow(category)
                            .id(category.id)
                        if expandedID == category.id {
                            choice(category, title: "只选一级 · \(category.name)", indented: true)
                            ForEach(items) { child in
                                choice(child, title: child.name, indented: true)
                            }
                        }
                    } else {
                        choice(category, title: PresetCatalog.path(for: category, in: categories))
                    }
                }
            }
            .onAppear {
                if let expandedID { proxy.scrollTo(expandedID, anchor: .top) }
            }
            .onChange(of: expandedID) { id in
                if let id { proxy.scrollTo(id, anchor: .top) }
            }
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle(type == TransactionType.INCOME ? "选择收入分类" : "选择支出分类")
        .navigationBarTitleDisplayMode(.inline)
        .searchable(text: $query, prompt: "搜索分类或旧名称")
    }

    private func parentRow(_ category: CategoryDto) -> some View {
        let expanded = expandedID == category.id
        return Button {
            expandedID = expanded ? nil : category.id
        } label: {
            HStack(spacing: 10) {
                YubraeCategoryIconBadge(iconKey: category.icon, colorHex: category.colorHex, size: 32)
                Text(category.name).foregroundColor(palette.textPrimary)
                Spacer()
                if !expanded, let selected = children[category.id]?.first(where: { $0.id == selectedID }) {
                    Text(selected.name).font(.subheadline).foregroundColor(palette.primary)
                } else if !expanded && category.id == selectedID {
                    Image(systemName: "checkmark").foregroundColor(palette.primary)
                }
                Image(systemName: expanded ? "chevron.down" : "chevron.right")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(palette.textSecondary)
            }
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityValue(expanded ? "已展开" : "已折叠")
        .yubraeGlassListRowBackground(palette: palette)
    }

    private func choice(_ category: CategoryDto, title: String, indented: Bool = false) -> some View {
        Button {
            onSelect(category)
            dismiss()
        } label: {
            HStack(spacing: 10) {
                YubraeCategoryIconBadge(iconKey: category.icon, colorHex: category.colorHex, size: indented ? 28 : 32)
                Text(title).foregroundColor(palette.textPrimary)
                Spacer()
                if selectedID == category.id {
                    Image(systemName: "checkmark").foregroundColor(palette.primary)
                }
            }
            .padding(.leading, indented ? 26 : 0)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(selectedID == category.id ? .isSelected : [])
        .yubraeGlassListRowBackground(palette: palette)
    }
}
