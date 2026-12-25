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

    suspend fun processText(apiKey: String, text: String, instruction: String): Result<String> {
        return withContext(Dispatchers.IO) {
            val cleanKey = apiKey.trim()
            if (cleanKey.isBlank()) {
                return@withContext Result.failure(Exception("Cole sua API Key no app primeiro"))
            }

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

            val models = listOf("gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-2.0-flash")
            var lastError = "Erro de comunicacao com a API"

            for (modelName in models) {
                var conn: HttpURLConnection? = null
                try {
                    val endpoint = getBaseHost() + "models/" + modelName + ":generateContent?key=" + cleanKey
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
                        return@withContext Result.success(resultText)
                    } else {
                        lastError = try {
                            "HTTP " + code + ": " + JSONObject(responseStr).getJSONObject("error").getString("message")
                        } catch (_: Exception) {
                            "HTTP " + code
                        }
                        if (code == 403) break
                    }
                } catch (e: Exception) {
                    lastError = "Falha (" + modelName + "): " + (e.message ?: "erro")
                } finally {
                    conn?.disconnect()
                }
            }

            Result.failure(Exception(lastError))
        }
    }
}
