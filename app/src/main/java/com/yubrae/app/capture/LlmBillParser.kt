package com.yubrae.app.capture

import com.yubrae.app.core.contract.CaptureInput
import com.yubrae.app.core.contract.ParsedBillDraft
import com.yubrae.app.core.model.CurrencyCatalog
import com.yubrae.app.core.model.MoneyAmount
import com.yubrae.app.data.db.AccountEntity
import com.yubrae.app.data.db.CategoryEntity
import com.yubrae.app.data.db.TagTextCodec
import com.yubrae.app.data.db.TransactionType
import com.yubrae.app.data.prefs.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale

/**
 * OpenAI 兼容大模型兜底解析器（纯 JVM 可测）。
 */
class LlmBillParser(
    private val okHttpClient: OkHttpClient,
    private val localRuleParser: LocalRuleParser = LocalRuleParser()
) {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun parse(
        input: CaptureInput,
        settings: AppSettings,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): Result<ParsedBillDraft?> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = buildChatCompletionsUrl(settings.llmBaseUrl)
            validateSettings(settings, endpoint)

            val systemPrompt = buildSystemPrompt(accounts, categories)
            val userPrompt = buildString {
                appendLine("请解析以下捕获消息，若非真实资金动账请返回 {\"isTransaction\": false}：")
                appendLine("渠道: ${input.channel}")
                appendLine("来源包名/发件人: ${input.sourcePackage}")
                appendLine("标题: ${input.title}")
                appendLine("正文: ${input.content}")
            }

            val payload = buildJsonObject {
                put("model", settings.llmModel.ifBlank { "gpt-4o-mini" })
                put("temperature", 0.1)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", userPrompt)
                    })
                })
            }.toString()

            val responseText = executeChatRequest(endpoint, settings.llmApiKey, payload)
            val content = extractAssistantContent(responseText)
            extractBillDraftFromContent(
                rawContent = content,
                timestamp = input.timestamp,
                accounts = accounts,
                categories = categories,
                sourcePackage = input.sourcePackage,
                sourceContextText = "${input.title}\n${input.content}".trim()
            )
        }
    }

    suspend fun testConnection(settings: AppSettings): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val endpoint = buildChatCompletionsUrl(settings.llmBaseUrl)
            validateSettings(settings, endpoint)

            val payload = buildJsonObject {
                put("model", settings.llmModel.ifBlank { "gpt-4o-mini" })
                put("temperature", 0.0)
                put("max_tokens", 16)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", "Reply with OK only.")
                    })
                })
            }.toString()

            val responseText = executeChatRequest(endpoint, settings.llmApiKey, payload)
            val reply = extractAssistantContent(responseText).trim()
            val modelName = settings.llmModel.ifBlank { "default" }
            "连接成功 ($modelName): ${reply.take(60).ifBlank { "OK" }}"
        }
    }

    /**
     * 一句话语音/自然语言多笔拆单解析：支持输出 JSON 数组或 {"items":[...]}，并还原昨日/前天/今天相对日期。
     */
    suspend fun parseNaturalLanguageBatch(
        text: String,
        settings: AppSettings,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<List<ParsedBillDraft>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanText = text.trim()
            if (cleanText.isEmpty()) return@runCatching emptyList()

            val endpoint = buildChatCompletionsUrl(settings.llmBaseUrl)
            validateSettings(settings, endpoint)

            val systemPrompt = buildBatchSystemPrompt(accounts, categories)
            val userPrompt = "请将以下口语或文本拆解为记账明细 JSON 数组：\n$cleanText"

            val payload = buildJsonObject {
                put("model", settings.llmModel.ifBlank { "gpt-4o-mini" })
                put("temperature", 0.1)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", userPrompt)
                    })
                })
            }.toString()

            val responseText = executeChatRequest(endpoint, settings.llmApiKey, payload)
            val content = extractAssistantContent(responseText)
            extractBatchDraftsFromContent(
                rawContent = content,
                nowMillis = nowMillis,
                accounts = accounts,
                categories = categories,
                sourceContextText = cleanText
            )
        }
    }

    /**
     * 多模态 Vision 小票/账单截图识别：遵循 OpenAI Chat Completions image_url data URI 格式。
     */
    suspend fun parseReceiptImage(
        imageBase64: String,
        mimeType: String,
        settings: AppSettings,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        nowMillis: Long = System.currentTimeMillis()
    ): Result<ParsedBillDraft?> = withContext(Dispatchers.IO) {
        runCatching {
            require(imageBase64.isNotBlank()) { "图片数据不能为空" }
            val cleanMime = mimeType.trim().ifBlank { "image/jpeg" }
            val endpoint = buildChatCompletionsUrl(settings.llmBaseUrl)
            validateSettings(settings, endpoint)

            val systemPrompt = buildVisionSystemPrompt(accounts, categories)
            val payload = buildJsonObject {
                put("model", settings.llmModel.ifBlank { "gpt-4o-mini" })
                put("temperature", 0.1)
                put("messages", buildJsonArray {
                    add(buildJsonObject {
                        put("role", "system")
                        put("content", systemPrompt)
                    })
                    add(buildJsonObject {
                        put("role", "user")
                        put("content", buildJsonArray {
                            add(buildJsonObject {
                                put("type", "text")
                                put("text", "请识别这张小票、购物收据或支付凭证图片中的真实交易信息，若无法识别或非账单请返回 {\"isTransaction\": false}：")
                            })
                            add(buildJsonObject {
                                put("type", "image_url")
                                put("image_url", buildJsonObject {
                                    put("url", "data:$cleanMime;base64,$imageBase64")
                                })
                            })
                        })
                    })
                })
            }.toString()

            val responseText = executeChatRequest(endpoint, settings.llmApiKey, payload)
            val content = extractAssistantContent(responseText)
            extractBillDraftFromContent(
                rawContent = content,
                timestamp = nowMillis,
                accounts = accounts,
                categories = categories,
                parserUsed = "LLM_VISION"
            )
        }
    }

    /**
     * AI 语音转写（WAV）：优先走 OpenAI 兼容 /audio/transcriptions，
     * 若接口或模型不支持（HTTP 400/404/405/415/422 或路径/模型不支持）则自动回退至多模态 /chat/completions input_audio。
     */
    suspend fun transcribeAudioWav(
        wavBytes: ByteArray,
        settings: AppSettings
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            require(wavBytes.isNotEmpty()) { "录音数据为空，无法进行 AI 语音转写" }

            val transcriptionsEndpoint = buildAudioTranscriptionsUrl(settings.llmBaseUrl)
            validateSettings(settings, transcriptionsEndpoint)

            val modelName = settings.llmModel.ifBlank { "gpt-4o-mini" }
            val primaryAttempt = executeMultipartAudioTranscription(
                endpoint = transcriptionsEndpoint,
                apiKey = settings.llmApiKey,
                wavBytes = wavBytes
            )
            if (primaryAttempt.text != null) {
                return@runCatching primaryAttempt.text
            }

            if (!primaryAttempt.shouldFallback) {
                throw IllegalStateException(
                    buildFriendlyAudioErrorMessage(
                        modelName = modelName,
                        reason = primaryAttempt.errorDetail,
                        bothFailed = false
                    )
                )
            }

            val chatEndpoint = buildChatCompletionsUrl(settings.llmBaseUrl)
            val fallbackText = runCatching {
                executeChatAudioTranscription(
                    endpoint = chatEndpoint,
                    settings = settings,
                    wavBytes = wavBytes
                )
            }.getOrElse { err ->
                throw IllegalStateException(
                    buildFriendlyAudioErrorMessage(
                        modelName = modelName,
                        reason = err.message ?: primaryAttempt.errorDetail,
                        bothFailed = true
                    ),
                    err
                )
            }
            fallbackText
        }
    }

    internal fun buildAudioTranscriptionsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "LLM Base URL 不能为空" }
        if (trimmed.endsWith("/audio/transcriptions", ignoreCase = true)) {
            return trimmed
        }
        val normalizedBase = if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
            trimmed.dropLast("/chat/completions".length).trimEnd('/')
        } else {
            trimmed
        }
        require(normalizedBase.isNotEmpty()) { "LLM Base URL 不能为空" }
        return "$normalizedBase/audio/transcriptions"
    }

    internal fun buildChatCompletionsUrl(baseUrl: String): String {
        val trimmed = baseUrl.trim().trimEnd('/')
        require(trimmed.isNotEmpty()) { "LLM Base URL 不能为空" }
        return if (trimmed.endsWith("/chat/completions", ignoreCase = true)) {
            trimmed
        } else {
            "$trimmed/chat/completions"
        }
    }

    private fun validateSettings(settings: AppSettings, endpoint: String) {
        val isLocal = endpoint.contains("127.0.0.1") || endpoint.contains("localhost")
        if (settings.llmApiKey.isBlank() && !isLocal) {
            throw IllegalStateException("请先配置 LLM API Key")
        }
    }

    private fun executeChatRequest(endpoint: String, apiKey: String, jsonBody: String): String {
        val requestBuilder = Request.Builder()
            .url(endpoint)
            .header("Content-Type", "application/json")
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))

        if (apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }

        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = extractErrorMessage(rawBody).ifBlank { response.message }
                throw IllegalStateException("HTTP ${response.code}: $detail")
            }
            if (rawBody.isBlank()) {
                throw IllegalStateException("LLM 返回空响应体")
            }
            return rawBody
        }
    }

    private data class AudioTranscriptionAttempt(
        val text: String?,
        val shouldFallback: Boolean,
        val errorDetail: String
    )

    private fun executeMultipartAudioTranscription(
        endpoint: String,
        apiKey: String,
        wavBytes: ByteArray
    ): AudioTranscriptionAttempt {
        val multipartBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart(
                "file",
                "speech.wav",
                wavBytes.toRequestBody(WAV_MEDIA_TYPE)
            )
            .addFormDataPart("model", "whisper-1")
            .build()

        val requestBuilder = Request.Builder()
            .url(endpoint)
            .post(multipartBody)

        if (apiKey.isNotBlank()) {
            requestBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }

        okHttpClient.newCall(requestBuilder.build()).execute().use { response ->
            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val detail = extractErrorMessage(rawBody).ifBlank { response.message }
                val message = "HTTP ${response.code}: $detail"
                return AudioTranscriptionAttempt(
                    text = null,
                    shouldFallback = shouldFallbackToAudioChat(response.code, detail),
                    errorDetail = message
                )
            }

            return parseTranscriptionResponseBody(rawBody)
        }
    }

    private fun parseTranscriptionResponseBody(rawBody: String): AudioTranscriptionAttempt {
        val trimmed = rawBody.trim()
        if (trimmed.isEmpty()) {
            return AudioTranscriptionAttempt(
                text = null,
                shouldFallback = false,
                errorDetail = "未识别到清晰语音内容"
            )
        }

        if (trimmed.startsWith("{")) {
            val parsedObj = runCatching { json.parseToJsonElement(trimmed).jsonObject }.getOrNull()
            if (parsedObj != null) {
                val errorNode = parsedObj["error"]
                val textNode = parsedObj["text"] as? JsonPrimitive
                if (errorNode != null && textNode == null) {
                    val detail = extractErrorMessage(trimmed).ifBlank { "接口返回异常" }
                    return AudioTranscriptionAttempt(
                        text = null,
                        shouldFallback = shouldFallbackToAudioChat(200, detail),
                        errorDetail = detail
                    )
                }
                if (textNode != null) {
                    val transcribed = textNode.contentOrNull?.trim().orEmpty()
                    return if (transcribed.isNotEmpty()) {
                        AudioTranscriptionAttempt(text = transcribed, shouldFallback = false, errorDetail = "")
                    } else {
                        AudioTranscriptionAttempt(
                            text = null,
                            shouldFallback = false,
                            errorDetail = "未识别到清晰语音内容"
                        )
                    }
                }
                return AudioTranscriptionAttempt(
                    text = null,
                    shouldFallback = true,
                    errorDetail = "转写响应缺少 text 字段"
                )
            }
        }

        return AudioTranscriptionAttempt(text = trimmed, shouldFallback = false, errorDetail = "")
    }

    private fun executeChatAudioTranscription(
        endpoint: String,
        settings: AppSettings,
        wavBytes: ByteArray
    ): String {
        val base64Audio = Base64.getEncoder().encodeToString(wavBytes)
        val payload = buildJsonObject {
            put("model", settings.llmModel.ifBlank { "gpt-4o-mini" })
            put("temperature", 0.0)
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", "system")
                    put(
                        "content",
                        "你是精准的中文记账语音转写助手。请将音频原样转写为纯文本，保留金额数字、时间词和商户名称，只输出转写结果本身，不要添加解释或多余说明。"
                    )
                })
                add(buildJsonObject {
                    put("role", "user")
                    put("content", buildJsonArray {
                        add(buildJsonObject {
                            put("type", "text")
                            put("text", "请将这段记账语音准确转写为中文纯文本，只输出转写文字：")
                        })
                        add(buildJsonObject {
                            put("type", "input_audio")
                            put("input_audio", buildJsonObject {
                                put("data", base64Audio)
                                put("format", "wav")
                            })
                        })
                    })
                })
            })
        }.toString()

        val responseText = executeChatRequest(endpoint, settings.llmApiKey, payload)
        val content = extractAssistantContent(responseText).trim()
        if (content.isEmpty()) {
            throw IllegalStateException("未识别到清晰语音内容")
        }
        return content
    }

    private fun shouldFallbackToAudioChat(statusCode: Int, detail: String): Boolean {
        if (statusCode in AUDIO_FALLBACK_STATUS_CODES) return true
        if (statusCode == 401 || statusCode == 429) return false
        val lower = detail.lowercase(Locale.ROOT)
        return AUDIO_UNSUPPORTED_HINTS.any { lower.contains(it) }
    }

    private fun buildFriendlyAudioErrorMessage(
        modelName: String,
        reason: String,
        bothFailed: Boolean
    ): String {
        val cleanReason = reason.trim().ifBlank { "接口暂不支持音频输入" }
        return if (cleanReason == "未识别到清晰语音内容") {
            "未识别到清晰语音内容，请靠近麦克风重试或改用键盘语音输入"
        } else if (cleanReason.startsWith("HTTP 401")) {
            "AI 语音转写鉴权失败（$cleanReason），请检查 API Key 是否有效，或改用键盘语音输入"
        } else if (bothFailed) {
            "AI 语音转写失败：当前模型（$modelName）或接口可能不支持音频输入（$cleanReason）。建议切换支持语音或多模态的模型（如 OpenAI / Gemini），或直接使用键盘语音输入。"
        } else {
            "AI 语音转写失败（$cleanReason）。建议切换支持语音或多模态的模型（如 OpenAI / Gemini），或改用键盘语音输入。"
        }
    }

    private fun extractErrorMessage(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return runCatching {
            val root = json.parseToJsonElement(rawBody).jsonObject
            root["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull
                ?: root["message"]?.jsonPrimitive?.contentOrNull
                ?: rawBody.take(180)
        }.getOrDefault(rawBody.take(180))
    }

    private fun extractAssistantContent(rawResponseBody: String): String {
        val root = json.parseToJsonElement(rawResponseBody).jsonObject
        val choices = root["choices"]?.jsonArray
            ?: throw IllegalStateException("LLM 响应缺少 choices 字段")
        if (choices.isEmpty()) {
            throw IllegalStateException("LLM 响应 choices 为空")
        }
        val messageObj = choices[0].jsonObject["message"]?.jsonObject
            ?: throw IllegalStateException("LLM 响应缺少 message 字段")
        val contentElem = messageObj["content"]
            ?: throw IllegalStateException("LLM 响应内容为空")
        val extracted = when (contentElem) {
            is JsonPrimitive -> contentElem.contentOrNull
            is JsonArray -> contentElem.mapNotNull { part ->
                (part as? JsonObject)?.get("text")?.let { (it as? JsonPrimitive)?.contentOrNull }
            }.joinToString("\n").ifBlank { null }
            else -> null
        }
        return extracted ?: throw IllegalStateException("LLM 响应内容为空")
    }

    internal fun extractBillDraftFromContent(
        rawContent: String,
        timestamp: Long,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        parserUsed: String = "LLM",
        sourcePackage: String = "",
        sourceContextText: String = ""
    ): ParsedBillDraft? {
        val jsonSnippet = extractJsonObject(rawContent)
            ?: throw IllegalStateException("无法从 LLM 输出中提取 JSON 对象: ${rawContent.take(120)}")
        val obj = json.parseToJsonElement(jsonSnippet).jsonObject
        return parseDraftObject(
            obj = obj,
            defaultTimestamp = timestamp,
            accounts = accounts,
            categories = categories,
            parserUsed = parserUsed,
            sourcePackage = sourcePackage,
            sourceContextText = sourceContextText
        )
    }

    internal fun extractBatchDraftsFromContent(
        rawContent: String,
        nowMillis: Long,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        sourceContextText: String = ""
    ): List<ParsedBillDraft> {
        val jsonSnippet = extractFirstJsonArrayOrObject(rawContent)
            ?: throw IllegalStateException("无法从 LLM 输出中提取 JSON 数组或对象: ${rawContent.take(120)}")
        val element: JsonElement = json.parseToJsonElement(jsonSnippet)
        val itemObjects: List<JsonObject> = when (element) {
            is JsonArray -> element.mapNotNull { it as? JsonObject }
            is JsonObject -> {
                val isTx = (element["isTransaction"] as? JsonPrimitive)?.booleanOrNull
                if (isTx == false) return emptyList()
                val arr = (element["items"] ?: element["bills"] ?: element["transactions"] ?: element["records"]) as? JsonArray
                when {
                    arr != null -> arr.mapNotNull { it as? JsonObject }
                    element.containsKey("amount") -> listOf(element)
                    else -> emptyList()
                }
            }
            else -> emptyList()
        }
        if (itemObjects.isEmpty()) return emptyList()

        val drafts = mutableListOf<ParsedBillDraft>()
        for (item in itemObjects) {
            val offsetDays = primitiveInt(item, "timestampOffsetDays") ?: 0
            val itemTimestamp = resolveRelativeTimestamp(nowMillis, offsetDays)
            val parsed = parseDraftObject(
                obj = item,
                defaultTimestamp = itemTimestamp,
                accounts = accounts,
                categories = categories,
                parserUsed = "LLM_SMART_BATCH",
                sourceContextText = if (itemObjects.size == 1) sourceContextText else ""
            )
            if (parsed != null) {
                drafts.add(parsed)
            }
        }
        return drafts
    }

    private fun parseDraftObject(
        obj: JsonObject,
        defaultTimestamp: Long,
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>,
        parserUsed: String,
        sourcePackage: String = "",
        sourceContextText: String = ""
    ): ParsedBillDraft? {
        val isTx = (obj["isTransaction"] as? JsonPrimitive)?.booleanOrNull ?: true
        if (!isTx) return null

        val rawType = primitiveString(obj, "type")?.uppercase(Locale.ROOT).orEmpty()
        val type = when (rawType) {
            TransactionType.INCOME, "收入" -> TransactionType.INCOME
            TransactionType.TRANSFER, "转账" -> TransactionType.TRANSFER
            else -> TransactionType.EXPENSE
        }

        val amountRaw = primitiveString(obj, "amount")
            ?: throw IllegalStateException("LLM JSON 缺少 amount 字段")
        val origAmountMicros = MoneyAmount.parseToMicros(amountRaw)
            ?.takeIf { it > 0L }
            ?: throw IllegalStateException("LLM 返回非法金额: $amountRaw")

        val rawCurrency = primitiveString(obj, "currency").orEmpty()
        val origCurrency = localRuleParser.normalizeStrictCurrencyCode(rawCurrency)
            ?: if (rawCurrency.isNotBlank()) CurrencyCatalog.find(rawCurrency).code else CurrencyCatalog.DEFAULT_BASE_CURRENCY

        val activeAccounts = accounts.filterNot { it.archived }
        val accountHint = primitiveString(obj, "accountHint").orEmpty().trim()
        val requestedAccountId = primitiveString(obj, "accountId")?.toLongOrNull()
        val resolvedAccountId = resolveAccountId(
            requestedId = requestedAccountId,
            requestedName = primitiveString(obj, "accountName").orEmpty(),
            accountHint = accountHint,
            currency = origCurrency,
            accounts = activeAccounts,
            allowFallback = type != TransactionType.TRANSFER
        )
        val toAccountName = primitiveString(obj, "toAccountName").orEmpty().trim()
        val toAccountHint = primitiveString(obj, "toAccountHint").orEmpty().trim().ifBlank { toAccountName }
        val targetId = if (type == TransactionType.TRANSFER) {
            resolveAccountId(
                requestedId = primitiveString(obj, "toAccountId")?.toLongOrNull(),
                requestedName = toAccountName,
                accountHint = toAccountHint,
                currency = origCurrency,
                accounts = activeAccounts,
                allowFallback = false
            )?.takeIf { it != resolvedAccountId }
        } else null

        val rawMerchant = primitiveString(obj, "merchant").orEmpty().trim()
        val resolvedAccountName = resolvedAccountId?.let { id ->
            activeAccounts.firstOrNull { it.id == id }?.name
        }.orEmpty()
        val merchant = if (type == TransactionType.TRANSFER) {
            rawMerchant
        } else {
            LocalRuleParser.sanitizeCounterpartyMerchant(rawMerchant, resolvedAccountName)
        }
        val note = primitiveString(obj, "note").orEmpty().trim()
        val typedCategories = categories.filter { it.type.equals(type, ignoreCase = true) }
        val requestedCategoryId = primitiveString(obj, "categoryId")?.toLongOrNull()
        val requestedCategoryName = primitiveString(obj, "categoryName").orEmpty().trim()
        val resolvedCategory = if (type == TransactionType.TRANSFER) {
            null
        } else {
            resolveCategory(
                requestedId = requestedCategoryId,
                requestedName = requestedCategoryName,
                categories = typedCategories,
                type = type,
                merchant = merchant,
                context = "$note $sourceContextText"
            )
        }

        val confidence = primitiveString(obj, "confidence")
            ?.toFloatOrNull()
            ?.coerceIn(0f, 1f)
            ?: 0.85f

        val dateStr = primitiveString(obj, "date")?.trim().orEmpty()
        val finalTimestamp = if (dateStr.isNotEmpty()) {
            parseOptionalDateMillis(dateStr, defaultTimestamp) ?: defaultTimestamp
        } else {
            defaultTimestamp
        }

        val resolvedCategoryName = resolvedCategory?.name.orEmpty()
        val explicitLlmTags = extractTagsString(obj)
        val inferredAutoTags = localRuleParser.inferAutoTags(
            sourcePackage = sourcePackage,
            merchant = merchant,
            fullText = listOf(sourceContextText, merchant, note, explicitLlmTags)
                .filter { it.isNotBlank() }
                .joinToString(" "),
            categoryName = resolvedCategoryName,
            currency = origCurrency
        )
        val mergedTags = TagTextCodec.merge(explicitLlmTags, inferredAutoTags)

        return ParsedBillDraft(
            type = type,
            origAmountMicros = origAmountMicros,
            origCurrency = origCurrency,
            accountId = resolvedAccountId,
            accountHint = accountHint,
            toAccountId = targetId,
            toAccountHint = if (type == TransactionType.TRANSFER) toAccountHint else "",
            categoryId = resolvedCategory?.id,
            categoryName = resolvedCategoryName,
            merchant = merchant,
            note = note,
            timestamp = finalTimestamp,
            confidence = confidence,
            parserUsed = parserUsed,
            tags = mergedTags
        )
    }

    private fun extractTagsString(obj: JsonObject): String {
        val elem = obj["tags"] ?: obj["tag"] ?: return ""
        if (elem is JsonNull) return ""
        return when (elem) {
            is JsonPrimitive -> {
                val raw = elem.contentOrNull.orEmpty()
                if (raw.isBlank()) "" else TagTextCodec.format(
                    raw.split(LLM_TAG_SPLIT_REGEX).map { it.trim().trimStart('#').trim() }
                )
            }
            is JsonArray -> {
                val items = elem.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
                    .flatMap { it.split(LLM_TAG_SPLIT_REGEX) }
                    .map { it.trim().trimStart('#').trim() }
                TagTextCodec.format(items)
            }
            else -> ""
        }
    }

    internal fun extractJsonObject(rawContent: String): String? =
        extractBalancedJson(rawContent, openChar = '{', closeChar = '}')

    internal fun extractFirstJsonArrayOrObject(rawContent: String): String? {
        val stripped = stripMarkdownCodeFence(rawContent)
        val firstBracket = stripped.indexOf('[')
        val firstBrace = stripped.indexOf('{')
        return when {
            firstBracket >= 0 && (firstBrace < 0 || firstBracket < firstBrace) ->
                extractBalancedJson(stripped, openChar = '[', closeChar = ']')
                    ?: extractBalancedJson(stripped, openChar = '{', closeChar = '}')
            firstBrace >= 0 ->
                extractBalancedJson(stripped, openChar = '{', closeChar = '}')
                    ?: extractBalancedJson(stripped, openChar = '[', closeChar = ']')
            else -> null
        }
    }

    private fun stripMarkdownCodeFence(rawContent: String): String {
        var stripped = rawContent.trim()
        val fenceRegex = Regex("```(?:json)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
        fenceRegex.find(stripped)?.let { match ->
            stripped = match.groupValues[1].trim()
        }
        return stripped
    }

    private fun extractBalancedJson(rawContent: String, openChar: Char, closeChar: Char): String? {
        val stripped = stripMarkdownCodeFence(rawContent)
        var startIdx = -1
        var depth = 0
        var inString = false
        var escaped = false

        for (i in stripped.indices) {
            val ch = stripped[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (ch == '\\' && inString) {
                escaped = true
                continue
            }
            if (ch == '"') {
                inString = !inString
                continue
            }
            if (!inString) {
                if (ch == openChar) {
                    if (depth == 0) startIdx = i
                    depth++
                } else if (ch == closeChar && depth > 0) {
                    depth--
                    if (depth == 0 && startIdx >= 0) {
                        return stripped.substring(startIdx, i + 1)
                    }
                }
            }
        }
        return null
    }

    private fun formatAccountsAndCategoriesContext(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): Pair<String, String> {
        val activeAccounts = accounts.filterNot { it.archived }
        val accountsDesc = activeAccounts.joinToString("\n") { acc ->
            "- id=${acc.id}, name=\"${acc.name}\", currency=${acc.currencyCode}, group=${acc.groupType}"
        }.ifBlank { "(暂无账户)" }
        val categoriesById = categories.associateBy { it.id }
        val categoriesDesc = categories.joinToString("\n") { cat ->
            val parent = cat.parentId?.let(categoriesById::get)
            val name = if (parent == null) cat.name else "${parent.name} / ${cat.name}"
            "- id=${cat.id}, name=\"$name\", type=${cat.type}"
        }.ifBlank { "(暂无分类)" } +
            "\n按收支方向从列表选择，信息充分时优先具体子类。转账请填写转出和转入账户，分类留空。无法确定的字段填 null。" +
            "\n跳过待支付、失败和预计到账的消息。退款到账只记实际退回的收入，原单金额不再计入。"
        return accountsDesc to categoriesDesc
    }

    private fun buildSystemPrompt(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): String {
        val (accountsDesc, categoriesDesc) = formatAccountsAndCategoriesContext(accounts, categories)
        return """
你是「余白 YUBRAE」的专业财务账单提取助手。
请从用户提供的通知、短信或分享文本中提取结构化记账信息，并**严格只输出一个 JSON 对象**（不要包含 Markdown 解释或多余文字）。

可用账户列表:
$accountsDesc

可用分类列表:
$categoriesDesc

输出 JSON 格式要求:
1. 若文本属于验证码、登录提醒、快递物流、促销广告或未实际扣款的账单提醒，输出:
   {"isTransaction": false}
2. 若文本属于真实资金动账（消费/收入/转账），输出:
   {
     "isTransaction": true,
     "type": "EXPENSE 或 INCOME 或 TRANSFER",
     "amount": "纯数字金额字符串如 15.00",
     "currency": "ISO 4217 币种代码如 CNY, USD, EUR, GBP",
     "accountId": 付款或收款账户id或null,
     "toAccountId": 仅转账时填写转入账户id或null,
     "accountHint": "银行卡尾号4位数字如6688，无则空字符串",
     "categoryId": 匹配的分类id或null,
     "categoryName": "匹配的分类名称",
     "merchant": "仅填写实际交易对方/收款方/付款方名称（公交/交通卡扣费保留交通卡名如上海交通卡）；若原文未提及具体交易对方则输出空字符串 \"\"；严禁填写发卡银行、银行卡、付款账户或支付平台名称（如浦发银行、招商银行、微信支付、支付宝、花呗、白条）",
     "note": "简短中文备注",
     "tags": "可选标签，英文逗号分隔（如 京东,跨境 或 差旅），无则空字符串",
     "confidence": 0.90
   }
        """.trimIndent()
    }

    private fun buildBatchSystemPrompt(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): String {
        val (accountsDesc, categoriesDesc) = formatAccountsAndCategoriesContext(accounts, categories)
        return """
你是「余白 YUBRAE」的一句话语音/自然语言智能记账助手。
用户可能在一句话中同时口述 1 到多笔收支或转账（并可能包含今天/昨天/前天等相对时间）。
请严格按以下 JSON 数组格式输出全部识别出的明细（仅输出 JSON 数组，不要包含 Markdown 代码块或多余解释）：
[
  {
    "type": "EXPENSE 或 INCOME 或 TRANSFER",
    "amount": "纯数字金额字符串如 28.50",
    "currency": "ISO 4217 币种代码如 CNY, USD, EUR, GBP, JPY, HKD",
    "merchant": "仅填写实际交易对方/收款方/付款方名称（公交/交通卡扣费保留交通卡名如上海交通卡）；若原文未提及具体交易对方则输出空字符串 \"\"；严禁填写发卡银行、银行卡、付款账户或支付平台名称（如浦发银行、招商银行、微信支付、支付宝、花呗、白条）",
    "categoryName": "最匹配的分类名称",
    "accountName": "最匹配的账户名称，转账时为转出账户",
    "toAccountName": "仅转账时填写转入账户名称",
    "note": "简短中文备注",
    "tags": "可选标签，英文逗号分隔，无则空字符串",
    "timestampOffsetDays": 0
  }
]
其中 timestampOffsetDays 为相对今天的天数偏移：今天=0，昨天/昨晚=-1，前天=-2。若整段文本不包含任何有效记账金额，返回 []。

可用账户列表:
$accountsDesc

可用分类列表:
$categoriesDesc
        """.trimIndent()
    }

    private fun buildVisionSystemPrompt(
        accounts: List<AccountEntity>,
        categories: List<CategoryEntity>
    ): String {
        val (accountsDesc, categoriesDesc) = formatAccountsAndCategoriesContext(accounts, categories)
        return """
你是「余白 YUBRAE」的小票、发票与账单截图视觉识图记账助手。
请仔细识别图片中的实付总金额、币种、商户名称、支付方式/银行卡尾号、交易时间与商品明细，并**严格只输出一个 JSON 对象**（不要包含 Markdown 解释或多余文字）：

可用账户列表:
$accountsDesc

可用分类列表:
$categoriesDesc

输出格式:
1. 若图片不是消费小票、收据或账单凭证，输出:
   {"isTransaction": false}
2. 若属于真实交易小票或账单截图，输出:
   {
     "isTransaction": true,
     "type": "EXPENSE 或 INCOME 或 TRANSFER",
     "amount": "实付总金额纯数字字符串如 45.50",
     "currency": "ISO 4217 币种代码如 CNY, USD, EUR, GBP, JPY, HKD",
     "accountId": 付款或收款账户id或null,
     "toAccountId": 仅转账时填写转入账户id或null,
     "accountName": "匹配的账户名称",
     "accountHint": "图片中银行卡尾号4位数字如6688，无则空字符串",
     "categoryId": 匹配的分类id或null,
     "categoryName": "最匹配的分类名称",
     "merchant": "仅填写实际交易对方/收款方/付款方名称（公交/交通卡扣费保留交通卡名如上海交通卡）；若图片未提及具体交易对方则输出空字符串 \"\"；严禁填写发卡银行、银行卡、付款账户或支付平台名称（如浦发银行、招商银行、微信支付、支付宝、花呗、白条）",
     "note": "简短商品明细或中文备注",
     "tags": "可选标签，英文逗号分隔（如 山姆,盒马,差旅,跨境），无则空字符串",
     "date": "可选交易日期时间 yyyy-MM-dd HH:mm 或 yyyy-MM-dd，无则空字符串",
     "confidence": 0.90
   }
        """.trimIndent()
    }

    private fun resolveAccountId(
        requestedId: Long?,
        requestedName: String,
        accountHint: String,
        currency: String,
        accounts: List<AccountEntity>,
        allowFallback: Boolean
    ): Long? {
        if (accounts.isEmpty()) return null
        if (requestedId != null && accounts.any { it.id == requestedId }) {
            return requestedId
        }
        if (requestedName.isNotBlank()) {
            accounts.firstOrNull { it.name.equals(requestedName, ignoreCase = true) }?.let { return it.id }
            accounts.singleOrNull { requestedName.length >= 2 && it.name.contains(requestedName, ignoreCase = true) }?.let { return it.id }
            accounts.singleOrNull { it.name.length >= 2 && requestedName.contains(it.name, ignoreCase = true) }?.let { return it.id }
        }
        if (accountHint.isNotBlank()) {
            accounts.singleOrNull { it.name.contains(accountHint, ignoreCase = true) }?.let { return it.id }
        }
        if (!allowFallback) return null
        accounts.firstOrNull { it.currencyCode.equals(currency, ignoreCase = true) }?.let { return it.id }
        return accounts.firstOrNull()?.id
    }

    private fun resolveCategory(
        requestedId: Long?,
        requestedName: String,
        categories: List<CategoryEntity>,
        type: String,
        merchant: String,
        context: String
    ): CategoryEntity? {
        if (categories.isEmpty()) return null
        val byId = categories.firstOrNull { it.id == requestedId }
        val byName = findExactCategoryMatch(requestedName, categories)
        val requested = when {
            byId == null -> byName
            byName?.parentId == byId.id -> byName
            else -> byId
        }
        if (requested?.parentId != null || requested?.isSystem == false) return requested

        // 仅用这一笔的商户和摘要补全缺失或过宽的分类，避免拆单时互相污染。
        val inferred = localRuleParser.resolveCategory(type, merchant, context, "", categories)
        val fallback = if (type == TransactionType.INCOME) "其他收入" else "其他支出"
        if (requested != null && requested.name != fallback) {
            return inferred?.takeIf { it.parentId == requested.id } ?: requested
        }
        if (inferred != null && inferred.name != fallback) return inferred
        return findBestCategoryMatch(listOf(requestedName), categories) ?: inferred
    }

    private fun primitiveString(obj: JsonObject, key: String): String? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        return (elem as? JsonPrimitive)?.contentOrNull
    }

    private fun primitiveInt(obj: JsonObject, key: String): Int? {
        val elem = obj[key] ?: return null
        if (elem is JsonNull) return null
        val primitive = elem as? JsonPrimitive ?: return null
        return primitive.intOrNull ?: primitive.contentOrNull?.trim()?.toIntOrNull()
    }

    private fun resolveRelativeTimestamp(nowMillis: Long, offsetDays: Int): Long {
        if (offsetDays == 0) return nowMillis
        val clamped = offsetDays.coerceIn(-365, 30)
        return Instant.ofEpochMilli(nowMillis)
            .atZone(ZoneId.systemDefault())
            .plusDays(clamped.toLong())
            .toInstant()
            .toEpochMilli()
    }

    private fun parseOptionalDateMillis(raw: String, fallbackMillis: Long): Long? {
        val zone = ZoneId.systemDefault()
        val cleaned = raw.trim()
        runCatching {
            val dt = LocalDateTime.parse(cleaned, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
            return dt.atZone(zone).toInstant().toEpochMilli()
        }
        runCatching {
            val dt = LocalDateTime.parse(cleaned, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
            return dt.atZone(zone).toInstant().toEpochMilli()
        }
        runCatching {
            val d = LocalDate.parse(cleaned, DateTimeFormatter.ofPattern("yyyy-MM-dd"))
            val time = Instant.ofEpochMilli(fallbackMillis).atZone(zone).toLocalTime()
            return d.atTime(time).atZone(zone).toInstant().toEpochMilli()
        }
        return null
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val WAV_MEDIA_TYPE = "audio/wav".toMediaType()
        private val LLM_TAG_SPLIT_REGEX = Regex("[,，;；|#\\s]+")
        private val AUDIO_FALLBACK_STATUS_CODES = setOf(400, 404, 405, 415, 422, 501)
        private val AUDIO_UNSUPPORTED_HINTS = listOf(
            "whisper",
            "transcri",
            "unsupported",
            "not support",
            "not found",
            "no route",
            "invalid url",
            "invalid path",
            "unknown endpoint",
            "not implemented",
            "不支持",
            "未找到",
            "模型不存在"
        )
    }
}
