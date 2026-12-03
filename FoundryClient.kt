package com.velocity.agent.data

import com.velocity.agent.core.SecureSettings
import com.velocity.agent.core.VaultGuardrail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class FoundryClient(private val settings: SecureSettings) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun analyzeAndDraft(rawText: String, url: String): JSONObject = withContext(Dispatchers.IO) {
        val apiKey = settings.foundryApiKey
        val endpoint = settings.foundryEndpoint
        if (apiKey.isBlank() || endpoint.isBlank()) {
            return@withContext JSONObject().apply {
                put("entityName", "Unparsed Entity")
                put("summary", rawText.take(120))
                put("channel", if (url.contains("linkedin", true)) "LinkedIn (Discovery Only)" else "Web Portal")
                put("status", "OWNER_ACTION_NEEDED")
                put("note", "Add Microsoft Foundry API Key in Vault & Rules tab to enable AI parsing.")
            }
        }

        val systemPrompt = """
            You are a strict data extraction and drafting engine. Output valid JSON ONLY.
            Use ONLY these verified facts:
            - Name: ${VaultGuardrail.LOCKED_NAME_EN}
            - Phone: ${VaultGuardrail.LOCKED_PHONE}
            - Residence: ${VaultGuardrail.RESIDENCE_CITY}, Saudi Arabia | Work Location: ${VaultGuardrail.WORK_CITY}
            - Sponsorship: Transferable Iqama ONLY (No new visa)
            - Total Experience: 7+ years total experience (~8y 10m)
            - Local Saudi Experience: 5 years 1 month
            - Domain B2B/BD/KAM Experience: ~5 years
            - Logistics Experience: ~1.5 years
            RULES:
            1. Never mention any job title preferences.
            2. Never invent numbers. If a mandatory numeric question cannot be answered from the facts above, set its value to "NEEDS_OWNER".
            3. Return JSON keys: entityName, summary, channel, postedMinSalary (int or null), postedMaxSalary (int or null), answers (object of question->answer).
        """.trimIndent()

        val payload = JSONObject().apply {
            put("model", settings.deepModelDeployment)
            put("temperature", 0.1)
            put("response_format", JSONObject().put("type", "json_object"))
            put("messages", JSONArray().apply {
                put(JSONObject().put("role", "system").put("content", systemPrompt))
                put(JSONObject().put("role", "user").put("content", "URL: $url\n\nContent:\n$rawText"))
            })
        }

        val request = Request.Builder()
            .url("$endpoint/chat/completions")
            .addHeader("api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .build()

        try {
            client.newCall(request).execute().use { response ->
                val bodyStr = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    return@withContext JSONObject().apply {
                        put("entityName", "API Error ${response.code}")
                        put("summary", bodyStr.take(180))
                        put("channel", "Foundry")
                    }
                }
                val root = JSONObject(bodyStr)
                val content = root.getJSONArray("choices")
                    .getJSONObject(0)
                    .getJSONObject("message")
                    .getString("content")
                JSONObject(content)
            }
        } catch (e: Exception) {
            JSONObject().apply {
                put("entityName", "Network Error")
                put("summary", e.message ?: "Unknown error")
                put("channel", "Offline")
            }
        }
    }
}
