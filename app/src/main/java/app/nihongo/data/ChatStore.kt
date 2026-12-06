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

/** La conversazione salvata sul telefono, in un file JSON privato dell'app. */
object ChatStore {
    private fun file(ctx: Context) = File(ctx.filesDir, "chat_misaki.json")

    fun load(ctx: Context): List<ChatMsg> {
        val f = file(ctx)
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

    fun save(ctx: Context, msgs: List<ChatMsg>) {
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
        val f = file(ctx)
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(arr.toString(), Charsets.UTF_8)
        if (!tmp.renameTo(f)) {
            f.writeText(arr.toString(), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun clear(ctx: Context) {
        file(ctx).delete()
    }
}
