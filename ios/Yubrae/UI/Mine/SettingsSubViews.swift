import AppIntents
import LocalAuthentication
import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - 1. Multi-Ledger Management

public struct LedgerManagementView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @State private var showAddSheet = false
    @State private var newLedgerName = ""
    @State private var newLedgerCurrency = CurrencyCatalog.defaultBaseCurrency
    @State private var deletingLedger: LedgerDto?
    @State private var migrateTargetId: Int64 = 0

    public init(store: LedgerStore) {
        self.store = store
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    public var body: some View {
        List {
            Section("活跃账本（点击切换当前账本）") {
                ForEach(store.activeLedgers) { ledger in
                    let isActive = store.activeLedger?.id == ledger.id
                    let txCount = store.transactions(forLedgerId: ledger.id).count
                    HStack {
                        YubraeCategoryIconBadge(iconKey: ledger.icon, colorHex: ledger.colorHex, size: 36, isCategory: false)
                        VStack(alignment: .leading, spacing: 2) {
                            HStack(spacing: 6) {
                                Text(ledger.name)
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                if isActive {
                                    Text("当前使用")
                                        .font(.caption2.weight(.bold))
                                        .foregroundColor(.green)
                                        .lineLimit(1)
                                        .fixedSize(horizontal: true, vertical: false)
                                }
                            }
                            Text("\(ledger.currencyCode) · \(txCount) 笔账单")
                                .font(.caption)
                                .foregroundColor(.secondary)
                                .lineLimit(1)
                        }
                        Spacer(minLength: 8)
                        if isActive {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundColor(.accentColor)
                        }
                    }
                    .contentShape(Rectangle())
                    .onTapGesture {
                        store.setActiveLedger(id: ledger.id)
                        store.toastMessage = "已切换到「\(ledger.name)」"
                    }
                    .swipeActions(edge: .trailing) {
                        if store.activeLedgers.count > 1 {
                            Button("删除", role: .destructive) {
                                migrateTargetId = store.activeLedgers.first(where: { $0.id != ledger.id })?.id ?? 0
                                deletingLedger = ledger
                            }
                            Button("归档") {
                                store.archiveLedger(id: ledger.id, archived: true)
                                store.toastMessage = "已归档账本「\(ledger.name)」"
                            }
                            .tint(.orange)
                        }
                    }
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            let archived = store.ledgers.filter(\.archived)
            if !archived.isEmpty {
                Section("已归档账本") {
                    ForEach(archived) { ledger in
                        HStack {
                            Text(ledger.name)
                                .foregroundColor(.secondary)
                                .lineLimit(1)
                            Spacer(minLength: 8)
                            Button("恢复") {
                                store.archiveLedger(id: ledger.id, archived: false)
                                store.toastMessage = "已恢复账本「\(ledger.name)」"
                            }
                            .buttonStyle(.borderless)
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                        }
                    }
                }
                .yubraeGlassListRowBackground(palette: palette)
            }

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("多账本管理")
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    newLedgerName = ""
                    newLedgerCurrency = store.settings.baseCurrency
                    showAddSheet = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .sheet(isPresented: $showAddSheet) {
            NavigationStack {
                Form {
                    Section {
                        TextField("账本名称（如 家庭账本 / 日本旅行）", text: $newLedgerName)
                        Picker("默认币种", selection: $newLedgerCurrency) {
                            ForEach(CurrencyCatalog.all) { info in
                                Text("\(info.flag) \(info.code) · \(info.nameZh)").tag(info.code)
                            }
                        }
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                }
                .scrollContentBackground(.hidden)
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("新建账本")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showAddSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("创建") {
                            let name = newLedgerName.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !name.isEmpty else { return }
                            let saved = store.saveLedger(LedgerDto(name: name, currencyCode: newLedgerCurrency, sortOrder: store.ledgers.count * 10))
                            store.setActiveLedger(id: saved.id)
                            store.toastMessage = "已创建并切换到「\(name)」"
                            showAddSheet = false
                        }
                        .disabled(newLedgerName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .yubraeSheetStyle(palette: palette)
        }
        .sheet(item: $deletingLedger) { ledger in
            NavigationStack {
                Form {
                    Section(footer: Text("可以选择将该账本下所有账单安全迁移至另一个活跃账本，或直接连同账单一起删除并回滚余额。")) {
                        Picker("迁移目标账本", selection: $migrateTargetId) {
                            Text("不迁移（连同账单删除）").tag(Int64(0))
                            ForEach(store.activeLedgers.filter { $0.id != ledger.id }) { target in
                                Text("迁移至「\(target.name)」").tag(target.id)
                            }
                        }
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                    Section {
                        Button("确认删除「\(ledger.name)」", role: .destructive) {
                            do {
                                try store.deleteLedger(id: ledger.id, migrateToLedgerId: migrateTargetId > 0 ? migrateTargetId : nil)
                                store.toastMessage = "已删除账本「\(ledger.name)」"
                                deletingLedger = nil
                            } catch {
                                store.lastErrorMessage = error.localizedDescription
                            }
                        }
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                }
                .scrollContentBackground(.hidden)
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("删除账本")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { deletingLedger = nil }
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .yubraeSheetStyle(palette: palette)
        }
    }
}

// MARK: - 2. Category Management

public struct CategoryManagementView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @State private var selectedType: String = TransactionType.EXPENSE
    @State private var showAddSheet = false
    @State private var newName = ""
    @State private var parentId: Int64 = 0
    @State private var iconKey: String?
    @State private var deleteCandidate: CategoryDto?

    private var suggestedStyle: (icon: String, colorHex: Int64) {
        let parent = parentId > 0 ? store.category(byId: parentId) : nil
        return IOSRecordUsageRanker.suggestCategoryStyle(name: newName, parent: parent)
    }

    private func editIcon(for category: CategoryDto) -> some View {
        let parent = category.parentId.flatMap { store.category(byId: $0) }
        let suggestion = IOSRecordUsageRanker.suggestCategoryStyle(name: category.name, parent: parent)
        return LedgerGlyphPicker(
            inTags: false, selection: category.icon, suggestion: suggestion.icon,
            palette: palette, editingName: category.name
        ) { key in
            var updated = category
            updated.icon = key ?? suggestion.icon
            store.saveCategory(updated)
        }
    }

    public init(store: LedgerStore) {
        self.store = store
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    public var body: some View {
        List {
            Section {
                Picker("分类类型", selection: $selectedType) {
                    Text("支出分类").tag(TransactionType.EXPENSE)
                    Text("收入分类").tag(TransactionType.INCOME)
                }
                .pickerStyle(.segmented)
            }
            .yubraeGlassListRowBackground(palette: palette)

            ForEach(store.parentCategories(for: selectedType)) { parent in
                Section {
                    HStack {
                        YubraeCategoryIconBadge(iconKey: parent.icon, colorHex: parent.colorHex, size: 32)
                        Text(parent.name)
                            .font(.subheadline.weight(.semibold))
                        if parent.isSystem {
                            Text("系统")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                        Spacer()
                        if !parent.isSystem {
                            editIcon(for: parent)
                        }
                        Button(role: .destructive) {
                            deleteCandidate = parent
                        } label: {
                            Image(systemName: "trash")
                                .font(.caption)
                        }
                        .buttonStyle(.borderless)
                    }

                    let children = store.childCategories(of: parent.id)
                    ForEach(children) { child in
                        HStack {
                            Spacer().frame(width: 22)
                            YubraeGlyph(iconKey: child.icon, size: 20)
                            Text(child.name)
                                .font(.subheadline)
                            if child.isSystem {
                                Text("系统")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                            }
                            Spacer()
                            if !child.isSystem {
                                editIcon(for: child)
                            }
                            Button(role: .destructive) {
                                deleteCandidate = child
                            } label: {
                                Image(systemName: "trash")
                                    .font(.caption)
                            }
                            .buttonStyle(.borderless)
                        }
                    }
                }
                .yubraeGlassListRowBackground(palette: palette)
            }

            Section {
                Button {
                    let added = store.restorePresetCategories()
                    store.toastMessage = added > 0
                        ? "已补齐 \(added) 个缺失的系统预置分类"
                        : "当前已包含全部系统预置分类"
                } label: {
                    Label("一键补齐缺失的系统预置分类", systemImage: "arrow.triangle.2.circlepath")
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("分类与图标管理")
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    newName = ""
                    parentId = 0
                    iconKey = nil
                    showAddSheet = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .sheet(isPresented: $showAddSheet) {
            NavigationStack {
                Form {
                    Section {
                        TextField("分类名称", text: $newName)
                        Picker("所属一级大类", selection: $parentId) {
                            Text("作为一级大类").tag(Int64(0))
                            ForEach(store.parentCategories(for: selectedType)) { p in
                                Label { Text(p.name) } icon: { YubraeGlyph(iconKey: p.icon, size: 20) }
                                    .tag(p.id)
                            }
                        }
                        .pickerStyle(.navigationLink)
                        LedgerGlyphPicker(inTags: false, selection: iconKey, suggestion: suggestedStyle.icon, palette: palette) {
                            iconKey = $0
                        }
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                }
                .scrollContentBackground(.hidden)
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("新增\(selectedType == TransactionType.INCOME ? "收入" : "支出")分类")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showAddSheet = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("保存") {
                            let clean = newName.trimmingCharacters(in: .whitespacesAndNewlines)
                            guard !clean.isEmpty else { return }
                            let suggestion = suggestedStyle
                            _ = store.saveCategory(
                                CategoryDto(
                                    parentId: parentId > 0 ? parentId : nil,
                                    name: clean,
                                    type: selectedType,
                                    icon: iconKey ?? suggestion.icon,
                                    colorHex: suggestion.colorHex,
                                    sortOrder: store.categories.count * 5,
                                    isSystem: false
                                )
                            )
                            store.toastMessage = "已添加分类「\(clean)」"
                            showAddSheet = false
                        }
                        .disabled(newName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .yubraeSheetStyle(palette: palette)
        }
        .alert(
            deleteCandidate.map { "删除分类「\($0.name)」？" } ?? "删除分类",
            isPresented: Binding(
                get: { deleteCandidate != nil },
                set: { if !$0 { deleteCandidate = nil } }
            ),
            presenting: deleteCandidate
        ) { candidate in
            Button("确认删除", role: .destructive) {
                store.deleteCategory(id: candidate.id)
                store.toastMessage = "已删除分类「\(candidate.name)」"
                deleteCandidate = nil
            }
            Button("取消", role: .cancel) {
                deleteCandidate = nil
            }
        } message: { candidate in
            let childCount = candidate.parentId == nil ? store.childCategories(of: candidate.id).count : 0
            if childCount > 0 {
                Text("将同时删除其下 \(childCount) 个子分类，历史账单不受影响。")
            } else {
                Text("删除后历史账单不受影响。")
            }
        }
    }
}

// MARK: - 3. Tag Management

private struct TagGroupSection: Identifiable {
    var id: String { group }
    let group: String
    let items: [TagDto]
}

public struct TagManagementView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @State private var newTagName = ""
    @State private var newTagGroup = ""
    @State private var newTagIcon: String?
    @State private var deleteCandidate: TagDto?

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    private func transactionCount(for tagName: String) -> Int {
        store.transactions.reduce(0) { count, tx in
            count + (TagTextCodec.parse(tx.tags).contains(tagName) ? 1 : 0)
        }
    }

    private var groupedTags: [TagGroupSection] {
        var order: [String] = []
        var map: [String: [TagDto]] = [:]
        for tag in store.tags {
            if map[tag.groupName] == nil { order.append(tag.groupName) }
            map[tag.groupName, default: []].append(tag)
        }
        return order.map { TagGroupSection(group: $0, items: map[$0] ?? []) }
    }

    public init(store: LedgerStore) {
        self.store = store
    }

    public var body: some View {
        List {
            Section("快速新建标签") {
                TextField("标签名称（如 健身 / 出差）", text: $newTagName)
                let style = IOSRecordUsageRanker.suggestTagStyle(name: newTagName)
                let group = IOSRecordUsageRanker.suggestTagGroup(name: newTagName)
                LedgerGlyphPicker(inTags: true, selection: newTagIcon, suggestion: style.icon, palette: palette) {
                    newTagIcon = $0
                }
                HStack(spacing: 12) {
                    Text("分组")
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                        .fixedSize(horizontal: true, vertical: false)
                    TextField("默认：\(group)", text: $newTagGroup)
                    Spacer(minLength: 8)
                    Button("添加") {
                        let clean = newTagName.trimmingCharacters(in: .whitespacesAndNewlines)
                        guard !clean.isEmpty else { return }
                        guard !store.tags.contains(where: { $0.name == clean }) else {
                            store.toastMessage = "标签「\(clean)」已存在"
                            return
                        }
                        let groupClean = newTagGroup.trimmingCharacters(in: .whitespacesAndNewlines)
                        _ = store.saveTag(
                            TagDto(
                                name: clean,
                                groupName: groupClean.isEmpty ? group : groupClean,
                                colorHex: style.colorHex,
                                isSystem: false,
                                icon: newTagIcon ?? style.icon
                            )
                        )
                        store.toastMessage = "已添加标签 #\(clean)"
                        newTagName = ""
                        newTagIcon = nil
                    }
                    .buttonStyle(.borderless)
                    .font(.subheadline.weight(.semibold))
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .disabled(newTagName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            ForEach(groupedTags) { section in
                Section(section.group) {
                    ForEach(section.items) { tag in
                        HStack(spacing: 10) {
                            let icon = IOSRecordUsageRanker.resolvedTagIcon(name: tag.name, icon: tag.icon)
                            YubraeCategoryIconBadge(iconKey: icon, colorHex: tag.colorHex, size: 32)
                            Text(tag.name)
                                .font(.subheadline)
                                .lineLimit(1)
                            Spacer(minLength: 8)
                            if tag.isSystem {
                                Text("预置")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                            } else {
                                let suggestion = IOSRecordUsageRanker.suggestTagStyle(name: tag.name)
                                LedgerGlyphPicker(
                                    inTags: true, selection: icon, suggestion: suggestion.icon,
                                    palette: palette, editingName: tag.name
                                ) { key in
                                    var updated = tag
                                    updated.icon = key ?? suggestion.icon
                                    store.saveTag(updated)
                                }
                            }
                            Button(role: .destructive) {
                                deleteCandidate = tag
                            } label: {
                                Image(systemName: "trash")
                                    .font(.caption)
                            }
                            .buttonStyle(.borderless)
                        }
                        .swipeActions(edge: .trailing) {
                            Button("删除", role: .destructive) {
                                deleteCandidate = tag
                            }
                        }
                    }
                }
                .yubraeGlassListRowBackground(palette: palette)
            }

            Section {
                Button {
                    let added = store.restorePresetTags()
                    store.toastMessage = added > 0
                        ? "已补齐 \(added) 个缺失的系统预置标签"
                        : "当前已包含全部系统预置标签"
                } label: {
                    Label("一键补齐缺失的系统预置标签", systemImage: "arrow.triangle.2.circlepath")
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("标签库管理")
        .alert(
            deleteCandidate.map { "删除标签「\($0.name)」？" } ?? "删除标签",
            isPresented: Binding(
                get: { deleteCandidate != nil },
                set: { if !$0 { deleteCandidate = nil } }
            ),
            presenting: deleteCandidate
        ) { candidate in
            Button("确认删除", role: .destructive) {
                store.deleteTag(id: candidate.id)
                store.toastMessage = "已删除标签「\(candidate.name)」"
                deleteCandidate = nil
            }
            Button("取消", role: .cancel) {
                deleteCandidate = nil
            }
        } message: { candidate in
            let usedCount = transactionCount(for: candidate.name)
            if usedCount > 0 {
                Text("已有 \(usedCount) 笔账单使用该标签，删除后历史账单不受影响。")
            } else {
                Text("删除后历史账单不受影响。")
            }
        }
    }
}

// MARK: - 4. Budgets & Recurring Rules

public struct BudgetAndRecurringView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @State private var showAddRule = false
    @State private var ruleName = ""
    @State private var ruleAmount = ""
    @State private var ruleType = TransactionType.EXPENSE
    @State private var ruleAccountId: Int64 = 0
    @State private var ruleCycle = "MONTHLY"
    @State private var ruleDay = 1

    public init(store: LedgerStore) {
        self.store = store
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    private func cycleLabel(_ cycleType: String) -> String {
        switch cycleType.uppercased() {
        case "DAILY": return "每天"
        case "WEEKLY": return "每周"
        case "MONTHLY": return "每月"
        case "YEARLY": return "每年"
        default: return cycleType
        }
    }

    public var body: some View {
        List {
            Section("预算规则（\(store.budgets.count)）") {
                if store.budgets.isEmpty {
                    Text("暂无预算，可在「统计」页快速添加月度/年度预算。")
                        .font(.caption)
                        .foregroundColor(.secondary)
                } else {
                    ForEach(store.budgets) { b in
                        HStack(spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(b.name)
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                Text("\(b.period == "YEARLY" ? "年度" : "月度") · \(MoneyAmount.format(b.limitAmountMicros, currencyCode: b.currencyCode))")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 8)
                            Button("删除", role: .destructive) {
                                store.deleteBudget(id: b.id)
                            }
                            .font(.caption)
                            .buttonStyle(.borderless)
                            .lineLimit(1)
                            .fixedSize(horizontal: true, vertical: false)
                        }
                    }
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("周期自动记账规则（\(store.recurringRules.count)）") {
                if store.recurringRules.isEmpty {
                    Text("可添加房租、工资、会员订阅等周期记账，App 打开时自动检查入账。")
                        .font(.caption)
                        .foregroundColor(.secondary)
                } else {
                    ForEach(store.recurringRules) { rule in
                        HStack(spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(rule.name)
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                Text("\(cycleLabel(rule.cycleType)) · 下次执行：\(YubraeTheme.formatDate(rule.nextRunEpochMillis, pattern: "yyyy-MM-dd"))")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 8)
                            Text(MoneyAmount.format(rule.amountMicros, currencyCode: rule.currencyCode))
                                .font(.subheadline.monospacedDigit())
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .layoutPriority(1)
                        }
                        .swipeActions {
                            Button("删除", role: .destructive) {
                                store.deleteRecurringRule(id: rule.id)
                            }
                        }
                    }
                }

                Button("立即检查并执行到期周期规则") {
                    let count = store.processDueRecurringRules()
                    store.toastMessage = count > 0 ? "已自动入账 \(count) 笔周期账单" : "当前暂无到期的周期规则"
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("预算与周期记账")
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button {
                    ruleName = ""
                    ruleAmount = ""
                    ruleAccountId = store.activeAccounts.first?.id ?? 0
                    showAddRule = true
                } label: {
                    Image(systemName: "plus")
                }
            }
        }
        .sheet(isPresented: $showAddRule) {
            NavigationStack {
                Form {
                    Section {
                        TextField("规则名称（如 房租 / iCloud+ 订阅）", text: $ruleName)
                        Picker("类型", selection: $ruleType) {
                            Text("支出").tag(TransactionType.EXPENSE)
                            Text("收入").tag(TransactionType.INCOME)
                        }
                        .pickerStyle(.segmented)
                        TextField("金额", text: $ruleAmount)
                            .keyboardType(.decimalPad)
                        Picker("结算账户", selection: $ruleAccountId) {
                            ForEach(store.activeAccounts) { acc in
                                Text(acc.name).tag(acc.id)
                            }
                        }
                        Picker("周期", selection: $ruleCycle) {
                            Text("每月").tag("MONTHLY")
                            Text("每周").tag("WEEKLY")
                            Text("每天").tag("DAILY")
                            Text("每年").tag("YEARLY")
                        }
                        Stepper("扣款日：每月第 \(ruleDay) 日", value: $ruleDay, in: 1...28)
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                }
                .scrollContentBackground(.hidden)
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("新建周期记账")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { showAddRule = false }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("保存") {
                            guard let micros = MoneyAmount.parseToMicros(ruleAmount), micros > 0, ruleAccountId > 0 else { return }
                            let accCur = store.account(byId: ruleAccountId)?.currencyCode ?? store.settings.baseCurrency
                            let dto = RecurringRuleDto(
                                name: ruleName.trimmingCharacters(in: .whitespacesAndNewlines),
                                type: ruleType,
                                amountMicros: micros,
                                currencyCode: accCur,
                                accountId: ruleAccountId,
                                merchant: ruleName.trimmingCharacters(in: .whitespacesAndNewlines),
                                cycleType: ruleCycle,
                                dayOfCycle: ruleDay,
                                nextRunEpochMillis: currentEpochMillis() + 86_400_000,
                                enabled: true
                            )
                            _ = store.saveRecurringRule(dto)
                            store.toastMessage = "已添加周期记账规则"
                            showAddRule = false
                        }
                        .disabled(ruleName.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || (MoneyAmount.parseToMicros(ruleAmount) ?? 0) <= 0)
                    }
                    ToolbarItemGroup(placement: .keyboard) {
                        Spacer()
                        Button("完成") {
                            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .yubraeSheetStyle(palette: palette)
        }
    }
}

// MARK: - 5. iOS Shortcuts Automation Guide & URL Scheme Tester

@MainActor
enum ShortcutsDeepLinkHelper {
    static func openShortcuts(createNew: Bool, onFallbackMessage: ((String) -> Void)? = nil) {
        let primaryUrl = URL(string: createNew ? "shortcuts://create-shortcut" : "shortcuts://")!
        let homeUrl = URL(string: "shortcuts://")!
        let appStoreUrl = URL(string: "https://apps.apple.com/app/id1462947752")!
        let app = UIApplication.shared
        if app.canOpenURL(primaryUrl) {
            app.open(primaryUrl)
        } else if createNew && app.canOpenURL(homeUrl) {
            app.open(homeUrl)
        } else if app.canOpenURL(appStoreUrl) {
            onFallbackMessage?("未检测到「快捷指令」App，正在前往 App Store")
            app.open(appStoreUrl)
        } else {
            onFallbackMessage?("当前环境无法打开「快捷指令」App，请从主屏幕进入")
        }
    }
}

public struct ShortcutsAutomationGuideView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.openURL) private var openURL
    @Environment(\.colorScheme) private var colorScheme

    @State private var testAmount = "28.50"
    @State private var testType = TransactionType.EXPENSE
    @State private var testMerchant = "瑞幸咖啡"
    @State private var testCategory = ""
    @State private var testAccount = "支付宝"
    @State private var testCurrency = "CNY"
    @State private var testRemark = "快捷指令测试入账"
    @State private var testTags = "刚需"

    public init(store: LedgerStore) {
        self.store = store
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    private var generatedTestURL: URL? {
        ExternalBillUrlParser.buildURL(
            scheme: "yubrae",
            action: "addbill",
            amount: testAmount,
            type: testType,
            currency: testCurrency,
            category: testCategory.trimmingCharacters(in: .whitespacesAndNewlines),
            account: testAccount,
            merchant: testMerchant,
            remark: testRemark,
            tags: testTags
        )
    }

    private var testCategoryField: some View {
        let categories = store.categories.filter { $0.type == testType }
        let selected = PresetCatalog.exactMatch(testCategory, in: categories)
        return HStack {
            Text("分类").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
            TextField("留空自动推断", text: $testCategory)
                .font(.subheadline)
                .padding(8)
                .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
            NavigationLink {
                CaptureCategoryPicker(type: testType, categories: categories, selectedID: selected?.id, palette: palette) { category in
                    testCategory = PresetCatalog.path(for: category, in: categories)
                }
            } label: {
                Text("选择分类").font(.subheadline.weight(.medium)).fixedSize()
            }
            .foregroundColor(palette.primary)
        }
        .onChange(of: testType) { _ in testCategory = "" }
    }

    public var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 14) {
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("直达 Apple「快捷指令」", systemImage: "bolt.horizontal.circle.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        if #available(iOS 17.0, *) {
                            ShortcutsLink()
                            Text("点击上方系统卡片可直接查看或启用「快捷记一笔」「一句话智能记账」「相册识图记账」。")
                                .font(.caption)
                                .foregroundColor(palette.textSecondary)
                        }
                        HStack(spacing: 10) {
                            Button {
                                ShortcutsDeepLinkHelper.openShortcuts(createNew: true) { msg in
                                    store.toastMessage = msg
                                }
                            } label: {
                                Label("新建快捷指令", systemImage: "plus.app.fill")
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.8)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                            }
                            .buttonStyle(.borderedProminent)

                            Button {
                                ShortcutsDeepLinkHelper.openShortcuts(createNew: false) { msg in
                                    store.toastMessage = msg
                                }
                            } label: {
                                Label("打开快捷指令", systemImage: "arrow.up.forward.app")
                                    .font(.subheadline.weight(.semibold))
                                    .lineLimit(1)
                                    .minimumScaleFactor(0.8)
                                    .frame(maxWidth: .infinity, maxHeight: .infinity)
                            }
                            .buttonStyle(.bordered)
                        }
                        .fixedSize(horizontal: false, vertical: true)
                    }
                }

                // 方案 1：Apple Pay / 钱包交易自动化（全自动后台静默）
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("方案一：Apple Pay / 钱包刷卡全自动记账（后台静默）", systemImage: "wave.3.right.circle.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        Text("刷 Apple Pay 银行卡或钱包交通卡（如上海交通卡、重庆畅通卡、羊城通等）时，无需打开余白即可后台静默入账：")
                            .font(.caption)
                            .foregroundColor(palette.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                        stepLine("1", "打开苹果「快捷指令 → 底部自动化 → 右上角 + → 交易」。")
                        stepLine("2", "勾选需要记账的银行卡或交通卡，设为「立即运行」（关闭运行前询问），点下一步新建空白自动化。")
                        stepLine("3", "添加「余白快捷记一笔」动作，将触发器变量「金额」填入金额槽、「商家」填入商户槽、「卡片或凭证」填入账户或银行卡槽；分类可留空自动推断，标签将按商户与币种自动补齐。")
                    }
                }

                // 方案 2：银行动账短信自动化（离线防误拆）
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("方案二：银行动账短信自动记账（后台静默）", systemImage: "message.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        Text("收到银行消费/入账短信时自动解析并写入余白，内置余额剥离、验证码/营销短信过滤与卡尾号匹配，离线即可工作：")
                            .font(.caption)
                            .foregroundColor(palette.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                        stepLine("1", "打开苹果「快捷指令 → 自动化 → + → 信息」。")
                        stepLine("2", "设置发件人为常用银行号（如 95588、95555、95533），或在「信息包含」填写「支出」「消费」「扣款」等关键词，并开启「立即运行」。")
                        stepLine("3", "添加「余白一句话智能记账」动作，在「记账文本」参数中点选「快捷指令输入」，即可在收到短信后后台静默完成卡尾号识别与落账。")
                    }
                }

                // 方案 3：相册选图 / 轻点背面 / 离开支付 App 截屏自动识图
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("方案三：截屏与相册识图记账（支持离线 Vision OCR）", systemImage: "hand.tap.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        Text("适用于微信、支付宝、淘宝、京东、拼多多、美团等 App 付款页。已内置 Apple 原生 Vision 离线 OCR 兜底（免 API Key 即可用）；配置视觉大模型（如 gpt-4o-mini / Qwen2.5-VL）后可进一步提升复杂小票精度：")
                            .font(.caption)
                            .foregroundColor(palette.textSecondary)
                            .fixedSize(horizontal: false, vertical: true)
                        stepLine("1", "直接从相册选图（推荐手势 / 桌面入口）：在快捷指令中添加「余白从相册识图记账」（或使用顶部预置卡片），运行后直接拉起系统照片库选图，选完自动识图。")
                        stepLine("2", "全自动后台截屏 / 选图流转（轻点背面 / 退出支付 App）：先添加系统动作「拍摄截屏」「选择照片」或「获取最新截屏」，再紧跟「余白小票与截图识图记账」（自动连接上一步图片，无需手动填文件槽）。")
                        stepLine("3", "触发绑定与避坑提醒：在 iPhone「设置 → 辅助功能 → 触控 → 轻点背面」绑定为该快捷指令，或在快捷指令「自动化」中配置「当关闭微信 / 支付宝时运行」。注意：由于 iOS 系统机制限制，直接点击单步里的文件参数槽会跳到「文件」App，因此请通过上一步「选择照片」传入或直接使用「余白从相册识图记账」。")
                    }
                }

                // 方案 4：Siri / 快捷指令原生动作
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 10) {
                        Label("方案四：Siri 语音与原生 AppIntents 动作", systemImage: "waveform.circle.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        Text("以下 4 个原生动作已自动注册到系统「快捷指令」与 Siri（前 3 项支持后台静默运行，不打断当前界面）：")
                            .font(.caption)
                            .foregroundColor(palette.textSecondary)
                        intentBadgeRow(title: "余白快捷记一笔（后台静默）", desc: "直接传入金额、支出/收入、商户、备注、账户/Apple Pay 卡片、分类、标签与多币种。")
                        intentBadgeRow(title: "余白一句话智能记账（后台静默）", desc: "传入语音听写、银行短信或剪贴板文本，离线/AI 自动拆单入账。")
                        intentBadgeRow(title: "余白小票与截图识图记账（后台静默）", desc: "自动承接上一步「拍摄截屏」「选择照片」或「获取最新截屏」输出的图片，视觉模型 + 本机 Apple Vision OCR 自动识图记账。")
                        intentBadgeRow(title: "余白从相册识图记账（打开 App）", desc: "打开余白并直接拉起系统相册，选取账单截图或小票照片后自动识图入账。")
                    }
                }

                // 方案 5：yubrae://addbill URL Scheme 协议测试台
                YubraeCard(palette: palette) {
                    VStack(alignment: .leading, spacing: 12) {
                        Label("方案五：URL Scheme 协议与实时测试", systemImage: "link.circle.fill")
                            .font(.subheadline.weight(.bold))
                            .foregroundColor(palette.primary)
                        Text("支持 `yubrae://addbill`（支持 money/type/currency/category/account/toAccount/merchant/remark/shopItem/tags）与旧版 `kairoledger://addbill`。注意：iOS 通过「打开 URL」调用会切至前台入账（开启隐私锁时需解锁后落账）；如需后台静默入账，请使用上方原生 AppIntents 动作。")
                            .font(.caption)
                            .foregroundColor(palette.textSecondary)

                        Group {
                            HStack {
                                Text("金额").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
                                TextField("28.50", text: $testAmount)
                                    .keyboardType(.decimalPad)
                                    .font(.subheadline)
                                    .padding(8)
                                    .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
                                Picker("类型", selection: $testType) {
                                    Text("支出").tag(TransactionType.EXPENSE)
                                    Text("收入").tag(TransactionType.INCOME)
                                }
                                .pickerStyle(.segmented)
                                .frame(width: 112)
                            }
                            HStack {
                                Text("商户").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
                                TextField("商户名", text: $testMerchant)
                                    .font(.subheadline)
                                    .padding(8)
                                    .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
                            }
                            testCategoryField
                            HStack {
                                Text("账户").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
                                TextField("账户名或尾号", text: $testAccount)
                                    .font(.subheadline)
                                    .padding(8)
                                    .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
                            }
                            HStack {
                                Text("备注").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
                                TextField("备注", text: $testRemark)
                                    .font(.subheadline)
                                    .padding(8)
                                    .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
                            }
                            HStack {
                                Text("标签").font(.caption).foregroundColor(palette.textSecondary).frame(width: 48, alignment: .leading)
                                TextField("标签（逗号分隔）", text: $testTags)
                                    .font(.subheadline)
                                    .padding(8)
                                    .yubraeGlassInputStyle(palette: palette, cornerRadius: 8)
                            }
                        }

                        if let url = generatedTestURL {
                            Text(url.absoluteString)
                                .font(.caption2.monospaced())
                                .foregroundColor(palette.textSecondary)
                                .padding(10)
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .yubraeGlassInputStyle(palette: palette, cornerRadius: 10)

                            HStack(spacing: 10) {
                                Button {
                                    UIPasteboard.general.string = url.absoluteString
                                    store.toastMessage = "已复制 yubrae:// 测试链接"
                                } label: {
                                    Label("复制链接", systemImage: "doc.on.doc")
                                        .font(.caption.weight(.semibold))
                                        .foregroundColor(palette.primary)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.8)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 10)
                                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                                        .background(
                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                .fill(palette.accentSoftFill.opacity(palette.isLiquidGlass ? 0.65 : 1.0))
                                        )
                                        .overlay(
                                            RoundedRectangle(cornerRadius: 10, style: .continuous)
                                                .strokeBorder(
                                                    palette.isLiquidGlass ? palette.glassRimGradient : LinearGradient(colors: [.clear], startPoint: .top, endPoint: .bottom),
                                                    lineWidth: palette.isLiquidGlass ? 0.85 : 0
                                                )
                                        )
                                }

                                Button {
                                    openURL(url)
                                } label: {
                                    Label("实测 URL 入账", systemImage: "paperplane.fill")
                                        .font(.caption.weight(.semibold))
                                        .foregroundColor(palette.onPrimary)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.8)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 10)
                                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                                        .background(RoundedRectangle(cornerRadius: 10, style: .continuous).fill(palette.primary))
                                }
                            }
                            .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }
            }
            .padding(16)
            .yubraeFloatingTabScrollBottomPadding(palette: palette, base: 16)
        }
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("快捷指令与自动记账")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItemGroup(placement: .keyboard) {
                Spacer()
                Button("完成") {
                    UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                }
            }
        }
    }

    private func stepLine(_ num: String, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Text(num)
                .font(.caption2.weight(.bold))
                .foregroundColor(palette.onPrimary)
                .frame(width: 18, height: 18)
                .background(Circle().fill(palette.primary))
            Text(text)
                .font(.caption)
                .foregroundColor(palette.textPrimary)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private func intentBadgeRow(title: String, desc: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text("• \(title)")
                .font(.caption.weight(.semibold))
                .foregroundColor(palette.textPrimary)
            Text(desc)
                .font(.caption2)
                .foregroundColor(palette.textSecondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.leading, 10)
        }
    }
}

// MARK: - 6. LLM Settings & Connection Test

public struct LlmSettingsView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    @State private var enabled: Bool
    @State private var baseUrl: String
    @State private var apiKey: String
    @State private var model: String
    @State private var isTesting = false
    @State private var testResultMessage: String?
    @State private var testSucceeded = false

    public init(store: LedgerStore) {
        self.store = store
        _enabled = State(initialValue: store.settings.llmEnabled)
        _baseUrl = State(initialValue: store.settings.llmBaseUrl)
        _apiKey = State(initialValue: store.settings.llmApiKey)
        _model = State(initialValue: store.settings.llmModel)
    }

    public var body: some View {
        Form {
            Section(footer: Text("兼容 OpenAI /chat/completions 协议，API Key 仅保存在本机 Keychain 中，不随备份明文同步。未启用 AI 时，一句话智能记账与小票识图分别自动使用本地离线解析与本机 Apple Vision OCR。")) {
                Toggle("启用 AI 大模型与视觉小票识图", isOn: $enabled)
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        presetChip("OpenAI (视觉)", url: "https://api.openai.com/v1", model: "gpt-4o-mini")
                        presetChip("DeepSeek (仅文本)", url: "https://api.deepseek.com/v1", model: "deepseek-chat")
                        presetChip("硅基流动 VL (视觉)", url: "https://api.siliconflow.cn/v1", model: "Qwen/Qwen2.5-VL-72B-Instruct")
                        presetChip("Ollama 本地 (仅文本)", url: "http://127.0.0.1:11434/v1", model: "qwen2.5:7b")
                    }
                    .padding(.vertical, 4)
                }
            } header: {
                Text("快捷服务商模板")
            } footer: {
                Text("DeepSeek、Ollama 默认模型（qwen2.5:7b）仅支持文本拆单；小票与截图识图请选用视觉模型（如 gpt-4o-mini / Qwen2.5-VL）。未配置视觉模型或请求失败时，识图功能将自动降级为本机 Apple Vision 离线 OCR。")
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("接口参数") {
                TextField("Base URL（如 https://api.openai.com/v1）", text: $baseUrl)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .keyboardType(.URL)
                SecureField("API Key（本地 Ollama 可留空）", text: $apiKey)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                TextField("模型名称（如 gpt-4o-mini）", text: $model)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section {
                Button("保存设置") {
                    saveConfig()
                    store.toastMessage = "AI 大模型配置已保存"
                }
                .fontWeight(.semibold)

                Button {
                    Task { await runConnectionTest() }
                } label: {
                    HStack {
                        if isTesting {
                            ProgressView()
                        } else {
                            Image(systemName: "network")
                        }
                        Text(isTesting ? "正在测试连通性..." : "测试大模型连通性")
                    }
                }
                .disabled(isTesting)

                if let msg = testResultMessage {
                    Text(msg)
                        .font(.caption)
                        .foregroundColor(testSucceeded ? .green : .red)
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("AI 大模型设置")
        .navigationBarTitleDisplayMode(.inline)
    }

    @ViewBuilder
    private func presetChip(_ title: String, url: String, model: String) -> some View {
        if palette.isLiquidGlass {
            let isSelected = self.baseUrl == url && self.model == model
            Button {
                self.baseUrl = url
                self.model = model
            } label: {
                Text(title)
                    .font(.caption.weight(.semibold))
                    .foregroundColor(isSelected ? palette.onPrimary : palette.textPrimary)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 6)
                    .yubraeGlassPill(palette: palette, selected: isSelected)
            }
            .buttonStyle(.plain)
        } else {
            Button(title) {
                self.baseUrl = url
                self.model = model
            }
            .font(.caption.weight(.semibold))
            .buttonStyle(.bordered)
        }
    }

    private func saveConfig() {
        store.updateSettings { s in
            s.llmEnabled = enabled
            s.llmBaseUrl = baseUrl.trimmingCharacters(in: .whitespacesAndNewlines)
            s.llmApiKey = apiKey.trimmingCharacters(in: .whitespacesAndNewlines)
            s.llmModel = model.trimmingCharacters(in: .whitespacesAndNewlines)
        }
    }

    @MainActor
    private func runConnectionTest() async {
        saveConfig()
        isTesting = true
        testResultMessage = nil
        defer { isTesting = false }
        do {
            let reply = try await YubraeRuntime.llmService.testConnection(settings: store.settings)
            testSucceeded = true
            testResultMessage = reply
        } catch {
            testSucceeded = false
            testResultMessage = "连接失败：\(error.localizedDescription)"
        }
    }
}

// MARK: - 7. Exchange Rate Center

public struct ExchangeRateCenterView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @State private var isRefreshing = false
    @State private var editingCurrency: CurrencyInfo?
    @State private var customRateInput = ""

    public init(store: LedgerStore) {
        self.store = store
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    private var baseCurrency: String {
        store.settings.baseCurrency
    }

    public var body: some View {
        List {
            Section("主基准币种") {
                Picker("本位币", selection: Binding(
                    get: { store.settings.baseCurrency },
                    set: { newCode in
                        store.updateSettings { $0.baseCurrency = newCode }
                    }
                )) {
                    ForEach(CurrencyCatalog.all) { info in
                        Text("\(info.flag) \(info.code) · \(info.nameZh)").tag(info.code)
                    }
                }

                Button {
                    Task { await refreshOnlineRates() }
                } label: {
                    HStack {
                        if isRefreshing {
                            ProgressView()
                        } else {
                            Image(systemName: "arrow.triangle.2.circlepath")
                        }
                        Text(isRefreshing ? "正在从 Frankfurter / OpenER 拉取汇率..." : "联网刷新实时汇率")
                    }
                }
                .disabled(isRefreshing)

                if store.settings.lastRateSyncMillis > 0 {
                    Text("上次同步：\(YubraeTheme.formatDate(store.settings.lastRateSyncMillis, pattern: "yyyy-MM-dd HH:mm"))")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("常用置顶币种（记账页优先展示）") {
                YubraeFlowLayout(spacing: 8, lineSpacing: 8) {
                    ForEach(CurrencyCatalog.all) { info in
                        let pinned = store.settings.pinnedCurrencies.contains(info.code)
                        Button {
                            togglePinned(info.code)
                        } label: {
                            if palette.isLiquidGlass {
                                Text("\(info.flag) \(info.code)")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(pinned ? palette.onPrimary : palette.textPrimary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .yubraeGlassPill(palette: palette, selected: pinned)
                            } else {
                                Text("\(info.flag) \(info.code)")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(pinned ? .white : .primary)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(Capsule().fill(pinned ? Color.accentColor : Color.secondary.opacity(0.14)))
                            }
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 4)
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("折合 \(baseCurrency) 参考汇率（点击可自定义汇率）") {
                ForEach(CurrencyCatalog.all.filter { $0.code != baseCurrency }) { info in
                    let quote = store.getRate(from: info.code, to: baseCurrency)
                    Button {
                        customRateInput = MoneyAmount.formatRate(quote.rateMicros, decimals: 4)
                        editingCurrency = info
                    } label: {
                        HStack(spacing: 10) {
                            Text(info.flag)
                                .font(.title3)
                                .fixedSize(horizontal: true, vertical: false)
                            VStack(alignment: .leading, spacing: 2) {
                                Text("1 \(info.code) · \(info.nameZh)")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(.primary)
                                    .lineLimit(1)
                                Text("来源：\(quote.source) · \(quote.date)")
                                    .font(.caption2)
                                    .foregroundColor(.secondary)
                                    .lineLimit(1)
                            }
                            Spacer(minLength: 8)
                            Text("\(MoneyAmount.formatRate(quote.rateMicros, decimals: 4)) \(baseCurrency)")
                                .font(.subheadline.weight(.bold).monospacedDigit())
                                .foregroundColor(.accentColor)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .layoutPriority(1)
                        }
                    }
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("汇率中心")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(item: $editingCurrency) { info in
            NavigationStack {
                Form {
                    Section("自定义汇率：1 \(info.code) 折合 \(baseCurrency)") {
                        TextField("如 7.2450", text: $customRateInput)
                            .keyboardType(.decimalPad)
                    }
                    .yubraeGlassListRowBackground(palette: palette)
                }
                .scrollContentBackground(.hidden)
                .yubraeScreenBackground(palette: palette)
                .navigationTitle("自定义 \(info.code) 汇率")
                .navigationBarTitleDisplayMode(.inline)
                .toolbar {
                    ToolbarItem(placement: .cancellationAction) {
                        Button("取消") { editingCurrency = nil }
                    }
                    ToolbarItem(placement: .confirmationAction) {
                        Button("保存") {
                            if let rateMicros = MoneyAmount.parseRateToMicros(customRateInput), rateMicros > 0 {
                                store.saveCustomRate(from: info.code, to: baseCurrency, rateMicros: rateMicros)
                                store.toastMessage = "已更新 \(info.code) → \(baseCurrency) 自定义汇率"
                                editingCurrency = nil
                            } else {
                                store.lastErrorMessage = "请输入大于 0 的有效汇率"
                            }
                        }
                        .fontWeight(.semibold)
                    }
                    ToolbarItemGroup(placement: .keyboard) {
                        Spacer()
                        Button("完成") {
                            UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
                        }
                    }
                }
            }
            .presentationDetents([.medium, .large])
            .yubraeSheetStyle(palette: palette)
        }
    }

    private func togglePinned(_ code: String) {
        store.updateSettings { s in
            if s.pinnedCurrencies.contains(code) {
                if s.pinnedCurrencies.count > 1 {
                    s.pinnedCurrencies.removeAll { $0 == code }
                }
            } else {
                s.pinnedCurrencies.append(code)
            }
        }
    }

    @MainActor
    private func refreshOnlineRates() async {
        isRefreshing = true
        defer { isRefreshing = false }
        do {
            let count = try await YubraeRuntime.exchangeRateService.refreshRates(in: store, baseCurrency: baseCurrency)
            store.toastMessage = "汇率已更新（共刷新 \(count) 组货币对）"
        } catch {
            store.lastErrorMessage = error.localizedDescription
        }
    }
}

// MARK: - 8. Encrypted .klbk Backup & WebDAV Cloud Sync

public struct BackupAndSyncView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    @State private var passphrase: String
    @State private var webDavUrl: String
    @State private var webDavUsername: String
    @State private var webDavPassword: String
    @State private var webDavRemoteDir: String

    // File Export / Import
    @State private var exportDocument = KlbkBackupDocument()
    @State private var exportFileName = "yubrae_backup.klbk"
    @State private var showFileExporter = false
    @State private var showFileImporter = false

    // WebDAV Operations
    @State private var isWorking = false
    @State private var statusMessage: String?
    @State private var remoteFiles: [RemoteBackupFile] = []
    @State private var restoringRemoteFile: RemoteBackupFile?
    @State private var showRestoreConfirmAlert = false

    public init(store: LedgerStore) {
        self.store = store
        _passphrase = State(initialValue: store.settings.backupPassphrase)
        _webDavUrl = State(initialValue: store.settings.webDavUrl)
        _webDavUsername = State(initialValue: store.settings.webDavUsername)
        _webDavPassword = State(initialValue: store.settings.webDavPassword)
        _webDavRemoteDir = State(initialValue: store.settings.webDavRemoteDir)
    }

    public var body: some View {
        Form {
            Section(header: Text("AES-256-GCM 端到端加密口令"), footer: Text("使用与 Android 端完全字节互通的 KLBK1 (PBKDF2 120,000 轮 + AES-256-GCM) 加密格式，两端的 .klbk 文件可直接互相导入与 WebDAV 同步。")) {
                SecureField("设置或输入备份加密口令", text: $passphrase)
                Button("保存口令到本机 Keychain") {
                    persistInputs()
                    store.toastMessage = "加密口令已安全保存"
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("本地离线 .klbk 导入 / 导出") {
                Button {
                    triggerLocalExport()
                } label: {
                    Label("导出加密备份文件 (.klbk)", systemImage: "square.and.arrow.up")
                }

                Button {
                    persistInputs()
                    if passphrase.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty {
                        store.lastErrorMessage = "请先填写上方解密口令再选择 .klbk 文件"
                    } else {
                        showFileImporter = true
                    }
                } label: {
                    Label("从「文件」导入 .klbk 恢复（支持 Android 备份）", systemImage: "square.and.arrow.down")
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("WebDAV 云同步（坚果云 / Nextcloud / 群晖 / Alist）") {
                TextField("服务器地址（如 https://dav.jianguoyun.com/dav）", text: $webDavUrl)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .keyboardType(.URL)
                TextField("用户名 / 邮箱", text: $webDavUsername)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                SecureField("应用专用密码", text: $webDavPassword)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                TextField("远程目录（默认 /Yubrae）", text: $webDavRemoteDir)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)

                HStack {
                    Button("保存配置") {
                        persistInputs()
                        store.toastMessage = "WebDAV 配置已保存"
                    }
                    .buttonStyle(.borderless)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    Spacer()
                    Button("测试连接") {
                        Task { await testWebDav() }
                    }
                    .buttonStyle(.borderless)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
                    .disabled(isWorking)
                }

                Button {
                    Task { await uploadToWebDav() }
                } label: {
                    Label("立即加密上传备份至 WebDAV", systemImage: "icloud.and.arrow.up")
                }
                .disabled(isWorking)

                Button {
                    Task { await loadRemoteBackups() }
                } label: {
                    Label("拉取云端 .klbk 备份列表", systemImage: "icloud.and.arrow.down")
                }
                .disabled(isWorking)

                if isWorking {
                    HStack(spacing: 8) {
                        ProgressView()
                        Text("正在与 WebDAV 通信...")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                }

                if let statusMessage {
                    Text(statusMessage)
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            if !remoteFiles.isEmpty {
                Section("云端备份文件（点击还原）") {
                    ForEach(remoteFiles) { file in
                        Button {
                            restoringRemoteFile = file
                            showRestoreConfirmAlert = true
                        } label: {
                            HStack(spacing: 10) {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(file.name)
                                        .font(.caption.monospaced())
                                        .foregroundColor(.primary)
                                        .lineLimit(1)
                                        .truncationMode(.middle)
                                    Text("\(YubraeTheme.formatFileSize(file.sizeBytes)) · \(file.modifiedAtMillis > 0 ? YubraeTheme.formatDate(file.modifiedAtMillis, pattern: "yyyy-MM-dd HH:mm") : "未知时间")")
                                        .font(.caption2)
                                        .foregroundColor(.secondary)
                                        .lineLimit(1)
                                }
                                Spacer(minLength: 8)
                                Text("还原")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(.accentColor)
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                                    .layoutPriority(1)
                            }
                        }
                    }
                }
                .yubraeGlassListRowBackground(palette: palette)
            }

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("备份与 WebDAV 同步")
        .navigationBarTitleDisplayMode(.inline)
        .fileExporter(
            isPresented: $showFileExporter,
            document: exportDocument,
            contentType: .yubraeKlbk,
            defaultFilename: exportFileName
        ) { result in
            switch result {
            case .success:
                store.toastMessage = "已成功导出加密备份 \(exportFileName)"
            case .failure(let err):
                store.lastErrorMessage = "导出取消或失败：\(err.localizedDescription)"
            }
        }
        .fileImporter(
            isPresented: $showFileImporter,
            allowedContentTypes: [.yubraeKlbk, .data],
            allowsMultipleSelection: false
        ) { result in
            handleFileImport(result)
        }
        .yubraeConfirmDialog(
            isPresented: $showRestoreConfirmAlert,
            palette: palette,
            icon: "icloud.and.arrow.down.fill",
            title: "确认从云端备份恢复？",
            message: "将解密「\(restoringRemoteFile?.name ?? "")」并覆盖本机当前全部账本数据，请确认加密口令一致。",
            confirmTitle: "覆盖恢复",
            cancelTitle: "取消",
            isDestructive: true,
            onCancel: {
                restoringRemoteFile = nil
            },
            onConfirm: {
                if let file = restoringRemoteFile {
                    Task { await restoreRemote(file) }
                }
            }
        )
    }

    private func persistInputs() {
        store.updateSettings { s in
            s.backupPassphrase = passphrase
            s.webDavUrl = webDavUrl.trimmingCharacters(in: .whitespacesAndNewlines)
            s.webDavUsername = webDavUsername.trimmingCharacters(in: .whitespacesAndNewlines)
            s.webDavPassword = webDavPassword
            let dir = webDavRemoteDir.trimmingCharacters(in: .whitespacesAndNewlines)
            s.webDavRemoteDir = dir.isEmpty ? "/Yubrae" : dir
        }
    }

    private func triggerLocalExport() {
        persistInputs()
        do {
            let encrypted = try store.exportEncryptedBackup(passphrase: passphrase)
            exportDocument = KlbkBackupDocument(data: encrypted)
            exportFileName = WebDavClient.makeBackupFileName()
            showFileExporter = true
        } catch {
            store.lastErrorMessage = error.localizedDescription
        }
    }

    private func handleFileImport(_ result: Result<[URL], Error>) {
        switch result {
        case .success(let urls):
            guard let url = urls.first else { return }
            let accessed = url.startAccessingSecurityScopedResource()
            defer {
                if accessed { url.stopAccessingSecurityScopedResource() }
            }
            do {
                let data = try Data(contentsOf: url)
                let summary = try store.importEncryptedBackup(data, passphrase: passphrase)
                store.toastMessage = summary.descriptionZh
                statusMessage = summary.descriptionZh
            } catch {
                store.lastErrorMessage = error.localizedDescription
            }
        case .failure(let err):
            store.lastErrorMessage = "选择文件失败：\(err.localizedDescription)"
        }
    }

    @MainActor
    private func testWebDav() async {
        persistInputs()
        isWorking = true
        defer { isWorking = false }
        do {
            let msg = try await YubraeRuntime.webDavClient.testConnection(config: WebDavConfig(settings: store.settings))
            statusMessage = msg
            store.toastMessage = msg
        } catch {
            statusMessage = error.localizedDescription
            store.lastErrorMessage = error.localizedDescription
        }
    }

    @MainActor
    private func uploadToWebDav() async {
        persistInputs()
        isWorking = true
        defer { isWorking = false }
        do {
            let uploaded = try await store.uploadWebDavBackup(client: YubraeRuntime.webDavClient)
            statusMessage = "上传成功：\(uploaded.name)（\(YubraeTheme.formatFileSize(uploaded.sizeBytes))）"
            store.toastMessage = "WebDAV 加密备份上传成功"
            await loadRemoteBackups()
        } catch {
            statusMessage = error.localizedDescription
            store.lastErrorMessage = error.localizedDescription
        }
    }

    @MainActor
    private func loadRemoteBackups() async {
        persistInputs()
        isWorking = true
        defer { isWorking = false }
        do {
            remoteFiles = try await YubraeRuntime.webDavClient.listRemoteBackups(config: WebDavConfig(settings: store.settings))
            statusMessage = remoteFiles.isEmpty ? "远程目录暂无 .klbk 备份文件" : "已发现 \(remoteFiles.count) 个云端备份"
        } catch {
            statusMessage = error.localizedDescription
            store.lastErrorMessage = error.localizedDescription
        }
    }

    @MainActor
    private func restoreRemote(_ file: RemoteBackupFile) async {
        persistInputs()
        isWorking = true
        defer {
            isWorking = false
            restoringRemoteFile = nil
        }
        do {
            let summary = try await store.restoreWebDavBackup(remotePath: file.path, client: YubraeRuntime.webDavClient)
            statusMessage = summary.descriptionZh
            store.toastMessage = summary.descriptionZh
        } catch {
            statusMessage = error.localizedDescription
            store.lastErrorMessage = error.localizedDescription
        }
    }
}

// MARK: - 9. Appearance & Privacy Security

public struct AppearanceAndPrivacyView: View {
    @ObservedObject public var store: LedgerStore
    @Environment(\.colorScheme) private var colorScheme
    @Environment(\.scenePhase) private var scenePhase
    @Environment(\.yubraeLiveGlassTransparencyPreview) private var liveTransparencyPreview

    @State private var transparencySliderValue: Double
    @State private var isEditingTransparency = false
    @State private var localTransparencyPreview: Int?

    public init(store: LedgerStore) {
        self.store = store
        _transparencySliderValue = State(
            initialValue: Double(AppSettings.clampLiquidGlassTransparency(store.settings.liquidGlassTransparency))
        )
    }

    private var displayedTransparency: Int {
        if let localTransparencyPreview {
            return AppSettings.clampLiquidGlassTransparency(localTransparencyPreview)
        }
        if let shared = liveTransparencyPreview?.wrappedValue {
            return AppSettings.clampLiquidGlassTransparency(shared)
        }
        return AppSettings.clampLiquidGlassTransparency(store.settings.liquidGlassTransparency)
    }

    private var palette: YubraePalette {
        var effective = store.settings
        effective.liquidGlassTransparency = displayedTransparency
        return YubraeTheme.palette(for: effective, colorScheme: colorScheme)
    }

    private func liquidGlassTransparencyHint(for percent: Int) -> String {
        switch percent {
        case ..<35: return "浓雾磨砂"
        case 35...65: return "标准通透"
        default: return "晶莹剔透"
        }
    }

    private func commitTransparencyIfNeeded(_ value: Int) {
        let clamped = AppSettings.clampLiquidGlassTransparency(value)
        isEditingTransparency = false
        localTransparencyPreview = nil
        liveTransparencyPreview?.wrappedValue = nil
        transparencySliderValue = Double(clamped)
        if store.settings.liquidGlassTransparency != clamped {
            store.updateSettings { $0.liquidGlassTransparency = clamped }
        }
    }

    public var body: some View {
        Form {
            Section("明暗显示模式") {
                if palette.isLiquidGlass {
                    YubraeLiquidSegmentedControl(
                        items: ThemeMode.allCases,
                        selection: Binding(
                            get: { store.settings.themeMode },
                            set: { mode in store.updateSettings { $0.themeMode = mode } }
                        ),
                        palette: palette
                    ) { mode in
                        mode.labelZh
                    }
                    .padding(.vertical, 2)
                } else {
                    Picker("外观模式", selection: Binding(
                        get: { store.settings.themeMode },
                        set: { mode in store.updateSettings { $0.themeMode = mode } }
                    )) {
                        ForEach(ThemeMode.allCases) { mode in
                            Text(mode.labelZh).tag(mode)
                        }
                    }
                    .pickerStyle(.segmented)
                }

                Toggle("深色模式使用 OLED 纯黑背景", isOn: Binding(
                    get: { store.settings.oledPureBlack },
                    set: { val in store.updateSettings { $0.oledPureBlack = val } }
                ))

                Toggle("绿支红收（国际金融配色）", isOn: Binding(
                    get: { store.settings.greenExpenseMode },
                    set: { val in store.updateSettings { $0.greenExpenseMode = val } }
                ))
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("余白 \(ThemeStyle.allCases.count) 套主题皮肤") {
                let columns = [GridItem(.flexible(), spacing: 8), GridItem(.flexible(), spacing: 8)]
                LazyVGrid(columns: columns, spacing: 8) {
                    ForEach(ThemeStyle.allCases) { style in
                        let selected = ThemeStyle.from(store.settings.themeStyle) == style
                        Button {
                            if style != .liquidGlass {
                                isEditingTransparency = false
                                localTransparencyPreview = nil
                                liveTransparencyPreview?.wrappedValue = nil
                            }
                            store.updateSettings { $0.themeStyle = style.rawValue }
                        } label: {
                            HStack(spacing: 8) {
                                themeStyleSwatch(style: style, selected: selected)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(style.displayName)
                                        .font(.caption.weight(.bold))
                                        .foregroundColor(palette.textPrimary)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.85)
                                    Text(style.tagline)
                                        .font(.system(size: 10))
                                        .foregroundColor(palette.textSecondary)
                                        .lineLimit(1)
                                        .minimumScaleFactor(0.85)
                                }
                                Spacer(minLength: 0)
                            }
                            .padding(.horizontal, 8)
                            .padding(.vertical, 10)
                            .background(themeStyleCardBackground(style: style))
                            .overlay(themeStyleCardBorder(style: style, selected: selected))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.vertical, 6)
            }
            .yubraeGlassListRowBackground(palette: palette)

            if palette.isLiquidGlass {
                Section("液态玻璃透明度") {
                    VStack(alignment: .leading, spacing: 12) {
                        HStack(alignment: .center, spacing: 8) {
                            VStack(alignment: .leading, spacing: 2) {
                                Text("液态玻璃透明度")
                                    .font(.subheadline.weight(.semibold))
                                    .foregroundColor(palette.textPrimary)
                                Text(liquidGlassTransparencyHint(for: displayedTransparency))
                                    .font(.caption)
                                    .foregroundColor(palette.textSecondary)
                            }
                            Spacer(minLength: 8)
                            Text("\(displayedTransparency)%")
                                .font(.subheadline.monospacedDigit().weight(.bold))
                                .foregroundColor(palette.primary)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 4)
                                .yubraeGlassWithin(palette: palette, cornerRadius: 999, active: true)
                        }

                        Slider(
                            value: Binding(
                                get: { transparencySliderValue },
                                set: { newValue in
                                    let rounded = AppSettings.clampLiquidGlassTransparency(Int(newValue.rounded()))
                                    transparencySliderValue = Double(rounded)
                                    if isEditingTransparency {
                                        localTransparencyPreview = rounded
                                        liveTransparencyPreview?.wrappedValue = rounded
                                    } else if rounded != store.settings.liquidGlassTransparency {
                                        commitTransparencyIfNeeded(rounded)
                                    }
                                }
                            ),
                            in: 0...100,
                            step: 1,
                            label: {
                                Text("液态玻璃透明度")
                            },
                            onEditingChanged: { editing in
                                isEditingTransparency = editing
                                if editing {
                                    let current = AppSettings.clampLiquidGlassTransparency(Int(transparencySliderValue.rounded()))
                                    localTransparencyPreview = current
                                    liveTransparencyPreview?.wrappedValue = current
                                } else {
                                    let finalValue = AppSettings.clampLiquidGlassTransparency(Int(transparencySliderValue.rounded()))
                                    commitTransparencyIfNeeded(finalValue)
                                }
                            }
                        )
                        .tint(palette.primary)
                        .accessibilityLabel("液态玻璃透明度")
                        .accessibilityValue("\(displayedTransparency)% · \(liquidGlassTransparencyHint(for: displayedTransparency))")

                        HStack {
                            Text("0% 浓雾磨砂")
                                .font(.caption2)
                                .foregroundColor(palette.textTertiary)
                            Spacer()
                            Text("50% 标准")
                                .font(.caption2)
                                .foregroundColor(palette.textTertiary)
                            Spacer()
                            Text("100% 晶莹剔透")
                                .font(.caption2)
                                .foregroundColor(palette.textTertiary)
                        }

                        HStack {
                            Spacer()
                            Button {
                                commitTransparencyIfNeeded(AppSettings.defaultLiquidGlassTransparency)
                            } label: {
                                Label("恢复默认 (50%)", systemImage: "arrow.counterclockwise")
                                    .font(.caption.weight(.semibold))
                                    .foregroundColor(
                                        displayedTransparency == AppSettings.defaultLiquidGlassTransparency
                                            ? palette.textTertiary
                                            : palette.primary
                                    )
                                    .padding(.horizontal, 12)
                                    .padding(.vertical, 6)
                                    .yubraeGlassWithin(
                                        palette: palette,
                                        cornerRadius: 999,
                                        active: displayedTransparency != AppSettings.defaultLiquidGlassTransparency
                                    )
                            }
                            .buttonStyle(.plain)
                            .disabled(displayedTransparency == AppSettings.defaultLiquidGlassTransparency)
                        }
                    }
                    .padding(.vertical, 4)
                }
                .yubraeGlassListRowBackground(palette: palette)
            }

            Section(header: Text("隐私与安全"), footer: Text("开启面容 ID 应用锁后，冷启动或从后台切回余白时需先验证生物识别或锁屏密码。")) {
                Toggle("面容 ID / 触控 ID 应用锁", isOn: Binding(
                    get: { store.settings.biometricLockEnabled },
                    set: { enabled in
                        if enabled {
                            verifyAndEnableBiometric()
                        } else {
                            store.updateSettings { $0.biometricLockEnabled = false }
                        }
                    }
                ))

                Toggle("全局金额隐私遮罩（••••）", isOn: Binding(
                    get: { store.settings.privacyMaskEnabled },
                    set: { val in store.updateSettings { $0.privacyMaskEnabled = val } }
                ))
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("外观与隐私")
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: store.settings.liquidGlassTransparency) { newValue in
            if !isEditingTransparency {
                let clamped = AppSettings.clampLiquidGlassTransparency(newValue)
                transparencySliderValue = Double(clamped)
                localTransparencyPreview = nil
                liveTransparencyPreview?.wrappedValue = nil
            }
        }
        .onChange(of: scenePhase) { newPhase in
            if newPhase != .active && isEditingTransparency {
                let finalValue = AppSettings.clampLiquidGlassTransparency(Int(transparencySliderValue.rounded()))
                commitTransparencyIfNeeded(finalValue)
            }
        }
        .onDisappear {
            if isEditingTransparency {
                let finalValue = AppSettings.clampLiquidGlassTransparency(Int(transparencySliderValue.rounded()))
                commitTransparencyIfNeeded(finalValue)
            } else {
                localTransparencyPreview = nil
                liveTransparencyPreview?.wrappedValue = nil
            }
        }
    }

    @ViewBuilder
    private func themeStyleSwatch(style: ThemeStyle, selected: Bool) -> some View {
        if style == .liquidGlass {
            ZStack {
                Circle()
                    .fill(
                        LinearGradient(
                            colors: [
                                Color(argbHex: 0xFF7AD3FF),
                                Color(argbHex: 0xFF0A7AFF),
                                Color(argbHex: 0xFF0052CC)
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                Circle()
                    .fill(
                        LinearGradient(
                            colors: [Color.white.opacity(0.62), Color.clear],
                            startPoint: .topLeading,
                            endPoint: .center
                        )
                    )
                Circle()
                    .strokeBorder(Color.white.opacity(0.85), lineWidth: 0.9)
            }
            .frame(width: 22, height: 22)
            .overlay(
                Image(systemName: "checkmark")
                    .font(.system(size: 10, weight: .bold))
                    .foregroundColor(.white)
                    .opacity(selected ? 1 : 0)
            )
            .shadow(color: Color(argbHex: 0xFF0A7AFF).opacity(0.32), radius: 4, x: 0, y: 2)
        } else {
            Circle()
                .fill(Color(argbHex: style.primaryColorHex))
                .frame(width: 20, height: 20)
                .overlay(
                    Image(systemName: "checkmark")
                        .font(.system(size: 10, weight: .bold))
                        .foregroundColor(.white)
                        .opacity(selected ? 1 : 0)
                )
        }
    }

    @ViewBuilder
    private func themeStyleCardBackground(style: ThemeStyle) -> some View {
        if style == .liquidGlass {
            ZStack {
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: colorScheme == .dark
                                ? [
                                    Color(argbHex: 0xFF15375E).opacity(0.75),
                                    Color(argbHex: 0xFF0C223E).opacity(0.68),
                                    Color(argbHex: 0xFF1A294E).opacity(0.72)
                                ]
                                : [
                                    Color(argbHex: 0xFFEAF5FF),
                                    Color(argbHex: 0xFFCBE7FF).opacity(0.86),
                                    Color(argbHex: 0xFFE7EEFF)
                                ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                RoundedRectangle(cornerRadius: 12, style: .continuous)
                    .fill(
                        LinearGradient(
                            colors: [
                                Color.white.opacity(colorScheme == .dark ? 0.22 : 0.65),
                                Color.white.opacity(0.05),
                                Color.clear
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
            }
        } else {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .fill(Color(argbHex: style.containerColorHex).opacity(colorScheme == .dark ? 0.16 : 0.72))
        }
    }

    @ViewBuilder
    private func themeStyleCardBorder(style: ThemeStyle, selected: Bool) -> some View {
        if style == .liquidGlass {
            let glassPalette = YubraeTheme.palette(
                for: AppSettings(
                    themeStyle: ThemeStyle.LIQUID_GLASS,
                    oledPureBlack: store.settings.oledPureBlack,
                    liquidGlassTransparency: displayedTransparency
                ),
                colorScheme: colorScheme
            )
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(
                    selected
                        ? LinearGradient(
                            colors: [
                                Color(argbHex: 0xFF67E8F9),
                                Color(argbHex: 0xFF0A7AFF),
                                Color(argbHex: 0xFF818CF8)
                            ],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                        : glassPalette.chromaticRimGradient,
                    lineWidth: selected ? 2.0 : 1.15
                )
                .overlay(
                    RoundedRectangle(cornerRadius: 12.5, style: .continuous)
                        .strokeBorder(glassPalette.outerHairline, lineWidth: 0.5)
                        .padding(-0.5)
                )
        } else {
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .strokeBorder(selected ? Color(argbHex: style.primaryColorHex) : Color.clear, lineWidth: 2)
        }
    }

    private func verifyAndEnableBiometric() {
        let context = LAContext()
        var err: NSError?
        guard context.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) else {
            store.lastErrorMessage = "当前设备未启用面容 ID 或系统密码"
            return
        }
        context.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: "验证身份以开启余白应用锁") { success, error in
            DispatchQueue.main.async {
                if success {
                    store.updateSettings { $0.biometricLockEnabled = true }
                    store.toastMessage = "已开启面容 ID 应用锁"
                } else {
                    store.lastErrorMessage = error?.localizedDescription ?? "身份验证未通过"
                }
            }
        }
    }
}

// MARK: - 10. App Update Settings

public struct UpdateSettingsView: View {
    @ObservedObject public var store: LedgerStore
    public let availableUpdate: AppUpdateInfo?
    public let isCheckingUpdate: Bool
    public let onCheckUpdate: () -> Void
    public let onPresentUpdateSheet: () -> Void

    @Environment(\.openURL) private var openURL
    @Environment(\.colorScheme) private var colorScheme
    @State private var mirrorInput: String
    @State private var validationError: String?

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    public init(
        store: LedgerStore,
        availableUpdate: AppUpdateInfo?,
        isCheckingUpdate: Bool,
        onCheckUpdate: @escaping () -> Void,
        onPresentUpdateSheet: @escaping () -> Void
    ) {
        self.store = store
        self.availableUpdate = availableUpdate
        self.isCheckingUpdate = isCheckingUpdate
        self.onCheckUpdate = onCheckUpdate
        self.onPresentUpdateSheet = onPresentUpdateSheet
        _mirrorInput = State(initialValue: store.settings.updateMirrorPrefix)
    }

    public var body: some View {
        Form {
            Section("版本信息") {
                HStack {
                    Text("应用名称")
                    Spacer(minLength: 8)
                    Text("余白 YUBRAE (iOS)")
                        .foregroundColor(.secondary)
                        .lineLimit(1)
                }
                HStack {
                    Text("当前版本")
                    Spacer(minLength: 8)
                    Text("v\(AppUpdateChecker.currentAppVersion)")
                        .fontWeight(.semibold)
                        .lineLimit(1)
                }
                if store.settings.lastUpdateCheckMillis > 0 {
                    HStack {
                        Text("上次检查时间")
                        Spacer(minLength: 8)
                        Text(YubraeTheme.formatDate(store.settings.lastUpdateCheckMillis, pattern: "yyyy-MM-dd HH:mm"))
                            .foregroundColor(.secondary)
                            .lineLimit(1)
                    }
                }
                Toggle("启动时自动静默检查新版本", isOn: Binding(
                    get: { store.settings.autoCheckUpdateEnabled },
                    set: { val in store.updateSettings { $0.autoCheckUpdateEnabled = val } }
                ))
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section(header: Text("GitHub 镜像加速前缀（可选）"), footer: Text("如直连 GitHub Release 较慢，可填写 https:// 镜像前缀（如 https://gh-proxy.com/），留空则直连官方地址。")) {
                TextField("https://gh-proxy.com/", text: $mirrorInput)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled(true)
                    .keyboardType(.URL)
                if let validationError {
                    Text(validationError)
                        .font(.caption)
                        .foregroundColor(.red)
                }
                Button("校验并保存镜像前缀") {
                    switch AppUpdateChecker.validateMirrorPrefix(mirrorInput) {
                    case .valid(let normalized):
                        validationError = nil
                        mirrorInput = normalized
                        store.updateSettings { $0.updateMirrorPrefix = normalized }
                        store.toastMessage = normalized.isEmpty ? "已清空镜像加速前缀" : "镜像前缀已保存"
                    case .invalid(let reason):
                        validationError = reason
                    }
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            Section("检查更新") {
                Button {
                    onCheckUpdate()
                } label: {
                    HStack {
                        if isCheckingUpdate {
                            ProgressView()
                        } else {
                            Image(systemName: "arrow.clockwise.circle.fill")
                        }
                        Text(isCheckingUpdate ? "正在检查 GitHub Release..." : "立即检查新版本")
                    }
                }
                .disabled(isCheckingUpdate)

                if let update = availableUpdate {
                    Button {
                        onPresentUpdateSheet()
                    } label: {
                        HStack {
                            Text("查看新版本 \(update.tagName) 与下载 .ipa")
                                .fontWeight(.semibold)
                            Spacer()
                            Image(systemName: "chevron.right")
                                .font(.caption)
                        }
                    }
                }

                if let url = URL(string: AppUpdateChecker.defaultReleasePageUrl) {
                    Button {
                        openURL(url)
                    } label: {
                        Label("访问 GitHub Releases 主页", systemImage: "safari")
                    }
                }
            }
            .yubraeGlassListRowBackground(palette: palette)

            YubraeFloatingTabBottomSpacerSection(palette: palette)
        }
        .scrollContentBackground(.hidden)
        .yubraeScreenBackground(palette: palette)
        .navigationTitle("检查版本更新")
        .navigationBarTitleDisplayMode(.inline)
    }
}
