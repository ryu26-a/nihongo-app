package app.nihongo.ai

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Chiamata diretta alle Messages API di Claude, senza librerie esterne. */
object Claude {
    const val SONNET = "claude-sonnet-5-5"
    const val HAIKU = "claude-haiku-5-5"

    class ApiError(message: String) : Exception(message)

    data class Msg(val role: String, val text: String)

    /**
     * Manda la conversazione e restituisce il testo della risposta. Da chiamare fuori dal thread principale.
     * [cache]: Claude tiene in memoria per qualche minuto il prompt di sistema e la conversazione fin qui, e al turno
     * dopo li rilegge a un decimo del prezzo (serve per le lezioni lunghe in classe; il prompt deve restare identico).
     */
    fun send(
        apiKey: String,
        model: String,
        system: String,
        messages: List<Msg>,
        maxTokens: Int = 1024,
        cache: Boolean = false,
    ): String {
        val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.connectTimeout = 20_000
            conn.readTimeout = 120_000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", apiKey)
            conn.setRequestProperty("anthropic-version", "2023-06-01")

            val msgs = JSONArray()
            messages.forEachIndexed { i, m ->
                val content: Any = if (cache && i == messages.lastIndex) bloccoInCache(m.text) else m.text
                msgs.put(JSONObject().put("role", m.role).put("content", content))
            }
            val body = JSONObject()
                .put("model", model)
                .put("max_tokens", maxTokens)
                .put("system", if (cache) bloccoInCache(system) else system)
                .put("messages", msgs)
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val text = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }

            if (code !in 200..299) {
                val detail = runCatching { JSONObject(text).getJSONObject("error").getString("message") }
                    .getOrDefault("")
                throw ApiError(
                    when (code) {
                        401 -> "La chiave API non e' valida. Controllala nelle Impostazioni."
                        403 -> "La chiave API non ha il permesso per questo modello."
                        404 -> "Modello non trovato ($model). Prova a cambiarlo nelle Impostazioni."
                        429 -> "Troppe richieste o crediti finiti. Riprova tra poco."
                        500, 502, 503, 529 -> "Claude e' sovraccarico in questo momento. Riprova tra poco."
                        else -> "Errore $code${if (detail.isNotBlank()) ": $detail" else ""}"
                    }
                )
            }

            val content = JSONObject(text).getJSONArray("content")
            val out = StringBuilder()
            for (i in 0 until content.length()) {
                val block = content.getJSONObject(i)
                if (block.optString("type") == "text") out.append(block.getString("text"))
            }
            return out.toString().trim()
        } finally {
            conn.disconnect()
        }
    }

    /** Un testo come blocco con il segno "tienilo in cache fin qui". */
    private fun bloccoInCache(testo: String): JSONArray = JSONArray().put(
        JSONObject().put("type", "text").put("text", testo).put("cache_control", JSONObject().put("type", "ephemeral"))
    )

    /**
     * Le API vogliono che la conversazione inizi con "user" e alterni i ruoli:
     * qui si tolgono gli "assistant" iniziali e si uniscono i messaggi consecutivi dello stesso ruolo.
     */
    fun normalize(raw: List<Msg>): List<Msg> {
        val out = ArrayList<Msg>()
        for (m in raw) {
            if (out.isEmpty() && m.role != "user") continue
            if (out.isNotEmpty() && out.last().role == m.role) {
                out[out.lastIndex] = Msg(m.role, out.last().text + "\n\n" + m.text)
            } else {
                out.add(m)
            }
        }
        return out
    }
}
