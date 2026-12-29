package com.yubrae.app.ui.components

import android.content.Context
import android.net.Uri
import android.view.inputmethod.InputMethodManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CurrencyExchange
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LocalOffer
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yubrae.app.core.contract.ConversionPreview
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.contract.RecordTransactionRequest
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.AccountGroup
import com.yubrae.app.data.db.CaptureChannel
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.LedgerEntity
import com.yubrae.app.data.db.ReimburseStatus
import com.yubrae.app.data.db.TagEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionEntity
import com.yubrae.app.data.db.TransactionStatus
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.domain.RecordUsageRanker
import com.yubrae.app.ui.theme.KairoTheme
import com.yubrae.app.ui.theme.LiquidGlassAmbientBackground
import com.yubrae.app.ui.theme.LiquidGlassSegmentedControl
import com.yubrae.app.ui.theme.liquidGlassPress
import com.yubrae.app.ui.theme.liquidGlassWithin
import com.yubrae.app.ui.theme.tabular
import com.yubrae.app.ui.viewmodel.KairoMainViewModel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs

internal fun quickRecordKeypadKeyHeightDp(screenHeightDp: Int): Int =
    if (screenHeightDp < 660) 40 else 44

internal fun shouldShowQuickRecordKeypad(
    isSystemImeVisible: Boolean,
    imeInputFocused: Boolean
): Boolean = !isSystemImeVisible && !imeInputFocused

private enum class RecordWorkspacePanel {
    CATEGORY,
    TAGS,
    ACCOUNT,
    DISCOUNT_FEE,
    DATE_TIME,
    MORE
}

private data class DiscountFeeCalc(
    val enteredMicros: Long,
    val discountMicros: Long,
    val feeMicros: Long,
    val nominalMicros: Long,
    val actualSubmitOrigMicros: Long,
    val validationError: String?
)

private fun computeDiscountFeeCalc(
    txType: String,
    enteredAmountMicros: Long,
    isExplicitZeroAmount: Boolean,
    discountMicros: Long,
    feeMicros: Long,
    expenseAmountIsActualPaid: Boolean
): DiscountFeeCalc {
    val hasEntered = enteredAmountMicros > 0L || isExplicitZeroAmount
    return when (txType) {
        TransactionType.TRANSFER -> {
            val nominal = enteredAmountMicros
            val actualOut = nominal - discountMicros + feeMicros
            val error = if (hasEntered && actualOut < 0L) "优惠不能大于转账金额" else null
            DiscountFeeCalc(
                enteredMicros = enteredAmountMicros,
                discountMicros = discountMicros,
                feeMicros = feeMicros,
                nominalMicros = nominal,
                actualSubmitOrigMicros = actualOut,
                validationError = error
            )
        }
        TransactionType.EXPENSE -> {
            if (!expenseAmountIsActualPaid) {
                val nominal = enteredAmountMicros
                val actualPaid = nominal - discountMicros + feeMicros
                val error = if (hasEntered && actualPaid < 0L) "优惠不能大于原价" else null
                DiscountFeeCalc(
                    enteredMicros = enteredAmountMicros,
                    discountMicros = discountMicros,
                    feeMicros = feeMicros,
                    nominalMicros = nominal,
                    actualSubmitOrigMicros = actualPaid,
                    validationError = error
                )
            } else {
                val actualPaid = enteredAmountMicros
                val nominal = actualPaid + discountMicros - feeMicros
                val error = when {
                    hasEntered && nominal <= 0L && (discountMicros > 0L || feeMicros > 0L) ->
                        if (discountMicros > 0L) "手续费过大，请检查原价与实付" else "手续费不能大于等于实付金额"
                    else -> null
                }
                DiscountFeeCalc(
                    enteredMicros = enteredAmountMicros,
                    discountMicros = discountMicros,
                    feeMicros = feeMicros,
                    nominalMicros = nominal,
                    actualSubmitOrigMicros = actualPaid,
                    validationError = error
                )
            }
        }
        TransactionType.INCOME -> {
            val nominal = enteredAmountMicros
            val actualReceived = nominal - feeMicros
            val error = if (hasEntered && actualReceived < 0L) "手续费不能大于收入金额" else null
            DiscountFeeCalc(
                enteredMicros = enteredAmountMicros,
                discountMicros = 0L,
                feeMicros = feeMicros,
                nominalMicros = nominal,
                actualSubmitOrigMicros = actualReceived,
                validationError = error
            )
        }
        else -> {
            DiscountFeeCalc(
                enteredMicros = enteredAmountMicros,
                discountMicros = 0L,
                feeMicros = 0L,
                nominalMicros = enteredAmountMicros,
                actualSubmitOrigMicros = enteredAmountMicros,
                validationError = null
            )
        }
    }
}

private fun formatTrimmedMicros(micros: Long): String {
    val bd = MoneyAmount.microsToBigDecimal(abs(micros)).stripTrailingZeros()
    return if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
}

private fun sanitizeDecimalInput(raw: String): String {
    val sb = StringBuilder(raw.length)
    var dotSeen = false
    var fracDigits = 0
    var intDigits = 0
    for (ch in raw) {
        when {
            ch.isDigit() -> {
                if (dotSeen) {
                    if (fracDigits < 4) {
                        sb.append(ch)
                        fracDigits++
                    }
                } else if (intDigits < 10) {
                    sb.append(ch)
                    intDigits++
                }
            }
            ch == '.' && !dotSeen -> {
                dotSeen = true
                if (sb.isEmpty()) {
                    sb.append('0')
                    intDigits = 1
                }
                sb.append('.')
            }
        }
    }
    return sb.toString()
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QuickRecordSheet(
    viewModel: KairoMainViewModel,
    accounts: List<AccountEntity>,
    categories: List<CategoryEntity>,
    pinnedCurrencies: List<String>,
    baseCurrency: String,
    existingTransaction: TransactionEntity? = null,
    initialType: String = TransactionType.EXPENSE,
    initialAccountId: Long? = null,
    ledgers: List<LedgerEntity> = emptyList(),
    initialLedgerId: Long = 0L,
    refundOfTransaction: TransactionEntity? = null,
    initialDraft: ParsedBillDraft? = null,
    initialAttachmentPath: String? = null,
    llmEnabled: Boolean = false,
    onAnalyzeReceiptImage: (suspend (imagePath: String) -> Result<List<ParsedBillDraft>>)? = null,
    onOpenMultiReceiptDrafts: ((imagePath: String, drafts: List<ParsedBillDraft>) -> Unit)? = null,
    onOpenCategoryManager: (() -> Unit)? = null,
    availableTags: List<TagEntity> = emptyList(),
    onQuickCreateTag: ((name: String, colorHex: Long) -> Unit)? = null,
    onQuickCreateCategory: (suspend (CategoryEntity) -> Long?)? = null,
    initialToAccountId: Long? = null,
    initialAmountMicros: Long? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val semantic = KairoTheme.semantic
    val recentTransactions by viewModel.allTransactions.collectAsStateWithLifecycle()

    val isEditMode = existingTransaction != null
    val isRefundMode = !isEditMode && refundOfTransaction != null
    val stateKey = remember(
        existingTransaction?.id,
        refundOfTransaction?.id,
        initialDraft,
        initialAttachmentPath,
        initialAccountId,
        initialToAccountId,
        initialAmountMicros,
        initialType,
        initialLedgerId
    ) {
        "${existingTransaction?.id}_${refundOfTransaction?.id}_${initialDraft?.hashCode()}_${initialAttachmentPath}_${initialAccountId}_${initialToAccountId}_${initialAmountMicros}_${initialType}_$initialLedgerId"
    }

    val initialAccount = remember(stateKey, accounts) {
        when {
            existingTransaction != null -> accounts.firstOrNull { it.id == existingTransaction.accountId }
            refundOfTransaction != null -> accounts.firstOrNull { it.id == refundOfTransaction.accountId }
            initialDraft?.accountId != null -> accounts.firstOrNull { it.id == initialDraft.accountId }
            initialAccountId != null -> accounts.firstOrNull { it.id == initialAccountId }
            initialToAccountId != null -> {
                accounts.firstOrNull {
                    it.id != initialToAccountId &&
                        (it.groupType == AccountGroup.DEBIT || it.groupType == AccountGroup.WALLET)
                } ?: accounts.firstOrNull {
                    it.id != initialToAccountId && it.groupType != AccountGroup.CREDIT
                } ?: accounts.firstOrNull { it.id != initialToAccountId }
            }
            else -> null
        } ?: accounts.firstOrNull()
    }

    val resolvedInitialType = remember(stateKey) {
        when {
            existingTransaction != null -> existingTransaction.type
            refundOfTransaction != null -> TransactionType.INCOME
            initialDraft != null -> initialDraft.type
            else -> initialType
        }
    }

    var txType by remember(stateKey) { mutableStateOf(resolvedInitialType) }
    var activePanel by remember(stateKey) { mutableStateOf(RecordWorkspacePanel.CATEGORY) }

    var selectedAccountId by remember(stateKey) {
        mutableLongStateOf(
            existingTransaction?.accountId
                ?: refundOfTransaction?.accountId
                ?: initialDraft?.accountId
                ?: initialAccount?.id
                ?: 0L
        )
    }
    var toAccountId by remember(stateKey) {
        val srcId = existingTransaction?.accountId
            ?: refundOfTransaction?.accountId
            ?: initialDraft?.accountId
            ?: initialAccount?.id
        val initialTo = when {
            existingTransaction != null -> existingTransaction.toAccountId
            initialToAccountId != null && initialToAccountId != srcId ->
                accounts.firstOrNull { it.id == initialToAccountId }?.id ?: initialToAccountId
            initialDraft?.toAccountId != null && initialDraft.toAccountId != srcId ->
                initialDraft.toAccountId
            else -> accounts.firstOrNull { it.id != srcId }?.id
        }
        mutableStateOf(initialTo)
    }
    var origCurrency by remember(stateKey) {
        val repayTargetCurrency = if (initialToAccountId != null && initialAmountMicros != null && initialAmountMicros > 0L) {
            accounts.firstOrNull { it.id == initialToAccountId }?.currencyCode
        } else {
            null
        }
        mutableStateOf(
            existingTransaction?.origCurrency
                ?: refundOfTransaction?.origCurrency
                ?: initialDraft?.origCurrency?.takeIf { it.isNotBlank() }
                ?: repayTargetCurrency
                ?: initialAccount?.currencyCode
                ?: baseCurrency
        )
    }

    var amountExpr by remember(stateKey) {
        mutableStateOf(
            when {
                existingTransaction != null -> {
                    val digits = CurrencyCatalog.find(existingTransaction.origCurrency).minorDigits
                    val hasDiscountOrFee = existingTransaction.type != TransactionType.ADJUST &&
                        (existingTransaction.discountAmountMicros > 0L || existingTransaction.feeAmountMicros > 0L)
                    val restoredMicros = when (existingTransaction.type) {
                        TransactionType.EXPENSE, TransactionType.TRANSFER ->
                            (existingTransaction.origAmountMicros +
                                existingTransaction.discountAmountMicros -
                                existingTransaction.feeAmountMicros).coerceAtLeast(0L)
                        TransactionType.INCOME ->
                            (existingTransaction.origAmountMicros + existingTransaction.feeAmountMicros)
                                .coerceAtLeast(0L)
                        else -> existingTransaction.origAmountMicros
                    }
                    if (hasDiscountOrFee) {
                        formatTrimmedMicros(restoredMicros)
                    } else {
                        MoneyAmount.formatPlain(restoredMicros, digits, grouping = false)
                    }
                }
                refundOfTransaction != null -> {
                    val digits = CurrencyCatalog.find(refundOfTransaction.origCurrency).minorDigits
                    MoneyAmount.formatPlain(refundOfTransaction.origAmountMicros, digits, grouping = false)
                }
                initialDraft != null && initialDraft.origAmountMicros > 0L -> {
                    val digits = CurrencyCatalog.find(initialDraft.origCurrency).minorDigits
                    MoneyAmount.formatPlain(initialDraft.origAmountMicros, digits, grouping = false)
                }
                initialAmountMicros != null && initialAmountMicros > 0L -> {
                    val targetCurrency = initialToAccountId
                        ?.let { id -> accounts.firstOrNull { it.id == id }?.currencyCode }
                        ?: initialAccount?.currencyCode
                        ?: baseCurrency
                    val digits = CurrencyCatalog.find(targetCurrency).minorDigits
                    MoneyAmount.formatPlain(initialAmountMicros, digits, grouping = false)
                }
                else -> ""
            }
        )
    }
    var discountInput by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction != null &&
                existingTransaction.type != TransactionType.INCOME &&
                existingTransaction.type != TransactionType.ADJUST &&
                existingTransaction.discountAmountMicros > 0L
            ) {
                formatTrimmedMicros(existingTransaction.discountAmountMicros)
            } else {
                ""
            }
        )
    }
    var feeInput by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction != null &&
                existingTransaction.type != TransactionType.ADJUST &&
                existingTransaction.feeAmountMicros > 0L
            ) {
                formatTrimmedMicros(existingTransaction.feeAmountMicros)
            } else {
                ""
            }
        )
    }
    var expenseAmountIsActualPaid by remember(stateKey) { mutableStateOf(false) }

    LaunchedEffect(txType) {
        if (txType == TransactionType.INCOME && discountInput.isNotEmpty()) {
            discountInput = ""
        }
        if (txType != TransactionType.EXPENSE && expenseAmountIsActualPaid) {
            expenseAmountIsActualPaid = false
        }
        if (txType == TransactionType.ADJUST && activePanel == RecordWorkspacePanel.DISCOUNT_FEE) {
            activePanel = RecordWorkspacePanel.CATEGORY
        }
    }

    LaunchedEffect(accounts, stateKey) {
        if (existingTransaction == null && selectedAccountId == 0L && accounts.isNotEmpty()) {
            val acc = when {
                refundOfTransaction?.accountId != null -> accounts.firstOrNull { it.id == refundOfTransaction.accountId }
                initialDraft?.accountId != null -> accounts.firstOrNull { it.id == initialDraft.accountId }
                initialAccountId != null -> accounts.firstOrNull { it.id == initialAccountId }
                initialToAccountId != null -> {
                    accounts.firstOrNull {
                        it.id != initialToAccountId &&
                            (it.groupType == AccountGroup.DEBIT || it.groupType == AccountGroup.WALLET)
                    } ?: accounts.firstOrNull {
                        it.id != initialToAccountId && it.groupType != AccountGroup.CREDIT
                    } ?: accounts.firstOrNull { it.id != initialToAccountId }
                }
                else -> null
            } ?: accounts.first()
            selectedAccountId = acc.id
            val preferredToId = initialToAccountId
                ?.takeIf { targetId -> targetId != acc.id && accounts.any { it.id == targetId } }
                ?: initialDraft?.toAccountId?.takeIf { targetId -> targetId != acc.id && accounts.any { it.id == targetId } }
            if (preferredToId != null) {
                toAccountId = preferredToId
            } else if (toAccountId == null || toAccountId == acc.id) {
                toAccountId = accounts.firstOrNull { it.id != acc.id }?.id
            }
            if (refundOfTransaction == null && initialDraft == null) {
                val targetToAcc = preferredToId?.let { id -> accounts.firstOrNull { it.id == id } }
                val resolvedCurrency = if (initialAmountMicros != null && initialAmountMicros > 0L && targetToAcc != null) {
                    targetToAcc.currencyCode
                } else {
                    acc.currencyCode
                }
                origCurrency = resolvedCurrency
                if (initialAmountMicros != null && initialAmountMicros > 0L) {
                    val digits = CurrencyCatalog.find(resolvedCurrency).minorDigits
                    amountExpr = MoneyAmount.formatPlain(initialAmountMicros, digits, grouping = false)
                }
            }
        }
    }

    var selectedCategoryId by remember(stateKey) {
        val defaultCat = when {
            existingTransaction != null -> existingTransaction.categoryId
            refundOfTransaction != null -> refundOfTransaction.categoryId
            initialDraft?.categoryId != null -> initialDraft.categoryId
            else -> categories.firstOrNull { it.type == resolvedInitialType && it.parentId == null }?.id
        }
        mutableStateOf(defaultCat)
    }
    LaunchedEffect(categories, txType) {
        if (selectedCategoryId == null && !isRefundMode && (txType == TransactionType.EXPENSE || txType == TransactionType.INCOME)) {
            selectedCategoryId = categories.firstOrNull { it.type == txType && it.parentId == null }?.id
        }
    }

    val selectableLedgers = remember(ledgers) {
        ledgers.filter { !it.archived }.sortedWith(compareBy({ it.sortOrder }, { it.id }))
    }
    val fallbackLedgerId = remember(ledgers, selectableLedgers) {
        selectableLedgers.firstOrNull()?.id ?: ledgers.firstOrNull()?.id ?: 0L
    }
    var selectedLedgerId by remember(stateKey) {
        val defaultLedger = existingTransaction?.ledgerId
            ?: refundOfTransaction?.ledgerId
            ?: initialLedgerId.takeIf { id -> id > 0L && selectableLedgers.any { it.id == id } }
            ?: fallbackLedgerId
        mutableLongStateOf(defaultLedger)
    }
    LaunchedEffect(ledgers, stateKey) {
        if (existingTransaction == null && refundOfTransaction == null) {
            val valid = selectedLedgerId > 0L && selectableLedgers.any { it.id == selectedLedgerId }
            if (!valid && fallbackLedgerId > 0L) {
                selectedLedgerId = fallbackLedgerId
            }
        }
    }

    var excludeFromStats by remember(stateKey) {
        mutableStateOf(existingTransaction?.excludeFromStats ?: false)
    }
    var excludeFromBudget by remember(stateKey) {
        mutableStateOf(existingTransaction?.excludeFromBudget ?: false)
    }
    var merchant by remember(stateKey) {
        mutableStateOf(
            existingTransaction?.merchant
                ?: refundOfTransaction?.merchant
                ?: initialDraft?.merchant
                ?: ""
        )
    }
    var note by remember(stateKey) {
        mutableStateOf(
            when {
                existingTransaction != null -> existingTransaction.note
                refundOfTransaction != null -> {
                    val refLabel = refundOfTransaction.merchant.ifBlank { "原单 #${refundOfTransaction.id}" }
                    "退款：$refLabel"
                }
                initialDraft != null -> initialDraft.note
                else -> ""
            }
        )
    }
    var tags by remember(stateKey) {
        mutableStateOf(
            TagTextCodec.format(
                TagTextCodec.parse(
                    existingTransaction?.tags
                        ?: initialDraft?.tags
                        ?: ""
                )
            )
        )
    }
    var reimburseStatus by remember(stateKey) {
        mutableStateOf(existingTransaction?.reimburseStatus ?: ReimburseStatus.NONE)
    }
    var timestampMillis by remember(stateKey) {
        mutableLongStateOf(
            existingTransaction?.timestamp
                ?: initialDraft?.timestamp
                ?: System.currentTimeMillis()
        )
    }

    var attachmentPaths by remember(stateKey) {
        val existingList = existingTransaction?.attachmentPaths
            ?.split(";")
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            .orEmpty()
        val initialList = listOfNotNull(initialAttachmentPath?.trim()?.takeIf { it.isNotEmpty() })
        mutableStateOf((existingList + initialList).distinct())
    }
    var previewImagePath by remember { mutableStateOf<String?>(null) }
    var isAnalyzingReceipt by remember { mutableStateOf(false) }

    // 跨币种换算手动覆写状态
    var manualAccountAmountMicros by remember(stateKey) {
        mutableStateOf(
            when {
                existingTransaction != null && existingTransaction.origCurrency != existingTransaction.accountCurrency ->
                    existingTransaction.accountAmountMicros
                initialDraft?.manualAccountAmountMicros != null ->
                    initialDraft.manualAccountAmountMicros
                else -> null
            }
        )
    }
    var manualRateToAccountMicros by remember(stateKey) { mutableStateOf<Long?>(null) }
    var accountAmountText by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction != null && existingTransaction.origCurrency != existingTransaction.accountCurrency) {
                val digits = CurrencyCatalog.find(existingTransaction.accountCurrency).minorDigits
                MoneyAmount.formatPlain(existingTransaction.accountAmountMicros, digits, grouping = false)
            } else {
                ""
            }
        )
    }
    var rateText by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction != null && existingTransaction.origCurrency != existingTransaction.accountCurrency) {
                MoneyAmount.formatRate(existingTransaction.rateToAccountMicros, 4)
            } else {
                ""
            }
        )
    }
    var editingAccountAmountField by remember { mutableStateOf(false) }
    var editingRateField by remember { mutableStateOf(false) }

    var manualToAmountMicros by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction != null &&
                existingTransaction.toAmountMicros != null &&
                existingTransaction.toCurrency != null &&
                !existingTransaction.toCurrency.equals(existingTransaction.origCurrency, ignoreCase = true)
            ) {
                existingTransaction.toAmountMicros
            } else {
                null
            }
        )
    }
    var manualTransferRateMicros by remember(stateKey) { mutableStateOf<Long?>(null) }
    var transferToAmountText by remember(stateKey) {
        mutableStateOf(
            if (existingTransaction?.toAmountMicros != null && existingTransaction.toCurrency != null) {
                val digits = CurrencyCatalog.find(existingTransaction.toCurrency).minorDigits
                MoneyAmount.formatPlain(existingTransaction.toAmountMicros, digits, grouping = false)
            } else {
                ""
            }
        )
    }
    var transferRateText by remember(stateKey) { mutableStateOf("1.00") }
    var editingTransferToAmountField by remember { mutableStateOf(false) }
    var editingTransferRateField by remember { mutableStateOf(false) }

    var preview by remember { mutableStateOf<ConversionPreview?>(null) }
    var imeInputFocused by remember { mutableStateOf(false) }
    var clearFocusNonce by remember { mutableStateOf(0) }
    var showCurrencyPicker by remember { mutableStateOf(false) }
    var showLedgerPicker by remember { mutableStateOf(false) }
    var showRateOverrideDialog by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val handlePickedImageUri: (Uri?) -> Unit = { uri ->
        if (uri != null) {
            coroutineScope.launch {
                val savedPath = ReceiptImageUtils.savePickedImageToReceipts(context, uri)
                if (savedPath != null) {
                    attachmentPaths = (attachmentPaths + savedPath).distinct()
                } else {
                    viewModel.showMessage("小票图片保存失败，请重试")
                }
            }
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = handlePickedImageUri
    )

    val fallbackImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
        onResult = handlePickedImageUri
    )

    val openImagePicker: () -> Unit = {
        runCatching {
            pickImageLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }.onFailure {
            runCatching {
                fallbackImageLauncher.launch("image/*")
            }.onFailure {
                viewModel.showMessage("无法打开系统相册，请检查相册权限后重试")
            }
        }
    }

    val selectedAccount = remember(accounts, selectedAccountId) {
        accounts.firstOrNull { it.id == selectedAccountId }
    }
    val selectedToAccount = remember(accounts, toAccountId) {
        accounts.firstOrNull { it.id == toAccountId }
    }
    val enteredAmountBd = remember(amountExpr) {
        QuickExprEval.evaluate(amountExpr)
    }
    val enteredAmountMicros = remember(amountExpr) {
        QuickExprEval.evaluateToMicros(amountExpr) ?: 0L
    }
    val isExplicitZeroAmount = remember(amountExpr, enteredAmountBd) {
        amountExpr.isNotBlank() &&
            enteredAmountBd != null &&
            enteredAmountBd.compareTo(BigDecimal.ZERO) == 0
    }
    val discountMicros = remember(txType, discountInput) {
        if (txType == TransactionType.INCOME || txType == TransactionType.ADJUST) {
            0L
        } else {
            (MoneyAmount.parseToMicros(discountInput) ?: 0L).coerceAtLeast(0L)
        }
    }
    val feeMicros = remember(txType, feeInput) {
        if (txType == TransactionType.ADJUST) {
            0L
        } else {
            (MoneyAmount.parseToMicros(feeInput) ?: 0L).coerceAtLeast(0L)
        }
    }
    val discountFeeCalc = remember(
        txType,
        enteredAmountMicros,
        isExplicitZeroAmount,
        discountMicros,
        feeMicros,
        expenseAmountIsActualPaid
    ) {
        computeDiscountFeeCalc(
            txType = txType,
            enteredAmountMicros = enteredAmountMicros,
            isExplicitZeroAmount = isExplicitZeroAmount,
            discountMicros = discountMicros,
            feeMicros = feeMicros,
            expenseAmountIsActualPaid = expenseAmountIsActualPaid
        )
    }
    val actualSubmitOrigMicros = discountFeeCalc.actualSubmitOrigMicros
    val nominalMicros = discountFeeCalc.nominalMicros
    val previewSourceOrigMicros = actualSubmitOrigMicros.coerceAtLeast(0L)
    val previewTransferToOrigMicros = nominalMicros.coerceAtLeast(0L)

    val needsSourceConversion = selectedAccount != null &&
        !origCurrency.equals(selectedAccount.currencyCode, ignoreCase = true)
    val needsTransferConversion = txType == TransactionType.TRANSFER &&
        selectedToAccount != null &&
        (!selectedToAccount.currencyCode.equals(origCurrency, ignoreCase = true) ||
            (selectedAccount != null && !selectedToAccount.currencyCode.equals(selectedAccount.currencyCode, ignoreCase = true)))

    LaunchedEffect(
        previewSourceOrigMicros,
        origCurrency,
        selectedAccountId,
        manualAccountAmountMicros,
        manualRateToAccountMicros,
        baseCurrency
    ) {
        if (selectedAccount != null) {
            val result = runCatching {
                viewModel.previewConversion(
                    origAmountMicros = previewSourceOrigMicros,
                    origCurrency = origCurrency,
                    accountId = selectedAccount.id,
                    manualAccountAmountMicros = manualAccountAmountMicros,
                    manualRateToAccountMicros = manualRateToAccountMicros,
                    baseCurrency = baseCurrency
                )
            }.getOrNull()
            preview = result
            if (result != null && needsSourceConversion) {
                if (!editingAccountAmountField) {
                    val digits = CurrencyCatalog.find(result.accountCurrency).minorDigits
                    accountAmountText = MoneyAmount.formatPlain(result.accountAmountMicros, digits, grouping = false)
                }
                if (!editingRateField) {
                    rateText = MoneyAmount.formatRate(result.rateToAccountMicros, 4)
                }
            }
        }
    }

    LaunchedEffect(
        txType,
        previewTransferToOrigMicros,
        origCurrency,
        selectedAccountId,
        toAccountId,
        manualToAmountMicros,
        manualTransferRateMicros
    ) {
        if (txType == TransactionType.TRANSFER && selectedToAccount != null) {
            val toCode = selectedToAccount.currencyCode
            if (toCode.equals(origCurrency, ignoreCase = true)) {
                if (!editingTransferToAmountField) {
                    val digits = CurrencyCatalog.find(toCode).minorDigits
                    transferToAmountText = MoneyAmount.formatPlain(previewTransferToOrigMicros, digits, grouping = false)
                }
                if (!editingTransferRateField) {
                    transferRateText = "1.00"
                }
            } else {
                val effectiveRate = when {
                    manualToAmountMicros != null && previewTransferToOrigMicros > 0L ->
                        MoneyAmount.computeRate(previewTransferToOrigMicros, manualToAmountMicros!!)
                    manualTransferRateMicros != null -> manualTransferRateMicros!!
                    else -> viewModel.getRateQuote(origCurrency, toCode).rateMicros
                }
                val effectiveToMicros = manualToAmountMicros ?: MoneyAmount.convert(previewTransferToOrigMicros, effectiveRate)
                if (!editingTransferToAmountField) {
                    val digits = CurrencyCatalog.find(toCode).minorDigits
                    transferToAmountText = MoneyAmount.formatPlain(effectiveToMicros, digits, grouping = false)
                }
                if (!editingTransferRateField) {
                    transferRateText = MoneyAmount.formatRate(effectiveRate, 4)
                }
            }
        }
    }

    val selectedTagNames = remember(tags) { TagTextCodec.parse(tags) }
    val selectedLedger = remember(ledgers, selectableLedgers, selectedLedgerId) {
        selectableLedgers.firstOrNull { it.id == selectedLedgerId }
            ?: ledgers.firstOrNull { it.id == selectedLedgerId }
            ?: selectableLedgers.firstOrNull()
    }
    val selectedCategoryObj = remember(categories, selectedCategoryId) {
        categories.firstOrNull { it.id == selectedCategoryId }
    }
    val selectedCategoryParent = remember(categories, selectedCategoryObj) {
        selectedCategoryObj?.parentId?.let { pid -> categories.firstOrNull { it.id == pid } }
    }
    val currencyInfo = remember(origCurrency) { CurrencyCatalog.find(origCurrency) }
    val accentColor = transactionAmountColor(txType)

    val analyzeLastReceipt: () -> Unit = {
        val analyzer = onAnalyzeReceiptImage
        val targetPath = attachmentPaths.lastOrNull()
        if (analyzer != null && targetPath != null && !isAnalyzingReceipt) {
            isAnalyzingReceipt = true
            coroutineScope.launch {
                val res = runCatching { analyzer(targetPath) }.getOrElse { Result.failure(it) }
                isAnalyzingReceipt = false
                res.onSuccess { drafts ->
                    when {
                        !isEditMode && !isRefundMode && drafts.size > 1 && onOpenMultiReceiptDrafts != null -> {
                            viewModel.showMessage("识别到 ${drafts.size} 笔账单，已切换至多笔核对入账")
                            onOpenMultiReceiptDrafts(targetPath, drafts)
                        }
                        drafts.isNotEmpty() -> {
                            val draft = drafts.first()
                            if (draft.type == TransactionType.EXPENSE ||
                                draft.type == TransactionType.INCOME ||
                                draft.type == TransactionType.TRANSFER
                            ) {
                                txType = draft.type
                                if (draft.type == TransactionType.INCOME) {
                                    discountInput = ""
                                }
                                if (draft.type != TransactionType.EXPENSE) {
                                    expenseAmountIsActualPaid = false
                                }
                            }
                            if (draft.origAmountMicros > 0L) {
                                val digits = CurrencyCatalog.find(draft.origCurrency).minorDigits
                                amountExpr = MoneyAmount.formatPlain(draft.origAmountMicros, digits, grouping = false)
                            }
                            if (draft.origCurrency.isNotBlank()) origCurrency = draft.origCurrency
                            if (draft.merchant.isNotBlank()) merchant = draft.merchant
                            if (draft.note.isNotBlank()) note = draft.note
                            if (draft.tags.isNotBlank()) tags = TagTextCodec.merge(tags, draft.tags)
                            if (draft.categoryId != null) selectedCategoryId = draft.categoryId
                            if (draft.accountId != null) selectedAccountId = draft.accountId
                            if (draft.timestamp > 0L) timestampMillis = draft.timestamp
                            if (draft.manualAccountAmountMicros != null) {
                                manualAccountAmountMicros = draft.manualAccountAmountMicros
                            }
                            viewModel.showMessage(
                                if (drafts.size > 1) {
                                    "识别到 ${drafts.size} 笔账单，已填入第 1 笔"
                                } else {
                                    "AI 已识别小票并填入表单"
                                }
                            )
                        }
                        else -> {
                            viewModel.showMessage(if (llmEnabled) "未识别出有效账单" else "请先开启 AI 配置")
                        }
                    }
                }.onFailure { err ->
                    viewModel.showMessage("小票识别失败：${err.message ?: "请检查 AI 配置"}")
                }
            }
        }
    }

    val saveWithMode: (Boolean) -> Unit = { continueNext ->
        val evaluatedBd = QuickExprEval.evaluate(amountExpr)
        val evalPositiveMicros = QuickExprEval.evaluateToMicros(amountExpr)
        val isZeroInput = amountExpr.isNotBlank() &&
            evaluatedBd != null &&
            evaluatedBd.compareTo(BigDecimal.ZERO) == 0
        val enteredValid = evalPositiveMicros != null || isZeroInput
        val calc = computeDiscountFeeCalc(
            txType = txType,
            enteredAmountMicros = evalPositiveMicros ?: 0L,
            isExplicitZeroAmount = isZeroInput,
            discountMicros = discountMicros,
            feeMicros = feeMicros,
            expenseAmountIsActualPaid = expenseAmountIsActualPaid
        )
        val acct = selectedAccount
        val canSaveZeroActual = calc.actualSubmitOrigMicros == 0L &&
            calc.nominalMicros > 0L &&
            (calc.discountMicros > 0L || (txType == TransactionType.INCOME && calc.feeMicros > 0L))
        when {
            acct == null -> viewModel.showMessage("请先选择账户")
            !enteredValid -> {
                viewModel.showMessage(
                    if (QuickExprEval.containsOperator(amountExpr)) {
                        "请输入有效金额或完善算式"
                    } else {
                        "请输入有效金额"
                    }
                )
            }
            calc.validationError != null -> viewModel.showMessage(calc.validationError)
            calc.nominalMicros <= 0L -> viewModel.showMessage("请输入有效金额")
            calc.actualSubmitOrigMicros < 0L -> {
                viewModel.showMessage(
                    when (txType) {
                        TransactionType.TRANSFER -> "优惠不能大于转账金额"
                        TransactionType.INCOME -> "手续费不能大于收入金额"
                        else -> "优惠不能大于原价"
                    }
                )
            }
            calc.actualSubmitOrigMicros == 0L && !canSaveZeroActual -> {
                viewModel.showMessage("请输入有效金额")
            }
            txType == TransactionType.TRANSFER && (selectedToAccount == null || selectedToAccount.id == acct.id) -> {
                viewModel.showMessage("请选择不同的转入目标账户")
            }
            else -> {
                val submitOrigMicros = calc.actualSubmitOrigMicros
                val submitDiscountMicros = if (txType == TransactionType.INCOME || txType == TransactionType.ADJUST) 0L else calc.discountMicros
                val submitFeeMicros = if (txType == TransactionType.ADJUST) 0L else calc.feeMicros
                val req = RecordTransactionRequest(
                    existingId = existingTransaction?.id,
                    type = txType,
                    timestamp = timestampMillis,
                    origAmountMicros = submitOrigMicros,
                    origCurrency = origCurrency,
                    accountId = acct.id,
                    manualAccountAmountMicros = manualAccountAmountMicros,
                    manualRateToAccountMicros = manualRateToAccountMicros,
                    toAccountId = if (txType == TransactionType.TRANSFER) selectedToAccount?.id else null,
                    manualToAmountMicros = if (txType == TransactionType.TRANSFER && needsTransferConversion) {
                        manualToAmountMicros ?: manualTransferRateMicros?.let {
                            MoneyAmount.convert(calc.nominalMicros, it)
                        }
                    } else null,
                    categoryId = if (txType == TransactionType.TRANSFER || txType == TransactionType.ADJUST) null else selectedCategoryId,
                    merchant = merchant.trim(),
                    note = note.trim(),
                    tags = TagTextCodec.format(TagTextCodec.parse(tags)),
                    reimburseStatus = if (txType == TransactionType.EXPENSE) reimburseStatus else ReimburseStatus.NONE,
                    sourceType = existingTransaction?.sourceType ?: CaptureChannel.MANUAL,
                    rawEventId = existingTransaction?.rawEventId,
                    status = TransactionStatus.CONFIRMED,
                    ledgerId = selectedLedgerId.takeIf { id -> id > 0L && ledgers.any { it.id == id } }
                        ?: viewModel.firstActiveLedgerId(ledgers)
                        ?: 0L,
                    excludeFromStats = excludeFromStats,
                    excludeFromBudget = excludeFromBudget,
                    refundOfTxId = existingTransaction?.refundOfTxId ?: refundOfTransaction?.id,
                    attachmentPaths = attachmentPaths.joinToString(";"),
                    reimbursedTxId = existingTransaction?.reimbursedTxId,
                    discountAmountMicros = submitDiscountMicros,
                    feeAmountMicros = submitFeeMicros
                )
                viewModel.saveTransaction(
                    request = req,
                    onSuccess = {
                        if (continueNext) {
                            amountExpr = ""
                            discountInput = ""
                            feeInput = ""
                            expenseAmountIsActualPaid = false
                            merchant = ""
                            note = ""
                            tags = ""
                            reimburseStatus = ReimburseStatus.NONE
                            excludeFromStats = false
                            excludeFromBudget = false
                            attachmentPaths = emptyList()
                            manualAccountAmountMicros = null
                            manualRateToAccountMicros = null
                            manualToAmountMicros = null
                            manualTransferRateMicros = null
                            activePanel = RecordWorkspacePanel.CATEGORY
                            imeInputFocused = false
                            clearFocusNonce++
                            viewModel.showMessage("已记一笔，可继续记录下一笔")
                        } else {
                            onDismiss()
                        }
                    }
                )
            }
        }
    }

    val moreActiveCount = remember(merchant, reimburseStatus, excludeFromStats, excludeFromBudget, attachmentPaths) {
        var count = 0
        if (merchant.isNotBlank()) count++
        if (reimburseStatus != ReimburseStatus.NONE) count++
        if (excludeFromStats) count++
        if (excludeFromBudget) count++
        if (attachmentPaths.isNotEmpty()) count++
        count
    }

    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val hostView = LocalView.current
    val clearImeFocusAndHide: () -> Unit = {
        focusManager.clearFocus(force = true)
        keyboardController?.hide()
        runCatching {
            hostView.clearFocus()
            val imm = hostView.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.hideSoftInputFromWindow(hostView.windowToken, 0)
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            clearImeFocusAndHide()
        }
    }
    val isSystemImeVisible = rememberIsSystemImeVisible()
    var hasSeenImeSinceFocus by remember { mutableStateOf(false) }
    LaunchedEffect(isSystemImeVisible) {
        if (isSystemImeVisible) {
            hasSeenImeSinceFocus = true
        } else if (hasSeenImeSinceFocus) {
            hasSeenImeSinceFocus = false
            imeInputFocused = false
            clearImeFocusAndHide()
        }
    }
    LaunchedEffect(imeInputFocused, clearFocusNonce) {
        if (!imeInputFocused) {
            clearImeFocusAndHide()
        }
    }
    val showKeypad = shouldShowQuickRecordKeypad(
        isSystemImeVisible = isSystemImeVisible,
        imeInputFocused = imeInputFocused
    )

    val sheetBgColor = yubraeSheetContainerColor()
    val isGlass = semantic.isLiquidGlass
    val glass = semantic.glass
    val screenHeightDp = LocalConfiguration.current.screenHeightDp
    val keypadKeyHeight = quickRecordKeypadKeyHeightDp(screenHeightDp).dp

    val localSnackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collectLatest { msg ->
            localSnackbarHostState.currentSnackbarData?.dismiss()
            localSnackbarHostState.showSnackbar(msg)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            ),
        color = if (isGlass) Color.Transparent else sheetBgColor,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (isGlass) {
                LiquidGlassAmbientBackground()
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime))
            ) {
            // 1. 顶栏：三槽等重 Row，左(删除/账本) | 中(支出/收入/转账) | 右(关闭)，彻底防止长账本名与分段器重叠
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (isEditMode) {
                        IconButton(
                            onClick = { showDeleteConfirm = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Delete,
                                contentDescription = "删除交易",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    } else if (selectableLedgers.size > 1 && selectedLedger != null) {
                        val ledgerColor = Color(selectedLedger.colorHex)
                        GlassAdaptivePill(
                            selected = true,
                            accentTint = ledgerColor,
                            fallbackColor = ledgerColor.copy(alpha = 0.12f),
                            fallbackBorder = BorderStroke(0.6.dp, ledgerColor.copy(alpha = 0.3f)),
                            onClick = { showLedgerPicker = true },
                            modifier = Modifier
                                .height(28.dp)
                                .liquidGlassPress(maxScale = 1.045f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = KairoIcons.ledgerIcon(selectedLedger.icon),
                                    contentDescription = null,
                                    tint = ledgerColor,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = selectedLedger.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ledgerColor,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }

                if (txType == TransactionType.ADJUST) {
                    GlassAdaptivePill(
                        selected = true,
                        accentTint = MaterialTheme.colorScheme.secondary,
                        fallbackColor = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "余额校准记录",
                            style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.sp),
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }
                } else {
                    val modes = remember {
                        listOf(
                            TransactionType.EXPENSE to "支出",
                            TransactionType.INCOME to "收入",
                            TransactionType.TRANSFER to "转账"
                        )
                    }
                    val onSelectMode: (String) -> Unit = { mode ->
                        txType = mode
                        if (mode == TransactionType.INCOME) {
                            discountInput = ""
                        }
                        if (mode != TransactionType.EXPENSE) {
                            expenseAmountIsActualPaid = false
                        }
                        if (mode != TransactionType.TRANSFER) {
                            val matchingCat = categories.firstOrNull {
                                it.id == selectedCategoryId && it.type == mode
                            }
                            if (matchingCat == null && !isRefundMode) {
                                selectedCategoryId = categories.firstOrNull {
                                    it.type == mode && it.parentId == null
                                }?.id
                            }
                        } else if (toAccountId == null || toAccountId == selectedAccountId) {
                            toAccountId = accounts.firstOrNull { it.id != selectedAccountId }?.id
                        }
                        if (activePanel != RecordWorkspacePanel.CATEGORY) {
                            focusManager.clearFocus()
                            imeInputFocused = false
                            activePanel = RecordWorkspacePanel.CATEGORY
                        }
                    }
                    if (isGlass) {
                        val selectedModeIndex = modes.indexOfFirst { it.first == txType }.coerceAtLeast(0)
                        val activeModeAccent = when (txType) {
                            TransactionType.EXPENSE -> semantic.expense
                            TransactionType.INCOME -> semantic.income
                            else -> semantic.transfer
                        }
                        LiquidGlassSegmentedControl(
                            items = modes,
                            selectedIndex = selectedModeIndex,
                            onSelect = { idx -> onSelectMode(modes[idx].first) },
                            itemLabel = { it.second },
                            accentColor = activeModeAccent,
                            modifier = Modifier
                                .width(172.dp)
                                .height(38.dp)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                .padding(2.dp),
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            modes.forEach { (mode, label) ->
                                val selected = txType == mode
                                val modeAccent = when (mode) {
                                    TransactionType.EXPENSE -> semantic.expense
                                    TransactionType.INCOME -> semantic.income
                                    else -> semantic.transfer
                                }
                                val pillColor = when {
                                    !selected -> Color.Transparent
                                    mode == TransactionType.EXPENSE -> semantic.expenseContainer
                                    mode == TransactionType.INCOME -> semantic.incomeContainer
                                    else -> semantic.transferContainer
                                }
                                val textColor = when {
                                    !selected -> MaterialTheme.colorScheme.onSurfaceVariant
                                    else -> modeAccent
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = pillColor,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onSelectMode(mode) }
                                ) {
                                    Text(
                                        text = label,
                                        color = textColor,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 12.5.sp),
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // 退款模式提示条
            if (isRefundMode) {
                val origCatName = refundOfTransaction.categoryId?.let { id ->
                    categories.firstOrNull { it.id == id }?.name
                }
                GlassAdaptiveSurface(
                    shape = RoundedCornerShape(10.dp),
                    tintColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.50f),
                    fallbackColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp)
                        )
                        val origSummary = buildString {
                            append("退款 · ")
                            append(
                                MoneyAmount.format(
                                    refundOfTransaction.origAmountMicros,
                                    refundOfTransaction.origCurrency,
                                    showCurrencyCode = true
                                )
                            )
                            if (!origCatName.isNullOrBlank()) append(" · $origCatName")
                            if (refundOfTransaction.merchant.isNotBlank()) append(" · ${refundOfTransaction.merchant}")
                        }
                        Text(
                            text = origSummary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 2. 独立大金额 & 当前分类摘要带（彻底告别三合一拥挤行）
            GlassAdaptiveSurface(
                shape = RoundedCornerShape(16.dp),
                elevated = true,
                fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 左侧：当前分类或转账流向徽章（占满左侧余量，保护分类名不被长金额挤没）
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { activePanel = RecordWorkspacePanel.CATEGORY }
                                    .padding(vertical = 2.dp, horizontal = 2.dp)
                            ) {
                                when (txType) {
                                    TransactionType.TRANSFER -> {
                                        CartoonAccountIcon(
                                            iconKey = selectedAccount?.icon ?: "wallet",
                                            accountName = selectedAccount?.name.orEmpty(),
                                            colorHex = selectedAccount?.colorHex ?: 0xFF2AA876L,
                                            size = 34.dp
                                        )
                                        Column {
                                            Text(
                                                text = "${selectedAccount?.name ?: "转出"} → ${selectedToAccount?.name ?: "转入"}",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "账户互转",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    TransactionType.ADJUST -> {
                                        CartoonAccountIcon(
                                            iconKey = selectedAccount?.icon ?: "wallet",
                                            accountName = selectedAccount?.name.orEmpty(),
                                            colorHex = selectedAccount?.colorHex ?: 0xFF2AA876L,
                                            size = 34.dp
                                        )
                                        Column {
                                            Text(
                                                text = selectedAccount?.name ?: "余额校准",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "校准差额",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    else -> {
                                        val cat = selectedCategoryObj
                                        CartoonCategoryIcon(
                                            iconKey = cat?.icon ?: "category",
                                            size = 34.dp,
                                            fallbackColorHex = cat?.colorHex ?: 0xFF2AA876L
                                        )
                                        Column {
                                            Text(
                                                text = cat?.name ?: "选分类",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (selectedCategoryParent != null) {
                                                Text(
                                                    text = selectedCategoryParent.name,
                                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // 右侧：紧凑币种胶囊 + 阶梯自适应大号数字金额
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val currencyPillContent: @Composable () -> Unit = {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(text = currencyInfo.flag, fontSize = 11.sp, maxLines = 1, softWrap = false)
                                    Text(
                                        text = currencyInfo.code,
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = "切换币种",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                            }
                            if (isGlass) {
                                Surface(
                                    shape = CircleShape,
                                    color = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier
                                        .height(26.dp)
                                        .liquidGlassPress(maxScale = 1.045f)
                                        .clip(CircleShape)
                                        .liquidGlassWithin(shape = CircleShape, active = false)
                                        .clickable { showCurrencyPicker = true },
                                    content = currencyPillContent
                                )
                            } else {
                                GlassAdaptivePill(
                                    selected = false,
                                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                                    onClick = { showCurrencyPicker = true },
                                    modifier = Modifier.height(26.dp),
                                    content = currencyPillContent
                                )
                            }

                            val amountDisplayText = "${currencyInfo.symbol}${amountExpr.ifEmpty { "0.00" }}"
                            val amountFontSize = when {
                                amountDisplayText.length > 12 -> 18.sp
                                amountDisplayText.length > 10 -> 20.sp
                                amountDisplayText.length > 8 -> 22.sp
                                else -> 26.sp
                            }
                            val amountLineHeight = when {
                                amountDisplayText.length > 12 -> 22.sp
                                amountDisplayText.length > 10 -> 24.sp
                                amountDisplayText.length > 8 -> 26.sp
                                else -> 30.sp
                            }
                            val amountScroll = rememberScrollState()
                            LaunchedEffect(amountExpr) {
                                amountScroll.scrollTo(amountScroll.maxValue)
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        focusManager.clearFocus()
                                        imeInputFocused = false
                                    }
                                    .padding(horizontal = 2.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .widthIn(max = 148.dp)
                                        .horizontalScroll(amountScroll)
                                ) {
                                    Text(
                                        text = amountDisplayText,
                                        style = MaterialTheme.typography.headlineMedium.copy(
                                            fontSize = amountFontSize,
                                            lineHeight = amountLineHeight,
                                            fontWeight = FontWeight.Bold
                                        ).tabular(),
                                        color = if (amountExpr.isEmpty()) accentColor.copy(alpha = 0.42f) else accentColor,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                if (QuickExprEval.containsOperator(amountExpr) && enteredAmountMicros > 0L) {
                                    Text(
                                        text = "= ${MoneyAmount.format(enteredAmountMicros, origCurrency, showCurrencyCode = false)}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp).tabular(),
                                        color = accentColor.copy(alpha = 0.85f),
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 148.dp)
                                    )
                                }
                            }
                        }
                    }

                    // 优惠/手续费实时核算公式预览条
                    if ((discountMicros > 0L || feeMicros > 0L) && txType != TransactionType.ADJUST) {
                        DiscountFeeFormulaPreviewBar(
                            txType = txType,
                            origCurrency = origCurrency,
                            hasEnteredAmount = enteredAmountMicros > 0L || isExplicitZeroAmount,
                            calc = discountFeeCalc,
                            onClick = {
                                if (activePanel == RecordWorkspacePanel.DISCOUNT_FEE) {
                                    focusManager.clearFocus()
                                    imeInputFocused = false
                                    activePanel = RecordWorkspacePanel.CATEGORY
                                } else {
                                    activePanel = RecordWorkspacePanel.DISCOUNT_FEE
                                }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                        )
                    }

                    // 跨币种汇率折算微条
                    val baseHintText = preview
                        ?.takeIf { !origCurrency.equals(baseCurrency, ignoreCase = true) && previewSourceOrigMicros > 0L }
                        ?.let { "折算本币 ≈ ${MoneyAmount.format(it.baseAmountMicros, baseCurrency, showCurrencyCode = true)}" }
                    if (needsSourceConversion || needsTransferConversion || baseHintText != null) {
                        val canEditRate = needsSourceConversion || needsTransferConversion
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .then(if (canEditRate && isGlass) Modifier.liquidGlassPress(maxScale = 1.02f) else Modifier)
                                .clip(RoundedCornerShape(8.dp))
                                .then(
                                    if (isGlass) {
                                        Modifier.liquidGlassWithin(
                                            shape = RoundedCornerShape(8.dp),
                                            active = canEditRate,
                                            accentTint = MaterialTheme.colorScheme.primaryContainer.copy(
                                                alpha = if (glass?.isDark == true) 0.28f else 0.36f
                                            )
                                        )
                                    } else {
                                        Modifier.background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f))
                                    }
                                )
                                .then(if (canEditRate) Modifier.clickable { showRateOverrideDialog = true } else Modifier)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CurrencyExchange,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            val conversionSummary = buildString {
                                if (needsSourceConversion) {
                                    val act = if (txType == TransactionType.INCOME) "实入" else "实扣"
                                    append("$act ${accountAmountText.ifBlank { "0" }} ${selectedAccount.currencyCode} · 汇率 $rateText")
                                } else if (needsTransferConversion) {
                                    append("到账 ${transferToAmountText.ifBlank { "0" }} ${selectedToAccount.currencyCode} · 汇率 $transferRateText")
                                } else if (baseHintText != null) {
                                    append(baseHintText)
                                }
                            }
                            Text(
                                text = conversionSummary,
                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp).tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (canEditRate) {
                                val isManual = manualAccountAmountMicros != null ||
                                    manualRateToAccountMicros != null ||
                                    manualToAmountMicros != null ||
                                    manualTransferRateMicros != null
                                Text(
                                    text = if (isManual) "已自定义" else "调汇率",
                                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // 3. 大视野主工作区（根据屏幕余量自适应撑开，流畅切换 5 大面板）
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                AnimatedContent(
                    targetState = activePanel,
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    label = "quick_record_workspace_panel"
                ) { panel ->
                    when (panel) {
                        RecordWorkspacePanel.CATEGORY -> {
                            when (txType) {
                                TransactionType.EXPENSE, TransactionType.INCOME -> {
                                    CategoryExplorerPanel(
                                        txType = txType,
                                        categories = categories,
                                        selectedCategoryId = selectedCategoryId,
                                        recentTransactions = recentTransactions,
                                        onSelectCategory = { selectedCategoryId = it },
                                        onCreateCategory = { entity ->
                                            onQuickCreateCategory?.invoke(entity)
                                                ?: viewModel.createCategoryAndReturnId(entity)
                                        },
                                        onOpenCategoryManager = onOpenCategoryManager,
                                        onRequestImeFocus = { imeInputFocused = true },
                                        onReleaseImeFocus = {
                                            imeInputFocused = false
                                            focusManager.clearFocus()
                                        },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                TransactionType.TRANSFER -> {
                                    TransferModePanel(
                                        accounts = accounts,
                                        selectedAccount = selectedAccount,
                                        selectedToAccount = selectedToAccount,
                                        onSelectFrom = { acc ->
                                            selectedAccountId = acc.id
                                            origCurrency = acc.currencyCode
                                            manualAccountAmountMicros = null
                                            manualRateToAccountMicros = null
                                            manualToAmountMicros = null
                                            if (toAccountId == acc.id) {
                                                toAccountId = accounts.firstOrNull { it.id != acc.id }?.id
                                            }
                                        },
                                        onSelectTo = { acc ->
                                            toAccountId = acc.id
                                            manualToAmountMicros = null
                                        },
                                        onSwap = {
                                            val oldFrom = selectedAccount
                                            val oldTo = selectedToAccount
                                            if (oldFrom != null && oldTo != null) {
                                                selectedAccountId = oldTo.id
                                                toAccountId = oldFrom.id
                                                origCurrency = oldTo.currencyCode
                                                manualAccountAmountMicros = null
                                                manualRateToAccountMicros = null
                                                manualToAmountMicros = null
                                            }
                                        },
                                        modifier = Modifier.verticalScroll(rememberScrollState())
                                    )
                                }
                                else -> {
                                    YimuCard(
                                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                        cornerRadius = 14.dp
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(14.dp),
                                            verticalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Text(
                                                text = "余额校准",
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                            Text(
                                                text = "${selectedAccount?.name ?: "未选择"} · ${selectedAccount?.currencyCode ?: origCurrency}",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        RecordWorkspacePanel.TAGS -> {
                            GroupedTagPickerPanel(
                                selectedTagNames = selectedTagNames,
                                availableTags = availableTags,
                                allTransactions = recentTransactions,
                                onToggleTag = { tagName ->
                                    val updated = if (tagName in selectedTagNames) {
                                        selectedTagNames.filterNot { it == tagName }
                                    } else {
                                        selectedTagNames + tagName
                                    }
                                    tags = TagTextCodec.format(updated)
                                },
                                onClearTags = { tags = "" },
                                onQuickCreateTag = { name, groupName, colorHex, iconKey ->
                                    tags = TagTextCodec.merge(tags, name)
                                    val nextSort = (availableTags.maxOfOrNull { it.sortOrder } ?: 280) + 10
                                    if (onQuickCreateTag != null && groupName == "自定义" && iconKey.isBlank()) {
                                        onQuickCreateTag.invoke(name, colorHex)
                                    } else {
                                        viewModel.createTagSuspend(
                                            TagEntity(
                                                name = name,
                                                groupName = groupName,
                                                colorHex = colorHex,
                                                sortOrder = nextSort,
                                                isSystem = false,
                                                icon = iconKey
                                            )
                                        )
                                    }
                                },
                                onDone = { activePanel = RecordWorkspacePanel.CATEGORY },
                                onRequestImeFocus = { imeInputFocused = true },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        RecordWorkspacePanel.ACCOUNT -> {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                PanelHeaderRow(
                                    title = if (txType == TransactionType.TRANSFER) "选择转出账户" else "选择结算账户",
                                    onDone = { activePanel = RecordWorkspacePanel.CATEGORY }
                                )
                                GroupedAccountPickerPanel(
                                    accounts = accounts,
                                    selectedAccountId = selectedAccountId,
                                    onSelect = { acc ->
                                        selectedAccountId = acc.id
                                        origCurrency = acc.currencyCode
                                        manualAccountAmountMicros = null
                                        manualRateToAccountMicros = null
                                        manualToAmountMicros = null
                                        if (txType == TransactionType.TRANSFER && toAccountId == acc.id) {
                                            toAccountId = accounts.firstOrNull { it.id != acc.id }?.id
                                        }
                                        activePanel = RecordWorkspacePanel.CATEGORY
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        RecordWorkspacePanel.DISCOUNT_FEE -> {
                            DiscountFeePanel(
                                txType = txType,
                                currencyCode = origCurrency,
                                currencySymbol = currencyInfo.symbol,
                                discountInput = discountInput,
                                onDiscountChange = { discountInput = it },
                                feeInput = feeInput,
                                onFeeChange = { feeInput = it },
                                expenseAmountIsActualPaid = expenseAmountIsActualPaid,
                                onExpenseModeChange = { expenseAmountIsActualPaid = it },
                                calc = discountFeeCalc,
                                onClear = {
                                    discountInput = ""
                                    feeInput = ""
                                },
                                onRequestImeFocus = { imeInputFocused = true },
                                onReleaseImeFocus = {
                                    imeInputFocused = false
                                    focusManager.clearFocus()
                                },
                                onDone = {
                                    focusManager.clearFocus()
                                    imeInputFocused = false
                                    activePanel = RecordWorkspacePanel.CATEGORY
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        RecordWorkspacePanel.DATE_TIME -> {
                            DateTimeQuickPanel(
                                timestampMillis = timestampMillis,
                                onUpdateTimestamp = { timestampMillis = it },
                                onOpenDatePicker = { showDatePicker = true },
                                onOpenTimePicker = { showTimePicker = true },
                                onDone = { activePanel = RecordWorkspacePanel.CATEGORY },
                                modifier = Modifier.fillMaxSize()
                            )
                        }

                        RecordWorkspacePanel.MORE -> {
                            MoreAttributesPanel(
                                txType = txType,
                                merchant = merchant,
                                onMerchantChange = { merchant = it },
                                reimburseStatus = reimburseStatus,
                                onReimburseChange = { reimburseStatus = it },
                                excludeFromStats = excludeFromStats,
                                onExcludeStatsChange = { excludeFromStats = it },
                                excludeFromBudget = excludeFromBudget,
                                onExcludeBudgetChange = { excludeFromBudget = it },
                                selectableLedgers = selectableLedgers,
                                selectedLedgerId = selectedLedgerId,
                                onOpenLedgerPicker = { showLedgerPicker = true },
                                attachmentPaths = attachmentPaths,
                                isAnalyzingReceipt = isAnalyzingReceipt,
                                onAddAttachment = openImagePicker,
                                onRemoveAttachment = { path ->
                                    attachmentPaths = attachmentPaths.filterNot { it == path }
                                },
                                onPreviewAttachment = { previewImagePath = it },
                                onAnalyzeReceipt = if (onAnalyzeReceiptImage != null) analyzeLastReceipt else null,
                                onRequestImeFocus = { imeInputFocused = true },
                                onDone = { activePanel = RecordWorkspacePanel.CATEGORY },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            // 4. 底部高频工作台（高价值属性胶囊 + 独立宽敞备注行 + 舒适键盘）
            CompactHairlineDivider(startIndent = 0.dp)

            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                contentPadding = PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "attr_account") {
                    WorkbenchAttrChip(
                        icon = Icons.Rounded.AccountBalanceWallet,
                        customLeading = selectedAccount?.let { acc ->
                            {
                                CartoonAccountIcon(
                                    iconKey = acc.icon,
                                    accountName = acc.name,
                                    colorHex = acc.colorHex,
                                    size = 16.dp
                                )
                            }
                        },
                        label = selectedAccount?.name ?: "选账户",
                        selected = activePanel == RecordWorkspacePanel.ACCOUNT || selectedAccount != null,
                        accentColor = selectedAccount?.let { Color(it.colorHex) } ?: MaterialTheme.colorScheme.error,
                        onClick = {
                            focusManager.clearFocus()
                            imeInputFocused = false
                            activePanel = if (activePanel == RecordWorkspacePanel.ACCOUNT) {
                                RecordWorkspacePanel.CATEGORY
                            } else {
                                RecordWorkspacePanel.ACCOUNT
                            }
                        },
                        modifier = Modifier.widthIn(max = 136.dp)
                    )
                }

                if (txType != TransactionType.ADJUST) {
                    item(key = "attr_discount_fee") {
                        val hasDiscountOrFee = discountMicros > 0L || feeMicros > 0L
                        val discountFeeChipLabel = when {
                            discountMicros > 0L && feeMicros > 0L ->
                                "惠${currencyInfo.symbol}${formatTrimmedMicros(discountMicros)}·费${currencyInfo.symbol}${formatTrimmedMicros(feeMicros)}"
                            discountMicros > 0L ->
                                "惠 ${currencyInfo.symbol}${formatTrimmedMicros(discountMicros)}"
                            feeMicros > 0L ->
                                "费 ${currencyInfo.symbol}${formatTrimmedMicros(feeMicros)}"
                            txType == TransactionType.INCOME -> "手续费"
                            else -> "优惠/手续费"
                        }
                        val discountFeeChipAccent = when {
                            discountFeeCalc.validationError != null -> MaterialTheme.colorScheme.error
                            discountMicros > 0L && feeMicros == 0L -> semantic.income
                            feeMicros > 0L && discountMicros == 0L -> semantic.warning
                            else -> MaterialTheme.colorScheme.primary
                        }
                        WorkbenchAttrChip(
                            icon = Icons.Rounded.LocalOffer,
                            label = discountFeeChipLabel,
                            selected = activePanel == RecordWorkspacePanel.DISCOUNT_FEE || hasDiscountOrFee,
                            accentColor = discountFeeChipAccent,
                            onClick = {
                                if (activePanel == RecordWorkspacePanel.DISCOUNT_FEE) {
                                    focusManager.clearFocus()
                                    imeInputFocused = false
                                    activePanel = RecordWorkspacePanel.CATEGORY
                                } else {
                                    activePanel = RecordWorkspacePanel.DISCOUNT_FEE
                                }
                            }
                        )
                    }
                }

                item(key = "attr_datetime") {
                    WorkbenchAttrChip(
                        icon = Icons.Rounded.Schedule,
                        label = formatSmartDateTimeChip(timestampMillis),
                        selected = activePanel == RecordWorkspacePanel.DATE_TIME,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            focusManager.clearFocus()
                            imeInputFocused = false
                            activePanel = if (activePanel == RecordWorkspacePanel.DATE_TIME) {
                                RecordWorkspacePanel.CATEGORY
                            } else {
                                RecordWorkspacePanel.DATE_TIME
                            }
                        }
                    )
                }

                item(key = "attr_tags") {
                    WorkbenchAttrChip(
                        icon = Icons.AutoMirrored.Rounded.Label,
                        label = if (selectedTagNames.isEmpty()) "标签" else "标签(${selectedTagNames.size})",
                        selected = activePanel == RecordWorkspacePanel.TAGS || selectedTagNames.isNotEmpty(),
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            focusManager.clearFocus()
                            imeInputFocused = false
                            activePanel = if (activePanel == RecordWorkspacePanel.TAGS) {
                                RecordWorkspacePanel.CATEGORY
                            } else {
                                RecordWorkspacePanel.TAGS
                            }
                        }
                    )
                }

                item(key = "attr_more") {
                    WorkbenchAttrChip(
                        icon = Icons.Rounded.Tune,
                        label = if (moreActiveCount == 0) "更多" else "更多($moreActiveCount)",
                        selected = activePanel == RecordWorkspacePanel.MORE || moreActiveCount > 0,
                        accentColor = MaterialTheme.colorScheme.primary,
                        onClick = {
                            focusManager.clearFocus()
                            imeInputFocused = false
                            activePanel = if (activePanel == RecordWorkspacePanel.MORE) {
                                RecordWorkspacePanel.CATEGORY
                            } else {
                                RecordWorkspacePanel.MORE
                            }
                        }
                    )
                }
            }

            // 已选标签 / 票据轻量摘要带（仅当非标签页且存在内容时展示，点标签直达标签页）
            AnimatedVisibility(
                visible = (activePanel != RecordWorkspacePanel.TAGS && selectedTagNames.isNotEmpty()) ||
                    (activePanel != RecordWorkspacePanel.MORE && attachmentPaths.isNotEmpty())
            ) {
                val tagColorMap = remember(availableTags) {
                    availableTags.associate { it.name to it.colorHex }
                }
                val tagIconMap = remember(availableTags) {
                    availableTags.associate { it.name to it.icon }
                }
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (activePanel != RecordWorkspacePanel.TAGS) {
                        items(selectedTagNames, key = { "sum_tag_$it" }) { tagName ->
                            val colorHex = tagColorMap[tagName] ?: RecordUsageRanker.stableFallbackColorHex(tagName)
                            TagBadgeChip(
                                name = tagName,
                                colorHex = colorHex,
                                selected = true,
                                compact = true,
                                onClick = { activePanel = RecordWorkspacePanel.TAGS },
                                iconKey = tagIconMap[tagName].orEmpty()
                            )
                        }
                    }

                    items(attachmentPaths, key = { "sum_img_$it" }) { path ->
                        Box(modifier = Modifier.size(26.dp)) {
                            ReceiptThumbnailImage(
                                path = path,
                                maxSizePx = 140,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { previewImagePath = path }
                            )
                        }
                    }

                    if (attachmentPaths.isNotEmpty() && onAnalyzeReceiptImage != null) {
                        item(key = "sum_ai_scan") {
                            GlassAdaptivePill(
                                selected = true,
                                accentTint = MaterialTheme.colorScheme.primary,
                                fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                                onClick = if (!isAnalyzingReceipt) analyzeLastReceipt else null,
                                modifier = Modifier
                                    .height(24.dp)
                                    .liquidGlassPress(enabled = !isAnalyzingReceipt, maxScale = 1.045f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    if (isAnalyzingReceipt) {
                                        CircularProgressIndicator(modifier = Modifier.size(10.dp), strokeWidth = 1.5.dp)
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AutoAwesome,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(11.dp)
                                        )
                                    }
                                    Text(
                                        text = if (isAnalyzingReceipt) "识别中" else "AI识图",
                                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 独立宽敞备注行 + 票据快捷图标
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isGlass && glass != null) glass.inputFill else MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(
                        width = if (isGlass) 0.75.dp else 0.5.dp,
                        color = if (isGlass && glass != null) glass.rimMid else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(36.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier.weight(1f),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (note.isEmpty()) {
                                Text(
                                    text = if (merchant.isNotBlank()) "备注（商户：$merchant）" else "添加备注…",
                                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 13.sp),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            BasicTextField(
                                value = note,
                                onValueChange = { note = it },
                                singleLine = true,
                                textStyle = MaterialTheme.typography.bodyMedium.copy(
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                ),
                                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                keyboardActions = KeyboardActions(
                                    onDone = {
                                        focusManager.clearFocus()
                                        imeInputFocused = false
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .onFocusChanged { imeInputFocused = it.isFocused }
                            )
                        }
                        if (note.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "清空备注",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .size(15.dp)
                                    .clip(CircleShape)
                                    .clickable { note = "" }
                            )
                        }
                    }
                }

                GlassAdaptiveSurface(
                    shape = RoundedCornerShape(10.dp),
                    elevated = attachmentPaths.isNotEmpty(),
                    tintColor = if (attachmentPaths.isNotEmpty()) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                    } else {
                        glass?.chipFill
                    },
                    fallbackColor = if (attachmentPaths.isNotEmpty()) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                    },
                    onClick = openImagePicker,
                    modifier = Modifier
                        .size(36.dp)
                        .liquidGlassPress(maxScale = 1.05f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = "小票图片",
                            tint = if (attachmentPaths.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            // 5. 舒适触控计算器键盘 / 完成栏
            CompactHairlineDivider(startIndent = 0.dp)

            if (showKeypad) {
                CompactCalculatorKeypad(
                    hasOperator = QuickExprEval.containsOperator(amountExpr),
                    onDigit = { d -> amountExpr = QuickExprEval.appendDigit(amountExpr, d) },
                    onDot = { amountExpr = QuickExprEval.appendDot(amountExpr) },
                    onOperator = { op -> amountExpr = QuickExprEval.appendOperator(amountExpr, op) },
                    onEquals = {
                        if (QuickExprEval.containsOperator(amountExpr)) {
                            val evaluated = QuickExprEval.evaluateAndFormat(
                                amountExpr,
                                CurrencyCatalog.find(origCurrency).minorDigits
                            )
                            if (evaluated != null) {
                                amountExpr = evaluated
                            } else {
                                viewModel.showMessage("算式格式有误")
                            }
                        }
                    },
                    onBackspace = {
                        if (amountExpr.isNotEmpty()) amountExpr = amountExpr.dropLast(1)
                    },
                    onClear = { amountExpr = "" },
                    onHideKeypad = null,
                    onSave = { saveWithMode(false) },
                    saveLabel = if (isEditMode) "保存" else "完成",
                    showSaveAndContinue = !isEditMode && !isRefundMode,
                    onSaveAndContinue = { saveWithMode(true) },
                    keyHeight = keypadKeyHeight
                )
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            if (isGlass && glass != null) glass.dockFill else MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!isEditMode && !isRefundMode) {
                        FilledTonalButton(
                            onClick = { saveWithMode(true) },
                            shape = RoundedCornerShape(11.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = Modifier.height(42.dp)
                        ) {
                            Text(
                                text = "再记一笔",
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Button(
                        onClick = { saveWithMode(false) },
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(42.dp)
                    ) {
                        Icon(Icons.Rounded.Check, null, modifier = Modifier.size(17.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(
                            text = if (isEditMode) "保存修改" else "完成记账",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            }

            SnackbarHost(
                hostState = localSnackbarHostState,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 56.dp, start = 16.dp, end = 16.dp)
            )
        }
    }

    previewImagePath?.let { path ->
        ReceiptZoomPreviewDialog(
            imagePath = path,
            onDismiss = { previewImagePath = null }
        )
    }

    if (showCurrencyPicker) {
        CurrencyPickerDialog(
            selectedCode = origCurrency,
            pinnedCodes = pinnedCurrencies,
            onSelect = { code ->
                origCurrency = code
                manualAccountAmountMicros = null
                manualRateToAccountMicros = null
                manualToAmountMicros = null
            },
            onDismiss = { showCurrencyPicker = false }
        )
    }

    if (showLedgerPicker) {
        LedgerPickerDialog(
            ledgers = selectableLedgers,
            selectedLedgerId = selectedLedgerId,
            onSelect = { ledger ->
                selectedLedgerId = ledger.id
                showLedgerPicker = false
            },
            onDismiss = { showLedgerPicker = false }
        )
    }

    if (showRateOverrideDialog && (needsSourceConversion || needsTransferConversion)) {
        ExchangeRateOverrideDialog(
            origCurrency = origCurrency,
            txType = txType,
            selectedAccount = selectedAccount,
            selectedToAccount = selectedToAccount,
            needsSourceConversion = needsSourceConversion,
            needsTransferConversion = needsTransferConversion,
            accountAmountText = accountAmountText,
            rateText = rateText,
            transferToAmountText = transferToAmountText,
            transferRateText = transferRateText,
            rateSource = preview?.rateSource,
            hasManualOverride = manualAccountAmountMicros != null ||
                manualRateToAccountMicros != null ||
                manualToAmountMicros != null ||
                manualTransferRateMicros != null,
            onAccountAmountChange = { input ->
                accountAmountText = input
                val parsed = MoneyAmount.parseToMicros(input)
                if (parsed != null && parsed > 0L) {
                    manualAccountAmountMicros = parsed
                    manualRateToAccountMicros = null
                }
            },
            onRateChange = { input ->
                rateText = input
                val parsedRate = MoneyAmount.parseRateToMicros(input)
                if (parsedRate != null && parsedRate > 0L) {
                    manualRateToAccountMicros = parsedRate
                    manualAccountAmountMicros = null
                }
            },
            onTransferToAmountChange = { input ->
                transferToAmountText = input
                val parsed = MoneyAmount.parseToMicros(input)
                if (parsed != null && parsed > 0L) {
                    manualToAmountMicros = parsed
                    manualTransferRateMicros = null
                }
            },
            onTransferRateChange = { input ->
                transferRateText = input
                val parsedRate = MoneyAmount.parseRateToMicros(input)
                if (parsedRate != null && parsedRate > 0L) {
                    manualTransferRateMicros = parsedRate
                    manualToAmountMicros = null
                }
            },
            onAccountAmountFocusChange = { editingAccountAmountField = it },
            onRateFocusChange = { editingRateField = it },
            onTransferToAmountFocusChange = { editingTransferToAmountField = it },
            onTransferRateFocusChange = { editingTransferRateField = it },
            onReset = {
                manualAccountAmountMicros = null
                manualRateToAccountMicros = null
                manualToAmountMicros = null
                manualTransferRateMicros = null
                editingAccountAmountField = false
                editingRateField = false
                editingTransferToAmountField = false
                editingTransferRateField = false
            },
            onDismiss = {
                editingAccountAmountField = false
                editingRateField = false
                editingTransferToAmountField = false
                editingTransferRateField = false
                showRateOverrideDialog = false
            }
        )
    }

    if (showDatePicker) {
        val zone = ZoneId.systemDefault()
        val currentLocalDateTime = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDateTime()
        YubraeCalendarDatePickerDialog(
            initialDate = currentLocalDateTime.toLocalDate(),
            title = "选择记账日期",
            onSelectDate = { pickedDate ->
                val combined = LocalDateTime.of(pickedDate, currentLocalDateTime.toLocalTime())
                timestampMillis = combined.atZone(zone).toInstant().toEpochMilli()
            },
            onDismiss = { showDatePicker = false }
        )
    }

    if (showTimePicker) {
        val zone = ZoneId.systemDefault()
        val currentLocalDateTime = Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDateTime()
        val timePickerState = rememberTimePickerState(
            initialHour = currentLocalDateTime.hour,
            initialMinute = currentLocalDateTime.minute,
            is24Hour = true
        )
        YubraeDialog(
            onDismissRequest = { showTimePicker = false },
            title = "选择时间",
            icon = Icons.Rounded.Schedule,
            confirmButton = {
                Button(
                    onClick = {
                        val combined = LocalDateTime.of(
                            currentLocalDateTime.toLocalDate(),
                            LocalTime.of(timePickerState.hour, timePickerState.minute)
                        )
                        timestampMillis = combined.atZone(zone).toInstant().toEpochMilli()
                        showTimePicker = false
                    },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("确定") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showTimePicker = false },
                    shape = RoundedCornerShape(12.dp)
                ) { Text("取消") }
            }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                contentAlignment = Alignment.Center
            ) {
                TimePicker(state = timePickerState)
            }
        }
    }

    if (showDeleteConfirm && existingTransaction != null) {
        ConfirmActionDialog(
            title = "删除这笔记录？",
            message = "删除后自动回滚账户余额，不可恢复。",
            confirmText = "确认删除",
            isDestructive = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteTransaction(existingTransaction.id, onSuccess = onDismiss)
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }
}

@Composable
private fun PanelHeaderRow(
    title: String,
    onDone: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold
        )
        GlassAdaptivePill(
            selected = false,
            accentTint = MaterialTheme.colorScheme.primary,
            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            onClick = onDone
        ) {
            Text(
                text = "返回分类",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun DiscountFeeFormulaPreviewBar(
    txType: String,
    origCurrency: String,
    hasEnteredAmount: Boolean,
    calc: DiscountFeeCalc,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = KairoTheme.semantic
    val isGlass = semantic.isLiquidGlass
    val errorMsg = calc.validationError
    if (errorMsg != null) {
        val barShape = RoundedCornerShape(9.dp)
        val errorContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 9.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = errorMsg,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "去修改",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        if (isGlass) {
            Surface(
                shape = barShape,
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.error,
                modifier = modifier
                    .liquidGlassPress(maxScale = 1.02f)
                    .clip(barShape)
                    .liquidGlassWithin(
                        shape = barShape,
                        active = true,
                        accentTint = MaterialTheme.colorScheme.error
                    )
                    .clickable(onClick = onClick),
                content = errorContent
            )
        } else {
            GlassAdaptiveSurface(
                shape = barShape,
                tintColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.70f),
                fallbackColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f),
                fallbackBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                onClick = onClick,
                modifier = modifier,
                content = errorContent
            )
        }
        return
    }

    val formulaText = if (!hasEnteredAmount) {
        "输入金额后自动核算"
    } else {
        when (txType) {
            TransactionType.TRANSFER -> {
                val outStr = MoneyAmount.format(calc.actualSubmitOrigMicros, origCurrency, showCurrencyCode = false)
                val toStr = MoneyAmount.format(calc.nominalMicros, origCurrency, showCurrencyCode = false)
                "实扣 $outStr → 到账 $toStr"
            }
            TransactionType.EXPENSE -> {
                val origStr = MoneyAmount.format(calc.nominalMicros, origCurrency, showCurrencyCode = false)
                val paidStr = MoneyAmount.format(calc.actualSubmitOrigMicros, origCurrency, showCurrencyCode = false)
                "原价 $origStr → 实付 $paidStr"
            }
            TransactionType.INCOME -> {
                val origStr = MoneyAmount.format(calc.nominalMicros, origCurrency, showCurrencyCode = false)
                val recvStr = MoneyAmount.format(calc.actualSubmitOrigMicros, origCurrency, showCurrencyCode = false)
                "原额 $origStr → 实收 $recvStr"
            }
            else -> ""
        }
    }

    val previewShape = RoundedCornerShape(9.dp)
    val previewRowContent: @Composable () -> Unit = {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 9.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = formulaText,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.5.sp).tabular(),
                color = if (hasEnteredAmount) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = if (hasEnteredAmount) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false
            )
            if (calc.discountMicros > 0L) {
                DiscountFeeNestedBadge(
                    text = "惠 ${MoneyAmount.format(calc.discountMicros, origCurrency, showCurrencyCode = false)}",
                    accentColor = semantic.income,
                    fallbackContainer = semantic.incomeContainer,
                    isGlass = isGlass
                )
            }
            if (calc.feeMicros > 0L) {
                DiscountFeeNestedBadge(
                    text = "费 ${MoneyAmount.format(calc.feeMicros, origCurrency, showCurrencyCode = false)}",
                    accentColor = semantic.warning,
                    fallbackContainer = semantic.warningContainer,
                    isGlass = isGlass
                )
            }
        }
    }

    if (isGlass) {
        Surface(
            shape = previewShape,
            color = Color.Transparent,
            modifier = modifier
                .liquidGlassPress(maxScale = 1.02f)
                .clip(previewShape)
                .liquidGlassWithin(shape = previewShape, active = false)
                .clickable(onClick = onClick)
        ) {
            previewRowContent()
        }
    } else {
        GlassAdaptiveSurface(
            shape = previewShape,
            fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f),
            fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            onClick = onClick,
            modifier = modifier
        ) {
            previewRowContent()
        }
    }
}

@Composable
private fun DiscountFeeNestedBadge(
    text: String,
    accentColor: Color,
    fallbackContainer: Color,
    isGlass: Boolean
) {
    val labelContent: @Composable () -> Unit = {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp).tabular(),
            color = accentColor,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
        )
    }
    if (isGlass) {
        Surface(
            shape = CircleShape,
            color = Color.Transparent,
            modifier = Modifier.liquidGlassWithin(
                shape = CircleShape,
                active = true,
                accentTint = accentColor
            ),
            content = labelContent
        )
    } else {
        GlassAdaptivePill(
            selected = true,
            accentTint = accentColor,
            fallbackColor = fallbackContainer,
            content = labelContent
        )
    }
}

@Composable
private fun DiscountFeePanel(
    txType: String,
    currencyCode: String,
    currencySymbol: String,
    discountInput: String,
    onDiscountChange: (String) -> Unit,
    feeInput: String,
    onFeeChange: (String) -> Unit,
    expenseAmountIsActualPaid: Boolean,
    onExpenseModeChange: (Boolean) -> Unit,
    calc: DiscountFeeCalc,
    onClear: () -> Unit,
    onRequestImeFocus: () -> Unit,
    onReleaseImeFocus: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val semantic = KairoTheme.semantic
    val showDiscount = txType != TransactionType.INCOME
    val hasAnyInput = discountInput.isNotEmpty() || feeInput.isNotEmpty()
    val isDiscountError = calc.validationError != null &&
        showDiscount &&
        !(txType == TransactionType.EXPENSE && expenseAmountIsActualPaid)
    val isFeeError = calc.validationError != null && !isDiscountError

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (txType == TransactionType.INCOME) "手续费" else "优惠与手续费",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (hasAnyInput) {
                    GlassAdaptivePill(
                        selected = true,
                        accentTint = MaterialTheme.colorScheme.error,
                        fallbackColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f),
                        onClick = onClear
                    ) {
                        Text(
                            text = "清空",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
                GlassAdaptivePill(
                    selected = true,
                    accentTint = MaterialTheme.colorScheme.primary,
                    fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                    onClick = {
                        focusManager.clearFocus()
                        onReleaseImeFocus()
                        onDone()
                    }
                ) {
                    Text(
                        text = "完成",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
        }

        GlassAdaptiveSurface(
            shape = RoundedCornerShape(14.dp),
            fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
            fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (showDiscount) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        OutlinedTextField(
                            value = discountInput,
                            onValueChange = { onDiscountChange(sanitizeDecimalInput(it)) },
                            label = {
                                Text(
                                    text = "优惠金额 ($currencyCode)",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            placeholder = {
                                Text(
                                    text = "0.00",
                                    style = MaterialTheme.typography.bodyMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                )
                            },
                            prefix = {
                                Text(
                                    text = currencySymbol,
                                    color = semantic.income,
                                    fontWeight = FontWeight.SemiBold
                                )
                            },
                            trailingIcon = if (discountInput.isNotEmpty()) {
                                {
                                    IconButton(
                                        onClick = { onDiscountChange("") },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "清空优惠金额",
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            } else {
                                null
                            },
                            singleLine = true,
                            isError = isDiscountError,
                            shape = RoundedCornerShape(12.dp),
                            colors = kairoOutlinedTextFieldColors(),
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = FontWeight.SemiBold
                            ).tabular(),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Decimal,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { if (it.isFocused) onRequestImeFocus() }
                        )
                        Text(
                            text = when {
                                txType == TransactionType.TRANSFER ->
                                    "例如充 50 优惠 2，到账 50、实扣 48（免单填 50）"
                                expenseAmountIsActualPaid ->
                                    "例如实付 48 优惠 2，自动还原原价 50"
                                else ->
                                    "例如原价 50 优惠 2，实付 48（免单填 50）"
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedTextField(
                        value = feeInput,
                        onValueChange = { onFeeChange(sanitizeDecimalInput(it)) },
                        label = {
                            Text(
                                text = "手续费 ($currencyCode)",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        placeholder = {
                            Text(
                                text = "0.00",
                                style = MaterialTheme.typography.bodyMedium.tabular(),
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        },
                        prefix = {
                            Text(
                                text = currencySymbol,
                                color = semantic.warning,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        trailingIcon = if (feeInput.isNotEmpty()) {
                            {
                                IconButton(
                                    onClick = { onFeeChange("") },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "清空手续费",
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        } else {
                            null
                        },
                        singleLine = true,
                        isError = isFeeError,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = MaterialTheme.typography.bodyLarge.copy(
                            fontWeight = FontWeight.SemiBold
                        ).tabular(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                onReleaseImeFocus()
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { if (it.isFocused) onRequestImeFocus() }
                    )
                    Text(
                        text = when (txType) {
                            TransactionType.TRANSFER ->
                                "例如提现 100 手续费 0.1，实扣 100.1、到账 100"
                            TransactionType.INCOME ->
                                "例如收款 100 手续费 0.6，实际入账 99.4"
                            else ->
                                "例如服务费/跨行费 0.5，计入实际支付金额"
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (txType == TransactionType.EXPENSE) {
                    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(
                            text = "上方金额计算方式",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val options = listOf(
                                Triple(false, "从金额减免/加收（默认）", 1.18f),
                                Triple(true, "上方金额已是实付", 1f)
                            )
                            val isGlass = KairoTheme.semantic.isLiquidGlass
                            options.forEach { (isActual, label, weight) ->
                                val selected = expenseAmountIsActualPaid == isActual
                                val optionShape = RoundedCornerShape(10.dp)
                                val optionContent: @Composable () -> Unit = {
                                    Box(
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (isGlass) {
                                    Surface(
                                        shape = optionShape,
                                        color = Color.Transparent,
                                        modifier = Modifier
                                            .weight(weight)
                                            .liquidGlassPress(maxScale = 1.025f)
                                            .clip(optionShape)
                                            .liquidGlassWithin(
                                                shape = optionShape,
                                                active = selected,
                                                accentTint = if (selected) MaterialTheme.colorScheme.primary else null
                                            )
                                            .clickable { onExpenseModeChange(isActual) },
                                        content = optionContent
                                    )
                                } else {
                                    GlassAdaptiveSurface(
                                        shape = optionShape,
                                        elevated = selected,
                                        tintColor = if (selected) MaterialTheme.colorScheme.primaryContainer else null,
                                        fallbackColor = if (selected) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.7f)
                                        },
                                        fallbackBorder = BorderStroke(
                                            width = if (selected) 1.dp else 0.5.dp,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                            }
                                        ),
                                        onClick = { onExpenseModeChange(isActual) },
                                        modifier = Modifier.weight(weight),
                                        content = optionContent
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DateTimeQuickPanel(
    timestampMillis: Long,
    onUpdateTimestamp: (Long) -> Unit,
    onOpenDatePicker: () -> Unit,
    onOpenTimePicker: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val zone = ZoneId.systemDefault()
    val currentTime = remember(timestampMillis) {
        Instant.ofEpochMilli(timestampMillis).atZone(zone).toLocalDateTime().toLocalTime()
    }
    val today = LocalTodayDate.current

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        PanelHeaderRow(title = "日期与时间", onDone = onDone)

        GlassAdaptiveSurface(
            shape = RoundedCornerShape(14.dp),
            elevated = true,
            fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
            fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "当前记账时间",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = KairoFormats.formatDateTime(timestampMillis),
                    style = MaterialTheme.typography.titleLarge.tabular(),
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        Text(
            text = "快捷切换",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val presets = listOf(
                "此刻" to { System.currentTimeMillis() },
                "今天" to { LocalDateTime.of(today, currentTime).atZone(zone).toInstant().toEpochMilli() },
                "昨天" to { LocalDateTime.of(today.minusDays(1), currentTime).atZone(zone).toInstant().toEpochMilli() },
                "前天" to { LocalDateTime.of(today.minusDays(2), currentTime).atZone(zone).toInstant().toEpochMilli() }
            )
            presets.forEach { (label, resolver) ->
                GlassAdaptivePill(
                    selected = false,
                    fallbackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    onClick = { onUpdateTimestamp(resolver()) }
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            FilledTonalButton(
                onClick = onOpenDatePicker,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.CalendarMonth, null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("自选日期")
            }
            FilledTonalButton(
                onClick = onOpenTimePicker,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Rounded.Schedule, null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("自选时间")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun rememberIsSystemImeVisible(): Boolean = WindowInsets.isImeVisible

@Composable
private fun MoreAttributesPanel(
    txType: String,
    merchant: String,
    onMerchantChange: (String) -> Unit,
    reimburseStatus: String,
    onReimburseChange: (String) -> Unit,
    excludeFromStats: Boolean,
    onExcludeStatsChange: (Boolean) -> Unit,
    excludeFromBudget: Boolean,
    onExcludeBudgetChange: (Boolean) -> Unit,
    selectableLedgers: List<LedgerEntity>,
    selectedLedgerId: Long,
    onOpenLedgerPicker: () -> Unit,
    attachmentPaths: List<String>,
    isAnalyzingReceipt: Boolean,
    onAddAttachment: () -> Unit,
    onRemoveAttachment: (String) -> Unit,
    onPreviewAttachment: (String) -> Unit,
    onAnalyzeReceipt: (() -> Unit)?,
    onRequestImeFocus: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current

    Column(
        modifier = modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        PanelHeaderRow(title = "商户、报销与高级设置", onDone = onDone)

        // 商户直输（无需二级 Dialog）
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "商户或交易对象",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            InlineSearchInputBar(
                query = merchant,
                onQueryChange = onMerchantChange,
                placeholder = "如：星巴克、京东超市、房东",
                leadingIcon = Icons.Rounded.Storefront,
                onFocusGained = onRequestImeFocus,
                onDone = { focusManager.clearFocus() },
                height = 38.dp
            )
        }

        if (txType == TransactionType.EXPENSE) {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = "报销状态",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        ReimburseStatus.NONE to "不报销",
                        ReimburseStatus.PENDING to "待报销",
                        ReimburseStatus.REIMBURSED to "已报销"
                    ).forEach { (code, label) ->
                        val selected = reimburseStatus == code
                        GlassAdaptiveSurface(
                            shape = RoundedCornerShape(10.dp),
                            elevated = selected,
                            tintColor = if (selected) MaterialTheme.colorScheme.primaryContainer else null,
                            fallbackColor = if (selected) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            fallbackBorder = BorderStroke(
                                width = if (selected) 1.dp else 0.5.dp,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                                }
                            ),
                            onClick = { onReimburseChange(code) },
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        GlassAdaptiveSurface(
            shape = RoundedCornerShape(12.dp),
            fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
            fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                CompactSwitchRow(
                    title = "不计入收支统计",
                    detail = "常见于转账垫付、内部资金调拨",
                    checked = excludeFromStats,
                    onCheckedChange = onExcludeStatsChange
                )
                CompactHairlineDivider(startIndent = 0.dp)
                CompactSwitchRow(
                    title = "不计入预算消耗",
                    detail = "保留账单明细，但不扣减月度预算",
                    checked = excludeFromBudget,
                    onCheckedChange = onExcludeBudgetChange
                )
            }
        }

        if (selectableLedgers.size > 1) {
            val currentLedger = selectableLedgers.firstOrNull { it.id == selectedLedgerId }
            GlassAdaptiveSurface(
                shape = RoundedCornerShape(12.dp),
                fallbackColor = MaterialTheme.colorScheme.surfaceContainerLow,
                fallbackBorder = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
                onClick = onOpenLedgerPicker,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = currentLedger?.let { KairoIcons.ledgerIcon(it.icon) }
                            ?: Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = currentLedger?.let { Color(it.colorHex) } ?: MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "所属账本",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = currentLedger?.name ?: "默认账本",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        // 小票附件与 AI 识图管理
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "票据照片 (${attachmentPaths.size})",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (attachmentPaths.isNotEmpty() && onAnalyzeReceipt != null) {
                        FilledTonalButton(
                            onClick = onAnalyzeReceipt,
                            enabled = !isAnalyzingReceipt,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp)
                        ) {
                            if (isAnalyzingReceipt) {
                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.6.dp)
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(13.dp))
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isAnalyzingReceipt) "识别中" else "AI识图填单", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    FilledTonalButton(
                        onClick = onAddAttachment,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        modifier = Modifier.height(30.dp)
                    ) {
                        Icon(Icons.Rounded.Add, null, modifier = Modifier.size(13.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("添加图片", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            if (attachmentPaths.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(attachmentPaths, key = { "more_img_$it" }) { path ->
                        Box(modifier = Modifier.size(56.dp)) {
                            ReceiptThumbnailImage(
                                path = path,
                                maxSizePx = 220,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { onPreviewAttachment(path) }
                            )
                            Surface(
                                shape = CircleShape,
                                color = Color.Black.copy(alpha = 0.65f),
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(16.dp)
                                    .clickable { onRemoveAttachment(path) }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "移除图片",
                                        tint = Color.White,
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferModePanel(
    accounts: List<AccountEntity>,
    selectedAccount: AccountEntity?,
    selectedToAccount: AccountEntity?,
    onSelectFrom: (AccountEntity) -> Unit,
    onSelectTo: (AccountEntity) -> Unit,
    onSwap: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TransferSummaryTile(
                title = "转出账户",
                account = selectedAccount,
                modifier = Modifier.weight(1f)
            )
            GlassAdaptivePill(
                selected = true,
                accentTint = MaterialTheme.colorScheme.primary,
                fallbackColor = MaterialTheme.colorScheme.primaryContainer,
                fallbackBorder = BorderStroke(0.6.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                onClick = if (selectedAccount != null && selectedToAccount != null) onSwap else null,
                modifier = Modifier.size(36.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.SwapHoriz,
                        contentDescription = "互换账户",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
            TransferSummaryTile(
                title = "转入账户",
                account = selectedToAccount,
                modifier = Modifier.weight(1f)
            )
        }

        if (accounts.size < 2) {
            Text(
                text = "至少需要 2 个账户才能记录转账",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        } else {
            TransferAccountRow(
                label = "选择转出",
                accounts = accounts,
                selectedId = selectedAccount?.id,
                onSelect = onSelectFrom
            )
            TransferAccountRow(
                label = "选择转入",
                accounts = accounts.filter { it.id != selectedAccount?.id },
                selectedId = selectedToAccount?.id,
                onSelect = onSelectTo
            )
        }
    }
}

@Composable
private fun TransferSummaryTile(
    title: String,
    account: AccountEntity?,
    modifier: Modifier = Modifier
) {
    val accent = account?.let { Color(it.colorHex) } ?: MaterialTheme.colorScheme.onSurfaceVariant
    YimuCard(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        cornerRadius = 12.dp
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (account != null) {
                    CartoonAccountIcon(
                        iconKey = account.icon,
                        accountName = account.name,
                        colorHex = account.colorHex,
                        size = 26.dp
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = account?.name ?: "请选择",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (account != null) MaterialTheme.colorScheme.onSurface else accent,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (account != null) {
                        Text(
                            text = account.currencyCode,
                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TransferAccountRow(
    label: String,
    accounts: List<AccountEntity>,
    selectedId: Long?,
    onSelect: (AccountEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(accounts, key = { it.id }) { acc ->
                val selected = acc.id == selectedId
                val accColor = Color(acc.colorHex)
                GlassAdaptivePill(
                    selected = selected,
                    accentTint = accColor,
                    fallbackColor = if (selected) accColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainerLow,
                    fallbackBorder = BorderStroke(
                        width = if (selected) 1.dp else 0.5.dp,
                        color = if (selected) accColor else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                    ),
                    onClick = { onSelect(acc) },
                    modifier = Modifier.height(32.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        CartoonAccountIcon(
                            iconKey = acc.icon,
                            accountName = acc.name,
                            colorHex = acc.colorHex,
                            size = 18.dp
                        )
                        Text(
                            text = "${acc.name} · ${acc.currencyCode}",
                            style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.5.sp),
                            color = if (selected) accColor else MaterialTheme.colorScheme.onSurface,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WorkbenchAttrChip(
    icon: ImageVector?,
    label: String,
    selected: Boolean,
    accentColor: Color = MaterialTheme.colorScheme.primary,
    customLeading: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgColor = if (selected) {
        accentColor.copy(alpha = 0.13f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.72f)
    }
    val fgColor = if (selected) accentColor else MaterialTheme.colorScheme.onSurfaceVariant
    val border = if (selected) {
        BorderStroke(0.8.dp, accentColor.copy(alpha = 0.45f))
    } else {
        BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f))
    }
    GlassAdaptivePill(
        selected = selected,
        accentTint = accentColor,
        fallbackColor = bgColor,
        fallbackBorder = border,
        onClick = onClick,
        modifier = modifier
            .height(30.dp)
            .liquidGlassPress(maxScale = 1.045f)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally)
        ) {
            if (customLeading != null) {
                customLeading()
            } else if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = fgColor,
                    modifier = Modifier.size(13.5.dp)
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = if (selected) accentColor else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LedgerPickerDialog(
    ledgers: List<LedgerEntity>,
    selectedLedgerId: Long,
    onSelect: (LedgerEntity) -> Unit,
    onDismiss: () -> Unit
) {
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = "选择账本",
        icon = Icons.AutoMirrored.Rounded.MenuBook,
        confirmButton = {
            TextButton(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) { Text("关闭") }
        }
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(ledgers, key = { it.id }) { ledger ->
                val isSelected = ledger.id == selectedLedgerId
                val ledgerColor = Color(ledger.colorHex)
                GlassAdaptiveSurface(
                    shape = RoundedCornerShape(12.dp),
                    elevated = isSelected,
                    tintColor = if (isSelected) ledgerColor.copy(alpha = 0.14f) else null,
                    fallbackColor = if (isSelected) {
                        ledgerColor.copy(alpha = 0.14f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    fallbackBorder = if (isSelected) BorderStroke(1.dp, ledgerColor.copy(alpha = 0.6f)) else null,
                    onClick = { onSelect(ledger) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = KairoIcons.ledgerIcon(ledger.icon),
                            contentDescription = null,
                            tint = ledgerColor,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = ledger.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isSelected) ledgerColor else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "已选中",
                                tint = ledgerColor,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExchangeRateOverrideDialog(
    origCurrency: String,
    txType: String,
    selectedAccount: AccountEntity?,
    selectedToAccount: AccountEntity?,
    needsSourceConversion: Boolean,
    needsTransferConversion: Boolean,
    accountAmountText: String,
    rateText: String,
    transferToAmountText: String,
    transferRateText: String,
    rateSource: String?,
    hasManualOverride: Boolean,
    onAccountAmountChange: (String) -> Unit,
    onRateChange: (String) -> Unit,
    onTransferToAmountChange: (String) -> Unit,
    onTransferRateChange: (String) -> Unit,
    onAccountAmountFocusChange: (Boolean) -> Unit,
    onRateFocusChange: (Boolean) -> Unit,
    onTransferToAmountFocusChange: (Boolean) -> Unit,
    onTransferRateFocusChange: (Boolean) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    YubraeDialog(
        onDismissRequest = onDismiss,
        title = "汇率与折算",
        icon = Icons.Rounded.CurrencyExchange,
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(12.dp)
            ) { Text("确定") }
        },
        dismissButton = if (hasManualOverride) {
            {
                TextButton(
                    onClick = onReset,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("重置汇率")
                }
            }
        } else {
            null
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (needsSourceConversion && selectedAccount != null) {
                val acctCode = selectedAccount.currencyCode
                val actionLabel = if (txType == TransactionType.INCOME) "实际入账($acctCode)" else "实际扣款($acctCode)"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = accountAmountText,
                        onValueChange = onAccountAmountChange,
                        label = { Text(actionLabel, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        colors = kairoOutlinedTextFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                        modifier = Modifier
                            .weight(1.1f)
                            .onFocusChanged { onAccountAmountFocusChange(it.isFocused) }
                    )
                    OutlinedTextField(
                        value = rateText,
                        onValueChange = onRateChange,
                        label = { Text("1 $origCurrency → $acctCode", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        colors = kairoOutlinedTextFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                        modifier = Modifier
                            .weight(0.9f)
                            .onFocusChanged { onRateFocusChange(it.isFocused) }
                    )
                }
                val rateSourceLabel = when (rateSource) {
                    "MANUAL_AMOUNT" -> "按实扣金额反算"
                    "MANUAL_RATE" -> "手动汇率"
                    else -> "市场参考汇率"
                }
                Text(
                    text = rateSourceLabel,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (needsTransferConversion && selectedToAccount != null) {
                val toCode = selectedToAccount.currencyCode
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = transferToAmountText,
                        onValueChange = onTransferToAmountChange,
                        label = { Text("转入到账($toCode)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        colors = kairoOutlinedTextFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                        modifier = Modifier
                            .weight(1.1f)
                            .onFocusChanged { onTransferToAmountFocusChange(it.isFocused) }
                    )
                    OutlinedTextField(
                        value = transferRateText,
                        onValueChange = onTransferRateChange,
                        label = { Text("1 $origCurrency → $toCode", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        colors = kairoOutlinedTextFieldColors(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.bodyLarge.tabular(),
                        modifier = Modifier
                            .weight(0.9f)
                            .onFocusChanged { onTransferRateFocusChange(it.isFocused) }
                    )
                }
            }
        }
    }
}
