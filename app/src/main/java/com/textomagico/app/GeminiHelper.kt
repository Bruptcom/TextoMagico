package com.textomagico.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiHelper {

    private fun getBaseHost(): String {
        return "https://" + "generativelanguage" + "." + "googleapis" + ".com/v1beta/"
    }

    private fun discoverAvailableModels(apiKey: String): List<String> {
        val found = mutableListOf<String>()
        try {
            val url = URL(getBaseHost() + "models?key=" + apiKey)
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            if (conn.responseCode in 200..299) {
                val res = conn.inputStream.bufferedReader().use { it.readText() }
                val models = JSONObject(res).optJSONArray("models") ?: JSONArray()
                for (i in 0 until models.length()) {
                    val m = models.getJSONObject(i)
                    val methods = m.optJSONArray("supportedGenerationMethods")?.toString() ?: ""
                    val name = m.optString("name", "").removePrefix("models/")
                    if (methods.contains("generateContent") && name.contains("flash") && !name.contains("tts") && !name.contains("audio") && !name.contains("image") && !name.contains("live")) {
                        found.add(name)
                    }
                }
            }
        } catch (_: Exception) {}

        val fallbacks = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-2.5-flash-lite", "gemini-2.0-flash")
        for (fb in fallbacks) {
            if (!found.contains(fb)) found.add(fb)
        }
        return found
    }

    suspend fun processText(apiKey: String, text: String, instruction: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                val cleanKey = apiKey.trim()
                if (cleanKey.isBlank()) {
                    return@withContext Result.failure(Exception("Cole sua API Key no app primeiro"))
                }

                val prompt = "Você é um assistente de escrita direta no Android.\n" +
                    "Tarefa: " + instruction + "\n" +
                    "Regras obrigatórias:\n" +
                    "- Responda APENAS com o texto final pronto para inserir.\n" +
                    "- NÃO escreva introduções, explicações ou aspas.\n" +
                    "- Mantenha a formatação e quebras de linha originais.\n\n" +
                    "Texto original:\n" + text

                val body = JSONObject().put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                )).toString()

                val modelsToTry = discoverAvailableModels(cleanKey)
                var lastError = "Nenhum modelo disponível para esta chave"

                for (modelName in modelsToTry) {
                    val endpoint = getBaseHost() + "models/" + modelName + ":generateContent?key=" + cleanKey
                    val conn = URL(endpoint).openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    conn.connectTimeout = 10000
                    conn.readTimeout = 15000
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
                        return@withContext Result.success(resultText)
                    } else {
                        lastError = try {
                            "HTTP " + code + ": " + JSONObject(responseStr).getJSONObject("error").getString("message")
                        } catch (_: Exception) {
                            "HTTP " + code
                        }
                        if (code == 403) break
                    }
                }

                Result.failure(Exception(lastError))
            } catch (e: Exception) {
                Result.failure(Exception(e.message ?: "Falha de conexão"))
            }
        }
    }
}
