package app.nihongo.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Un messaggio della conversazione con Misaki.
 * [hidden] = messaggio tecnico (es. "inizia la lezione") che va a Claude ma non si mostra.
 */
data class ChatMsg(
    val role: String, // "user" oppure "assistant"
    val text: String,
    val hidden: Boolean = false,
    val time: Long = System.currentTimeMillis(),
)

/**
 * La conversazione salvata sul telefono, in un file JSON privato dell'app: quella della scheda Sensei
 * (chat_misaki.json) e, con un nome, quelle delle lezioni in classe (classe/<id>.json).
 */
object ChatStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "chat_misaki.json")
    private fun file(ctx: Context, nome: String) = File(ctx.filesDir, "$nome.json")

    fun load(ctx: Context): List<ChatMsg> = leggi(file(ctx))
    fun save(ctx: Context, msgs: List<ChatMsg>) = scrivi(file(ctx), msgs)
    fun clear(ctx: Context) {
        file(ctx).delete()
    }

    fun load(ctx: Context, nome: String): List<ChatMsg> = leggi(file(ctx, nome))
    fun save(ctx: Context, nome: String, msgs: List<ChatMsg>) = scrivi(file(ctx, nome), msgs)
    fun clear(ctx: Context, nome: String) {
        file(ctx, nome).delete()
    }

    private fun leggi(f: File): List<ChatMsg> {
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(Charsets.UTF_8))
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                ChatMsg(
                    role = o.getString("role"),
                    text = o.getString("text"),
                    hidden = o.optBoolean("hidden", false),
                    time = o.optLong("time", 0L),
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun scrivi(f: File, msgs: List<ChatMsg>) {
        val arr = JSONArray()
        msgs.forEach {
            arr.put(
                JSONObject()
                    .put("role", it.role)
                    .put("text", it.text)
                    .put("hidden", it.hidden)
                    .put("time", it.time)
            )
        }
        f.parentFile?.mkdirs()
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

}
