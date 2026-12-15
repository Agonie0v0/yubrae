import SwiftUI

/// 新建和更换图标共用同一图标库。nil 表示图标随名称自动匹配。
struct LedgerGlyphPicker: View {
    let inTags: Bool
    let selection: String?
    let suggestion: String
    let palette: YubraePalette
    var editingName: String? = nil
    let onSelect: (String?) -> Void

    @State private var isPresented = false
    @State private var query = ""

    private var results: [String] {
        let keys = inTags ? LedgerGlyphs.tagKeys : LedgerGlyphs.categoryKeys
        let term = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !term.isEmpty else { return keys }
        return keys.filter { key in
            key.localizedCaseInsensitiveContains(term) || title(for: key).localizedCaseInsensitiveContains(term)
        }
    }

    private func title(for key: String) -> String {
        LedgerGlyphs.title(for: key, inTags: inTags) ?? key
    }

    var body: some View {
        Button {
            query = ""
            isPresented = true
        } label: {
            if let editingName {
                Image(systemName: "paintbrush")
                    .frame(width: 44, height: 44)
                    .foregroundColor(palette.primary)
                    .accessibilityLabel("更换「\(editingName)」的图标")
            } else {
                HStack(spacing: 8) {
                    YubraeGlyph(iconKey: selection ?? suggestion, size: 24)
                    Text("图标")
                    Spacer(minLength: 4)
                    Text(selection.map { title(for: $0) } ?? "自动匹配")
                        .foregroundColor(palette.textSecondary)
                    Image(systemName: "chevron.right")
                        .font(.caption.weight(.semibold))
                        .foregroundColor(palette.textTertiary)
                }
                .font(.subheadline)
                .foregroundColor(palette.textPrimary)
                .frame(minHeight: 44)
                .contentShape(Rectangle())
            }
        }
        .buttonStyle(.plain)
        .sheet(isPresented: $isPresented) {
            NavigationStack {
                let filteredKeys = results
                ScrollView {
                    if filteredKeys.isEmpty {
                        Text("未找到匹配的图标")
                            .foregroundColor(palette.textSecondary)
                            .padding()
                    } else {
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 72), spacing: 8)], spacing: 10) {
                            if query.isEmpty {
                                choice(key: nil, title: "自动匹配")
                            }
                            ForEach(filteredKeys, id: \.self) { key in
                                choice(key: key, title: title(for: key))
                            }
                        }
                        .padding(16)
                    }
                }
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("选择图标")
                .navigationBarTitleDisplayMode(.inline)
                .searchable(text: $query, placement: .navigationBarDrawer(displayMode: .always), prompt: "搜索图标名称")
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { isPresented = false }
                    }
                }
            }
            .yubraeSheetStyle(palette: palette)
        }
    }

    private func choice(key: String?, title: String) -> some View {
        let selected = key == selection
        let shape = RoundedRectangle(cornerRadius: 14, style: .continuous)
        return Button {
            onSelect(key)
            isPresented = false
        } label: {
            VStack(spacing: 6) {
                YubraeGlyph(iconKey: key ?? suggestion, size: 32)
                Text(title)
                    .font(.caption.weight(selected ? .semibold : .regular))
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
                    .foregroundColor(palette.textPrimary)
            }
            .padding(.vertical, 9)
            .frame(maxWidth: .infinity)
            .background(shape.fill(selected ? palette.accentSoftFill : palette.surface))
            .overlay(shape.strokeBorder(selected ? palette.primary : .clear, lineWidth: 1.5))
            .overlay(alignment: .topTrailing) {
                if selected {
                    Image(systemName: "checkmark.circle.fill")
                        .font(.caption)
                        .foregroundColor(palette.primary)
                        .padding(5)
                }
            }
        }
        .buttonStyle(.plain)
        .accessibilityLabel(title)
        .accessibilityAddTraits(selected ? .isSelected : [])
    }
}
