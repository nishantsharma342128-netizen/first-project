package com.friday.assistant.core.ai

import com.friday.assistant.core.ai.model.AiProvider
import com.friday.assistant.core.ai.model.AiRequest
import com.friday.assistant.core.ai.model.AiResponse
import com.friday.assistant.core.ai.model.StreamEvent
import com.friday.assistant.core.security.SecureVault
import com.friday.assistant.data.preferences.FridayPreferences
import com.friday.assistant.data.preferences.FridayUserSettings
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Multi-provider AI router supporting Groq, Gemini, and OpenAI-compatible endpoints
 * with streaming SSE support and automatic provider fallback.
 */
class ModelRouter(
    private val vault: SecureVault,
    private val preferences: FridayPreferences
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun complete(request: AiRequest): Result<AiResponse> = withContext(Dispatchers.IO) {
        val settings = preferences.current()
        val routeChain = buildProviderChain(settings, request)
        if (routeChain.isEmpty()) {
            return@withContext Result.failure(
                IllegalStateException(
                    "No AI API key configured. Add a Groq, Gemini, OpenRouter, Hugging Face, or compatible API key in Settings."
                )
            )
        }

        val errors = mutableListOf<String>()
        routeChain.forEachIndexed { idx, (provider, model) ->
            val attempt = runCatching {
                val start = System.currentTimeMillis()
                val text = when (provider) {
                    AiProvider.GROQ -> callOpenAiCompatible(
                        baseUrl = "https://api.groq.com/openai/v1",
                        apiKey = vault.getSecret(SecureVault.SecretKey.GROQ_API_KEY).orEmpty(),
                        model = model,
                        request = request
                    )
                    AiProvider.OPENAI_COMPAT -> callOpenAiCompatible(
                        baseUrl = settings.openAiCompatBaseUrl,
                        apiKey = vault.getSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY).orEmpty(),
                        model = model,
                        request = request
                    )
                    AiProvider.GEMINI -> callGemini(
                        apiKey = vault.getSecret(SecureVault.SecretKey.GEMINI_API_KEY).orEmpty(),
                        model = model,
                        request = request
                    )
                }
                AiResponse(
                    content = text,
                    providerUsed = provider,
                    modelUsed = model,
                    fallbackOccurred = idx > 0,
                    latencyMs = System.currentTimeMillis() - start
                )
            }
            if (attempt.isSuccess) {
                return@withContext Result.success(attempt.getOrThrow())
            } else {
                val sanitizedErr = vault.redactSecrets(attempt.exceptionOrNull()?.message ?: "Unknown error")
                errors.add("${provider.displayName} ($model): $sanitizedErr")
            }
        }
        Result.failure(IllegalStateException("All configured AI providers failed:\n${errors.joinToString("\n")}"))
    }

    fun stream(request: AiRequest): Flow<StreamEvent> = flow {
        val settings = preferences.current()
        val routeChain = buildProviderChain(settings, request)
        if (routeChain.isEmpty()) {
            emit(
                StreamEvent.Error(
                    "No AI API key configured. Please add your Groq or Gemini API key in Settings & API Configuration."
                )
            )
            return@flow
        }

        val errors = mutableListOf<String>()
        for ((idx, route) in routeChain.withIndex()) {
            val (provider, model) = route
            val start = System.currentTimeMillis()
            val accumulated = StringBuilder()
            val result = runCatching {
                when (provider) {
                    AiProvider.GROQ -> streamOpenAiCompatible(
                        baseUrl = "https://api.groq.com/openai/v1",
                        apiKey = vault.getSecret(SecureVault.SecretKey.GROQ_API_KEY).orEmpty(),
                        model = model,
                        request = request
                    ) { token ->
                        accumulated.append(token)
                        emit(StreamEvent.Token(token))
                    }
                    AiProvider.OPENAI_COMPAT -> streamOpenAiCompatible(
                        baseUrl = settings.openAiCompatBaseUrl,
                        apiKey = vault.getSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY).orEmpty(),
                        model = model,
                        request = request
                    ) { token ->
                        accumulated.append(token)
                        emit(StreamEvent.Token(token))
                    }
                    AiProvider.GEMINI -> streamGemini(
                        apiKey = vault.getSecret(SecureVault.SecretKey.GEMINI_API_KEY).orEmpty(),
                        model = model,
                        request = request
                    ) { token ->
                        accumulated.append(token)
                        emit(StreamEvent.Token(token))
                    }
                }
            }

            if (result.isSuccess && accumulated.isNotEmpty()) {
                emit(
                    StreamEvent.Completed(
                        AiResponse(
                            content = accumulated.toString(),
                            providerUsed = provider,
                            modelUsed = model,
                            fallbackOccurred = idx > 0,
                            latencyMs = System.currentTimeMillis() - start
                        )
                    )
                )
                return@flow
            } else {
                val msg = vault.redactSecrets(result.exceptionOrNull()?.message ?: "Empty stream response")
                errors.add("${provider.displayName}: $msg")
            }
        }
        emit(StreamEvent.Error("All AI providers failed:\n${errors.joinToString("\n")}"))
    }.flowOn(Dispatchers.IO)

    internal fun buildProviderChain(
        settings: FridayUserSettings,
        request: AiRequest
    ): List<Pair<AiProvider, String>> {
        val hasGroq = vault.hasSecret(SecureVault.SecretKey.GROQ_API_KEY)
        val hasGemini = vault.hasSecret(SecureVault.SecretKey.GEMINI_API_KEY)
        val hasOpenAi = vault.hasSecret(SecureVault.SecretKey.OPENAI_COMPAT_KEY)

        val preferred = mutableListOf<Pair<AiProvider, String>>()
        val groqModel = if (request.taskCategory == "CODING") settings.codingModel else settings.groqModel

        // Vision payloads prioritize Gemini first when available
        if (request.imageBase64Jpeg != null && hasGemini) {
            preferred.add(AiProvider.GEMINI to settings.geminiModel)
        }

        when (settings.primaryProvider) {
            "GROQ" -> {
                if (hasGroq) preferred.add(AiProvider.GROQ to groqModel)
                if (hasGemini) preferred.add(AiProvider.GEMINI to settings.geminiModel)
                if (hasOpenAi) preferred.add(AiProvider.OPENAI_COMPAT to settings.openAiCompatModel)
            }
            "GEMINI" -> {
                if (hasGemini) preferred.add(AiProvider.GEMINI to settings.geminiModel)
                if (hasGroq) preferred.add(AiProvider.GROQ to groqModel)
                if (hasOpenAi) preferred.add(AiProvider.OPENAI_COMPAT to settings.openAiCompatModel)
            }
            "OPENAI_COMPAT", "OPENROUTER", "HUGGINGFACE" -> {
                if (hasOpenAi) preferred.add(AiProvider.OPENAI_COMPAT to settings.openAiCompatModel)
                if (hasGroq) preferred.add(AiProvider.GROQ to groqModel)
                if (hasGemini) preferred.add(AiProvider.GEMINI to settings.geminiModel)
            }
            else -> {
                if (hasGroq) preferred.add(AiProvider.GROQ to groqModel)
                if (hasGemini) preferred.add(AiProvider.GEMINI to settings.geminiModel)
                if (hasOpenAi) preferred.add(AiProvider.OPENAI_COMPAT to settings.openAiCompatModel)
            }
        }
        return preferred.distinct()
    }

    private fun buildOpenAiPayload(model: String, request: AiRequest, stream: Boolean): String {
        val root = JsonObject()
        root.addProperty("model", model)
        root.addProperty("temperature", request.temperature)
        root.addProperty("max_tokens", request.maxTokens)
        root.addProperty("stream", stream)
        val messagesArr = JsonArray()
        request.messages.forEach { turn ->
            messagesArr.add(JsonObject().apply {
                addProperty("role", turn.role)
                addProperty("content", turn.content)
            })
        }
        root.add("messages", messagesArr)
        return root.toString()
    }

    private fun callOpenAiCompatible(
        baseUrl: String,
        apiKey: String,
        model: String,
        request: AiRequest
    ): String {
        val url = "${baseUrl.trimEnd('/')}/chat/completions"
        val body = buildOpenAiPayload(model, request, stream = false).toRequestBody(jsonMediaType)
        val httpReq = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(body)
            .build()

        client.newCall(httpReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(280)}")
            }
            val json = JsonParser.parseString(raw).asJsonObject
            return json.getAsJsonArray("choices")
                ?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message")
                ?.get("content")?.asString
                ?: throw IllegalStateException("Empty completion payload")
        }
    }

    private suspend fun streamOpenAiCompatible(
        baseUrl: String,
        apiKey: String,
        model: String,
        request: AiRequest,
        onToken: suspend (String) -> Unit
    ) {
        val url = "${baseUrl.trimEnd('/')}/chat/completions"
        val body = buildOpenAiPayload(model, request, stream = true).toRequestBody(jsonMediaType)
        val httpReq = Request.Builder()
            .url(url)
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(body)
            .build()

        client.newCall(httpReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throw IllegalStateException("HTTP ${resp.code}: ${errBody.take(240)}")
            }
            val stream = resp.body?.byteStream() ?: throw IllegalStateException("Empty stream body")
            BufferedReader(InputStreamReader(stream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val trimmed = line?.trim().orEmpty()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    if (data == "[DONE]") break
                    runCatching {
                        val obj = JsonParser.parseString(data).asJsonObject
                        val delta = obj.getAsJsonArray("choices")
                            ?.firstOrNull()?.asJsonObject
                            ?.getAsJsonObject("delta")
                        val token = delta?.get("content")?.takeIf { !it.isJsonNull }?.asString
                        if (!token.isNullOrEmpty()) {
                            onToken(token)
                        }
                    }
                }
            }
        }
    }

    private fun buildGeminiPayload(request: AiRequest): String {
        val root = JsonObject()
        val systemText = request.messages.filter { it.role == "system" }.joinToString("\n") { it.content }
        if (systemText.isNotBlank()) {
            root.add("systemInstruction", JsonObject().apply {
                add("parts", JsonArray().apply {
                    add(JsonObject().apply { addProperty("text", systemText) })
                })
            })
        }
        val contents = JsonArray()
        val nonSystem = request.messages.filter { it.role != "system" }
        nonSystem.forEachIndexed { idx, turn ->
            val role = if (turn.role == "assistant") "model" else "user"
            val parts = JsonArray().apply {
                add(JsonObject().apply { addProperty("text", turn.content) })
                if (idx == nonSystem.lastIndex && request.imageBase64Jpeg != null && role == "user") {
                    add(JsonObject().apply {
                        add("inline_data", JsonObject().apply {
                            addProperty("mime_type", "image/jpeg")
                            addProperty("data", request.imageBase64Jpeg)
                        })
                    })
                }
            }
            contents.add(JsonObject().apply {
                addProperty("role", role)
                add("parts", parts)
            })
        }
        root.add("contents", contents)
        root.add("generationConfig", JsonObject().apply {
            addProperty("temperature", request.temperature)
            addProperty("maxOutputTokens", request.maxTokens)
        })
        return root.toString()
    }

    private fun callGemini(apiKey: String, model: String, request: AiRequest): String {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent?key=$apiKey"
        val body = buildGeminiPayload(request).toRequestBody(jsonMediaType)
        val httpReq = Request.Builder().url(url).post(body).build()
        client.newCall(httpReq).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("HTTP ${resp.code}: ${raw.take(280)}")
            }
            val json = JsonParser.parseString(raw).asJsonObject
            return extractGeminiText(json) ?: throw IllegalStateException("Empty Gemini response")
        }
    }

    private suspend fun streamGemini(
        apiKey: String,
        model: String,
        request: AiRequest,
        onToken: suspend (String) -> Unit
    ) {
        val url = "https://generativelanguage.googleapis.com/v1beta/models/$model:streamGenerateContent?alt=sse&key=$apiKey"
        val body = buildGeminiPayload(request).toRequestBody(jsonMediaType)
        val httpReq = Request.Builder().url(url).post(body).build()
        client.newCall(httpReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                val errBody = resp.body?.string().orEmpty()
                throw IllegalStateException("HTTP ${resp.code}: ${errBody.take(240)}")
            }
            val stream = resp.body?.byteStream() ?: throw IllegalStateException("Empty Gemini stream")
            BufferedReader(InputStreamReader(stream)).use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val trimmed = line?.trim().orEmpty()
                    if (!trimmed.startsWith("data:")) continue
                    val data = trimmed.removePrefix("data:").trim()
                    runCatching {
                        val json = JsonParser.parseString(data).asJsonObject
                        val chunk = extractGeminiText(json)
                        if (!chunk.isNullOrEmpty()) {
                            onToken(chunk)
                        }
                    }
                }
            }
        }
    }

    private fun extractGeminiText(json: JsonObject): String? {
        val parts = json.getAsJsonArray("candidates")
            ?.firstOrNull()?.asJsonObject
            ?.getAsJsonObject("content")
            ?.getAsJsonArray("parts")
            ?: return null
        return buildString {
            parts.forEach { el ->
                val text = el.asJsonObject.get("text")?.takeIf { !it.isJsonNull }?.asString
                if (!text.isNullOrEmpty()) append(text)
            }
        }.takeIf { it.isNotEmpty() }
    }
}
