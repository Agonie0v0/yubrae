import PhotosUI
import SwiftUI
import UIKit

private struct EditableDraftItem: Identifiable {
    let id: UUID
    var selected: Bool
    var draft: ParsedBillDraft
    var amountText: String
    private var categoriesByType: [String: (id: Int64?, name: String)] = [:]

    var type: String {
        get { draft.type }
        set {
            guard newValue != draft.type else { return }
            categoriesByType[draft.type] = (draft.categoryId, draft.categoryName)
            draft.type = newValue
            let remembered = categoriesByType[newValue]
            draft.categoryId = remembered?.id
            draft.categoryName = remembered?.name ?? ""
        }
    }

    init(draft: ParsedBillDraft) {
        self.id = draft.id
        self.selected = true
        self.draft = draft
        let digits = CurrencyCatalog.find(draft.origCurrency).minorDigits
        self.amountText = MoneyAmount.formatPlain(draft.origAmountMicros, minorDigits: digits, grouping: false)
    }
}

public struct SmartInputSheet: View {
    @ObservedObject public var store: LedgerStore
    public let initialMode: SmartInputMode
    public let autoOpenPhotoPicker: Bool
    public let autoParseOnPick: Bool

    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var colorScheme

    @State private var mode: SmartInputMode
    @State private var inputText: String = ""
    @State private var selectedPhotoItem: PhotosPickerItem?
    @State private var pickedImage: UIImage?
    @State private var pickedImageData: Data?
    @State private var isAutoPhotoPickerPresented = false
    @State private var hasTriggeredAutoPhotoPicker = false

    @State private var isParsing = false
    @State private var statusBanner: String?
    @State private var errorBanner: String?
    @State private var draftItems: [EditableDraftItem] = []

    public init(
        store: LedgerStore,
        initialMode: SmartInputMode = .text,
        autoOpenPhotoPicker: Bool = false,
        autoParseOnPick: Bool = false
    ) {
        self.store = store
        self.initialMode = initialMode
        self.autoOpenPhotoPicker = autoOpenPhotoPicker
        self.autoParseOnPick = autoParseOnPick
        _mode = State(initialValue: initialMode)
    }

    private var palette: YubraePalette {
        YubraeTheme.palette(for: store.settings, colorScheme: colorScheme)
    }

    private var selectedCount: Int {
        draftItems.filter(\.selected).count
    }

    private let examplePrompts: [String] = [
        "今天午饭花了38元，瑞幸咖啡19.5元用支付宝",
        "昨天打车65元信用卡，超市买水果42.8元微信",
        "发工资12000元储蓄卡，房租2800元转账"
    ]

    public var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 14) {
                    Picker("智能记账方式", selection: $mode) {
                        ForEach(SmartInputMode.allCases) { m in
                            Text(m.title).tag(m)
                        }
                    }
                    .pickerStyle(.segmented)

                    if mode == .text {
                        textInputSection
                    } else {
                        receiptImageSection
                    }

                    if let statusBanner {
                        HStack(spacing: 8) {
                            Image(systemName: "sparkles")
                                .foregroundColor(palette.primary)
                            Text(statusBanner)
                                .font(.footnote)
                                .foregroundColor(palette.textSecondary)
                            Spacer()
                        }
                        .padding(12)
                        .background {
                            if palette.isLiquidGlass {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(.ultraThinMaterial)
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(palette.accentSoftFill.opacity(0.55))
                                }
                            } else {
                                RoundedRectangle(cornerRadius: 12)
                                    .fill(palette.accentSoftFill)
                            }
                        }
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(
                                    palette.isLiquidGlass ? palette.primary.opacity(0.28) : Color.clear,
                                    lineWidth: 0.8
                                )
                        )
                    }

                    if let errorBanner {
                        HStack(spacing: 8) {
                            Image(systemName: "exclamationmark.triangle.fill")
                                .foregroundColor(palette.dangerColor)
                            Text(errorBanner)
                                .font(.footnote)
                                .foregroundColor(palette.dangerColor)
                            Spacer()
                        }
                        .padding(12)
                        .background {
                            if palette.isLiquidGlass {
                                ZStack {
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(.ultraThinMaterial)
                                    RoundedRectangle(cornerRadius: 12, style: .continuous)
                                        .fill(palette.dangerColor.opacity(0.14))
                                }
                            } else {
                                RoundedRectangle(cornerRadius: 12)
                                    .fill(palette.dangerColor.opacity(0.10))
                            }
                        }
                        .overlay(
                            RoundedRectangle(cornerRadius: 12, style: .continuous)
                                .strokeBorder(
                                    palette.isLiquidGlass ? palette.dangerColor.opacity(0.34) : Color.clear,
                                    lineWidth: 0.9
                                )
                        )
                    }

                    if !draftItems.isEmpty {
                        draftsSection
                    }
                }
                .padding(16)
            }
            .yubraeScreenBackground(palette: palette)
            .navigationTitle("智能记账")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    if selectedCount > 0 {
                        Button("入账(\(selectedCount))") {
                            commitSelectedDrafts()
                        }
                        .fontWeight(.semibold)
                        .disabled(isParsing)
                    }
                }
                ToolbarItemGroup(placement: .keyboard) {
                    Spacer()
                    Button("完成") {
                        dismissKeyboard()
                    }
                    .font(.subheadline.weight(.semibold))
                }
            }
            .onChange(of: selectedPhotoItem) { newItem in
                loadPickedPhoto(newItem)
            }
            .photosPicker(
                isPresented: $isAutoPhotoPickerPresented,
                selection: $selectedPhotoItem,
                matching: .images
            )
            .onAppear {
                if autoOpenPhotoPicker && !hasTriggeredAutoPhotoPicker {
                    hasTriggeredAutoPhotoPicker = true
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.35) {
                        isAutoPhotoPickerPresented = true
                    }
                }
            }
        }
    }

    // MARK: - Text Mode

    private var textInputSection: some View {
        YubraeCard(palette: palette) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    Label(
                        store.settings.llmEnabled && LlmBillService.hasUsableLlmConfig(store.settings)
                            ? "AI 大模型拆单已就绪"
                            : "本地离线自然语言引擎（免 API Key）",
                        systemImage: "wand.and.stars"
                    )
                    .font(.caption.weight(.semibold))
                    .foregroundColor(palette.primary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                    Spacer(minLength: 6)
                    Button {
                        if let paste = UIPasteboard.general.string, !paste.isEmpty {
                            inputText = paste
                        }
                    } label: {
                        Label("粘贴", systemImage: "doc.on.clipboard")
                            .font(.caption.weight(.semibold))
                            .foregroundColor(palette.primary)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .fixedSize(horizontal: true, vertical: false)
                    }
                    .buttonStyle(.plain)
                }

                ZStack(alignment: .topLeading) {
                    if inputText.isEmpty {
                        Text("一句话输入单笔或多笔消费，例如：\n「中午吃拉面 32 块，下午买霸王茶姬 18 元微信支付，昨晚滴滴打车 45 元」")
                            .font(.subheadline)
                            .foregroundColor(palette.textTertiary)
                            .padding(.top, 8)
                            .padding(.leading, 6)
                    }
                    TextEditor(text: $inputText)
                        .font(.subheadline)
                        .foregroundColor(palette.textPrimary)
                        .frame(minHeight: 110)
                        .scrollContentBackground(.hidden)
                }
                .padding(8)
                .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 12))

                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 8) {
                        ForEach(examplePrompts, id: \.self) { prompt in
                            Button {
                                inputText = prompt
                            } label: {
                                Text(prompt)
                                    .font(.caption2)
                                    .foregroundColor(palette.textSecondary)
                                    .lineLimit(1)
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .modifier(SmartPillStyleModifier(palette: palette))
                            }
                        }
                    }
                }

                Button {
                    Task { await parseSmartText() }
                } label: {
                    HStack(spacing: 8) {
                        if isParsing {
                            ProgressView()
                                .tint(palette.onPrimary)
                        } else {
                            Image(systemName: "sparkles")
                        }
                        Text(isParsing ? "正在智能拆单..." : "开始智能解析")
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundColor(palette.onPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .modifier(SmartPrimaryButtonStyleModifier(palette: palette, cornerRadius: 12))
                }
                .disabled(isParsing || inputText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
            }
        }
    }

    // MARK: - Vision Image Mode

    private var receiptImageSection: some View {
        YubraeCard(palette: palette) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    Label("小票 / 支付截图视觉识图", systemImage: "doc.text.viewfinder")
                        .font(.subheadline.weight(.semibold))
                        .foregroundColor(palette.textPrimary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                    Spacer(minLength: 6)
                    let llmReady = store.settings.llmEnabled && LlmBillService.hasUsableLlmConfig(store.settings)
                    Text(llmReady ? "AI + 本地 OCR" : "本地 OCR 就绪")
                        .font(.caption2.weight(.semibold))
                        .foregroundColor(palette.primary)
                        .lineLimit(1)
                        .minimumScaleFactor(0.85)
                        .fixedSize(horizontal: true, vertical: false)
                        .padding(.horizontal, 8)
                        .padding(.vertical, 3)
                        .background(Capsule().fill(palette.accentSoftFill))
                        .overlay(
                            Capsule().strokeBorder(
                                palette.isLiquidGlass ? palette.primary.opacity(0.26) : Color.clear,
                                lineWidth: 0.7
                            )
                        )
                }

                Text("支持购物小票、微信/支付宝付款截图、外币刷卡单。已配置视觉大模型（如 gpt-4o-mini / Qwen2.5-VL）时优先云端识别；未配置或调用失败时自动无缝回退本机 Apple Vision 离线 OCR。")
                    .font(.caption)
                    .foregroundColor(palette.textSecondary)

                if let pickedImage {
                    Image(uiImage: pickedImage)
                        .resizable()
                        .scaledToFit()
                        .frame(maxHeight: 220)
                        .frame(maxWidth: .infinity)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                        .overlay {
                            if palette.isLiquidGlass {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(palette.glassRimGradient, lineWidth: 1)
                            } else {
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(palette.outline, lineWidth: 1)
                            }
                        }
                }

                HStack(spacing: 10) {
                    PhotosPicker(selection: $selectedPhotoItem, matching: .images) {
                        Label("从相册选择图片", systemImage: "photo.on.rectangle")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .foregroundColor(palette.primary)
                            .frame(maxWidth: .infinity)
                            .padding(.horizontal, 10)
                            .padding(.vertical, 11)
                            .background {
                                if palette.isLiquidGlass {
                                    ZStack {
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .fill(.ultraThinMaterial)
                                        RoundedRectangle(cornerRadius: 12, style: .continuous)
                                            .fill(palette.accentSoftFill.opacity(0.65))
                                    }
                                } else {
                                    RoundedRectangle(cornerRadius: 12)
                                        .fill(palette.accentSoftFill)
                                }
                            }
                            .overlay(
                                RoundedRectangle(cornerRadius: 12, style: .continuous)
                                    .strokeBorder(
                                        palette.isLiquidGlass ? palette.primary.opacity(0.28) : Color.clear,
                                        lineWidth: 0.8
                                    )
                            )
                    }

                    Button {
                        if let clipImage = UIPasteboard.general.image {
                            prepareImageForVision(clipImage)
                        } else {
                            errorBanner = "剪贴板中暂无图片，可先截屏复制后再粘贴"
                        }
                    } label: {
                        Label("粘贴截图", systemImage: "doc.on.clipboard")
                            .font(.subheadline.weight(.semibold))
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .fixedSize(horizontal: true, vertical: false)
                            .foregroundColor(palette.textPrimary)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 11)
                            .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 12))
                    }
                    .buttonStyle(.plain)
                }

                Button {
                    Task { await parsePickedReceipt() }
                } label: {
                    HStack(spacing: 8) {
                        if isParsing {
                            ProgressView()
                                .tint(palette.onPrimary)
                        } else {
                            Image(systemName: "viewfinder")
                        }
                        Text(isParsing ? "正在识图解析..." : "识别小票金额与明细")
                            .font(.subheadline.weight(.semibold))
                    }
                    .foregroundColor(palette.onPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .modifier(SmartPrimaryButtonStyleModifier(palette: palette, cornerRadius: 12))
                }
                .disabled(isParsing || pickedImageData == nil)
            }
        }
    }

    // MARK: - Parsed Drafts

    private var draftsSection: some View {
        let tagsByName = store.tags.indexedByName
        return VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                Text("解析草稿（可微调后批量入账）")
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(palette.textPrimary)
                    .lineLimit(1)
                    .minimumScaleFactor(0.85)
                Spacer(minLength: 6)
                Text("已勾选 \(selectedCount)/\(draftItems.count)")
                    .font(.caption)
                    .foregroundColor(palette.primary)
                    .lineLimit(1)
                    .fixedSize(horizontal: true, vertical: false)
            }

            ForEach($draftItems) { $item in
                YubraeCard(palette: palette, padding: 14) {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack(spacing: 10) {
                            Button {
                                item.selected.toggle()
                            } label: {
                                Image(systemName: item.selected ? "checkmark.circle.fill" : "circle")
                                    .font(.title3)
                                    .foregroundColor(item.selected ? palette.primary : palette.textTertiary)
                            }
                            .buttonStyle(.plain)

                            Picker("类型", selection: $item.type) {
                                Text("支出").tag(TransactionType.EXPENSE)
                                Text("收入").tag(TransactionType.INCOME)
                                Text("转账").tag(TransactionType.TRANSFER)
                            }
                            .pickerStyle(.segmented)
                        }

                        HStack(spacing: 8) {
                            Text(item.draft.origCurrency)
                                .font(.caption.weight(.bold))
                                .foregroundColor(palette.primary)
                                .lineLimit(1)
                                .fixedSize(horizontal: true, vertical: false)
                                .padding(.horizontal, 9)
                                .padding(.vertical, 6)
                                .background(Capsule().fill(palette.accentSoftFill))
                                .overlay(
                                    Capsule().strokeBorder(
                                        palette.isLiquidGlass ? palette.primary.opacity(0.26) : Color.clear,
                                        lineWidth: 0.7
                                    )
                                )

                            TextField("0.00", text: $item.amountText)
                                .keyboardType(.decimalPad)
                                .font(.headline.monospacedDigit())
                                .multilineTextAlignment(.trailing)
                                .frame(maxWidth: .infinity)
                                .padding(.horizontal, 10)
                                .padding(.vertical, 7)
                                .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 8))
                        }

                        HStack(spacing: 8) {
                            TextField("商户", text: $item.draft.merchant)
                                .font(.subheadline)
                                .frame(minWidth: 80)
                                .padding(8)
                                .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 8))

                            if item.type != TransactionType.TRANSFER {
                                accountMenu(selection: $item.draft.accountId, placeholder: "自动匹配账户")
                            }
                        }

                        if item.type == TransactionType.TRANSFER {
                            HStack(spacing: 8) {
                                accountMenu(selection: $item.draft.accountId, placeholder: "转出账户")
                                Image(systemName: "arrow.right").foregroundColor(palette.textSecondary)
                                accountMenu(selection: $item.draft.toAccountId, placeholder: "转入账户", excluding: item.draft.accountId)
                            }
                        } else {
                            HStack(spacing: 8) {
                                categoryLink(draft: $item.draft)

                                Spacer(minLength: 6)
                                Text(YubraeTheme.formatDate(item.draft.timestamp, pattern: "MM-dd HH:mm"))
                                    .font(.caption2)
                                    .foregroundColor(palette.textTertiary)
                                    .lineLimit(1)
                                    .fixedSize(horizontal: true, vertical: false)
                            }
                        }

                        TextField("备注（可选）", text: $item.draft.note)
                            .font(.caption)
                            .foregroundColor(palette.textPrimary)
                            .padding(8)
                            .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 8))

                        VStack(alignment: .leading, spacing: 6) {
                            TextField("标签（逗号或空格分隔，如 淘宝,刚需）", text: $item.draft.tags)
                                .font(.caption)
                                .foregroundColor(palette.textPrimary)
                                .padding(8)
                                .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 8))

                            let parsedTags = TagTextCodec.parse(ExternalBillUrlParser.normalizeTags(item.draft.tags))
                            if !parsedTags.isEmpty {
                                ScrollView(.horizontal, showsIndicators: false) {
                                    HStack(spacing: 6) {
                                        ForEach(parsedTags, id: \.self) { tagName in
                                            HStack(spacing: 3) {
                                                LedgerTagLabel(name: tagName, icon: tagsByName[tagName]?.icon)
                                                    .font(.caption2.weight(.medium))
                                                Button {
                                                    let remaining = parsedTags.filter { $0 != tagName }
                                                    item.draft.tags = TagTextCodec.format(remaining)
                                                } label: {
                                                    Image(systemName: "xmark.circle.fill")
                                                        .font(.caption2)
                                                }
                                                .buttonStyle(.plain)
                                                .accessibilityLabel("移除标签「\(tagName)」")
                                            }
                                            .foregroundColor(palette.primary)
                                            .padding(.horizontal, 8)
                                            .padding(.vertical, 4)
                                            .background(Capsule().fill(palette.accentSoftFill))
                                            .overlay(
                                                Capsule().strokeBorder(
                                                    palette.isLiquidGlass ? palette.primary.opacity(0.25) : Color.clear,
                                                    lineWidth: 0.65
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Button {
                commitSelectedDrafts()
            } label: {
                Text("确认批量入账（\(selectedCount) 笔）")
                    .font(.headline)
                    .foregroundColor(palette.onPrimary)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                    .modifier(SmartPrimaryButtonStyleModifier(palette: palette, cornerRadius: 14))
            }
            .disabled(selectedCount == 0 || isParsing)
        }
    }

    private func accountMenu(selection: Binding<Int64?>, placeholder: String, excluding: Int64? = nil) -> some View {
        let accounts = store.activeAccounts.filter { $0.id != excluding }
        let name = accounts.first { $0.id == selection.wrappedValue }?.name ?? placeholder
        return Menu {
            ForEach(accounts) { account in
                Button(account.name) { selection.wrappedValue = account.id }
            }
        } label: {
            HStack(spacing: 4) {
                Text(name).font(.caption.weight(.medium)).lineLimit(1)
                Image(systemName: "chevron.down").font(.caption2)
            }
            .foregroundColor(palette.textPrimary)
            .padding(.horizontal, 10)
            .padding(.vertical, 8)
            .modifier(SmartInputFieldStyleModifier(palette: palette, cornerRadius: 8))
        }
        .accessibilityLabel(placeholder)
        .accessibilityValue(name)
    }

    private func categoryLink(draft: Binding<ParsedBillDraft>) -> some View {
        let item = draft.wrappedValue
        let category = store.category(byId: item.categoryId)
        let path = category.map { PresetCatalog.path(for: $0, in: store.categories) } ?? item.categoryName
        return NavigationLink {
            CaptureCategoryPicker(type: item.type, categories: store.categories, selectedID: item.categoryId, palette: palette) { selected in
                draft.wrappedValue.categoryId = selected.id
                draft.wrappedValue.categoryName = selected.name
            }
        } label: {
            HStack(spacing: 4) {
                YubraeGlyph(iconKey: category?.icon ?? "category", size: 18)
                Text(path.isEmpty ? "选择分类" : path).lineLimit(2)
            }
            .font(.caption.weight(.medium))
            .foregroundColor(palette.primary)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(Capsule().fill(palette.accentSoftFill))
            .overlay(
                Capsule().strokeBorder(
                    palette.isLiquidGlass ? palette.primary.opacity(0.26) : Color.clear,
                    lineWidth: 0.7
                )
            )
        }
    }

    // MARK: - Logic

    private func dismissKeyboard() {
        UIApplication.shared.sendAction(#selector(UIResponder.resignFirstResponder), to: nil, from: nil, for: nil)
    }

    @MainActor
    private func parseSmartText() async {
        errorBanner = nil
        statusBanner = nil
        isParsing = true
        defer { isParsing = false }

        let drafts = await YubraeRuntime.llmService.parseSmartInput(
            text: inputText,
            settings: store.settings,
            accounts: store.accounts,
            categories: store.categories,
            aliases: store.accountAliases
        )
        if drafts.isEmpty {
            errorBanner = "未能识别出有效金额或账单，请尝试补充数字金额（如「午饭 35 元」）。"
            draftItems = []
        } else {
            draftItems = drafts.map { EditableDraftItem(draft: $0) }
            let engineLabel = drafts.first?.parserUsed.hasPrefix("LLM") == true ? "AI 大模型" : "本地离线引擎"
            statusBanner = "已通过\(engineLabel)拆解出 \(drafts.count) 笔草稿，核对无误后点击入账。"
        }
    }

    private func loadPickedPhoto(_ item: PhotosPickerItem?) {
        guard let item else { return }
        Task { @MainActor in
            guard let data = try? await item.loadTransferable(type: Data.self),
                  let uiImage = UIImage(data: data) else {
                errorBanner = "无法读取所选图片，请重新选择或改用「粘贴截图」。"
                return
            }
            if mode != .receiptImage {
                mode = .receiptImage
            }
            prepareImageForVision(uiImage)
            guard autoParseOnPick && !isParsing && pickedImageData != nil else { return }
            await parsePickedReceipt()
        }
    }

    private func prepareImageForVision(_ image: UIImage) {
        errorBanner = nil
        let resized = resizeImageIfNeeded(image, maxDimension: 1600)
        pickedImage = resized
        pickedImageData = resized.jpegData(compressionQuality: 0.78)
    }

    private func resizeImageIfNeeded(_ image: UIImage, maxDimension: CGFloat) -> UIImage {
        let pixelWidth = image.size.width * image.scale
        let pixelHeight = image.size.height * image.scale
        let maxSide = max(pixelWidth, pixelHeight)
        guard pixelWidth > 0, pixelHeight > 0 else { return image }
        let needsResize = maxDimension > 0 && maxSide > maxDimension
        guard needsResize || image.imageOrientation != .up else { return image }
        let ratio = needsResize ? (maxDimension / maxSide) : 1.0
        let newSize = CGSize(
            width: max(1, (pixelWidth * ratio).rounded()),
            height: max(1, (pixelHeight * ratio).rounded())
        )
        let format = UIGraphicsImageRendererFormat.default()
        format.scale = 1
        let renderer = UIGraphicsImageRenderer(size: newSize, format: format)
        return renderer.image { _ in
            image.draw(in: CGRect(origin: .zero, size: newSize))
        }
    }

    @MainActor
    private func parsePickedReceipt() async {
        guard let imageData = pickedImageData else { return }
        errorBanner = nil
        statusBanner = nil

        isParsing = true
        defer { isParsing = false }

        do {
            if let draft = try await YubraeRuntime.llmService.parseReceiptImageWithFallback(
                imageData: imageData,
                mimeType: "image/jpeg",
                settings: store.settings,
                accounts: store.accounts,
                categories: store.categories,
                aliases: store.accountAliases
            ) {
                draftItems = [EditableDraftItem(draft: draft)]
                let engineLabel = draft.parserUsed == "LOCAL_VISION_OCR" ? "本机 Apple Vision OCR" : "视觉大模型"
                statusBanner = "已通过\(engineLabel)识别完成（置信度 \(Int(draft.confidence * 100))%），可微调备注与标签后入账。"
            } else {
                errorBanner = "该图片未识别到有效消费小票或支付凭证。"
                draftItems = []
            }
        } catch {
            errorBanner = "识图请求失败：\(error.localizedDescription)"
        }
    }

    private func commitSelectedDrafts() {
        guard !isParsing, selectedCount > 0 else { return }
        dismissKeyboard()
        errorBanner = nil
        let accountIDs = Set(store.activeAccounts.map(\.id))
        var drafts: [ParsedBillDraft] = []
        for (index, item) in draftItems.enumerated() where item.selected {
            var draft = item.draft
            guard let amount = MoneyAmount.parseToMicros(item.amountText), amount > 0 else {
                errorBanner = "请为第 \(index + 1) 笔草稿填写大于零的金额"
                return
            }
            if draft.type == TransactionType.TRANSFER {
                guard let from = draft.accountId, let to = draft.toAccountId,
                      from != to, accountIDs.contains(from), accountIDs.contains(to) else {
                    errorBanner = "请为第 \(index + 1) 笔转账选择不同的转出和转入账户"
                    return
                }
                draft.categoryId = nil
                draft.categoryName = ""
            } else {
                draft.toAccountId = nil
                if let accountID = draft.accountId, !accountIDs.contains(accountID) {
                    errorBanner = "请为第 \(index + 1) 笔草稿重新选择可用账户"
                    return
                }
            }
            draft.origAmountMicros = amount
            draft.tags = ExternalBillUrlParser.normalizeTags(draft.tags)
            drafts.append(draft)
        }

        // 每笔由账本独立落库，失败后仅保留尚未写入的草稿供重试。
        var saved = Set<UUID>()
        for draft in drafts {
            do {
                _ = try store.recordParsedDraft(draft)
                saved.insert(draft.id)
            } catch {
                draftItems.removeAll { saved.contains($0.id) }
                statusBanner = saved.isEmpty ? nil : "已入账 \(saved.count) 笔，可重试剩余草稿"
                errorBanner = error.localizedDescription
                return
            }
        }
        draftItems.removeAll { saved.contains($0.id) }
        store.toastMessage = "已成功入账 \(saved.count) 笔智能账单"
        dismiss()
    }
}

private struct SmartInputFieldStyleModifier: ViewModifier {
    let palette: YubraePalette
    let cornerRadius: CGFloat

    func body(content: Content) -> some View {
        if palette.isLiquidGlass {
            content.yubraeGlassInputStyle(palette: palette, cornerRadius: cornerRadius)
        } else {
            content.background(
                RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                    .fill(palette.surfaceSecondary)
            )
        }
    }
}

private struct SmartPillStyleModifier: ViewModifier {
    let palette: YubraePalette

    func body(content: Content) -> some View {
        if palette.isLiquidGlass {
            content.yubraeGlassPill(palette: palette, selected: false)
        } else {
            content.background(Capsule().fill(palette.surfaceSecondary))
        }
    }
}

private struct SmartPrimaryButtonStyleModifier: ViewModifier {
    let palette: YubraePalette
    let cornerRadius: CGFloat

    func body(content: Content) -> some View {
        if palette.isLiquidGlass {
            content
                .background(
                    ZStack {
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [palette.primary, palette.primary.opacity(0.84)],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                )
                            )
                        RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                            .fill(
                                LinearGradient(
                                    colors: [Color.white.opacity(0.28), Color.clear],
                                    startPoint: .top,
                                    endPoint: .bottom
                                )
                            )
                    }
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(
                            LinearGradient(
                                colors: [
                                    Color.white.opacity(palette.isDark ? 0.42 : 0.65),
                                    Color.white.opacity(0.12)
                                ],
                                startPoint: .topLeading,
                                endPoint: .bottomTrailing
                            ),
                            lineWidth: 0.9
                        )
                )
                .shadow(color: palette.primary.opacity(palette.isDark ? 0.34 : 0.22), radius: 8, x: 0, y: 4)
        } else {
            content
                .background(RoundedRectangle(cornerRadius: cornerRadius, style: .continuous).fill(palette.primary))
        }
    }
}
