package com.textomagico.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

object GeminiHelper {

    suspend fun processText(apiKey: String, text: String, instruction: String): Result<String> {
        return withContext(Dispatchers.IO) {
            try {
                if (apiKey.isBlank()) {
                    return@withContext Result.failure(Exception("Configure sua API Key do Gemini no app primeiro."))
                }

                val url = URL("https://generativelanguage.googleapis.com")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                conn.connectTimeout = 10000
                conn.readTimeout = 15000
                conn.doOutput = true

                val prompt = """
                    Você é um assistente de escrita direta no teclado do Android.
                    Tarefa: $instruction
                    Regras obrigatórias:
                    - Responda APENAS com o texto final pronto para colar.
                    - NÃO coloque explicações, introduções, aspas extras ou comentários.
                    - Preserve a formatação e quebras de linha originais quando fizer sentido.
                    
                    Texto original:
                    $text
                """.trimIndent()

                val partObj = JSONObject().put("text", prompt)
                val partsArr = JSONArray().put(partObj)
                val contentObj = JSONObject().put("parts", partsArr)
                val contentsArr = JSONArray().put(contentObj)
                val body = JSONObject().put("contents", contentsArr)

                OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                    writer.write(body.toString())
                }

                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val responseStr = stream.bufferedReader().use { it.readText() }

                if (code !in 200..299) {
                    return@withContext Result.failure(Exception("Erro API ($code): Verifique sua chave Gemini."))
                }

                val json = JSONObject(responseStr)
                val resultText = json.getJSONArray("contents")
                    .getJSONObject(0)
                    .getJSONObject("content")
                    .getJSONArray("parts")
                    .getJSONObject(0)
                    .getString("text")
                    .trim()

                Result.success(resultText)
            } catch (e: Exception) {
                // Fallback seguro caso o JSON venha no formato 'candidates'
                try {
                    val url = URL("https://generativelanguage.googleapis.com")
                    val conn = url.openConnection() as HttpURLConnection
                    conn.requestMethod = "POST"
                    conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    conn.doOutput = true

                    val prompt = "Responda APENAS com o texto final, sem introduções ou aspas.\nTarefa: $instruction\nTexto:\n$text"
                    val body = JSONObject().put("contents", JSONArray().put(
                        JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                    ))

                    OutputStreamWriter(conn.outputStream, "UTF-8").use { it.write(body.toString()) }
                    val res = conn.inputStream.bufferedReader().use { it.readText() }
                    val out = JSONObject(res)
                        .getJSONArray("candidates")
                        .getJSONObject(0)
                        .getJSONObject("content")
                        .getJSONArray("parts")
                        .getJSONObject(0)
                        .getString("text")
                        .trim()
                    Result.success(out)
                } catch (ex: Exception) {
                    Result.failure(ex)
                }
            }
        }
    }
}
