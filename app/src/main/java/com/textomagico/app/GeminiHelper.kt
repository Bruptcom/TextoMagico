package com.textomagico.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiHelper {

    private fun getGeminiBase(): String {
        return "https://" + "generativelanguage" + "." + "googleapis" + ".com/v1beta/"
    }

    private fun getGroqEndpoint(): String {
        val parts = listOf("openai", "v1", "chat", "completions")
        return "https://" + "api." + "groq" + ".com/" + parts.joinToString("/")
    }

    suspend fun processTextWithProviders(
        preferredProvider: String,
        geminiKey: String,
        groqKey: String,
        text: String,
        instruction: String
    ): Result<String> {
        return withContext(Dispatchers.IO) {
            val cleanGemini = geminiKey.trim()
            val cleanGroq = groqKey.trim()

            if (cleanGemini.isBlank() && cleanGroq.isBlank()) {
                return@withContext Result.failure(Exception("Cole pelo menos uma API Key (Gemini ou Groq) no app"))
            }

            if (preferredProvider == "groq") {
                if (cleanGroq.isNotBlank()) {
                    val groqRes = callGroq(cleanGroq, text, instruction)
                    if (groqRes.isSuccess) return@withContext groqRes
                    if (cleanGemini.isNotBlank()) {
                        val fallback = callGemini(cleanGemini, text, instruction)
                        if (fallback.isSuccess) return@withContext fallback
                    }
                    return@withContext groqRes
                } else {
                    return@withContext callGemini(cleanGemini, text, instruction)
                }
            } else {
                if (cleanGemini.isNotBlank()) {
                    val gemRes = callGemini(cleanGemini, text, instruction)
                    if (gemRes.isSuccess) return@withContext gemRes
                    if (cleanGroq.isNotBlank()) {
                        val fallback = callGroq(cleanGroq, text, instruction)
                        if (fallback.isSuccess) return@withContext fallback
                    }
                    return@withContext gemRes
                } else {
                    return@withContext callGroq(cleanGroq, text, instruction)
                }
            }
        }
    }

    private fun callGroq(apiKey: String, text: String, instruction: String): Result<String> {
        val models = listOf("llama-3.1-8b-instant", "llama-3.3-70b-versatile")
        var lastError = "Erro na API Groq"

        for (modelName in models) {
            var conn: HttpURLConnection? = null
            try {
                conn = URL(getGroqEndpoint()).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.setRequestProperty("Authorization", "Bearer $apiKey")
                conn.setRequestProperty("Connection", "close")
                conn.useCaches = false
                conn.connectTimeout = 8000
                conn.readTimeout = 10000
                conn.doOutput = true

                val sysMsg = JSONObject()
                    .put("role", "system")
                    .put("content", "Você é um assistente de escrita direta no Android. Responda APENAS com o texto final pronto para inserir, sem aspas, explicações ou comentários.")

                val userMsg = JSONObject()
                    .put("role", "user")
                    .put("content", "Tarefa: $instruction\n\nTexto:\n$text")

                val body = JSONObject()
                    .put("model", modelName)
                    .put("messages", JSONArray().put(sysMsg).put(userMsg))
                    .put("temperature", 0.2)
                    .put("max_tokens", 1024)
                    .toString()

                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseStr = stream?.bufferedReader()?.use { it.readText() } ?: ""

                if (code in 200..299) {
                    val resultText = JSONObject(responseStr)
                        .getJSONArray("choices")
                        .getJSONObject(0)
                        .getJSONObject("message")
                        .getString("content")
                        .trim()
                    return Result.success(resultText)
                } else {
                    lastError = try {
                        "Groq HTTP $code: " + JSONObject(responseStr).getJSONObject("error").getString("message")
                    } catch (_: Exception) {
                        "Groq HTTP $code"
                    }
                    if (code == 401) break
                }
            } catch (e: Exception) {
                lastError = "Falha Groq ($modelName): " + (e.message ?: "erro")
            } finally {
                conn?.disconnect()
            }
        }
        return Result.failure(Exception(lastError))
    }

    private fun callGemini(apiKey: String, text: String, instruction: String): Result<String> {
        val prompt = "Responda APENAS com o texto final, sem aspas, explicacoes ou comentarios.\n" +
            "Tarefa: " + instruction + "\n" +
            "Texto:\n" + text

        val bodyObj = JSONObject()
        bodyObj.put("contents", JSONArray().put(
            JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
        ))
        val genConfig = JSONObject()
        genConfig.put("temperature", 0.2)
        genConfig.put("maxOutputTokens", 1024)
        bodyObj.put("generationConfig", genConfig)
        val body = bodyObj.toString()

        val models = listOf("gemini-3.8-flash", "gemini-3.5-flash-lite")
        var lastError = "Erro de comunicacao com Gemini"

        for (modelName in models) {
            var conn: HttpURLConnection? = null
            try {
                val endpoint = getGeminiBase() + "models/" + modelName + ":generateContent?key=" + apiKey
                conn = URL(endpoint).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.setRequestProperty("Connection", "close")
                conn.useCaches = false
                conn.connectTimeout = 8000
                conn.readTimeout = 10000
                conn.doOutput = true

                OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body) }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseStr = stream?.bufferedReader()?.use { it.readText() } ?: ""

                if (code in 200..299) {
                    val resultText = JSONObject(responseStr)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")
                        .trim()
                    return Result.success(resultText)
                } else {
                    lastError = try {
                        "Gemini HTTP $code: " + JSONObject(responseStr).getJSONObject("error").getString("message")
                    } catch (_: Exception) {
                        "Gemini HTTP $code"
                    }
                    if (code == 403) break
                }
            } catch (e: Exception) {
                lastError = "Falha Gemini ($modelName): " + (e.message ?: "erro")
            } finally {
                conn?.disconnect()
            }
        }
        return Result.failure(Exception(lastError))
    }
}
